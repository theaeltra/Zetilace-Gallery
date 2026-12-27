//! Jobs from Kotlin and outcomes for Kotlin. Little-endian, without padding.
//!
//! Job: action u8 (0 copy, 1 move), atomic rename u8, count u32, then for each item conflict u8
//! (0 keep both, 1 skip, 2 replace), source and target path, each with a u16 length in front.
//!
//! Outcomes: count u32, then for each item status u8 (0 done, 1 skipped, 2 copied only, 3 failed),
//! reason u8, final path and technical message, each with a u16 length in front.

use std::ffi::OsStr;
use std::os::unix::ffi::OsStrExt;
use std::path::{Path, PathBuf};

use super::{Action, Conflict, Item, Job, Outcome};
use crate::bytes::Reader;

/// `None` if the data does not describe a job completely.
pub fn read_job(data: &[u8]) -> Option<Job> {
    let mut reader = Reader::new(data);
    let action = match reader.u8()? {
        0 => Action::Copy,
        1 => Action::Move,
        _ => return None,
    };
    let atomic_rename = reader.u8()? != 0;
    let mut items = Vec::new();
    for _ in 0..reader.u32()? {
        let conflict = match reader.u8()? {
            0 => Conflict::KeepBoth,
            1 => Conflict::Skip,
            2 => Conflict::Replace,
            _ => return None,
        };
        items.push(Item {
            conflict,
            source: absolute(reader.short()?)?,
            target: absolute(reader.short()?)?,
        });
    }
    reader.is_empty().then_some(Job {
        action,
        items,
        atomic_rename,
    })
}

fn absolute(path: &[u8]) -> Option<PathBuf> {
    let path = PathBuf::from(OsStr::from_bytes(path));
    path.is_absolute().then_some(path)
}

pub fn write_outcomes(outcomes: &[Outcome]) -> Vec<u8> {
    let mut out = Vec::with_capacity(4 + outcomes.len() * 96);
    out.extend((outcomes.len() as u32).to_le_bytes());
    for outcome in outcomes {
        let (status, path, failure) = match outcome {
            Outcome::Done(path) => (0, path.as_path(), None),
            Outcome::Skipped => (1, Path::new(""), None),
            Outcome::CopiedOnly(path, failure) => (2, path.as_path(), Some(failure)),
            Outcome::Failed(failure) => (3, Path::new(""), Some(failure)),
        };
        out.push(status);
        out.push(failure.map_or(0, |failure| failure.reason as u8));
        put(&mut out, path.as_os_str().as_bytes());
        put(
            &mut out,
            failure.map_or("", |failure| &failure.message).as_bytes(),
        );
    }
    out
}

fn put(out: &mut Vec<u8>, value: &[u8]) {
    // Paths are limited to 4096 bytes by the system, and messages are short.
    let value = &value[..value.len().min(u16::MAX.into())];
    out.extend((value.len() as u16).to_le_bytes());
    out.extend(value);
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::ops::{Failure, Reason};

    fn hex(data: &[u8]) -> String {
        data.iter().map(|byte| format!("{byte:02x}")).collect()
    }

    /// The same bytes are checked by `FileJobTest` in Kotlin.
    const JOB: &[u8] = b"\x01\x01\x01\0\0\0\x02\x05\0/a/\xc3\xa9\x04\0/b/c";

    #[test]
    fn jobs_are_read() {
        let job = read_job(JOB).unwrap();
        assert_eq!(job.action, Action::Move);
        assert!(job.atomic_rename);
        assert_eq!(
            job.items,
            [Item {
                source: "/a/é".into(),
                target: "/b/c".into(),
                conflict: Conflict::Replace,
            }]
        );
    }

    #[test]
    fn incomplete_jobs_are_rejected() {
        for len in 0..JOB.len() {
            assert_eq!(read_job(&JOB[..len]), None);
        }
        assert_eq!(read_job(&[JOB, b"x"].concat()), None);
        assert_eq!(read_job(b"\0\0\x01\0\0\0\0\x01\0a\x02\0/b"), None);
    }

    #[test]
    fn outcomes_are_written() {
        let failure = |reason| Failure::new(reason, "m");
        let outcomes = [
            Outcome::Done("/é".into()),
            Outcome::Skipped,
            Outcome::CopiedOnly("/b".into(), failure(Reason::SourceChanged)),
            Outcome::Failed(failure(Reason::NoSpace)),
        ];
        assert_eq!(
            hex(&write_outcomes(&outcomes)),
            "04000000000003002fc3a900000100000000000203\
             02002f6201006d0307000001006d"
        );
    }
}
