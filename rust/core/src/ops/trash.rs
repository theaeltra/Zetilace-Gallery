//! Deleted files wait in `<volume>/.zetilace-trash` until the user wants them back or 30 days have
//! passed. Every deletion gets its own folder there, one for each folder that files came from, with
//! a record that says where and when that was. Files keep their names, so that they can be moved
//! there and back in one step. Because everything is on the volume itself, the trash survives when
//! the app is removed.

use std::collections::HashMap;
use std::ffi::OsStr;
use std::fs;
use std::io::{self, Write};
use std::os::unix::fs::MetadataExt;
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::Ordering;
use std::sync::{Mutex, MutexGuard, PoisonError};

use super::disk::{look, sync_folder};
use super::documents::{create_file, remove_file};
use super::{Action, Conflict, Documents, Failure, Item, Job, Outcome, Progress, Reason, run};
use crate::bytes::Reader;
use crate::container::{Format, put_str};
use crate::error;
use crate::model::{Kind, NO_DATE};
use crate::scan::media_kind;

const BIN: &str = ".zetilace-trash";
const RECORD: &str = ".origin";
const FORMAT: Format = Format {
    magic: *b"ZGTR",
    version: 1,
};
const AGES: Format = Format {
    magic: *b"ZGTA",
    version: 1,
};
const DAY_MS: i64 = 24 * 60 * 60 * 1000;
const KEPT_MS: i64 = 30 * DAY_MS;
/// The most that counts between two cleanups. A clock that jumps ahead gains no more than this.
const MAX_STEP_MS: i64 = 7 * DAY_MS;
/// 2026-01-01, before the first release. An earlier date means that the clock was wrong.
const EARLIEST_MS: i64 = 1_767_225_600_000;
/// Where files go if their record is lost.
const FALLBACK: &str = "Pictures";

/// Keeps `clean_trash` away from a folder that is being filled.
static TRASH: Mutex<()> = Mutex::new(());

fn lock() -> MutexGuard<'static, ()> {
    TRASH.lock().unwrap_or_else(PoisonError::into_inner)
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Trashed {
    pub path: PathBuf,
    /// Folder it came from, relative to the root of its volume. `None` if the record is lost.
    pub origin: Option<String>,
    /// `NO_DATE` if unknown. Such files are never deleted automatically.
    pub deleted_ms: i64,
    pub modified_s: i64,
    pub size: u64,
    pub kind: Kind,
}

struct Record {
    origin: String,
    deleted_ms: i64,
}

impl Record {
    /// `None` if it is missing, damaged, or names a place outside of the volume.
    fn read(dir: &Path) -> Option<Self> {
        let data = fs::read(dir.join(RECORD)).ok()?;
        let mut reader = Reader::new(FORMAT.payload(&data).ok()?);
        let deleted_ms = reader.i64()?;
        let origin = reader.str()?.to_owned();
        let is_inside = Path::new(&origin)
            .components()
            .all(|part| matches!(part, Component::Normal(_)));
        (reader.is_empty() && is_inside).then_some(Self { origin, deleted_ms })
    }

    fn write(&self, dir: &Path, documents: &dyn Documents) -> Result<(), Failure> {
        let mut payload = self.deleted_ms.to_le_bytes().to_vec();
        put_str(&mut payload, &self.origin)
            .map_err(|error| Failure::new(Reason::BadName, error.to_string()))?;
        let mut file = create_file(documents, &dir.join(RECORD)).map_err(Failure::target)?;
        file.write_all(&FORMAT.file(&payload))
            .and_then(|()| file.sync_all())
            .and_then(|()| sync_folder(dir))
            .map_err(Failure::target)
    }

    fn date(&self) -> i64 {
        if self.deleted_ms < EARLIEST_MS {
            NO_DATE
        } else {
            self.deleted_ms
        }
    }

    fn is_expired(&self, now_ms: i64) -> bool {
        self.date() != NO_DATE && now_ms.saturating_sub(self.deleted_ms) >= KEPT_MS
    }
}

/// How long the app has known each deletion, by its folder and date. The clock may be wrong when
/// files are deleted or later, and trusting it alone would then empty the trash too early.
#[derive(Default)]
struct Ages {
    /// Date of the last cleanup.
    last_ms: Option<i64>,
    ages: HashMap<(String, i64), i64>,
}

