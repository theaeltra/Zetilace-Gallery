//! File operations. The byte formats are described in `zg_core::ops::wire`.

use std::ffi::OsString;
use std::os::unix::ffi::{OsStrExt, OsStringExt};
use std::path::PathBuf;

use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JByteArray, JClass, JLongArray};
use jni::sys::jlong;
use jni::{Env, EnvUnowned};
use zg_core::ops::{self, Failure, Job, Outcome, Progress, wire};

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

/// Blocks until the job is finished or cancelled. Returns one outcome per item.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeJobRun<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    progress: jlong,
    job: JByteArray<'local>,
    journal: JByteArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let progress = PROGRESS.get(progress)?;
        let (job, journal) = (read_job(env, &job)?, path(env, &journal)?);
        let outcomes = ops::run(&job, &progress, &journal)?;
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
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let roots: Vec<PathBuf> = text(env, &roots)?.lines().map(PathBuf::from).collect();
        let recovery = ops::recover(&path(env, &journal)?, &roots)?;
        let restored: Vec<_> = recovery.restored.into_iter().map(Outcome::Done).collect();
        Ok(env.byte_array_from_slice(&wire::write_outcomes(&restored))?)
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
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let created = ops::create_folder(&path(env, &parent)?, &text(env, &name)?);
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
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let renamed = ops::rename_folder(&path(env, &folder)?, &text(env, &name)?);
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

fn path(env: &Env<'_>, bytes: &JByteArray<'_>) -> Result<PathBuf> {
    let path = OsString::from_vec(env.convert_byte_array(bytes)?);
    if path.as_bytes().contains(&0) {
        return Err(BridgeError::Argument("path contains a zero byte"));
    }
    Ok(path.into())
}
