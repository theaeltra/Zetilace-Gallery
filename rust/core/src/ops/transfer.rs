use std::collections::{HashMap, HashSet};
use std::fs::{self, File, Metadata, OpenOptions};
use std::io::{self, Read, Write};
use std::os::unix::fs::MetadataExt;
use std::path::{Path, PathBuf};
use std::sync::atomic::Ordering;

use rustix::fs::{Advice, fadvise};
use rustix::io::Errno;

use super::disk::{
    Limits, Real, Step, System, identity, is_listed, look, rename_to_free, sync_folder,
};
use super::documents::{create_file, remove_file};
use super::journal::{self, Journal, Original};
use super::name::{folded, numbered};
use super::{Action, Conflict, Documents, Failure, Item, Job, Outcome, Progress, Reason};
use crate::checksum::Checksum;

/// A multiple of 8, as `Checksum` requires.
const BLOCK: usize = 1024 * 1024;
/// Left free so that the phone keeps working.
const SPACE_MARGIN: u64 = 50 * 1024 * 1024;
const MAX_NUMBER: u32 = 10_000;

/// What to tell the user before a job starts.
#[derive(Debug, PartialEq, Eq)]
pub struct Check {
    /// Items whose name is already used by another file in the target folder.
    pub conflicts: Vec<u32>,
    pub needed: u64,
    pub available: u64,
}

pub fn check(job: &Job) -> Result<Check, Failure> {
    let mut conflicts = Vec::new();
    let mut needed = 0u64;
    let mut available = u64::MAX;
    let mut folders = HashMap::new();
    for (index, item) in job.items.iter().enumerate() {
        let folder = folder_of(&item.target)?;
        if !folders.contains_key(folder) {
            let found = fs::metadata(folder).map_err(Failure::target)?;
            available = available.min(Real.free_space(folder).map_err(Failure::target)?);
            folders.insert(folder, found);
        }
        // A missing source is reported by the job itself.
        let Ok(source) = fs::symlink_metadata(&item.source) else {
            continue;
        };
        if job.action == Action::Copy || !Real.is_same_volume(&source, &folders[folder]) {
            needed = needed.saturating_add(source.len());
        }
        let taken = look(&item.target).map_err(Failure::target)?;
        if taken.is_some_and(|taken| identity(&taken) != identity(&source)) {
            conflicts.push(index as u32);
        }
    }
    Ok(Check {
        conflicts,
        needed,
        available: available.saturating_sub(SPACE_MARGIN),
    })
}

/// Blocks until the job is done or cancelled. Returns one outcome per item. An error means that
/// nothing was changed.
pub fn run(
    job: &Job,
    progress: &Progress,
    journals: &Path,
    documents: &dyn Documents,
) -> io::Result<Vec<Outcome>> {
    run_on(&Real, job, progress, journals, documents)
}

pub(super) fn run_on(
    system: &dyn System,
    job: &Job,
    progress: &Progress,
    journals: &Path,
    documents: &dyn Documents,
) -> io::Result<Vec<Outcome>> {
    let _busy = journal::lock();
    let plan = Plan::new(system, documents, job);
    progress
        .total_bytes
        .store(plan.work.iter().sum(), Ordering::Relaxed);
    let folders: HashSet<&Path> = job
        .items
        .iter()
        .filter_map(|item| item.target.parent())
        .collect();
    let mut run = Run {
        system,
        documents,
        job,
        progress,
        journal: Journal::create(
            journals,
            folders.iter().copied(),
            plan.free_names,
            plan.originals,
        )?,
        protected_files: plan.source_files,
        protected_names: plan.source_names,
        volumes: plan.volumes,
        next_numbers: HashMap::new(),
        buffer: vec![0; BLOCK],
        is_clean: true,
    };
    let mut done = 0;
    let mut outcomes = Vec::with_capacity(job.items.len());
    for (index, (item, work)) in job.items.iter().zip(&plan.work).enumerate() {
        outcomes.push(run.transfer(index, item).unwrap_or_else(Outcome::Failed));
        done += work;
        progress.bytes.store(done, Ordering::Relaxed);
        progress.items.store(index as u32 + 1, Ordering::Relaxed);
    }
    for folder in folders {
        // Originals are only deleted after their own folder sync, so this may fail.
        let _ = sync_folder(folder);
    }
    if run.is_clean {
        run.journal.finish();
    }
    Ok(outcomes)
}

