use std::collections::{HashMap, HashSet};
use std::ffi::OsStr;
use std::fs::{self, File, Metadata, OpenOptions};
use std::io::{self, Write};
use std::os::unix::ffi::OsStrExt;
use std::os::unix::fs::MetadataExt;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, MutexGuard, PoisonError, TryLockError};
use std::time::SystemTime;

use super::Documents;
use super::disk::{is_listed, look, sync_folder};
use super::documents::remove_file;
use super::name::{folded, numbered};
use crate::bytes::Reader;
use crate::checksum::checksum;

/// A job must not be cleaned up while it is running.
static BUSY: Mutex<()> = Mutex::new(());

const FOLDER: u8 = 0;
const RESERVED: u8 = 1;
const RELEASED: u8 = 2;
const ORIGINAL: u8 = 3;
const REPLACED: u8 = 4;
/// FAT stores dates in steps of two seconds, which shows after the volume is mounted again.
const DATE_STEP: i64 = 2;

pub(super) fn lock() -> MutexGuard<'static, ()> {
    BUSY.lock().unwrap_or_else(PoisonError::into_inner)
}

/// `None` while a job is running.
pub(super) fn try_lock() -> Option<MutexGuard<'static, ()>> {
    match BUSY.try_lock() {
        Ok(guard) => Some(guard),
        Err(TryLockError::Poisoned(error)) => Some(error.into_inner()),
        Err(TryLockError::WouldBlock) => None,
    }
}

/// A file that is deleted after it was copied, and the name its copy should get.
#[derive(Clone, Debug, PartialEq, Eq)]
pub(super) struct Original {
    source: PathBuf,
    target: PathBuf,
    len: u64,
    modified_s: i64,
}

impl Original {
    pub fn new(source: &Path, target: &Path, found: &Metadata) -> Self {
        Self {
            source: source.to_owned(),
            target: target.to_owned(),
            len: found.len(),
            modified_s: found.mtime(),
        }
    }

    fn is(&self, found: &Metadata) -> bool {
        found.is_file()
            && found.len() == self.len
            && found.mtime().abs_diff(self.modified_s) <= DATE_STEP as u64
    }
}

/// A file that waits under another name until `from`, the new one, has taken its place.
#[derive(Clone, Debug, PartialEq, Eq)]
struct Replaced {
    from: PathBuf,
    target: PathBuf,
    /// Size of the new file.
    len: u64,
}

/// Lists what a sudden stop could leave behind: unfinished copies in the target folders, and empty
/// files that hold a name. Records are on disk before the files they describe exist.
///
/// An unfinished copy can be the last one left: the original was deleted, but the volume lost the
/// new name of the copy. So the originals of a move are listed too.
pub(super) struct Journal {
    path: PathBuf,
    file: File,
    len: u64,
    job: String,
    reserved: HashSet<PathBuf>,
    originals: HashMap<usize, Original>,
}

