//! Copying and moving files without ever losing one.
//!
//! A source is deleted only after its copy was read back and compared. A name that is already in
//! use is never overwritten unless the user chose to replace it. Everything that a sudden stop
//! could leave behind is written to a journal first, so that `recover` can clean it up.

mod disk;
mod documents;
mod failure;
mod folder;
mod journal;
mod name;
mod transfer;
mod trash;
pub mod wire;

#[cfg(test)]
mod tests;

use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};

pub use disk::free_space;
pub use documents::{Documents, NoDocuments};
pub use failure::{Failure, Reason};
pub use folder::{create_folder, rename_folder};
pub use journal::{Recovery, recover};
pub use name::check_name;
pub use transfer::{Check, check, run};
pub use trash::{
    Trash, Trashed, clean_trash, delete_trashed, list_trash, move_to_trash, restore_trashed,
};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Action {
    Copy,
    Move,
}

/// What to do if the target name is already in use.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Conflict {
    KeepBoth,
    Skip,
    Replace,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Item {
    pub source: PathBuf,
    /// Full path wanted for the result, including the file name.
    pub target: PathBuf,
    pub conflict: Conflict,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Job {
    pub action: Action,
    pub items: Vec<Item>,
    /// Whether `renameat2` may be called. Before Android 11 the system kills apps that try.
    pub atomic_rename: bool,
}

#[derive(Debug)]
pub enum Outcome {
    Done(PathBuf),
    Skipped,
    /// The copy is complete, but the original could not be deleted.
    CopiedOnly(PathBuf, Failure),
    Failed(Failure),
}

/// Shared with the thread that shows the progress and may cancel the job.
#[derive(Debug, Default)]
pub struct Progress {
    items: AtomicU32,
    bytes: AtomicU64,
    total_bytes: AtomicU64,
    cancelled: AtomicBool,
}

impl Progress {
    pub fn items(&self) -> u32 {
        self.items.load(Ordering::Relaxed)
    }

    /// Bytes written and read back so far.
    pub fn bytes(&self) -> u64 {
        self.bytes.load(Ordering::Relaxed)
    }

    /// Zero if nothing has to be copied.
    pub fn total_bytes(&self) -> u64 {
        self.total_bytes.load(Ordering::Relaxed)
    }

    pub fn cancel(&self) {
        self.cancelled.store(true, Ordering::Relaxed);
    }

    pub fn is_cancelled(&self) -> bool {
        self.cancelled.load(Ordering::Relaxed)
    }
}
