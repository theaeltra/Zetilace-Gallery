//! File operations. The byte formats are described in `zg_core::ops::wire`.

use std::ffi::OsString;
use std::os::unix::ffi::{OsStrExt, OsStringExt};
use std::path::PathBuf;

use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JByteArray, JClass, JLongArray, JObject};
use jni::sys::{jint, jlong};
use jni::{Env, EnvUnowned};
use zg_core::ops::{self, Failure, Job, Outcome, Progress, Trash, wire};

use crate::documents::CardFiles;
use crate::registry::Registry;
use crate::{BridgeError, Result, long_array, text};

static PROGRESS: Registry<Progress> = Registry::new();

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeProgressOpen<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> jlong {
    PROGRESS.insert(Progress::default())
}

/// Returns `[finished items, bytes, total bytes]`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeProgressState<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    progress: jlong,
) -> JLongArray<'local> {
    env.with_env(|env| -> Result<_> {
        let progress = PROGRESS.get(progress)?;
        let state = [
            i64::from(progress.items()),
            progress.bytes() as i64,
            progress.total_bytes() as i64,
        ];
        long_array(env, &state)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeProgressCancel<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    progress: jlong,
) {
    env.with_env(|_env| -> Result<_> {
        PROGRESS.get(progress)?.cancel();
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeProgressClose<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    progress: jlong,
) {
    PROGRESS.remove(progress);
}

/// Returns `[bytes needed, bytes available, indices of items whose name is taken...]`, or
/// `[-1, reason]` if the job cannot start.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeJobCheck<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    job: JByteArray<'local>,
) -> JLongArray<'local> {
    env.with_env(|env| -> Result<_> {
        let job = read_job(env, &job)?;
        let values = match ops::check(&job) {
            Ok(check) => [check.needed, check.available]
                .map(|bytes| i64::try_from(bytes).unwrap_or(i64::MAX))
                .into_iter()
                .chain(check.conflicts.into_iter().map(i64::from))
                .collect(),
            Err(failure) => vec![-1, failure.reason as i64],
        };
        long_array(env, &values)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Blocks until the job is finished or cancelled. Returns one outcome per item. `cards` holds the
/// volumes that only `files` can change as UTF-8 lines, here and below.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeJobRun<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    progress: jlong,
    job: JByteArray<'local>,
    journal: JByteArray<'local>,
    files: JObject<'local>,
    cards: JByteArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let progress = PROGRESS.get(progress)?;
        let (job, journal) = (read_job(env, &job)?, path(env, &journal)?);
        let cards = text(env, &cards)?;
        let outcomes = ops::run(
            &job,
            &progress,
            &journal,
            &CardFiles::new(env, &files, &cards),
        )?;
        Ok(env.byte_array_from_slice(&wire::write_outcomes(&outcomes))?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Cleans up after interrupted jobs. `roots` holds the mounted volumes as UTF-8 lines. Returns the
/// files that became visible again as finished outcomes.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeRecover<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    journal: JByteArray<'local>,
    roots: JByteArray<'local>,
    files: JObject<'local>,
    cards: JByteArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let roots = folders(env, &roots)?;
        let (journal, cards) = (path(env, &journal)?, text(env, &cards)?);
        let recovery = ops::recover(&journal, &roots, &CardFiles::new(env, &files, &cards))?;
        let restored: Vec<_> = recovery.restored.into_iter().map(Outcome::Done).collect();
        Ok(env.byte_array_from_slice(&wire::write_outcomes(&restored))?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Puts files into the trash (0), restores them (1) or deletes files in the trash for good (2).
/// `paths` are separated by zero bytes. Returns one outcome per path.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeTrashChange<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    progress: jlong,
    action: jint,
    paths: JByteArray<'local>,
    now_ms: jlong,
    atomic_rename: bool,
    journal: JByteArray<'local>,
    roots: JByteArray<'local>,
    files: JObject<'local>,
    cards: JByteArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let progress = PROGRESS.get(progress)?;
        let paths: Vec<PathBuf> = env
            .convert_byte_array(&paths)?
            .split(|byte| *byte == 0)
            .filter(|path| !path.is_empty())
            .map(|path| OsString::from_vec(path.to_vec()).into())
            .collect();
        let (journal, roots) = (path(env, &journal)?, folders(env, &roots)?);
        let cards = text(env, &cards)?;
        let outcomes = {
            let trash = Trash {
                roots: &roots,
                atomic_rename,
                journals: &journal,
                documents: &CardFiles::new(env, &files, &cards),
            };
            match action {
                0 => ops::move_to_trash(&trash, &paths, now_ms, &progress)?,
                1 => ops::restore_trashed(&trash, &paths, &progress)?,
                2 => ops::delete_trashed(&trash, &paths, &progress),
                _ => return Err(BridgeError::Argument("unknown action")),
            }
        };
        Ok(env.byte_array_from_slice(&wire::write_outcomes(&outcomes))?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Everything in the trash of the volumes, which are UTF-8 lines.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeTrashList<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    roots: JByteArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let found = ops::list_trash(&folders(env, &roots)?);
        Ok(env.byte_array_from_slice(&wire::write_trash(&found))?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Deletes what has been in the trash for long enough. Returns the number of files.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeTrashClean<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    now_ms: jlong,
    journal: JByteArray<'local>,
    ages: JByteArray<'local>,
    roots: JByteArray<'local>,
    files: JObject<'local>,
    cards: JByteArray<'local>,
) -> jint {
    env.with_env(|env| -> Result<_> {
        let (journal, roots) = (path(env, &journal)?, folders(env, &roots)?);
        let (ages, cards) = (path(env, &ages)?, text(env, &cards)?);
        let trash = Trash {
            roots: &roots,
            atomic_rename: false,
            journals: &journal,
            documents: &CardFiles::new(env, &files, &cards),
        };
        Ok(ops::clean_trash(&trash, now_ms, &ages) as jint)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Returns a single outcome with the path of the new folder.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeFolderCreate<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    parent: JByteArray<'local>,
    name: JByteArray<'local>,
    files: JObject<'local>,
    cards: JByteArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let (parent, name, cards) = (path(env, &parent)?, text(env, &name)?, text(env, &cards)?);
        let created = ops::create_folder(&parent, &name, &CardFiles::new(env, &files, &cards));
        folder_outcome(env, created)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Returns a single outcome with the new path of the folder.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeFolderRename<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    folder: JByteArray<'local>,
    name: JByteArray<'local>,
    files: JObject<'local>,
    cards: JByteArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let (folder, name, cards) = (path(env, &folder)?, text(env, &name)?, text(env, &cards)?);
        let renamed = ops::rename_folder(&folder, &name, &CardFiles::new(env, &files, &cards));
        folder_outcome(env, renamed)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Whether a folder can have this name.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeIsFolderName<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    name: JByteArray<'local>,
) -> bool {
    env.with_env(|env| -> Result<_> { Ok(ops::check_name(&text(env, &name)?).is_ok()) })
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// Free bytes on the volume of the path, or -1 if unknown.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeFreeSpace<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    folder: JByteArray<'local>,
) -> jlong {
    env.with_env(|env| -> Result<_> {
        let free = ops::free_space(&path(env, &folder)?).ok();
        Ok(free.map_or(-1, |bytes| i64::try_from(bytes).unwrap_or(i64::MAX)))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

fn folder_outcome<'local>(
    env: &mut Env<'local>,
    folder: std::result::Result<PathBuf, Failure>,
) -> Result<JByteArray<'local>> {
    let outcome = match folder {
        Ok(path) => Outcome::Done(path),
        Err(failure) => Outcome::Failed(failure),
    };
    Ok(env.byte_array_from_slice(&wire::write_outcomes(&[outcome]))?)
}

fn read_job(env: &Env<'_>, bytes: &JByteArray<'_>) -> Result<Job> {
    wire::read_job(&env.convert_byte_array(bytes)?).ok_or(BridgeError::Argument("invalid job"))
}

/// UTF-8 lines.
fn folders(env: &Env<'_>, bytes: &JByteArray<'_>) -> Result<Vec<PathBuf>> {
    Ok(text(env, bytes)?.lines().map(PathBuf::from).collect())
}

fn path(env: &Env<'_>, bytes: &JByteArray<'_>) -> Result<PathBuf> {
    let path = OsString::from_vec(env.convert_byte_array(bytes)?);
    if path.as_bytes().contains(&0) {
        return Err(BridgeError::Argument("path contains a zero byte"));
    }
    Ok(path.into())
}
