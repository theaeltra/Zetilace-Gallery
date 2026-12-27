use std::fs;
use std::path::{Path, PathBuf};

use super::disk::{identity, look};
use super::{Documents, Failure, Reason, check_name, journal};

pub fn create_folder(
    parent: &Path,
    name: &str,
    documents: &dyn Documents,
) -> Result<PathBuf, Failure> {
    check_name(name)?;
    let path = parent.join(name);
    let created = if documents.covers(&path) {
        documents.create_folder(&path)
    } else {
        fs::create_dir(&path)
    };
    created.map_err(Failure::target)?;
    Ok(path)
}

/// Renames a folder within its parent. Renaming can never replace a folder that has content, so
/// checking the name first is enough. Not possible while a job is running, because it may be using
/// the folder.
pub fn rename_folder(
    path: &Path,
    name: &str,
    documents: &dyn Documents,
) -> Result<PathBuf, Failure> {
    check_name(name)?;
    let _busy =
        journal::try_lock().ok_or_else(|| Failure::new(Reason::Busy, "a job is running"))?;
    let folder = fs::symlink_metadata(path).map_err(Failure::source)?;
    if !folder.is_dir() {
        return Err(Failure::new(Reason::SourceMissing, "not a folder"));
    }
    let target = path.with_file_name(name);
    match look(&target).map_err(Failure::target)? {
        // On a case-insensitive card this is the folder itself, spelled differently.
        Some(found) if identity(&found) != identity(&folder) => {
            Err(Failure::new(Reason::NameTaken, "folder exists"))
        }
        _ => {
            let renamed = if documents.covers(path) {
                documents.rename(path, &target)
            } else {
                fs::rename(path, &target)
            };
            renamed.map_err(Failure::target)?;
            Ok(target)
        }
    }
}
