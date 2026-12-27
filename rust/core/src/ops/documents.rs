use std::fs::{self, File, OpenOptions};
use std::io;
use std::path::Path;

/// Changes files on volumes that the app can read but not write by path: memory cards before
/// Android 11. There, only the system may write, on behalf of the user.
pub trait Documents {
    /// Whether `path` is on such a volume.
    fn covers(&self, path: &Path) -> bool;

    /// Fails with `AlreadyExists` if the name is taken.
    fn create(&self, path: &Path) -> io::Result<File>;

    /// Never overwrites: fails with `AlreadyExists` if the name is taken. Fails with `EXDEV` if
    /// both the folder and the name are different, because the system cannot change them together.
    fn rename(&self, from: &Path, to: &Path) -> io::Result<()>;

    /// Only for files.
    fn remove(&self, path: &Path) -> io::Result<()>;

    fn create_folder(&self, path: &Path) -> io::Result<()>;
}

/// For Android 11 and later, where every volume can be written by path.
pub struct NoDocuments;

impl Documents for NoDocuments {
    fn covers(&self, _path: &Path) -> bool {
        false
    }

    fn create(&self, _path: &Path) -> io::Result<File> {
        Err(io::ErrorKind::Unsupported.into())
    }

    fn rename(&self, _from: &Path, _to: &Path) -> io::Result<()> {
        Err(io::ErrorKind::Unsupported.into())
    }

    fn remove(&self, _path: &Path) -> io::Result<()> {
        Err(io::ErrorKind::Unsupported.into())
    }

    fn create_folder(&self, _path: &Path) -> io::Result<()> {
        Err(io::ErrorKind::Unsupported.into())
    }
}

pub(super) fn create_file(documents: &dyn Documents, path: &Path) -> io::Result<File> {
    if documents.covers(path) {
        documents.create(path)
    } else {
        OpenOptions::new().write(true).create_new(true).open(path)
    }
}

pub(super) fn remove_file(documents: &dyn Documents, path: &Path) -> io::Result<()> {
    if documents.covers(path) {
        documents.remove(path)
    } else {
        fs::remove_file(path)
    }
}
