//! `index.zgi`, a cache of the last snapshot. It can always be rebuilt from MediaStore.
//!
//! Any change to the layout must increase the version in `FORMAT`.

use std::path::Path;

use crate::bytes::Reader;
use crate::container::{Format, put_len, put_str};
use crate::error::{IndexError, Result};
use crate::model::Kind;
use crate::snapshot::{Folder, Snapshot, Volume};

const FORMAT: Format = Format {
    magic: *b"ZGIX",
    version: 1,
};
/// Bytes per item: seven wide columns, flags, kind, folder and name end.
const ITEM_LEN: usize = 8 * 4 + 4 * 3 + 2 + 1 + 4 + 4;

pub fn save(snapshot: &Snapshot, path: &Path) -> Result<()> {
    FORMAT.save(path, &encode(snapshot)?)
}

/// Returns `None` if there is no index file yet.
pub fn load(path: &Path) -> Result<Option<Snapshot>> {
    Format::read(path)?.map(|data| decode(&data)).transpose()
}

fn encode(snapshot: &Snapshot) -> Result<Vec<u8>> {
    let mut out = Vec::with_capacity(snapshot.len() * ITEM_LEN + snapshot.names.len() + 64 * 1024);
    put_len(&mut out, snapshot.volumes.len())?;
    for volume in &snapshot.volumes {
        put_str(&mut out, &volume.name)?;
        put_str(&mut out, &volume.root)?;
        put_str(&mut out, &volume.version)?;
        out.extend(volume.generation.to_le_bytes());
    }
    put_len(&mut out, snapshot.folders.len())?;
    for folder in &snapshot.folders {
        out.extend(folder.volume.to_le_bytes());
        put_str(&mut out, &folder.path)?;
    }
    put_len(&mut out, snapshot.len())?;
    put_len(&mut out, snapshot.names.len())?;
    out.extend(snapshot.id.iter().flat_map(|v| v.to_le_bytes()));
    out.extend(snapshot.taken_ms.iter().flat_map(|v| v.to_le_bytes()));
    out.extend(snapshot.modified_s.iter().flat_map(|v| v.to_le_bytes()));
    out.extend(snapshot.size.iter().flat_map(|v| v.to_le_bytes()));
    out.extend(snapshot.duration_ms.iter().flat_map(|v| v.to_le_bytes()));
    out.extend(snapshot.width.iter().flat_map(|v| v.to_le_bytes()));
    out.extend(snapshot.height.iter().flat_map(|v| v.to_le_bytes()));
    out.extend(snapshot.flags.iter().flat_map(|v| v.to_le_bytes()));
    out.extend(snapshot.kind.iter().map(|v| *v as u8));
    out.extend(snapshot.folder.iter().flat_map(|v| v.to_le_bytes()));
    out.extend(
        snapshot
            .name_offsets
            .iter()
            .skip(1)
            .flat_map(|v| v.to_le_bytes()),
    );
    out.extend(snapshot.names.as_bytes());
    Ok(out)
}

fn decode(data: &[u8]) -> Result<Snapshot> {
    read_payload(FORMAT.payload(data)?).ok_or(IndexError::Corrupt("inconsistent data"))
}

/// The checksum catches damage, but every bound is still verified so that no file content can
/// cause a panic or a huge allocation.
fn read_payload(payload: &[u8]) -> Option<Snapshot> {
    let mut reader = Reader::new(payload);

    let mut volumes: Vec<Volume> = Vec::new();
    for _ in 0..reader.u32()? {
        volumes.push(Volume {
            name: reader.str()?.to_owned(),
            root: reader.str()?.to_owned(),
            version: reader.str()?.to_owned(),
            generation: reader.i64()?,
        });
    }
    let mut folders: Vec<Folder> = Vec::new();
    for _ in 0..reader.u32()? {
        folders.push(Folder {
            volume: reader.u16()?,
            path: reader.str()?.to_owned(),
        });
    }

    let count = reader.u32()? as usize;
    let names_len = reader.u32()? as usize;
    let mut columns = Reader::new(reader.take(count.checked_mul(ITEM_LEN)?)?);
    let names = std::str::from_utf8(reader.take(names_len)?).ok()?;
    if !reader.is_empty() {
        return None;
    }

    let id = column(columns.take(count * 8)?, i64::from_le_bytes);
    let taken_ms = column(columns.take(count * 8)?, i64::from_le_bytes);
    let modified_s = column(columns.take(count * 8)?, i64::from_le_bytes);
    let size = column(columns.take(count * 8)?, u64::from_le_bytes);
    let duration_ms = column(columns.take(count * 4)?, u32::from_le_bytes);
    let width = column(columns.take(count * 4)?, u32::from_le_bytes);
    let height = column(columns.take(count * 4)?, u32::from_le_bytes);
    let flags = column(columns.take(count * 2)?, u16::from_le_bytes);
    let kind: Vec<Kind> = columns
        .take(count)?
        .iter()
        .map(|&kind| Kind::from_u8(kind))
        .collect::<Option<_>>()?;
    let folder: Vec<u32> = column(columns.take(count * 4)?, u32::from_le_bytes);
    let mut name_offsets = Vec::with_capacity(count + 1);
    name_offsets.push(0);
    name_offsets.extend(column(columns.take(count * 4)?, u32::from_le_bytes));

    let volumes_ok = volumes.is_sorted_by(|a, b| a.name < b.name);
    let folders_ok = folders.is_sorted_by(|a, b| (a.volume, &a.path) < (b.volume, &b.path))
        && folders
            .iter()
            .all(|folder| usize::from(folder.volume) < volumes.len());
    let names_ok = name_offsets.is_sorted()
        && name_offsets.last().copied()? as usize == names.len()
        && name_offsets
            .iter()
            .all(|&offset| names.is_char_boundary(offset as usize));
    if !(volumes_ok && folders_ok && names_ok) {
        return None;
    }
    let mut last = None;
    for (&folder, &id) in folder.iter().zip(&id) {
        let key = Some((folders.get(folder as usize)?.volume, id));
        if key <= last {
            return None;
        }
        last = key;
    }

    Some(Snapshot {
        volumes,
        folders,
        id,
        taken_ms,
        modified_s,
        size,
        duration_ms,
        width,
        height,
        flags,
        kind,
        folder,
        name_offsets,
        names: names.to_owned(),
    })
}