struct Plan {
    /// Bytes to write and to read back for each item.
    work: Vec<u64>,
    /// Wanted names that nothing uses yet. Recording them together avoids a disk sync per item.
    free_names: HashSet<PathBuf>,
    source_files: HashSet<(u64, u64)>,
    source_names: HashSet<String>,
    /// Files that will be deleted after a copy, by item.
    originals: HashMap<usize, Original>,
    /// Device of each target folder.
    volumes: HashMap<PathBuf, u64>,
}

impl Plan {
    fn new(system: &dyn System, documents: &dyn Documents, job: &Job) -> Self {
        let mut plan = Self {
            work: Vec::with_capacity(job.items.len()),
            free_names: HashSet::new(),
            source_files: HashSet::new(),
            source_names: HashSet::new(),
            originals: HashMap::new(),
            volumes: HashMap::new(),
        };
        let mut folders = HashMap::new();
        for (index, item) in job.items.iter().enumerate() {
            plan.source_names.insert(folded(&item.source));
            let source = fs::symlink_metadata(&item.source).ok();
            if let Some(source) = &source {
                plan.source_files.insert(identity(source));
            }
            // Names on a card are not held by empty files, so there are none to clean up.
            if !documents.covers(&item.target) && matches!(look(&item.target), Ok(None)) {
                plan.free_names.insert(item.target.clone());
            }
            let folder = item.target.parent().and_then(|folder| {
                folders
                    .entry(folder)
                    .or_insert_with(|| fs::metadata(folder).ok())
                    .as_ref()
            });
            let work = match (source, folder) {
                (Some(source), Some(folder)) => match job.action {
                    Action::Copy => source.len(),
                    Action::Move if system.is_same_volume(&source, folder) => 0,
                    Action::Move => {
                        let original = Original::new(&item.source, &item.target, &source);
                        plan.originals.insert(index, original);
                        source.len().saturating_mul(2)
                    }
                },
                _ => 0,
            };
            plan.work.push(work);
        }
        for (folder, found) in folders {
            if let Some(found) = found {
                plan.volumes.insert(folder.to_owned(), found.dev());
            }
        }
        plan
    }
}

struct Run<'a> {
    system: &'a dyn System,
    documents: &'a dyn Documents,
    job: &'a Job,
    progress: &'a Progress,
    journal: Journal,
    /// Sources and results of this job. They are never replaced, whatever the user chose for
    /// files that were there before. Names are kept too, because cards may reuse file numbers.
    protected_files: HashSet<(u64, u64)>,
    protected_names: HashSet<String>,
    volumes: HashMap<PathBuf, u64>,
    /// First number worth trying for a wanted name.
    next_numbers: HashMap<PathBuf, u32>,
    buffer: Vec<u8>,
    /// Whether everything temporary could be deleted again.
    is_clean: bool,
}