impl Ages {
    /// Starts from zero if the file cannot be read, which only keeps files longer.
    fn load(path: &Path) -> Self {
        let read = || {
            let data = Format::read(path).ok()??;
            Self::decode(AGES.payload(&data).ok()?)
        };
        read().unwrap_or_default()
    }

    fn decode(payload: &[u8]) -> Option<Self> {
        let mut reader = Reader::new(payload);
        let last_ms = Some(reader.i64()?);
        let mut ages = HashMap::new();
        while !reader.is_empty() {
            let dir = reader.str()?.to_owned();
            ages.insert((dir, reader.i64()?), reader.i64()?);
        }
        Some(Self { last_ms, ages })
    }

    fn save(&self, path: &Path) -> error::Result<()> {
        let mut payload = self.last_ms.unwrap_or_default().to_le_bytes().to_vec();
        for ((dir, deleted_ms), age) in &self.ages {
            put_str(&mut payload, dir)?;
            payload.extend(deleted_ms.to_le_bytes());
            payload.extend(age.to_le_bytes());
        }
        AGES.save(path, &payload)
    }
}

/// How and where the trash works. `roots` are the mounted volumes.
pub struct Trash<'a> {
    pub roots: &'a [PathBuf],
    pub atomic_rename: bool,
    pub journals: &'a Path,
    pub documents: &'a dyn Documents,
}

/// Moves files to the trash of their volume. Returns one outcome per file, with its new path. An
/// error means that no file was moved.
pub fn move_to_trash(
    trash: &Trash,
    sources: &[PathBuf],
    now_ms: i64,
    progress: &Progress,
) -> io::Result<Vec<Outcome>> {
    let _busy = lock();
    let mut dirs: HashMap<&Path, Result<PathBuf, Failure>> = HashMap::new();
    let targets = sources.iter().map(|source| {
        let (Some(folder), Some(name)) = (source.parent(), source.file_name()) else {
            return Err(Failure::new(Reason::BadName, "not a file"));
        };
        let dir = dirs
            .entry(folder)
            .or_insert_with(|| trash.new_dir(folder, now_ms));
        Ok(dir.clone()?.join(name))
    });
    // Nothing else puts files there, so a name that is taken is not expected.
    let targets = targets.collect();
    let outcomes = trash.transfer(sources, targets, Conflict::Skip, progress);
    for dir in dirs.into_values().flatten() {
        trash.tidy(&dir);
    }
    outcomes
}

/// Moves files from the trash back to where they were, and creates their folders again if needed.
/// Files that took their names in the meantime stay.
pub fn restore_trashed(
    trash: &Trash,
    paths: &[PathBuf],
    progress: &Progress,
) -> io::Result<Vec<Outcome>> {
    let _busy = lock();
    let mut folders: HashMap<&Path, Result<PathBuf, Failure>> = HashMap::new();
    let targets = paths.iter().map(|path| {
        let (root, dir, name) = trash.locate(path)?;
        let folder = folders.entry(dir).or_insert_with(|| {
            let origin = Record::read(dir).map_or(FALLBACK.to_owned(), |record| record.origin);
            trash.ensure_folder(root, Path::new(&origin))
        });
        Ok(folder.clone()?.join(name))
    });
    let targets = targets.collect();
    let outcomes = trash.transfer(paths, targets, Conflict::KeepBoth, progress);
    for dir in folders.into_keys() {
        trash.tidy(dir);
    }
    outcomes
}

/// Deletes files in the trash for good.
pub fn delete_trashed(trash: &Trash, paths: &[PathBuf], progress: &Progress) -> Vec<Outcome> {
    let _busy = lock();
    let mut dirs = Vec::new();
    let mut outcomes = Vec::with_capacity(paths.len());
    for (index, path) in paths.iter().enumerate() {
        let deleted = trash.locate(path).and_then(|(_, dir, _)| {
            if progress.is_cancelled() {
                return Err(Failure::new(Reason::Cancelled, "cancelled"));
            }
            if dirs.last() != Some(&dir) {
                dirs.push(dir);
            }
            trash.delete(path)
        });
        outcomes.push(match deleted {
            Ok(()) => Outcome::Done(path.clone()),
            Err(failure) => Outcome::Failed(failure),
        });
        progress.items.store(index as u32 + 1, Ordering::Relaxed);
    }
    dirs.sort_unstable();
    dirs.dedup();
    for dir in dirs {
        trash.tidy(dir);
    }
    outcomes
}