fn column<const N: usize, T>(data: &[u8], read: fn([u8; N]) -> T) -> Vec<T> {
    let (chunks, _) = data.as_chunks::<N>();
    chunks.iter().map(|chunk| read(*chunk)).collect()
}

#[cfg(test)]
mod tests {
    use std::fs;

    use super::*;
    use crate::testing::{Random, sample};

    fn bytes(snapshot: &Snapshot) -> Vec<u8> {
        FORMAT.file(&encode(snapshot).unwrap())
    }

    #[test]
    fn round_trip() {
        for count in [0, 1, 1000, 100_000] {
            let snapshot = sample(count);
            let loaded = decode(&bytes(&snapshot)).unwrap();
            assert!(loaded.same_media(&snapshot));
            assert_eq!(loaded.volumes, snapshot.volumes);
        }
    }

    #[test]
    fn truncated_files_are_rejected() {
        let data = bytes(&sample(20));
        for len in 0..data.len() {
            assert!(decode(&data[..len]).is_err(), "accepted {len} bytes");
        }
    }

    #[test]
    fn every_flipped_byte_is_rejected() {
        let data = bytes(&sample(20));
        for at in 0..data.len() {
            let mut damaged = data.clone();
            damaged[at] ^= 0x40;
            assert!(decode(&damaged).is_err(), "accepted damage at {at}");
        }
    }

    #[test]
    fn damage_with_valid_checksum_never_panics() {
        let payload = encode(&sample(50)).unwrap();
        let mut random = Random::new(7);
        for _ in 0..20_000 {
            let mut damaged = payload.clone();
            for _ in 0..=random.below(3) {
                let at = random.below(damaged.len());
                damaged[at] = random.next() as u8;
            }
            if let Ok(snapshot) = decode(&FORMAT.file(&damaged)) {
                for index in 0..snapshot.len() {
                    snapshot.path(index);
                }
            }
        }
    }

    #[test]
    fn unknown_version_is_reported() {
        let mut data = bytes(&sample(1));
        data[4] = 99;
        assert!(matches!(
            decode(&data),
            Err(IndexError::UnsupportedVersion(99))
        ));
    }

    #[test]
    fn saved_file_replaces_the_old_one() {
        let dir = std::env::temp_dir().join(format!("zg-format-{}", std::process::id()));
        fs::create_dir_all(&dir).unwrap();
        let path = dir.join("index.zgi");
        assert!(load(&path).unwrap().is_none());
        save(&sample(3), &path).unwrap();
        save(&sample(5), &path).unwrap();
        assert_eq!(load(&path).unwrap().unwrap().len(), 5);
        assert_eq!(fs::read_dir(&dir).unwrap().count(), 1);
        fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn a_failed_save_keeps_the_old_file() {
        let dir = std::env::temp_dir().join(format!("zg-failed-save-{}", std::process::id()));
        let path = dir.join("index.zgi");
        fs::create_dir_all(dir.join("index.tmp")).unwrap();
        fs::write(&path, bytes(&sample(3))).unwrap();
        assert!(save(&sample(5), &path).is_err());
        assert_eq!(load(&path).unwrap().unwrap().len(), 3);
        fs::remove_dir_all(&dir).unwrap();
    }
}
