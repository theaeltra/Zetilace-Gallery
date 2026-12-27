//! `index.zgi`, a cache of the last snapshot. It can always be rebuilt from MediaStore.
//!
//! Header: magic, format version, payload length, payload checksum. Everything is little-endian.
//! Any change to the layout must increase `VERSION`.

use std::fs::{self, File};
use std::io::{self, Read, Write};
use std::path::Path;

use crate::bytes::Reader;
use crate::error::{IndexError, Result};
use crate::model::Kind;
use crate::snapshot::{Folder, Snapshot, Volume};

const MAGIC: [u8; 4] = *b"ZGIX";
const VERSION: u32 = 1;
const HEADER_LEN: usize = 24;
/// Bytes per item: seven wide columns, flags, kind, folder and name end.
const ITEM_LEN: usize = 8 * 4 + 4 * 3 + 2 + 1 + 4 + 4;

pub fn save(snapshot: &Snapshot, path: &Path) -> Result<()> {
    let payload = encode(snapshot)?;
    let temp = path.with_extension("tmp");
    let write = || -> io::Result<()> {
        let mut file = File::create(&temp)?;
        file.write_all(&MAGIC)?;
        file.write_all(&VERSION.to_le_bytes())?;
        file.write_all(&(payload.len() as u64).to_le_bytes())?;
        file.write_all(&checksum(&payload).to_le_bytes())?;
        file.write_all(&payload)?;
        file.sync_all()?;
        fs::rename(&temp, path)
    };
    write().map_err(|source| {
        let _ = fs::remove_file(&temp);
        IndexError::Io {
            op: "write index",
            source,
        }
    })
}

/// Returns `None` if there is no index file yet.
pub fn load(path: &Path) -> Result<Option<Snapshot>> {
    let mut data = Vec::new();
    match File::open(path).and_then(|mut file| file.read_to_end(&mut data)) {
        Ok(_) => decode(&data).map(Some),
        Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(None),
        Err(source) => Err(IndexError::Io {
            op: "read index",
            source,
        }),
    }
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
    let truncated = IndexError::Corrupt("truncated header");
    let (header, payload) = data.split_at_checked(HEADER_LEN).ok_or(truncated)?;
    let mut header = Reader::new(header);
    if header.take(MAGIC.len()) != Some(&MAGIC) {
        return Err(IndexError::Corrupt("wrong magic"));
    }
    let version = header.u32().unwrap_or_default();
    if version != VERSION {
        return Err(IndexError::UnsupportedVersion(version));
    }
    if header.u64() != Some(payload.len() as u64) {
        return Err(IndexError::Corrupt("wrong length"));
    }
    if header.u64() != Some(checksum(payload)) {
        return Err(IndexError::Corrupt("wrong checksum"));
    }
    read_payload(payload).ok_or(IndexError::Corrupt("inconsistent data"))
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

fn put_len(out: &mut Vec<u8>, len: usize) -> Result<()> {
    let len = u32::try_from(len).map_err(|_| IndexError::TooMany("entries"))?;
    out.extend(len.to_le_bytes());
    Ok(())
}

fn put_str(out: &mut Vec<u8>, value: &str) -> Result<()> {
    let len = u16::try_from(value.len()).map_err(|_| IndexError::TooMany("path bytes"))?;
    out.extend(len.to_le_bytes());
    out.extend(value.as_bytes());
    Ok(())
}

/// Detects any change inside a single 8-byte word, and practically all others.
fn checksum(data: &[u8]) -> u64 {
    const PRIME: u64 = 0x0000_0100_0000_01b3;
    let mix = |hash: u64, word: u64| (hash ^ word).wrapping_mul(PRIME).rotate_left(29);
    let (words, rest) = data.as_chunks::<8>();
    let mut hash = words.iter().fold(0xcbf2_9ce4_8422_2325, |hash, word| {
        mix(hash, u64::from_le_bytes(*word))
    });
    let mut tail = [0; 8];
    tail[..rest.len()].copy_from_slice(rest);
    hash = mix(hash, u64::from_le_bytes(tail));
    mix(hash, data.len() as u64)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testing::{Random, sample};

    fn bytes(snapshot: &Snapshot) -> Vec<u8> {
        with_header(&encode(snapshot).unwrap())
    }

    fn with_header(payload: &[u8]) -> Vec<u8> {
        let mut out = MAGIC.to_vec();
        out.extend(VERSION.to_le_bytes());
        out.extend((payload.len() as u64).to_le_bytes());
        out.extend(checksum(payload).to_le_bytes());
        out.extend(payload);
        out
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
            if let Ok(snapshot) = decode(&with_header(&damaged)) {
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