/// Everything in the trash, deleted last first.
pub fn list_trash(roots: &[PathBuf]) -> Vec<Trashed> {
    let mut found = Vec::new();
    for dir in roots.iter().flat_map(|root| dirs_in(root)) {
        let record = Record::read(&dir);
        let deleted_ms = record.as_ref().map_or(NO_DATE, Record::date);
        let origin = record.map(|record| record.origin);
        for (path, file) in files_in(&dir) {
            found.push(Trashed {
                origin: origin.clone(),
                deleted_ms,
                modified_s: file.mtime(),
                size: file.len(),
                kind: media_kind(&path.to_string_lossy()).unwrap_or(Kind::Photo),
                path,
            });
        }
    }
    found.sort_by(|a, b| {
        let newest = b.deleted_ms.cmp(&a.deleted_ms);
        newest.then_with(|| a.path.cmp(&b.path))
    });
    found
}

/// Deletes what has been in the trash for 30 days, and folders that are no longer needed. That time
/// has to pass by the clock and between calls of this function, which are noted in the file `ages`.
/// Returns the number of deleted files.
pub fn clean_trash(trash: &Trash, now_ms: i64, ages: &Path) -> usize {
    let _busy = lock();
    let mut known = Ages::load(ages);
    let passed = known.last_ms.map_or(0, |last_ms| {
        now_ms.saturating_sub(last_ms).clamp(0, MAX_STEP_MS)
    });
    let mut now_known = Ages {
        last_ms: Some(now_ms),
        ..Ages::default()
    };
    let mut expired = Vec::new();
    for dir in trash.roots.iter().flat_map(|root| dirs_in(root)) {
        trash.tidy(&dir);
        let Some(record) = Record::read(&dir) else {
            continue;
        };
        let key = (dir.to_string_lossy().into_owned(), record.deleted_ms);
        let age = known.ages.remove(&key).map_or(0, |age| age + passed);
        now_known.ages.insert(key, age);
        if age >= KEPT_MS && record.is_expired(now_ms) {
            expired.push(dir);
        }
    }
    // Volumes that are not mounted keep the ages of their files.
    let gone = known.ages.into_iter();
    now_known
        .ages
        .extend(gone.filter(|((dir, _), _)| trash.root_of(Path::new(dir)).is_none()));
    if now_known.save(ages).is_err() {
        return 0;
    }
    let mut count = 0;
    for dir in expired {
        let files = files_in(&dir);
        count += files
            .iter()
            .filter(|(path, _)| trash.delete(path).is_ok())
            .count();
        trash.tidy(&dir);
    }
    count
}

