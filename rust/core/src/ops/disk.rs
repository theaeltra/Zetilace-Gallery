use std::ffi::OsStr;
use std::fs::{self, File, Metadata};
use std::io;
use std::os::unix::ffi::OsStrExt;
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
    OldKept,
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

/// Asks the folder instead of the file. The storage of Android 8 can remember for a few seconds that
/// a file was there, which is too risky when deciding what to delete.
pub(super) fn is_listed(path: &Path) -> io::Result<bool> {
    let (Some(folder), Some(name)) = (path.parent(), path.file_name()) else {
        return Ok(false);
    };
    for entry in fs::read_dir(folder)? {
        if entry?.file_name() == name {
            return Ok(true);
        }
    }
    Ok(false)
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

/// Makes renames in this folder permanent.
pub(super) fn sync_folder(folder: &Path) -> io::Result<()> {
    match File::open(folder).and_then(|folder| folder.sync_all()) {
        Err(error)
            if matches!(
                Errno::from_io_error(&error),
                Some(Errno::INVAL | Errno::BADF | Errno::NOSYS | Errno::OPNOTSUPP)
            ) =>
        {
            // This file system cannot do that for a single folder.
            rustix::fs::sync();
            Ok(())
        }
        result => result,
    }
}

/// What a card with a FAT file system cannot store. Nothing is refused if the kind is unknown.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum Limits {
    None,
    /// exFAT forbids the same characters in names as FAT32.
    Names,
    NamesAndSize,
}

impl Limits {
    pub fn of(folder: &Path) -> Self {
        fs::read_to_string("/proc/self/mounts")
            .map_or(Self::None, |mounts| Self::find(&mounts, folder))
    }

    /// Apps see a card as `/storage/<id>`, while the real file system is mounted at
    /// `/mnt/media_rw/<id>`. USB drives have only the latter.
    fn find(mounts: &str, folder: &Path) -> Self {
        let place = folder
            .strip_prefix("/storage")
            .or_else(|_| folder.strip_prefix("/mnt/media_rw"));
        let Ok(Some(Component::Normal(id))) = place.map(|place| place.components().next()) else {
            return Self::None;
        };
        let mut limits = mounts.lines().filter_map(|line| {
            let mut fields = line.split(' ').skip(1);
            let (point, kind) = (fields.next()?, fields.next()?);
            let limits = match kind {
                "vfat" | "msdos" => Self::NamesAndSize,
                "exfat" | "sdfat" | "texfat" => Self::Names,
                _ => return None,
            };
            (Path::new(point).file_name() == Some(OsStr::new(id))).then_some(limits)
        });
        limits.next_back().unwrap_or(Self::None)
    }

    pub fn allow_size(self, len: u64) -> bool {
        self != Self::NamesAndSize || len <= FAT_MAX
    }

    pub fn allow_name(self, name: &OsStr) -> bool {
        self == Self::None
            || !name
                .as_bytes()
                .iter()
                .any(|byte| byte.is_ascii_control() || b"\\/:*?\"<>|".contains(byte))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cards_are_recognised_by_their_id() {
        let mounts = "/dev/fuse /storage/1234-5678 fuse rw 0 0\n\
            /dev/block/vold/public:179,1 /mnt/media_rw/1234-5678 vfat rw 0 0\n\
            /dev/block/vold/public:8,1 /mnt/media_rw/ABCD-0000 exfat rw 0 0\n\
            /dev/block/a /firmware vfat ro 0 0\nbroken";
        let limits = |folder: &str| Limits::find(mounts, Path::new(folder));
        assert_eq!(
            limits("/storage/1234-5678/DCIM/Camera"),
            Limits::NamesAndSize
        );
        assert_eq!(limits("/mnt/media_rw/1234-5678"), Limits::NamesAndSize);
        assert_eq!(limits("/mnt/media_rw/ABCD-0000/DCIM"), Limits::Names);
        assert_eq!(limits("/storage/ABCD-0000/DCIM"), Limits::Names);
        assert_eq!(limits("/storage/emulated/0/DCIM"), Limits::None);
        assert_eq!(limits("/firmware"), Limits::None);
    }

    #[test]
    fn cards_refuse_large_files_and_some_names() {
        assert!(Limits::NamesAndSize.allow_size(FAT_MAX));
        assert!(!Limits::NamesAndSize.allow_size(FAT_MAX + 1));
        assert!(Limits::Names.allow_size(FAT_MAX + 1));
        for name in ["a:b.jpg", "a?.jpg", "a\nb.jpg"] {
            assert!(!Limits::Names.allow_name(OsStr::new(name)));
            assert!(Limits::None.allow_name(OsStr::new(name)));
        }
        assert!(Limits::NamesAndSize.allow_name(OsStr::new("liburan (1) 😀.jpg")));
    }
}
