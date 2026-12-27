//! Thin bridge between `NativeCore.kt` and `zg-core`. It converts and checks arguments only.

mod documents;
mod files;
mod registry;
mod user;

use std::ffi::OsString;
use std::os::unix::ffi::OsStringExt;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JByteArray, JByteBuffer, JClass, JLongArray, JString};
use jni::sys::{JNI_FALSE, jboolean, jint, jlong};
use jni::{Env, EnvUnowned};
use registry::Registry;
use zg_core::{
    Existing, Filter, Library, Query, SortBy, Stamp, Sync, TimeZone, UserStore, View, missing_ids,
    read_terms, stale_ids, wire,
};

static LIBRARIES: Registry<Library> = Registry::new();
static SYNCS: Registry<Mutex<Sync>> = Registry::new();
static VIEWS: Registry<View> = Registry::new();
static USERS: Registry<UserStore> = Registry::new();

#[derive(Debug, thiserror::Error)]
enum BridgeError {
    #[error(transparent)]
    Jni(#[from] jni::errors::Error),
    #[error(transparent)]
    Index(#[from] zg_core::IndexError),
    #[error(transparent)]
    Io(#[from] std::io::Error),
    #[error("{0}")]
    Argument(&'static str),
}

type Result<T> = std::result::Result<T, BridgeError>;

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeVersion<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> JString<'local> {
    env.with_env(|env| -> Result<_> { Ok(env.new_string(zg_core::version())?) })
        .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeLibraryOpen<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    path: JByteArray<'local>,
) -> jlong {
    env.with_env(|env| -> Result<_> {
        let path = PathBuf::from(OsString::from_vec(env.convert_byte_array(&path)?));
        Ok(LIBRARIES.insert(Library::open(path)))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Returns `[generation, item count]`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeLibraryState<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    library: jlong,
) -> JLongArray<'local> {
    env.with_env(|env| -> Result<_> {
        let current = LIBRARIES.get(library)?.current();
        long_array(
            env,
            &[current.generation as i64, current.snapshot.len() as i64],
        )
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Returns the generation of the last complete sync, or -1 if there was none for this version.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeVolumeGeneration<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    library: jlong,
    name: JByteArray<'local>,
    version: JByteArray<'local>,
) -> jlong {
    env.with_env(|env| -> Result<_> {
        let snapshot = LIBRARIES.get(library)?.current().snapshot;
        let version = text(env, &version)?;
        Ok(snapshot
            .volume(&text(env, &name)?)
            .filter(|volume| !version.is_empty() && volume.version == version)
            .map_or(-1, |volume| volume.generation))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeMissingIds<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    library: jlong,
    volume: JByteArray<'local>,
    ids: JLongArray<'local>,
) -> JLongArray<'local> {
    env.with_env(|env| -> Result<_> {
        let snapshot = LIBRARIES.get(library)?.current().snapshot;
        let (volume, ids) = (text(env, &volume)?, longs(env, &ids)?);
        long_array(env, &missing_ids(&snapshot, &volume, &ids))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `stamps` holds `id, modified seconds, size, path hash` for each item.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeStaleIds<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    library: jlong,
    volume: JByteArray<'local>,
    stamps: JLongArray<'local>,
) -> JLongArray<'local> {
    env.with_env(|env| -> Result<_> {
        let snapshot = LIBRARIES.get(library)?.current().snapshot;
        let volume = text(env, &volume)?;
        let values = longs(env, &stamps)?;
        let (stamps, []) = values.as_chunks::<4>() else {
            return Err(BridgeError::Argument("incomplete stamp"));
        };
        let stamps: Vec<_> = stamps
            .iter()
            .map(|&[id, modified_s, size, path_hash]| Stamp {
                id,
                modified_s,
                size: size.max(0) as u64,
                path_hash: path_hash as i32,
            })
            .collect();
        long_array(env, &stale_ids(&snapshot, &volume, &stamps))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeLibrarySave<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    library: jlong,
) {
    env.with_env(|_env| -> Result<_> { Ok(LIBRARIES.get(library)?.save()?) })
        .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeSyncBegin<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> jlong {
    SYNCS.insert(Mutex::default())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeSyncVolume<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    sync: jlong,
    name: JByteArray<'local>,
    root: JByteArray<'local>,
) -> jint {
    env.with_env(|env| -> Result<_> {
        let (name, root) = (text(env, &name)?, text(env, &root)?);
        with_sync(sync, |sync| Ok(sync.volume(&name, &root) as jint))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Adds the records in the first `len` bytes of a direct buffer.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeSyncAdd<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    sync: jlong,
    volume: jint,
    buffer: JByteBuffer<'local>,
    len: jint,
) -> jint {
    env.with_env(|env| -> Result<_> {
        let len = usize::try_from(len).map_err(|_| BridgeError::Argument("negative length"))?;
        let address = direct_buffer(env, &buffer, len)?;
        // SAFETY: `direct_buffer` checked that `len` bytes are available. The buffer stays alive
        // because the caller holds a reference to it, and Kotlin does not write to it during the
        // call.
        let records = unsafe { std::slice::from_raw_parts(address, len) };
        with_sync(sync, |sync| {
            Ok(sync.add(volume_index(volume)?, records)? as jint)
        })
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Adds all media found in the folders of a volume.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeSyncScan<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    sync: jlong,
    volume: jint,
) {
    env.with_env(|_env| -> Result<_> {
        with_sync(sync, |sync| Ok(sync.scan(volume_index(volume)?)?))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Without `retained` ids, everything known about the volume is replaced. Otherwise the records
/// are the changes made after generation `since`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeSyncFinish<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    sync: jlong,
    volume: jint,
    retained: JLongArray<'local>,
    since: jlong,
    version: JByteArray<'local>,
    generation: jlong,
) {
    env.with_env(|env| -> Result<_> {
        let existing = if retained.is_null() {
            Existing::Replace
        } else {
            Existing::Retain {
                ids: longs(env, &retained)?,
                since,
            }
        };
        let version = text(env, &version)?;
        with_sync(sync, |sync| {
            Ok(sync.finish(volume_index(volume)?, existing, &version, generation)?)
        })
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Applies and closes a sync, even if it fails. Returns the library generation.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeSyncCommit<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    library: jlong,
    sync: jlong,
    drop_missing: jboolean,
) -> jlong {
    env.with_env(|_env| -> Result<_> {
        let library = LIBRARIES.get(library)?;
        let sync = SYNCS
            .remove(sync)
            .ok_or(BridgeError::Argument("closed or unknown handle"))?;
        let sync = std::mem::take(&mut *lock(&sync));
        Ok(library.commit(sync, drop_missing != JNI_FALSE)? as jlong)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeSyncClose<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    sync: jlong,
) {
    SYNCS.remove(sync);
}

/// Folders with media as described at `wire::write_albums`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeAlbums<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    library: jlong,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let snapshot = LIBRARIES.get(library)?.current().snapshot;
        Ok(env.byte_array_from_slice(&wire::write_albums(&snapshot))?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Paths of items as described at `wire::write_paths`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativePaths<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    library: jlong,
    volume: JByteArray<'local>,
    ids: JLongArray<'local>,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let snapshot = LIBRARIES.get(library)?.current().snapshot;
        let (volume, ids) = (text(env, &volume)?, longs(env, &ids)?);
        Ok(env.byte_array_from_slice(&wire::write_paths(&snapshot, &volume, &ids))?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Shows only the folder at a path relative to its volume, unless `volume` is null. `zone` holds
/// `from UTC milliseconds, offset milliseconds` pairs. `user` is 0 if the user data cannot be read.
/// `search` holds the terms for [`read_terms`].
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeViewOpen<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    library: jlong,
    user: jlong,
    sort_by: jint,
    descending: jboolean,
    filter: jint,
    volume: JByteArray<'local>,
    folder: JByteArray<'local>,
    zone: JLongArray<'local>,
    search: JByteArray<'local>,
) -> jlong {
    env.with_env(|env| -> Result<_> {
        let snapshot = LIBRARIES.get(library)?.current().snapshot;
        let folder = if volume.is_null() {
            None
        } else {
            let (volume, folder) = (text(env, &volume)?, text(env, &folder)?);
            Some(snapshot.find_folder(&volume, &folder).unwrap_or(u32::MAX))
        };
        let query = Query {
            sort_by: match sort_by {
                0 => SortBy::Taken,
                1 => SortBy::Modified,
                2 => SortBy::Name,
                3 => SortBy::Size,
                _ => return Err(BridgeError::Argument("unknown sort order")),
            },
            descending: descending != JNI_FALSE,
            filter: match filter {
                0 => Filter::All,
                1 => Filter::Photos,
                2 => Filter::Videos,
                3 => Filter::Favorites,
                _ => return Err(BridgeError::Argument("unknown filter")),
            },
            folder,
            search: read_terms(&env.convert_byte_array(&search)?)
                .ok_or(BridgeError::Argument("incomplete search"))?,
        };
        let values = longs(env, &zone)?;
        let (offsets, []) = values.as_chunks::<2>() else {
            return Err(BridgeError::Argument("incomplete time zone"));
        };
        let zone = TimeZone::new(offsets.iter().map(|&[from, by]| (from, by)).collect())?;
        let user = match user {
            0 => Arc::default(),
            user => USERS.get(user)?.current(),
        };
        Ok(VIEWS.insert(View::new(snapshot, query, &zone, &user)))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeViewSize<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    view: jlong,
) -> jint {
    env.with_env(|_env| -> Result<_> {
        let len = VIEWS.get(view)?.order().len();
        jint::try_from(len).map_err(|_| BridgeError::Argument("too many items"))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Fills a direct buffer with one `wire::ITEM_LEN` record per item.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeViewItems<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    view: jlong,
    buffer: JByteBuffer<'local>,
) {
    env.with_env(|env| -> Result<_> {
        let view = VIEWS.get(view)?;
        let len = view.order().len() * zg_core::wire::ITEM_LEN;
        if len == 0 {
            return Ok(());
        }
        let address = direct_buffer(env, &buffer, len)?;
        // SAFETY: `direct_buffer` checked that `len` bytes are available. The buffer was just
        // allocated by the caller and is not shared with other threads yet.
        let out = unsafe { std::slice::from_raw_parts_mut(address, len) };
        Ok(view.write_items(out)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeViewRows<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    view: jlong,
    columns: jint,
) -> JLongArray<'local> {
    env.with_env(|env| -> Result<_> {
        let columns = u8::try_from(columns).map_err(|_| BridgeError::Argument("bad columns"))?;
        long_array(env, &VIEWS.get(view)?.packed_rows(columns))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeViewSections<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    view: jlong,
) -> JLongArray<'local> {
    env.with_env(|env| -> Result<_> { long_array(env, &VIEWS.get(view)?.packed_sections()) })
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// Names of the volumes that the volume numbers of items refer to, as UTF-8 lines.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeViewVolumes<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    view: jlong,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let view = VIEWS.get(view)?;
        let names: Vec<&str> = view
            .snapshot()
            .volumes()
            .iter()
            .map(|volume| volume.name.as_str())
            .collect();
        Ok(env.byte_array_from_slice(names.join("\n").as_bytes())?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Absolute path of the item with the given snapshot index, as UTF-8.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeViewPath<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    view: jlong,
    index: jint,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let view = VIEWS.get(view)?;
        let index = usize::try_from(index)
            .ok()
            .filter(|index| *index < view.snapshot().len())
            .ok_or(BridgeError::Argument("item index out of range"))?;
        Ok(env.byte_array_from_slice(view.snapshot().path(index).as_bytes())?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeViewClose<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    view: jlong,
) {
    VIEWS.remove(view);
}

fn with_sync<T>(handle: jlong, work: impl FnOnce(&mut Sync) -> Result<T>) -> Result<T> {
    let sync = SYNCS.get(handle)?;
    work(&mut lock(&sync))
}

fn lock(sync: &Mutex<Sync>) -> MutexGuard<'_, Sync> {
    sync.lock().unwrap_or_else(PoisonError::into_inner)
}

fn volume_index(volume: jint) -> Result<usize> {
    usize::try_from(volume).map_err(|_| BridgeError::Argument("negative volume"))
}

fn text(env: &Env<'_>, bytes: &JByteArray<'_>) -> Result<String> {
    String::from_utf8(env.convert_byte_array(bytes)?)
        .map_err(|_| BridgeError::Argument("text is not UTF-8"))
}

fn longs(env: &Env<'_>, array: &JLongArray<'_>) -> Result<Vec<i64>> {
    let mut values = vec![0; array.len(env)?];
    array.get_region(env, 0, &mut values)?;
    Ok(values)
}

fn long_array<'local>(env: &mut Env<'local>, values: &[i64]) -> Result<JLongArray<'local>> {
    let array = JLongArray::new(env, values.len())?;
    array.set_region(env, 0, values)?;
    Ok(array)
}

/// Address of a direct buffer that holds at least `len` bytes.
fn direct_buffer(env: &Env<'_>, buffer: &JByteBuffer<'_>, len: usize) -> Result<*mut u8> {
    if env.get_direct_buffer_capacity(buffer)? < len {
        return Err(BridgeError::Argument("buffer is too small"));
    }
    Ok(env.get_direct_buffer_address(buffer)?)
}