impl Trash<'_> {
    /// Creates a folder in the trash for files from `folder`.
    fn new_dir(&self, folder: &Path, now_ms: i64) -> Result<PathBuf, Failure> {
        let gone = || Failure::new(Reason::StorageGone, "not on a known volume");
        let root = self.root_of(folder).ok_or_else(gone)?;
        let origin = folder.strip_prefix(root).unwrap_or(folder);
        if origin.starts_with(BIN) {
            return Err(Failure::new(Reason::SameFile, "already in the trash"));
        }
        let not_text = || Failure::new(Reason::BadName, "folder name is not text");
        let record = Record {
            origin: origin.to_str().ok_or_else(not_text)?.to_owned(),
            deleted_ms: now_ms,
        };
        let bin = self.ensure_folder(root, Path::new(BIN))?;
        // Hidden folders are skipped anyway, so it does not matter if this fails.
        let _ = create_file(self.documents, &bin.join(".nomedia"));
        let dir = self.free_dir(root, &bin, now_ms)?;
        record.write(&dir, self.documents).inspect_err(|_| {
            self.tidy(&dir);
        })?;
        Ok(dir)
    }

    fn free_dir(&self, root: &Path, bin: &Path, now_ms: i64) -> Result<PathBuf, Failure> {
        // Folders on such a card cannot be deleted, so they are used again. They get a new name,
        // because the old paths may still be on their way to be deleted.
        let mut empty = None;
        if self.documents.covers(bin) {
            empty = dirs_in(root).into_iter().find(|dir| is_empty(dir));
        }
        let mut number = 0;
        loop {
            let dir = bin.join(format!("{now_ms}-{number}"));
            let made = match &empty {
                Some(empty) => self.documents.rename(empty, &dir),
                None => self.create_folder(&dir),
            };
            match made {
                Ok(()) => return Ok(dir),
                Err(error) if error.kind() == io::ErrorKind::AlreadyExists => number += 1,
                Err(_) if empty.is_some() => empty = None,
                Err(error) => return Err(Failure::target(error)),
            }
        }
    }

    /// Creates the folders of `path` that are missing below `root`.
    fn ensure_folder(&self, root: &Path, path: &Path) -> Result<PathBuf, Failure> {
        if !root.is_dir() {
            return Err(Failure::new(Reason::StorageGone, "volume is gone"));
        }
        let mut folder = root.to_owned();
        for name in path {
            folder.push(name);
            if folder.is_dir() {
                continue;
            }
            match self.create_folder(&folder) {
                Err(error) if error.kind() != io::ErrorKind::AlreadyExists || !folder.is_dir() => {
                    return Err(Failure::target(error));
                }
                _ => {}
            }
        }
        Ok(folder)
    }

    fn create_folder(&self, path: &Path) -> io::Result<()> {
        if self.documents.covers(path) {
            self.documents.create_folder(path)?;
        } else {
            fs::create_dir(path)?;
        }
        // Files must not get there before the folder itself is safe.
        path.parent().map_or(Ok(()), sync_folder)
    }

    /// The volume, folder and name of a file in the trash. Everything else is refused.
    fn locate<'a>(&self, path: &'a Path) -> Result<(&Path, &'a Path, &'a OsStr), Failure> {
        let place = self.root_of(path).and_then(|root| {
            let inside = path.strip_prefix(root.join(BIN)).ok()?;
            let mut parts = inside.components();
            match (parts.next()?, parts.next()?, parts.next()) {
                (Component::Normal(_), Component::Normal(name), None) if name != RECORD => {
                    Some((root, path.parent()?, name))
                }
                _ => None,
            }
        });
        place.ok_or_else(|| Failure::new(Reason::SourceMissing, "not in the trash"))
    }

    fn root_of(&self, path: &Path) -> Option<&Path> {
        let roots = self.roots.iter().filter(|root| path.starts_with(root));
        roots
            .max_by_key(|root| root.as_os_str().len())
            .map(PathBuf::as_path)
    }

    /// Runs a move for the files that have a target, and puts the outcomes in order.
    fn transfer(
        &self,
        sources: &[PathBuf],
        targets: Vec<Result<PathBuf, Failure>>,
        conflict: Conflict,
        progress: &Progress,
    ) -> io::Result<Vec<Outcome>> {
        let mut items = Vec::with_capacity(sources.len());
        for (source, target) in sources.iter().zip(&targets) {
            if let Ok(target) = target {
                items.push(Item {
                    source: source.clone(),
                    target: target.clone(),
                    conflict,
                });
            }
        }
        let job = Job {
            action: Action::Move,
            items,
            atomic_rename: self.atomic_rename,
        };
        let mut moved = run(&job, progress, self.journals, self.documents)?.into_iter();
        let outcomes = targets.into_iter().map(|target| match target {
            Err(failure) => Outcome::Failed(failure),
            Ok(_) => match moved.next() {
                Some(Outcome::Skipped) | None => {
                    Outcome::Failed(Failure::new(Reason::NameTaken, "name is taken"))
                }
                Some(outcome) => outcome,
            },
        });
        Ok(outcomes.collect())
    }

    fn delete(&self, path: &Path) -> Result<(), Failure> {
        match look(path).map_err(Failure::source)? {
            Some(found) if found.is_file() => {
                remove_file(self.documents, path).map_err(Failure::target)
            }
            Some(_) => Err(Failure::new(Reason::Unreadable, "not a file")),
            None => Err(Failure::new(Reason::SourceMissing, "already gone")),
        }
    }

    /// Deletes `dir` if nothing but its record is left.
    fn tidy(&self, dir: &Path) {
        let Ok(entries) = fs::read_dir(dir) else {
            return;
        };
        for entry in entries {
            if !entry.is_ok_and(|entry| entry.file_name() == RECORD) {
                return;
            }
        }
        let _ = remove_file(self.documents, &dir.join(RECORD));
        if !self.documents.covers(dir) {
            // Fails if something is in there.
            let _ = fs::remove_dir(dir);
        }
    }
}

