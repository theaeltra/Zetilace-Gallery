//! What the user decided about media, see `UserData.kt`. Changes return whether anything is different now.

use std::ffi::OsString;
use std::os::unix::ffi::OsStringExt;
use std::path::PathBuf;

use jni::errors::ThrowRuntimeExAndDefault;
use jni::objects::{JByteArray, JClass, JLongArray};
use jni::sys::{JNI_FALSE, jboolean, jint, jlong};
use jni::{Env, EnvUnowned};
use zg_core::{Place, UserStore, wire};

use crate::{BridgeError, LIBRARIES, Result, USERS, longs, text};

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeUserOpen<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    path: JByteArray<'local>,
) -> jlong {
    env.with_env(|env| -> Result<_> {
        let path = PathBuf::from(OsString::from_vec(env.convert_byte_array(&path)?));
        Ok(USERS.insert(UserStore::open(path)?))
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Items that are gone are left out.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeUserFavorites<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    user: jlong,
    library: jlong,
    volume: JByteArray<'local>,
    ids: JLongArray<'local>,
    on: jboolean,
) -> jboolean {
    env.with_env(|env| -> Result<_> {
        let snapshot = LIBRARIES.get(library)?.current().snapshot;
        let (volume, ids) = (text(env, &volume)?, longs(env, &ids)?);
        let places = snapshot.places(&volume, &ids);
        Ok(USERS
            .get(user)?
            .change(|data| data.set_favorites(places, on != JNI_FALSE))?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `mark` is 0 to pin a folder and 1 to hide it.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeUserFolder<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    user: jlong,
    mark: jint,
    volume: JByteArray<'local>,
    folder: JByteArray<'local>,
    on: jboolean,
) -> jboolean {
    env.with_env(|env| -> Result<_> {
        let folder = Place::new(text(env, &volume)?, text(env, &folder)?);
        let on = on != JNI_FALSE;
        let user = USERS.get(user)?;
        Ok(match mark {
            0 => user.change(|data| data.set_pinned(folder, on))?,
            1 => user.change(|data| data.set_hidden(folder, on))?,
            _ => return Err(BridgeError::Argument("unknown mark")),
        })
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Returns pinned and hidden folders, see `wire::write_places`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeUserFolders<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    user: jlong,
) -> JByteArray<'local> {
    env.with_env(|env| -> Result<_> {
        let data = USERS.get(user)?.current();
        let mut out = wire::write_places(data.pinned().iter());
        out.extend(wire::write_places(data.hidden()));
        Ok(env.byte_array_from_slice(&out)?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `moves` holds the old and the new place of every file in turn, see `wire::read_places`. The old
/// places keep their marks unless `is_done`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeUserFilesMove<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    user: jlong,
    moves: JByteArray<'local>,
    is_done: jboolean,
) -> jboolean {
    env.with_env(|env| -> Result<_> {
        let places = places(env, &moves)?;
        let (moves, []) = places.as_chunks::<2>() else {
            return Err(BridgeError::Argument("a file without a new place"));
        };
        Ok(USERS.get(user)?.change(|data| {
            for [from, to] in moves {
                if is_done == JNI_FALSE {
                    data.file_moves(from, to.clone());
                } else {
                    data.file_moved(from, to.clone());
                }
            }
        })?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Files at `files`, see `wire::read_places`, are no favorites anymore.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeUserFilesForget<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    user: jlong,
    files: JByteArray<'local>,
) -> jboolean {
    env.with_env(|env| -> Result<_> {
        let files = places(env, &files)?;
        Ok(USERS
            .get(user)?
            .change(|data| data.set_favorites(files, false))?)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// `step` is 0 before the folder is renamed, 1 if that failed, and 2 once the index knows about it.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeUserFolderMove<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    user: jlong,
    step: jint,
    volume: JByteArray<'local>,
    old: JByteArray<'local>,
    new: JByteArray<'local>,
) -> jboolean {
    env.with_env(|env| -> Result<_> {
        let (volume, old, new) = (text(env, &volume)?, text(env, &old)?, text(env, &new)?);
        let user = USERS.get(user)?;
        Ok(match step {
            0 => user.change(|data| data.folder_moves(&volume, &old, &new))?,
            1 => user.change(|data| data.forget_folder(&volume, &new))?,
            2 => user.change(|data| data.folder_moved(&volume, &old, &new))?,
            _ => return Err(BridgeError::Argument("unknown step")),
        })
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

fn places(env: &mut Env, bytes: &JByteArray) -> Result<Vec<Place>> {
    wire::read_places(&env.convert_byte_array(bytes)?)
        .ok_or(BridgeError::Argument("damaged list of places"))
}