impl Journal {
    pub fn create<'a>(
        dir: &Path,
        folders: impl Iterator<Item = &'a Path>,
        reserved: HashSet<PathBuf>,
        originals: HashMap<usize, Original>,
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
            originals: HashMap::new(),
        };
        let mut records = Vec::new();
        for folder in folders {
            put_path(&mut records, FOLDER, folder);
        }
        for path in &reserved {
            put_path(&mut records, RESERVED, path);
        }
        for (item, original) in &originals {
            put_original(&mut records, *item, original);
        }
        journal.write(&records)?;
        journal.reserved = reserved;
        journal.originals = originals;
        sync_folder(dir)?;
        Ok(journal)
    }

    pub fn part(&self, folder: &Path, item: usize) -> PathBuf {
        folder.join(format!("{}{item}.part", part_prefix(&self.job)))
    }

    /// Must be called before the file at `target` makes room for `from`. Returns the name it has to
    /// get in the meantime.
    pub fn replace(
        &mut self,
        item: usize,
        from: &Path,
        target: &Path,
        len: u64,
    ) -> io::Result<PathBuf> {
        let replaced = Replaced {
            from: from.to_owned(),
            target: target.to_owned(),
            len,
        };
        let mut record = Vec::new();
        put_replaced(&mut record, item, &replaced);
        self.write(&record)?;
        Ok(old_name(&self.job, item, target))
    }

    /// Must be called before the copy of a file that will be deleted.
    pub fn keep(&mut self, item: usize, original: Original) -> io::Result<()> {
        if self.originals.get(&item) != Some(&original) {
            let mut record = Vec::new();
            put_original(&mut record, item, &original);
            self.write(&record)?;
            self.originals.insert(item, original);
        }
        Ok(())
    }

    /// Records that an empty file at `path` may be deleted.
    pub fn reserve(&mut self, path: &Path) -> io::Result<()> {
        if !self.reserved.contains(path) {
            self.append(RESERVED, path)?;
            self.reserved.insert(path.to_owned());
        }
        Ok(())
    }

    /// Records that `path` may hold an empty file that belongs to the user. Other spellings are
    /// included, because a card may treat them as the same name.
    pub fn release(&mut self, path: &Path) -> io::Result<()> {
        let name = folded(path);
        let same: Vec<_> = self
            .reserved
            .iter()
            .filter(|it| folded(it) == name)
            .cloned()
            .collect();
        for path in same {
            self.append(RELEASED, &path)?;
            self.reserved.remove(&path);
        }
        Ok(())
    }

    /// To be called once nothing is left to clean up.
    pub fn finish(self) {
        let _ = fs::remove_file(&self.path);
    }

    fn append(&mut self, kind: u8, path: &Path) -> io::Result<()> {
        let mut record = Vec::new();
        put_path(&mut record, kind, path);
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

fn old_name(job: &str, item: usize, target: &Path) -> PathBuf {
    target.with_file_name(format!("{}{item}.old", part_prefix(job)))
}

fn put_path(out: &mut Vec<u8>, kind: u8, path: &Path) {
    put(out, kind, &[path.as_os_str().as_bytes()]);
}

fn put_original(out: &mut Vec<u8>, item: usize, original: &Original) {
    let source = original.source.as_os_str().as_bytes();
    let fields = [
        &(item as u64).to_le_bytes()[..],
        &original.len.to_le_bytes(),
        &original.modified_s.to_le_bytes(),
        &(source.len() as u32).to_le_bytes(),
        source,
        original.target.as_os_str().as_bytes(),
    ];
    put(out, ORIGINAL, &fields);
}

fn put_replaced(out: &mut Vec<u8>, item: usize, replaced: &Replaced) {
    let from = replaced.from.as_os_str().as_bytes();
    let fields = [
        &(item as u64).to_le_bytes()[..],
        &replaced.len.to_le_bytes(),
        &(from.len() as u32).to_le_bytes(),
        from,
        replaced.target.as_os_str().as_bytes(),
    ];
    put(out, REPLACED, &fields);
}

fn put(out: &mut Vec<u8>, kind: u8, fields: &[&[u8]]) {
    let mut record = vec![kind];
    record.extend(fields.iter().copied().flatten());
    out.extend((record.len() as u32).to_le_bytes());
    out.extend(checksum(&record).to_le_bytes());
    out.extend(record);
}

#[derive(Default)]
struct Records {
    folders: HashSet<PathBuf>,
    reserved: HashSet<PathBuf>,
    originals: HashMap<usize, Original>,
    replaced: HashMap<usize, Replaced>,
}

/// Stops at the first incomplete record. It was never acted upon.
fn read(data: &[u8]) -> Records {
    let mut records = Records::default();
    let mut reader = Reader::new(data);
    let mut next = || -> Option<()> {
        let len = reader.u32()? as usize;
        let sum = reader.u64()?;
        let record = reader.take(len)?;
        let (&kind, fields) = record.split_first()?;
        if checksum(record) != sum {
            return None;
        }
        match kind {
            FOLDER => records.folders.insert(path_of(fields)),
            RESERVED => records.reserved.insert(path_of(fields)),
            RELEASED => records.reserved.remove(&path_of(fields)),
            ORIGINAL => {
                let (item, original) = read_original(fields)?;
                records.originals.insert(item, original).is_none()
            }
            REPLACED => {
                let (item, replaced) = read_replaced(fields)?;
                records.replaced.insert(item, replaced).is_none()
            }
            _ => return None,
        };
        Some(())
    };
    while next().is_some() {}
    records
}

fn read_original(fields: &[u8]) -> Option<(usize, Original)> {
    let mut reader = Reader::new(fields);
    let item = usize::try_from(reader.u64()?).ok()?;
    let (len, modified_s) = (reader.u64()?, reader.i64()?);
    let source = reader.u32()? as usize;
    let paths = fields.get(28..)?;
    let (source, target) = paths.split_at_checked(source)?;
    let original = Original {
        source: path_of(source),
        target: path_of(target),
        len,
        modified_s,
    };
    Some((item, original))
}

fn read_replaced(fields: &[u8]) -> Option<(usize, Replaced)> {
    let mut reader = Reader::new(fields);
    let item = usize::try_from(reader.u64()?).ok()?;
    let len = reader.u64()?;
    let from = reader.u32()? as usize;
    let (from, target) = fields.get(20..)?.split_at_checked(from)?;
    let replaced = Replaced {
        from: path_of(from),
        target: path_of(target),
        len,
    };
    Some((item, replaced))
}

fn path_of(bytes: &[u8]) -> PathBuf {
    PathBuf::from(OsStr::from_bytes(bytes))
}

#[derive(Debug, Default, PartialEq, Eq)]
pub struct Recovery {
    /// Jobs that have to be tried again because their volume is not mounted or refuses changes.
    pub waiting: usize,
    /// Files that were left under a hidden name only: the last copy of a moved file, or a file that
    /// should have been replaced. They have a visible name again.
    pub restored: Vec<PathBuf>,
}

/// Cleans up after jobs that were stopped by a crash or a power loss. Finished files are never
/// touched, even if both the original and its copy exist. `roots` are the mounted volumes.
pub fn recover(dir: &Path, roots: &[PathBuf], documents: &dyn Documents) -> io::Result<Recovery> {
    let _busy = lock();
    let mut recovery = Recovery::default();
    let entries = match fs::read_dir(dir) {
        Ok(entries) => entries,
        Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(recovery),
        Err(error) => return Err(error),
    };
    for entry in entries {
        let Ok(path) = entry.map(|entry| entry.path()) else {
            recovery.waiting += 1;
            continue;
        };
        let is_clean = match (path.file_name().and_then(OsStr::to_str), fs::read(&path)) {
            (Some(job), Ok(data)) => {
                let records = read(&data);
                recover_job(job, &records, roots, documents, &mut recovery.restored)
            }
            _ => false,
        };
        if !is_clean || fs::remove_file(&path).is_err() {
            recovery.waiting += 1;
        }
    }
    Ok(recovery)
}

/// Returns whether nothing is left to do.
fn recover_job(
    job: &str,
    records: &Records,
    roots: &[PathBuf],
    documents: &dyn Documents,
    restored: &mut Vec<PathBuf>,
) -> bool {
    let is_mounted = |path: &Path| roots.iter().any(|root| path.starts_with(root));
    let is_gone = |path: &Path, error: &io::Error| {
        error.kind() == io::ErrorKind::NotFound && is_mounted(path)
    };
    let mut is_clean = true;
    // Comes first, because it depends on which unfinished copies still exist.
    for (item, replaced) in &records.replaced {
        let old = old_name(job, *item, &replaced.target);
        match settle(&old, replaced, documents) {
            Ok(Some(path)) => restored.push(path),
            Ok(None) => is_clean &= is_mounted(&old),
            Err(_) => return false,
        }
    }
    for path in &records.reserved {
        is_clean &= match look(path) {
            Ok(Some(found)) if found.is_file() && found.len() == 0 => fs::remove_file(path).is_ok(),
            Ok(Some(_)) => true,
            Ok(None) => is_mounted(path),
            Err(_) => false,
        };
    }
    for folder in &records.folders {
        let parts = match parts_in(folder, &part_prefix(job)) {
            Ok(parts) => parts,
            Err(error) => {
                is_clean &= is_gone(folder, &error);
                continue;
            }
        };
        for (item, part) in parts {
            let result = match item.and_then(|item| records.originals.get(&item)) {
                Some(original) => match is_last_copy(&part, original, is_mounted) {
                    Ok(true) => {
                        restore(&part, &original.target, documents).map(|path| restored.push(path))
                    }
                    Ok(false) => remove_file(documents, &part),
                    Err(error) => Err(error),
                },
                // The original was never going to be deleted.
                None => remove_file(documents, &part),
            };
            is_clean &= result.is_ok();
        }
    }
    is_clean
}

/// Deletes the old file if the new one is in its place, otherwise brings it back and returns its
/// path.
fn settle(
    old: &Path,
    replaced: &Replaced,
    documents: &dyn Documents,
) -> io::Result<Option<PathBuf>> {
    if look(old)?.is_none() {
        return Ok(None);
    }
    let is_replaced = look(&replaced.from)?.is_none()
        && is_listed(&replaced.target)?
        && look(&replaced.target)?
            .is_some_and(|found| found.is_file() && found.len() == replaced.len);
    if is_replaced {
        sync_folder(old.parent().unwrap_or(old))?;
        remove_file(documents, old)?;
        return Ok(None);
    }
    restore(old, &replaced.target, documents).map(Some)
}

/// Fails if the volume of the original is not there to tell.
fn is_last_copy(
    part: &Path,
    original: &Original,
    is_mounted: impl Fn(&Path) -> bool,
) -> io::Result<bool> {
    if fs::symlink_metadata(part)?.len() != original.len {
        // An original is only deleted once its copy is complete.
        return Ok(false);
    }
    match look(&original.source)? {
        Some(found) => Ok(!original.is(&found)),
        None if is_mounted(&original.source) => Ok(true),
        None => Err(io::ErrorKind::NotFound.into()),
    }
}

/// Gives a file its wanted name, or a numbered one.
fn restore(part: &Path, target: &Path, documents: &dyn Documents) -> io::Result<PathBuf> {
    for number in 0..10_000 {
        let to = match number {
            0 => target.to_owned(),
            number => numbered(target, number),
        };
        let renamed = if documents.covers(part) {
            documents.rename(part, &to)
        } else {
            rename_held(part, &to)
        };
        match renamed {
            Ok(()) => {}
            Err(error) if error.kind() == io::ErrorKind::AlreadyExists => continue,
            Err(error) => return Err(error),
        }
        if let Some(folder) = to.parent() {
            sync_folder(folder)?;
        }
        return Ok(to);
    }
    Err(io::Error::other("no free name"))
}

/// An empty file holds the name first, so that nothing is overwritten.
fn rename_held(from: &Path, to: &Path) -> io::Result<()> {
    OpenOptions::new().write(true).create_new(true).open(to)?;
    fs::rename(from, to).inspect_err(|_| {
        if matches!(look(to), Ok(Some(found)) if found.len() == 0) {
            let _ = fs::remove_file(to);
        }
    })
}

/// Unfinished copies of a job with their item number.
fn parts_in(folder: &Path, prefix: &str) -> io::Result<Vec<(Option<usize>, PathBuf)>> {
    let mut parts = Vec::new();
    for entry in fs::read_dir(folder)? {
        let entry = entry?;
        let name = entry.file_name();
        let item = name
            .to_str()
            .and_then(|name| name.strip_prefix(prefix)?.strip_suffix(".part"));
        if let Some(item) = item {
            parts.push((item.parse().ok(), entry.path()));
        }
    }
    Ok(parts)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn records_are_read_back() {
        let dir = std::env::temp_dir().join(format!("zg-journal-{}", std::process::id()));
        let source = Path::new("/a/é.jpg");
        fs::create_dir_all(&dir).unwrap();
        let original = Original::new(source, Path::new("/b/é.jpg"), &fs::metadata(&dir).unwrap());
        let reserved = ["/b/A.jpg", "/b/a.jpg", "/b/c.jpg"].map(PathBuf::from);
        let mut journal = Journal::create(
            &dir,
            [Path::new("/b")].into_iter(),
            reserved.into(),
            HashMap::from([(3, original.clone())]),
        )
        .unwrap();
        journal.release(Path::new("/b/a.jpg")).unwrap();
        journal.keep(4, original.clone()).unwrap();
        let target = Path::new("/b/é.jpg");
        let old = journal.replace(5, source, target, 7).unwrap();
        assert_eq!(old, old_name(&journal.job, 5, target));

        let data = fs::read(&journal.path).unwrap();
        let records = read(&data);
        assert_eq!(records.folders, HashSet::from(["/b".into()]));
        assert_eq!(records.reserved, HashSet::from(["/b/c.jpg".into()]));
        let expected = HashMap::from([(3, original.clone()), (4, original)]);
        assert_eq!(records.originals, expected);
        let replaced = Replaced {
            from: source.to_owned(),
            target: target.to_owned(),
            len: 7,
        };
        assert_eq!(records.replaced, HashMap::from([(5, replaced)]));
        for len in 0..data.len() {
            assert!(read(&data[..len]).replaced.is_empty());
        }
        fs::remove_dir_all(&dir).unwrap();
    }
}
