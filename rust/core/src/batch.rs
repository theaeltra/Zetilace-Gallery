//! Media rows sent by Kotlin.
//!
//! Records are packed back to back, little-endian, without padding:
//!
//! | offset | field |
//! | --- | --- |
//! | 0 | `id: i64` |
//! | 8 | `taken_ms: i64`, `NO_DATE` when unknown |
//! | 16 | `modified_s: i64` |
//! | 24 | `size: u64` |
//! | 32 | `duration_ms: u32` |
//! | 36 | `width: u32` |
//! | 40 | `height: u32` |
//! | 44 | `flags: u16` |
//! | 46 | `kind: u8` |
//! | 47 | reserved |
//! | 48 | `path_len: u16` |
//! | 50 | path relative to the volume root, UTF-8 |

use crate::bytes::Reader;
use crate::error::{IndexError, Result};
use crate::model::{Kind, Meta};

#[derive(Default)]
pub(crate) struct Batch {
    items: Vec<BatchItem>,
    paths: String,
}

struct BatchItem {
    meta: Meta,
    start: usize,
    /// Position of the last `/`, or `start` for files in the volume root.
    split: usize,
    end: usize,
}

impl Batch {
    /// Appends all records, or none of them if the data is malformed.
    pub fn extend(&mut self, data: &[u8]) -> Result<usize> {
        let (items, paths) = (self.items.len(), self.paths.len());
        let result = self.read_all(data);
        if result.is_err() {
            self.items.truncate(items);
            self.paths.truncate(paths);
        }
        result.map(|()| self.items.len() - items)
    }

    fn read_all(&mut self, data: &[u8]) -> Result<()> {
        let mut reader = Reader::new(data);
        while !reader.is_empty() {
            let (meta, path) =
                read_record(&mut reader).ok_or(IndexError::BadBatch("truncated record"))?;
            let meta = meta.ok_or(IndexError::BadBatch("unknown media kind"))?;
            let path = path.trim_start_matches('/');
            // A row without a file name cannot be shown or opened.
            if path.is_empty() || path.ends_with('/') {
                continue;
            }
            self.push(meta, path);
        }
        Ok(())
    }

    /// `path` is relative to the volume root and ends with a file name.
    pub fn push(&mut self, meta: Meta, path: &str) {
        let start = self.paths.len();
        self.paths.push_str(path);
        self.items.push(BatchItem {
            meta,
            start,
            split: start + path.rfind('/').unwrap_or(0),
            end: self.paths.len(),
        });
    }

    /// Yields `(meta, folder, name)`.
    pub fn iter(&self) -> impl Iterator<Item = (&Meta, &str, &str)> {
        self.items.iter().map(|item| {
            let folder = &self.paths[item.start..item.split];
            let name = &self.paths[item.split..item.end];
            (&item.meta, folder, name.trim_start_matches('/'))
        })
    }
}

fn read_record<'a>(reader: &mut Reader<'a>) -> Option<(Option<Meta>, &'a str)> {
    let id = reader.i64()?;
    let taken_ms = reader.i64()?;
    let modified_s = reader.i64()?;
    let size = reader.u64()?;
    let duration_ms = reader.u32()?;
    let width = reader.u32()?;
    let height = reader.u32()?;
    let flags = reader.u16()?;
    let kind = reader.u8()?;
    reader.u8()?;
    let path = reader.str()?;
    let meta = Kind::from_u8(kind).map(|kind| Meta {
        id,
        taken_ms,
        modified_s,
        size,
        duration_ms,
        width,
        height,
        flags,
        kind,
    });
    Some((meta, path))
}

#[cfg(test)]
pub(crate) fn encode(meta: &Meta, path: &str) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend(meta.id.to_le_bytes());
    out.extend(meta.taken_ms.to_le_bytes());
    out.extend(meta.modified_s.to_le_bytes());
    out.extend(meta.size.to_le_bytes());
    out.extend(meta.duration_ms.to_le_bytes());
    out.extend(meta.width.to_le_bytes());
    out.extend(meta.height.to_le_bytes());
    out.extend(meta.flags.to_le_bytes());
    out.push(meta.kind as u8);
    out.push(0);
    out.extend((path.len() as u16).to_le_bytes());
    out.extend(path.as_bytes());
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::NO_DATE;
    use crate::testing::{Random, meta};

    #[test]
    fn splits_folder_and_name() {
        let mut data = Vec::new();
        for path in ["DCIM/Camera/a.jpg", "root.png", "/x/😀.gif", "", "dir/"] {
            data.extend(encode(&meta(1), path));
        }
        let mut batch = Batch::default();
        assert_eq!(batch.extend(&data).unwrap(), 3);
        let places: Vec<_> = batch
            .iter()
            .map(|(_, folder, name)| (folder, name))
            .collect();
        assert_eq!(
            places,
            [("DCIM/Camera", "a.jpg"), ("", "root.png"), ("x", "😀.gif")]
        );
    }

    /// The same bytes are produced by the Kotlin writer, see `MediaBatchTest`.
    #[test]
    fn layout_matches_kotlin() {
        let meta = Meta {
            id: 0x0102_0304_0506_0708,
            taken_ms: NO_DATE,
            modified_s: 1_700_000_000,
            size: 5_000_000_000,
            duration_ms: 1500,
            width: 4000,
            height: 3000,
            flags: 3,
            kind: Kind::Video,
        };
        let hex: String = encode(&meta, "A/é.mp4")
            .iter()
            .map(|byte| format!("{byte:02x}"))
            .collect();
        assert_eq!(
            hex,
            "0807060504030201000000000000008000f1536500000000\
             00f2052a01000000dc050000a00f0000b80b000003000100\
             0800412fc3a92e6d7034"
        );
    }

    #[test]
    fn malformed_data_adds_nothing() {
        let mut batch = Batch::default();
        let record = encode(&meta(1), "a.jpg");
        let two = [record.clone(), record.clone()].concat();
        for len in 1..record.len() {
            assert!(batch.extend(&two[..record.len() + len]).is_err());
        }
        let mut bad_kind = two.clone();
        bad_kind[record.len() + 46] = 9;
        assert!(batch.extend(&bad_kind).is_err());
        assert_eq!(batch.iter().count(), 0);

        let mut random = Random::new(3);
        for _ in 0..5000 {
            let mut damaged = two.clone();
            let at = random.below(damaged.len());
            damaged[at] = random.next() as u8;
            let _ = batch.extend(&damaged);
        }
    }
}
