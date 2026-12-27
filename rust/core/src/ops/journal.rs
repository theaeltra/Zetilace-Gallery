use std::collections::HashSet;
use std::ffi::OsStr;
use std::fs::{self, File, OpenOptions};
use std::io::{self, Write};
use std::os::unix::ffi::OsStrExt;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, MutexGuard, PoisonError};
use std::time::SystemTime;

use super::disk::{look, sync_folder};
use crate::bytes::Reader;
use crate::checksum::checksum;

/// A job must not be cleaned up while it is running.
static BUSY: Mutex<()> = Mutex::new(());

const FOLDER: u8 = 0;
const RESERVED: u8 = 1;
const RELEASED: u8 = 2;

pub(super) fn lock() -> MutexGuard<'static, ()> {
    BUSY.lock().unwrap_or_else(PoisonError::into_inner)
}

/// Lists what a sudden stop could leave behind: unfinished copies in the target folders, and empty
/// files that hold a name. Records are on disk before the files they describe exist.
pub(super) struct Journal {
    path: PathBuf,
    file: File,
    len: u64,
    job: String,
    reserved: HashSet<PathBuf>,
}

impl Journal {
    pub fn create<'a>(
        dir: &Path,
        folders: impl Iterator<Item = &'a Path>,
        reserved: HashSet<PathBuf>,
    ) -> io::Result<Self> {
        fs::create_dir_all(dir)?;
        let time = SystemTime::now()
            .duration_since(SystemTime::UNIX_EPOCH)
            .unwrap_or_default();
        let job = format!("{:x}", time.as_nanos());
        let path = dir.join(&job);
        let file = OpenOptions::new()
            .append(true)
            .create_new(true)
            .open(&path)?;
        let mut journal = Self {
            path,
            file,
            len: 0,
            job,
            reserved: HashSet::new(),
        };
        let mut records = Vec::new();
        for folder in folders {
            put(&mut records, FOLDER, folder);
        }
        for path in &reserved {
            put(&mut records, RESERVED, path);
        }
        journal.write(&records)?;
        journal.reserved = reserved;
        sync_folder(dir)?;
        Ok(journal)
    }

    pub fn part(&self, folder: &Path, item: usize) -> PathBuf {
        folder.join(format!("{}{item}.part", part_prefix(&self.job)))
    }

    /// Records that an empty file at `path` may be deleted.
    pub fn reserve(&mut self, path: &Path) -> io::Result<()> {
        if !self.reserved.contains(path) {
            self.append(RESERVED, path)?;
            self.reserved.insert(path.to_owned());
        }
        Ok(())
    }

    /// Records that `path` may hold an empty file that belongs to the user.
    pub fn release(&mut self, path: &Path) -> io::Result<()> {
        if self.reserved.contains(path) {
            self.append(RELEASED, path)?;
            self.reserved.remove(path);
        }
        Ok(())
    }

    /// To be called once nothing is left to clean up.
    pub fn finish(self) {
        let _ = fs::remove_file(&self.path);
    }

    fn append(&mut self, kind: u8, path: &Path) -> io::Result<()> {
        let mut record = Vec::new();
        put(&mut record, kind, path);
        self.write(&record)
    }

    fn write(&mut self, records: &[u8]) -> io::Result<()> {
        // An earlier failure may have left half a record, which would hide everything after it.
        if self.file.metadata()?.len() != self.len {
            self.file.set_len(self.len)?;
        }
        self.file.write_all(records)?;
        self.file.sync_data()?;
        self.len += records.len() as u64;
        Ok(())
    }
}

fn part_prefix(job: &str) -> String {
    format!(".zg-{job}-")
}

fn put(out: &mut Vec<u8>, kind: u8, path: &Path) {
    let path = path.as_os_str().as_bytes();
    let mut record = Vec::with_capacity(path.len() + 1);
    record.push(kind);
    record.extend(path);
    out.extend((record.len() as u32).to_le_bytes());
    out.extend(checksum(&record).to_le_bytes());
    out.extend(record);
}

/// Stops at the first incomplete record. It was never acted upon.
fn read(data: &[u8]) -> (HashSet<PathBuf>, HashSet<PathBuf>) {
    let (mut folders, mut reserved) = (HashSet::new(), HashSet::new());
    let mut reader = Reader::new(data);
    let mut next = || -> Option<(u8, PathBuf)> {
        let len = reader.u32()? as usize;
        let sum = reader.u64()?;
        let record = reader.take(len)?;
        let (&kind, path) = record.split_first()?;
        (checksum(record) == sum).then(|| (kind, PathBuf::from(OsStr::from_bytes(path))))
    };
    while let Some((kind, path)) = next() {
        match kind {
            FOLDER => {
                folders.insert(path);
            }
            RESERVED => {
                reserved.insert(path);
            }
            _ => {
                reserved.remove(&path);
            }
        }
    }
    (folders, reserved)
}

/// Cleans up after jobs that were stopped by a crash or a power loss. Finished files are never
/// touched, even if both the original and its copy exist. Returns how many jobs have to be tried
/// again because their volume is not in `roots`, the mounted volumes, or refuses changes.
pub fn recover(dir: &Path, roots: &[PathBuf]) -> io::Result<usize> {
    let _busy = lock();
    let entries = match fs::read_dir(dir) {
        Ok(entries) => entries,
        Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(0),
        Err(error) => return Err(error),
    };
    let mut waiting = 0;
    for entry in entries {
        let entry = entry?;
        let Ok(job) = entry.file_name().into_string() else {
            continue;
        };
        let (folders, reserved) = read(&fs::read(entry.path())?);
        let is_clean = |path: &Path, result: io::Result<()>| match result {
            Ok(()) => true,
            Err(error) => {
                let is_mounted = roots.iter().any(|root| path.starts_with(root));
                error.kind() == io::ErrorKind::NotFound && is_mounted
            }
        };
        let mut clean = true;
        for folder in &folders {
            clean &= is_clean(folder, remove_parts(folder, &part_prefix(&job)));
        }
        for path in &reserved {
            let result = look(path).and_then(|found| match found {
                Some(found) if found.is_file() && found.len() == 0 => fs::remove_file(path),
                Some(_) => Ok(()),
                None => Err(io::ErrorKind::NotFound.into()),
            });
            clean &= is_clean(path, result);
        }
        if clean {
            fs::remove_file(entry.path())?;
        } else {
            waiting += 1;
        }
    }
    Ok(waiting)
}

fn remove_parts(folder: &Path, prefix: &str) -> io::Result<()> {
    for entry in fs::read_dir(folder)? {
        let entry = entry?;
        let name = entry.file_name();
        let name = name.as_bytes();
        if name.starts_with(prefix.as_bytes()) && name.ends_with(b".part") {
            fs::remove_file(entry.path())?;
        }
    }
    Ok(())
}
