use std::io;

use rustix::io::Errno;

/// Why a file was not copied or moved. The numbers are shared with Kotlin.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Reason {
    Other = 0,
    Cancelled = 1,
    SourceMissing = 2,
    SourceChanged = 3,
    Unreadable = 4,
    TargetMissing = 5,
    NotWritable = 6,
    NoSpace = 7,
    TooLarge = 8,
    BadName = 9,
    NameTaken = 10,
    SameFile = 11,
    StorageGone = 12,
    Damaged = 13,
    /// Another job is running.
    Busy = 14,
}

#[derive(Clone, Debug, thiserror::Error)]
#[error("{reason:?}: {message}")]
pub struct Failure {
    pub reason: Reason,
    /// Technical detail for the log.
    pub message: String,
}

impl Failure {
    pub(crate) fn new(reason: Reason, message: impl Into<String>) -> Self {
        Self {
            reason,
            message: message.into(),
        }
    }

    pub(crate) fn source(error: io::Error) -> Self {
        let reason = match Errno::from_io_error(&error) {
            Some(Errno::NOENT | Errno::NOTDIR) => Reason::SourceMissing,
            Some(Errno::NODEV | Errno::NXIO | Errno::NOTCONN) => Reason::StorageGone,
            _ => Reason::Unreadable,
        };
        Self::new(reason, format!("source: {error}"))
    }

    pub(crate) fn target(error: io::Error) -> Self {
        let reason = match Errno::from_io_error(&error) {
            Some(Errno::NOENT | Errno::NOTDIR) => Reason::TargetMissing,
            Some(Errno::NODEV | Errno::NXIO | Errno::NOTCONN) => Reason::StorageGone,
            Some(Errno::ACCESS | Errno::PERM | Errno::ROFS) => Reason::NotWritable,
            Some(Errno::NOSPC | Errno::DQUOT) => Reason::NoSpace,
            Some(Errno::FBIG) => Reason::TooLarge,
            Some(Errno::INVAL | Errno::NAMETOOLONG | Errno::ILSEQ) => Reason::BadName,
            Some(Errno::EXIST) => Reason::NameTaken,
            _ => Reason::Other,
        };
        Self::new(reason, format!("target: {error}"))
    }
}