impl Run<'_> {
    fn transfer(&mut self, index: usize, item: &Item) -> Result<Outcome, Failure> {
        self.stop_if_cancelled()?;
        let source = fs::symlink_metadata(&item.source).map_err(Failure::source)?;
        if !source.is_file() {
            return Err(Failure::new(Reason::Unreadable, "source: not a file"));
        }
        let folder = folder_of(&item.target)?;
        let target_folder = fs::metadata(folder).map_err(Failure::target)?;
        if let Some(taken) = look(&item.target).map_err(Failure::target)? {
            if identity(&taken) == identity(&source) {
                return Err(Failure::new(Reason::SameFile, "target is the source"));
            }
            if item.conflict == Conflict::Skip {
                return Ok(Outcome::Skipped);
            }
        }
        self.system.step(Step::Started).map_err(Failure::source)?;
        if self.job.action == Action::Move && self.system.is_same_volume(&source, &target_folder) {
            match self.place(index, &item.source, item, source.len() == 0) {
                Ok(Some(path)) => return Ok(Outcome::Done(path)),
                Ok(None) => return Ok(Outcome::Skipped),
                Err(error) if Errno::from_io_error(&error) == Some(Errno::XDEV) => {}
                Err(error) => {
                    unchanged(&item.source, &source)?;
                    return Err(Failure::target(error));
                }
            }
        }
        self.copy(index, item, &source, folder)
    }

    fn copy(
        &mut self,
        index: usize,
        item: &Item,
        source: &Metadata,
        folder: &Path,
    ) -> Result<Outcome, Failure> {
        let free = self.system.free_space(folder).map_err(Failure::target)?;
        if free < source.len().saturating_add(SPACE_MARGIN) {
            return Err(Failure::new(Reason::NoSpace, format!("{free} bytes free")));
        }
        let limits = Limits::of(folder);
        if !limits.allow_size(source.len()) {
            return Err(Failure::new(Reason::TooLarge, "FAT file size limit"));
        }
        if !limits.allow_name(item.target.file_name().unwrap_or_default()) {
            return Err(Failure::new(Reason::BadName, "FAT forbids this name"));
        }
        // Staying open, the file keeps its identity until it is deleted.
        let mut from = File::open(&item.source).map_err(Failure::source)?;
        let source = &from.metadata().map_err(Failure::source)?;
        unchanged(&item.source, source)?;
        if self.job.action == Action::Move {
            let original = Original::new(&item.source, &item.target, source);
            self.journal
                .keep(index, original)
                .map_err(Failure::target)?;
        }
        let part = self.journal.part(folder, index);
        let to = match create_file(self.documents, &part) {
            Ok(to) => to,
            Err(error) => {
                // The system may have created it without being able to open it.
                if self.documents.covers(&part) {
                    self.remove_part(&part);
                }
                return Err(Failure::target(error));
            }
        };
        let placed = self
            .fill(&mut from, to, &part, item, source)
            .and_then(|()| {
                self.place(index, &part, item, source.len() == 0)
                    .map_err(Failure::target)
            });
        let path = match placed {
            Ok(Some(path)) => path,
            result => {
                self.remove_part(&part);
                return result.map(|_| Outcome::Skipped);
            }
        };
        if self.job.action == Action::Copy {
            return Ok(Outcome::Done(path));
        }
        Ok(match self.delete_source(item, source, folder) {
            Ok(()) => Outcome::Done(path),
            Err(failure) => Outcome::CopiedOnly(path, failure),
        })
    }

    /// Writes the content and date of the source to `part`. For a move it is also read back.
    fn fill(
        &mut self,
        from: &mut File,
        mut to: File,
        part: &Path,
        item: &Item,
        source: &Metadata,
    ) -> Result<(), Failure> {
        self.system
            .step(Step::PartCreated)
            .map_err(Failure::target)?;
        let mut sum = Checksum::new();
        let mut copied = 0;
        loop {
            self.stop_if_cancelled()?;
            let len = read_block(from, &mut self.buffer).map_err(Failure::source)?;
            if len == 0 {
                break;
            }
            let block = &self.buffer[..len];
            sum.update(block);
            to.write_all(block).map_err(Failure::target)?;
            self.system.step(Step::Copying).map_err(Failure::target)?;
            copied += len as u64;
            self.progress.bytes.fetch_add(len as u64, Ordering::Relaxed);
            // The file ended. If it grows from here on, the check below notices.
            if len < BLOCK {
                break;
            }
        }
        if copied != source.len() {
            return Err(Failure::new(Reason::SourceChanged, "source: size changed"));
        }
        unchanged(&item.source, source)?;
        to.sync_data().map_err(Failure::target)?;
        // Some volumes refuse this. The date is not worth failing for.
        if let Ok(modified) = source.modified() {
            let _ = to.set_modified(modified);
        }
        to.sync_all().map_err(Failure::target)?;
        self.system.step(Step::Synced).map_err(Failure::target)?;
        // Without this the content would be read back from memory instead of the storage.
        let _ = fadvise(&to, 0, None, Advice::DontNeed);
        drop(to);
        if self.job.action == Action::Move {
            self.verify(part, sum.finish())?;
        } else {
            let written = fs::symlink_metadata(part).map_err(Failure::target)?.len();
            if written != copied {
                return Err(Failure::new(Reason::Damaged, "copy: wrong size"));
            }
        }
        self.system.step(Step::Verified).map_err(Failure::target)
    }

    fn verify(&mut self, part: &Path, expected: u64) -> Result<(), Failure> {
        let mut file = File::open(part).map_err(Failure::target)?;
        let mut sum = Checksum::new();
        loop {
            self.stop_if_cancelled()?;
            let len = read_block(&mut file, &mut self.buffer).map_err(Failure::target)?;
            if len == 0 {
                break;
            }
            sum.update(&self.buffer[..len]);
            self.progress.bytes.fetch_add(len as u64, Ordering::Relaxed);
            if len < BLOCK {
                break;
            }
        }
        if sum.finish() == expected {
            Ok(())
        } else {
            Err(Failure::new(Reason::Damaged, "copy: wrong content"))
        }
    }

    /// The only place that deletes a file of the user.
    fn delete_source(
        &mut self,
        item: &Item,
        source: &Metadata,
        folder: &Path,
    ) -> Result<(), Failure> {
        sync_folder(folder).map_err(Failure::target)?;
        self.system.step(Step::Placed).map_err(Failure::source)?;
        unchanged(&item.source, source)?;
        remove_file(self.documents, &item.source).map_err(Failure::source)?;
        // The file is gone, so there is nothing left that could fail.
        let _ = self.system.step(Step::SourceDeleted);
        Ok(())
    }

    /// Moves `from` within its volume to the wanted name or, if that is taken, to a numbered one.
    /// `None` means that the user wants to skip taken names.
    fn place(
        &mut self,
        index: usize,
        from: &Path,
        item: &Item,
        is_empty: bool,
    ) -> io::Result<Option<PathBuf>> {
        if self.documents.covers(from) != self.documents.covers(&item.target) {
            return Err(Errno::XDEV.into());
        }
        if item.conflict == Conflict::Replace && self.may_replace(&item.target)? {
            if is_empty {
                self.journal.release(&item.target)?;
            }
            // The old file must not be lost before the new content is on the storage.
            File::open(from)?.sync_all()?;
            if self.documents.covers(&item.target) {
                self.replace_document(index, from, &item.target)?;
            } else {
                fs::rename(from, &item.target)?;
            }
            self.protect(&item.target);
            return Ok(Some(item.target.clone()));
        }
        let first = match item.conflict {
            Conflict::Skip => 0,
            _ => self.next_numbers.get(&item.target).copied().unwrap_or(0),
        };
        for number in first..MAX_NUMBER {
            let to = match number {
                0 => item.target.clone(),
                number => numbered(&item.target, number),
            };
            if self.move_to_free(from, &to, is_empty)? {
                self.protect(&to);
                self.next_numbers.insert(item.target.clone(), number + 1);
                return Ok(Some(to));
            }
            if item.conflict == Conflict::Skip {
                return Ok(None);
            }
        }
        Err(io::Error::other("no free name"))
    }

    /// The system cannot overwrite a file with a rename, so the old one gets another name first.
    fn replace_document(&mut self, index: usize, from: &Path, target: &Path) -> io::Result<()> {
        let len = fs::symlink_metadata(from)?.len();
        let old = self.journal.replace(index, from, target, len)?;
        if let Err(error) = self.documents.rename(target, &old) {
            // An error does not prove that nothing happened. Android 9 reports one after renaming.
            self.is_clean &= is_listed(&old).is_ok_and(|is_kept| !is_kept);
            return Err(error);
        }
        let renamed = self
            .system
            .step(Step::OldKept)
            .and_then(|()| self.documents.rename(from, target));
        if let Err(error) = renamed {
            // If this fails too, the journal brings the old file back later.
            self.is_clean &= self.documents.rename(&old, target).is_ok();
            return Err(error);
        }
        let folder = target.parent().unwrap_or(target);
        let is_removed = sync_folder(folder).and_then(|()| self.documents.remove(&old));
        self.is_clean &= is_removed.is_ok();
        Ok(())
    }

    fn may_replace(&self, target: &Path) -> io::Result<bool> {
        Ok(look(target)?.is_some_and(|found| {
            found.is_file()
                && !self.protected_files.contains(&identity(&found))
                && !self.protected_names.contains(&folded(target))
        }))
    }

    fn protect(&mut self, path: &Path) {
        self.protected_names.insert(folded(path));
        if let Ok(Some(found)) = look(path) {
            self.protected_files.insert(identity(&found));
        }
    }

    /// Returns false if the name is taken. Nothing is ever overwritten.
    fn move_to_free(&mut self, from: &Path, to: &Path, is_empty: bool) -> io::Result<bool> {
        if look(to)?.is_some() {
            return Ok(false);
        }
        if is_empty {
            self.journal.release(to)?;
        }
        if self.documents.covers(to) {
            self.system.step(Step::Reserved)?;
            return match self.documents.rename(from, to) {
                Ok(()) => Ok(true),
                Err(error) if error.kind() == io::ErrorKind::AlreadyExists => Ok(false),
                Err(error) => Err(error),
            };
        }
        if self.job.atomic_rename
            && let Some(is_moved) = rename_to_free(from, to)?
        {
            return Ok(is_moved);
        }
        // An empty file holds the name, then the real one takes its place.
        if !is_empty {
            self.journal.reserve(to)?;
        }
        self.system.step(Step::Reserved)?;
        match OpenOptions::new().write(true).create_new(true).open(to) {
            Ok(_) => {}
            Err(error) if error.kind() == io::ErrorKind::AlreadyExists => return Ok(false),
            Err(error) => return Err(error),
        }
        let result = self.system.step(Step::NameHeld).and_then(|()| {
            // Another app may have written to the file in the meantime.
            let is_ours = fs::symlink_metadata(to)?.len() == 0;
            if is_ours {
                fs::rename(from, to)?;
            }
            Ok(is_ours)
        });
        if !matches!(result, Ok(true)) {
            self.remove_holder(to);
        }
        result
    }

    fn remove_part(&mut self, part: &Path) {
        if let Err(error) = remove_file(self.documents, part) {
            self.is_clean &= error.kind() == io::ErrorKind::NotFound && self.is_mounted(part);
        }
    }

    fn remove_holder(&mut self, path: &Path) {
        self.is_clean &= match look(path) {
            Ok(Some(found)) if found.is_file() && found.len() == 0 => fs::remove_file(path).is_ok(),
            Ok(Some(_)) => true,
            Ok(None) => self.is_mounted(path),
            Err(_) => false,
        };
    }

    /// Otherwise a missing file may still be there once the volume is back.
    fn is_mounted(&self, path: &Path) -> bool {
        path.parent().is_some_and(|folder| {
            let device = fs::metadata(folder).ok().map(|found| found.dev());
            device.is_some() && device == self.volumes.get(folder).copied()
        })
    }

    fn stop_if_cancelled(&self) -> Result<(), Failure> {
        if self.progress.is_cancelled() {
            Err(Failure::new(Reason::Cancelled, "cancelled"))
        } else {
            Ok(())
        }
    }
}

