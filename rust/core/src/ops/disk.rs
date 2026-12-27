use std::ffi::OsStr;
use std::fs::{self, File, Metadata};
use std::io;
use std::os::unix::fs::MetadataExt;
use std::path::{Component, Path};

use rustix::fs::{CWD, RenameFlags, renameat_with, statvfs};
use rustix::io::Errno;

/// FAT32 stores file sizes in 32 bits.
const FAT_MAX: u64 = u32::MAX as u64;

/// Bytes that can still be written to the volume holding `path`.
pub fn free_space(path: &Path) -> io::Result<u64> {
    let stat = statvfs(path)?;
    Ok(stat.f_bavail.saturating_mul(stat.f_frsize))
}

/// Points of a transfer at which tests stop it or make it fail.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum Step {
    Started,
    PartCreated,
    Copying,
    Synced,
    Verified,
    Reserved,
    NameHeld,
    Placed,
    SourceDeleted,
}

/// The parts of the file system that tests replace.
pub(super) trait System {
    fn step(&self, _step: Step) -> io::Result<()> {
        Ok(())
    }

    fn free_space(&self, folder: &Path) -> io::Result<u64> {
        free_space(folder)
    }

    fn is_same_volume(&self, a: &Metadata, b: &Metadata) -> bool {
        a.dev() == b.dev()
    }
}

pub(super) struct Real;

impl System for Real {}

/// `None` if nothing has this name. Links are not followed.
pub(super) fn look(path: &Path) -> io::Result<Option<Metadata>> {
    match fs::symlink_metadata(path) {
        Ok(found) => Ok(Some(found)),
        Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(None),
        Err(error) => Err(error),
    }
}

pub(super) fn identity(file: &Metadata) -> (u64, u64) {
    (file.dev(), file.ino())
}

/// `Ok(None)` if the file system cannot rename without overwriting in one step, otherwise whether
/// the name was free.
pub(super) fn rename_to_free(from: &Path, to: &Path) -> io::Result<Option<bool>> {
    match renameat_with(CWD, from, CWD, to, RenameFlags::NOREPLACE) {
        Ok(()) => Ok(Some(true)),
        Err(Errno::EXIST) => Ok(Some(false)),
        Err(Errno::INVAL | Errno::NOSYS | Errno::OPNOTSUPP) => Ok(None),
        Err(error) => Err(error.into()),
    }
}

/// Makes renames in this folder permanent. Not every file system can do that for folders.
pub(super) fn sync_folder(folder: &Path) -> io::Result<()> {
    match File::open(folder).and_then(|folder| folder.sync_all()) {
        Err(error)
            if matches!(
                Errno::from_io_error(&error),
                Some(
                    Errno::INVAL
                        | Errno::BADF
                        | Errno::ACCESS
                        | Errno::PERM
                        | Errno::NOSYS
                        | Errno::OPNOTSUPP
                )
            ) =>
        {
            Ok(())
        }
        result => result,
    }
}

/// Largest file the volume of `folder` can hold, as far as that is known.
pub(super) fn largest_file(folder: &Path) -> u64 {
    match fs::read_to_string("/proc/self/mounts") {
        Ok(mounts) if is_fat(&mounts, folder) => FAT_MAX,
        _ => u64::MAX,
    }
}

/// Apps see a card as `/storage/<id>`, while the real file system is mounted elsewhere under the
/// same id.
fn is_fat(mounts: &str, folder: &Path) -> bool {
    let mut parts = folder.components();
    let id = match (parts.next(), parts.next(), parts.next()) {
        (
            Some(Component::RootDir),
            Some(Component::Normal(storage)),
            Some(Component::Normal(id)),
        ) if storage == "storage" => id,
        _ => return false,
    };
    mounts.lines().any(|line| {
        let mut fields = line.split(' ').skip(1);
        let (Some(point), Some(kind)) = (fields.next(), fields.next()) else {
            return false;
        };
        matches!(kind, "vfat" | "msdos") && Path::new(point).file_name() == Some(OsStr::new(id))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fat_cards_are_recognised_by_their_id() {
        let mounts = "/dev/fuse /storage/1234-5678 fuse rw 0 0\n\
            /dev/block/vold/public:179,1 /mnt/media_rw/1234-5678 vfat rw 0 0\n\
            /dev/block/vold/public:8,1 /mnt/media_rw/ABCD-0000 exfat rw 0 0\n\
            /dev/block/a /firmware vfat ro 0 0\nbroken";
        assert!(is_fat(mounts, Path::new("/storage/1234-5678/DCIM/Camera")));
        assert!(!is_fat(mounts, Path::new("/storage/ABCD-0000/DCIM")));
        assert!(!is_fat(mounts, Path::new("/storage/emulated/0/DCIM")));
        assert!(!is_fat(mounts, Path::new("/firmware")));
    }
}
