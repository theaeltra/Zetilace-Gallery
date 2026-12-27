//! Lets Kotlin change files that the app cannot write by path. See `CardFiles` in Kotlin.

use std::ffi::c_int;
use std::fs::File;
use std::io;
use std::os::fd::FromRawFd;
use std::os::unix::ffi::OsStrExt;
use std::path::{Path, PathBuf};

use jni::objects::{JObject, JValue};
use jni::strings::JNIStr;
use jni::{Env, jni_sig, jni_str};
use zg_core::ops::Documents;

const EIO: c_int = 5;

pub(crate) struct CardFiles<'a, 'local> {
    env: &'a Env<'local>,
    files: &'a JObject<'local>,
    roots: Vec<PathBuf>,
}

impl<'a, 'local> CardFiles<'a, 'local> {
    /// `roots` holds the volumes to change through `files`, one per line. `files` may only be null
    /// if there are none.
    pub(crate) fn new(env: &'a Env<'local>, files: &'a JObject<'local>, roots: &str) -> Self {
        let roots = roots.lines().filter(|root| !root.is_empty());
        CardFiles {
            env,
            files,
            roots: roots.map(PathBuf::from).collect(),
        }
    }

    /// Calls a method that takes paths and returns a negative `errno` if it failed.
    fn call(&self, method: &JNIStr, paths: &[&Path]) -> io::Result<c_int> {
        let result = self
            .env
            .with_local_frame(8, |env| -> jni::errors::Result<c_int> {
                let mut arrays = Vec::with_capacity(paths.len());
                for path in paths {
                    arrays.push(env.byte_array_from_slice(path.as_os_str().as_bytes())?);
                }
                let values: Vec<JValue> = arrays.iter().map(JValue::from).collect();
                let result = match values.len() {
                    1 => env.call_method(self.files, method, jni_sig!("([B)I"), &values),
                    _ => env.call_method(self.files, method, jni_sig!("([B[B)I"), &values),
                };
                result?.i()
            });
        match result {
            Ok(value) if value >= 0 => Ok(value),
            Ok(value) => Err(io::Error::from_raw_os_error(value.saturating_neg())),
            Err(_) => {
                // Kotlin catches what it expects. Without this, the next call would abort the app.
                self.env.exception_clear();
                Err(io::Error::from_raw_os_error(EIO))
            }
        }
    }
}

impl Documents for CardFiles<'_, '_> {
    fn covers(&self, path: &Path) -> bool {
        self.roots.iter().any(|root| path.starts_with(root))
    }

    fn create(&self, path: &Path) -> io::Result<File> {
        let fd = self.call(jni_str!("create"), &[path])?;
        // SAFETY: Kotlin detached the descriptor, so nothing else owns or closes it.
        Ok(unsafe { File::from_raw_fd(fd) })
    }

    fn rename(&self, from: &Path, to: &Path) -> io::Result<()> {
        self.call(jni_str!("rename"), &[from, to]).map(drop)
    }

    fn remove(&self, path: &Path) -> io::Result<()> {
        self.call(jni_str!("remove"), &[path]).map(drop)
    }

    fn create_folder(&self, path: &Path) -> io::Result<()> {
        self.call(jni_str!("createFolder"), &[path]).map(drop)
    }
}