fn folder_of(target: &Path) -> Result<&Path, Failure> {
    match (target.parent(), target.file_name()) {
        (Some(folder), Some(_)) => Ok(folder),
        _ => Err(Failure::new(Reason::BadName, "target has no name")),
    }
}

/// Fails if the file was edited, replaced, or removed since `before`.
fn unchanged(path: &Path, before: &Metadata) -> Result<(), Failure> {
    let now = fs::symlink_metadata(path).map_err(Failure::source)?;
    let state = |file: &Metadata| {
        let modified = (file.mtime(), file.mtime_nsec());
        let changed = (file.ctime(), file.ctime_nsec());
        (identity(file), file.len(), modified, changed)
    };
    if now.is_file() && state(&now) == state(before) {
        Ok(())
    } else {
        Err(Failure::new(Reason::SourceChanged, "source: changed"))
    }
}

/// Fills the whole buffer unless the file ends.
fn read_block(file: &mut File, buffer: &mut [u8]) -> io::Result<usize> {
    let mut len = 0;
    while len < buffer.len() {
        match file.read(&mut buffer[len..]) {
            Ok(0) => break,
            Ok(count) => len += count,
            Err(error) if error.kind() == io::ErrorKind::Interrupted => {}
            Err(error) => return Err(error),
        }
    }
    Ok(len)
}