/// None if they cannot be read, because the volume may be gone.
fn dirs_in(root: &Path) -> Vec<PathBuf> {
    let entries = fs::read_dir(root.join(BIN)).into_iter().flatten().flatten();
    entries
        .filter(|entry| entry.file_type().is_ok_and(|kind| kind.is_dir()))
        .map(|entry| entry.path())
        .collect()
}

/// Leaves out records and unfinished copies.
fn files_in(dir: &Path) -> Vec<(PathBuf, fs::Metadata)> {
    let entries = fs::read_dir(dir).into_iter().flatten().flatten();
    entries
        .filter(|entry| {
            let name = entry.file_name();
            name != RECORD && !name.as_encoded_bytes().starts_with(b".zg-")
        })
        .filter_map(|entry| Some((entry.path(), entry.metadata().ok()?)))
        .filter(|(_, file)| file.is_file())
        .collect()
}

fn is_empty(dir: &Path) -> bool {
    fs::read_dir(dir).is_ok_and(|mut entries| entries.next().is_none())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::ops::NoDocuments;

    const NOW: i64 = EARLIEST_MS + 1_000_000;

    struct Phone {
        base: PathBuf,
        roots: Vec<PathBuf>,
        journals: PathBuf,
    }

    impl Phone {
        fn new(name: &str) -> Self {
            let base = std::env::temp_dir().join(format!("zg-trash-{name}-{}", std::process::id()));
            let _ = fs::remove_dir_all(&base);
            let roots = vec![base.join("phone"), base.join("card")];
            for root in &roots {
                fs::create_dir_all(root).unwrap();
            }
            let journals = base.join("journals");
            Self {
                base,
                roots,
                journals,
            }
        }

        fn write(&self, path: &str) -> PathBuf {
            let file = self.base.join(path);
            fs::create_dir_all(file.parent().unwrap()).unwrap();
            fs::write(&file, path).unwrap();
            file
        }

        fn read(&self, path: &str) -> Option<String> {
            fs::read_to_string(self.base.join(path)).ok()
        }

        fn trash(&self) -> Trash<'_> {
            Trash {
                roots: &self.roots,
                atomic_rename: false,
                journals: &self.journals,
                documents: &NoDocuments,
            }
        }

        fn put(&self, files: &[PathBuf], now_ms: i64) -> Vec<PathBuf> {
            let moved = move_to_trash(&self.trash(), files, now_ms, &Progress::default());
            done(moved.unwrap())
        }

        fn restore(&self, files: &[PathBuf]) -> Vec<Outcome> {
            restore_trashed(&self.trash(), files, &Progress::default()).unwrap()
        }

        fn delete(&self, files: &[PathBuf]) -> Vec<Outcome> {
            delete_trashed(&self.trash(), files, &Progress::default())
        }

        fn clean(&self, now_ms: i64) -> usize {
            clean_trash(&self.trash(), now_ms, &self.base.join("ages"))
        }

        fn list(&self) -> Vec<Trashed> {
            list_trash(&self.roots)
        }

        fn dirs(&self) -> usize {
            self.roots.iter().map(|root| dirs_in(root).len()).sum()
        }
    }

    impl Drop for Phone {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.base);
        }
    }

    fn done(outcomes: Vec<Outcome>) -> Vec<PathBuf> {
        let paths = outcomes.into_iter().map(|outcome| match outcome {
            Outcome::Done(path) => path,
            other => panic!("{other:?}"),
        });
        paths.collect()
    }

    fn reason(outcome: &Outcome) -> Option<Reason> {
        match outcome {
            Outcome::Failed(failure) => Some(failure.reason),
            _ => None,
        }
    }

    #[test]
    fn files_come_back_to_where_they_were() {
        let phone = Phone::new("back");
        let names = [
            "phone/DCIM/a.jpg",
            "phone/Pictures/Ü 1/a.jpg",
            "card/a.mp4",
            "phone/DCIM/b.gif",
        ];
        let files = names.map(|name| phone.write(name));
        let trashed = phone.put(&files, NOW);

        assert!(files.iter().all(|file| !file.exists()));
        assert!(trashed[2].starts_with(phone.roots[1].join(BIN)));
        assert!(phone.roots[0].join(BIN).join(".nomedia").exists());
        assert_eq!(phone.dirs(), 3);
        let list = phone.list();
        assert_eq!(list.len(), 4);
        for (at, path) in trashed.iter().enumerate() {
            let item = list.iter().find(|item| &item.path == path).unwrap();
            let origin = ["DCIM", "Pictures/Ü 1", "", "DCIM"][at];
            let kind = [Kind::Photo, Kind::Photo, Kind::Video, Kind::Animation][at];
            assert_eq!((item.origin.as_deref(), item.kind), (Some(origin), kind));
            assert_eq!((item.deleted_ms, item.size), (NOW, names[at].len() as u64));
        }

        fs::remove_dir_all(phone.base.join("phone/Pictures")).unwrap();
        assert_eq!(done(phone.restore(&trashed)), files);
        for name in names {
            assert_eq!(phone.read(name).as_deref(), Some(name));
        }
        assert_eq!((phone.list().len(), phone.dirs()), (0, 0));
    }

    #[test]
    fn restoring_never_overwrites() {
        let phone = Phone::new("taken");
        let file = phone.write("phone/DCIM/a.jpg");
        let trashed = phone.put(std::slice::from_ref(&file), NOW);
        fs::write(&file, "new").unwrap();
        let restored = done(phone.restore(&trashed));
        assert_eq!(restored, [phone.base.join("phone/DCIM/a (1).jpg")]);
        assert_eq!(phone.read("phone/DCIM/a.jpg").as_deref(), Some("new"));
        assert_eq!(
            phone.read("phone/DCIM/a (1).jpg").as_deref(),
            Some("phone/DCIM/a.jpg")
        );
    }

    #[test]
    fn a_name_can_be_deleted_twice_at_the_same_time() {
        let phone = Phone::new("twice");
        let file = phone.write("phone/DCIM/a.jpg");
        let first = phone.put(std::slice::from_ref(&file), NOW);
        phone.write("phone/DCIM/a.jpg");
        let second = phone.put(&[file], NOW);
        assert_ne!(first, second);
        assert_eq!(phone.list().len(), 2);
    }

    #[test]
    fn files_without_a_record_are_kept_and_can_be_restored() {
        let phone = Phone::new("record");
        let outside = FORMAT.file(&[&NOW.to_le_bytes()[..], b"\x05\0../..", b""].concat());
        for (at, record) in [None, Some(&b"broken"[..]), Some(&outside[..])]
            .into_iter()
            .enumerate()
        {
            let file = phone.write(&format!("phone/DCIM/{at}.jpg"));
            let trashed = phone.put(&[file], NOW);
            let path = trashed[0].with_file_name(RECORD);
            match record {
                Some(record) => fs::write(path, record).unwrap(),
                None => fs::remove_file(path).unwrap(),
            }
            let list = phone.list();
            assert_eq!((&list[0].origin, list[0].deleted_ms), (&None, NO_DATE));
            for day in 0..100 {
                assert_eq!(phone.clean(NOW + day * DAY_MS), 0);
            }
            let restored = done(phone.restore(&trashed));
            assert_eq!(
                restored,
                [phone.base.join(format!("phone/Pictures/{at}.jpg"))]
            );
        }
    }

    #[test]
    fn only_old_files_are_cleaned() {
        let phone = Phone::new("clean");
        phone.put(&[phone.write("phone/DCIM/old.jpg")], NOW);
        phone.put(&[phone.write("card/new.jpg")], NOW + 1);
        phone.put(&[phone.write("phone/DCIM/wrong clock.jpg")], 1_000);
        for day in 0..30 {
            assert_eq!(phone.clean(NOW + day * DAY_MS), 0);
        }
        assert_eq!(phone.clean(NOW + KEPT_MS - 1), 0);
        assert_eq!(phone.clean(NOW + KEPT_MS), 1);
        let names: Vec<_> = phone
            .list()
            .iter()
            .map(|item| item.path.file_name().unwrap().to_owned())
            .collect();
        assert_eq!(names, ["new.jpg", "wrong clock.jpg"]);
        assert_eq!(phone.dirs(), 2);
    }

    #[test]
    fn a_wrong_clock_does_not_empty_the_trash() {
        let phone = Phone::new("clock");
        let year = NOW + 365 * DAY_MS;
        phone.put(&[phone.write("phone/DCIM/a.jpg")], NOW);
        // Ahead for a while, and back again.
        for now_ms in [NOW, year, year + DAY_MS, NOW + DAY_MS, 0, NOW] {
            assert_eq!(phone.clean(now_ms), 0);
        }
        // Behind when a file is deleted.
        phone.put(&[phone.write("card/b.jpg")], NOW);
        for now_ms in [NOW, year, year + DAY_MS] {
            assert_eq!(phone.clean(now_ms), 0);
        }
        assert_eq!(phone.list().len(), 2);
        let cleaned: usize = (2..=30).map(|day| phone.clean(year + day * DAY_MS)).sum();
        assert_eq!(cleaned, 2);
    }

    #[test]
    fn nothing_is_cleaned_if_ages_cannot_be_saved() {
        let phone = Phone::new("ages");
        phone.put(&[phone.write("phone/DCIM/a.jpg")], NOW);
        fs::create_dir(phone.base.join("ages")).unwrap();
        for day in 0..100 {
            assert_eq!(phone.clean(NOW + day * DAY_MS), 0);
        }
    }

    #[test]
    fn a_card_that_is_away_keeps_the_ages_of_its_files() {
        let mut phone = Phone::new("away");
        phone.put(&[phone.write("card/a.jpg")], NOW);
        let cleaned: usize = (0..20).map(|day| phone.clean(NOW + day * DAY_MS)).sum();
        let card = phone.roots.pop().unwrap();
        assert_eq!(cleaned + phone.clean(NOW + 20 * DAY_MS), 0);
        phone.roots.push(card);
        let cleaned: usize = (21..=31).map(|day| phone.clean(NOW + day * DAY_MS)).sum();
        assert_eq!(cleaned, 1);
    }

    #[test]
    fn only_files_in_the_trash_are_deleted() {
        let phone = Phone::new("delete");
        let photo = phone.write("phone/DCIM/a.jpg");
        let kept = phone.write("phone/DCIM/b.jpg");
        let trashed = phone.put(&[photo, kept.clone()], NOW);
        let dir = trashed[0].parent().unwrap();
        let photo = phone.write("phone/DCIM/a.jpg");
        let deleted = phone.delete(&[
            photo.clone(),
            dir.join("../../DCIM/a.jpg"),
            dir.join(RECORD),
            dir.to_owned(),
            trashed[0].clone(),
            trashed[0].clone(),
        ]);
        let missing = Some(Reason::SourceMissing);
        let reasons: Vec<_> = deleted.iter().map(reason).collect();
        assert_eq!(reasons, [missing, missing, missing, missing, None, missing]);
        assert!(photo.exists() && !trashed[0].exists());
        assert_eq!(done(phone.restore(&trashed[1..])), [kept]);
        assert_eq!(phone.dirs(), 0);
    }

    #[test]
    fn unknown_places_are_refused() {
        let phone = Phone::new("unknown");
        let elsewhere = phone.write("elsewhere/a.jpg");
        let trashed = phone.put(&[phone.write("phone/a.jpg")], NOW);
        let sources = [elsewhere.clone(), trashed[0].clone()];
        let moved = move_to_trash(&phone.trash(), &sources, NOW, &Progress::default()).unwrap();
        let reasons: Vec<_> = moved.iter().map(reason).collect();
        assert_eq!(reasons, [Some(Reason::StorageGone), Some(Reason::SameFile)]);
        assert!(elsewhere.exists() && trashed[0].exists());
    }

    #[test]
    fn cancelling_keeps_the_rest() {
        let phone = Phone::new("cancel");
        let file = phone.write("phone/DCIM/a.jpg");
        let progress = Progress::default();
        progress.cancel();
        let files = std::slice::from_ref(&file);
        let moved = move_to_trash(&phone.trash(), files, NOW, &progress).unwrap();
        assert_eq!(reason(&moved[0]), Some(Reason::Cancelled));
        assert!(file.exists());
        assert_eq!(phone.dirs(), 0);

        let trashed = phone.put(files, NOW);
        let deleted = delete_trashed(&phone.trash(), &trashed, &progress);
        assert_eq!(reason(&deleted[0]), Some(Reason::Cancelled));
        assert!(trashed[0].exists());
    }
}
