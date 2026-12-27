//! Compact forms of a [`View`] for Kotlin. The reader is `LibraryView.kt`; both sides are
//! covered by tests with the same example.
//!
//! Item record, little-endian:
//!
//! | offset | field |
//! | --- | --- |
//! | 0 | `id: i64` |
//! | 8 | `modified_s: i64` |
//! | 16 | index in the snapshot: `u32` |
//! | 20 | `duration_ms: u32` |
//! | 24 | `folder: u32` |
//! | 28 | `volume: u16` |
//! | 30 | `kind: u8` |
//! | 31 | rotation in quarter turns, plus 4 for favorites: `u8` |

use crate::album::albums;
use crate::bytes::Reader;
use crate::error::{IndexError, Result};
use crate::snapshot::Snapshot;
use crate::user::Place;
use crate::view::{Row, View};

pub const ITEM_LEN: usize = 32;
/// Day value of a section that is not grouped by date.
pub const NO_DAY: i64 = i64::MIN;
const HEADER_ROW: i64 = 1 << 62;
const FAVORITE: u8 = 4;

fn write_item(snapshot: &Snapshot, index: u32, record: &mut [u8; ITEM_LEN]) {
    let at = index as usize;
    let folder = snapshot.folder[at];
    let volume = snapshot.folders[folder as usize].volume;
    record[0..8].copy_from_slice(&snapshot.id[at].to_le_bytes());
    record[8..16].copy_from_slice(&snapshot.modified_s[at].to_le_bytes());
    record[16..20].copy_from_slice(&index.to_le_bytes());
    record[20..24].copy_from_slice(&snapshot.duration_ms[at].to_le_bytes());
    record[24..28].copy_from_slice(&folder.to_le_bytes());
    record[28..30].copy_from_slice(&volume.to_le_bytes());
    record[30] = snapshot.kind[at] as u8;
    record[31] = (snapshot.flags[at] & 3) as u8;
}

/// Volume count u16, then name and root of each volume. Album count u32, then for each album the
/// item record of its cover, item count u32 and folder path. Texts have a u16 length in front.
pub fn write_albums(snapshot: &Snapshot) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend((snapshot.volumes.len() as u16).to_le_bytes());
    for volume in &snapshot.volumes {
        put(&mut out, &volume.name);
        put(&mut out, &volume.root);
    }
    let albums = albums(snapshot);
    out.extend((albums.len() as u32).to_le_bytes());
    for album in albums {
        let mut cover = [0; ITEM_LEN];
        write_item(snapshot, album.cover, &mut cover);
        out.extend(cover);
        out.extend(album.count.to_le_bytes());
        put(&mut out, &snapshot.folders[album.folder as usize].path);
    }
    out
}

/// Absolute path of each item with a u16 length in front. The path of unknown items is empty.
pub fn write_paths(snapshot: &Snapshot, volume: &str, ids: &[i64]) -> Vec<u8> {
    let volume = snapshot.volumes.iter().position(|it| it.name == volume);
    let mut out = Vec::new();
    for &id in ids {
        let at = volume.and_then(|volume| snapshot.find(volume as u16, id));
        put(&mut out, &at.map_or(String::new(), |at| snapshot.path(at)));
    }
    out
}

/// Count u32, then volume and path of each place with a u16 length in front.
pub fn write_places<'a>(places: impl ExactSizeIterator<Item = &'a Place>) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend((places.len() as u32).to_le_bytes());
    for place in places {
        put(&mut out, &place.volume);
        put(&mut out, &place.path);
    }
    out
}

/// The opposite of [`write_places`]. `None` if the data is damaged.
pub fn read_places(data: &[u8]) -> Option<Vec<Place>> {
    let mut reader = Reader::new(data);
    let count = reader.u32()?;
    let places = (0..count)
        .map(|_| Some(Place::new(reader.str()?, reader.str()?)))
        .collect::<Option<_>>()?;
    reader.is_empty().then_some(places)
}

/// Paths come with a u16 length from Kotlin, but gain the root of their volume. A path too long
/// to be passed on is of no use to the file system either.
fn put(out: &mut Vec<u8>, text: &str) {
    let text = if text.len() > u16::MAX.into() {
        ""
    } else {
        text
    };
    out.extend((text.len() as u16).to_le_bytes());
    out.extend(text.as_bytes());
}

impl View {
    /// Writes all items in display order. `out` must hold `ITEM_LEN` bytes per item.
    pub fn write_items(&self, out: &mut [u8]) -> Result<()> {
        let (records, _) = out.as_chunks_mut::<ITEM_LEN>();
        if records.len() < self.order().len() {
            return Err(IndexError::BadBatch("item buffer is too small"));
        }
        for (record, &index) in records.iter_mut().zip(self.order()) {
            write_item(self.snapshot(), index, record);
            if self.is_favorite(index) {
                record[31] |= FAVORITE;
            }
        }
        Ok(())
    }

    /// One value per row: `HEADER_ROW | section`, or `count << 32 | start`.
    pub fn packed_rows(&self, columns: u8) -> Vec<i64> {
        self.rows(columns)
            .into_iter()
            .map(|row| match row {
                Row::Header { section } => HEADER_ROW | i64::from(section),
                Row::Items { start, count } => i64::from(count) << 32 | i64::from(start),
            })
            .collect()
    }

    /// Two values per section: the day or `NO_DAY`, then `count << 32 | start`.
    pub fn packed_sections(&self) -> Vec<i64> {
        self.sections()
            .iter()
            .flat_map(|section| {
                let day = section.day.map_or(NO_DAY, i64::from);
                [
                    day,
                    i64::from(section.count) << 32 | i64::from(section.start),
                ]
            })
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::testing::{meta, single};
    use crate::view::{Filter, Query, SortBy, TimeZone};
    use crate::{Kind, Meta, Place, UserData};

    /// The same bytes are read by the Kotlin side, see `LibraryViewTest`.
    #[test]
    fn layout_matches_kotlin() {
        let item = Meta {
            duration_ms: 1500,
            flags: 3,
            kind: Kind::Video,
            ..meta(0x0102_0304)
        };
        let query = Query {
            sort_by: SortBy::Taken,
            descending: true,
            filter: Filter::All,
            folder: None,
            search: Vec::new(),
        };
        let zone = TimeZone::new(Vec::new()).unwrap();
        let mut user = UserData::default();
        user.set_favorites([Place::new("a", "x/a.mp4")], true);
        let view = View::new(single(item, "x", "a.mp4"), query, &zone, &user);

        let mut out = [0; ITEM_LEN];
        view.write_items(&mut out).unwrap();
        let hex: String = out.iter().map(|byte| format!("{byte:02x}")).collect();
        assert_eq!(
            hex,
            "040302010000000000f153650000000000000000dc05000000000000 00000107".replace(' ', "")
        );
        assert_eq!(view.packed_rows(4), [1 << 62, 1 << 32]);
        assert_eq!(view.packed_sections(), [19_675, 1 << 32]);
        assert!(view.write_items(&mut out[1..]).is_err());
    }

    /// The same bytes are read and written by the Kotlin side, see `UserPlacesTest`.
    #[test]
    fn places_match_kotlin() {
        let places = vec![Place::new("a", "x/é"), Place::new("b", "")];
        let bytes = write_places(places.iter());
        let hex: String = bytes.iter().map(|byte| format!("{byte:02x}")).collect();
        assert_eq!(
            hex,
            "02000000010061 0400782fc3a9 010062 0000".replace(' ', "")
        );
        assert_eq!(read_places(&bytes), Some(places));
        assert_eq!(read_places(&bytes[1..]), None);
        assert_eq!(read_places(&[&bytes[..], &[0]].concat()), None);
    }

    /// The same bytes are read by the Kotlin side, see `AlbumListTest`.
    #[test]
    fn albums_match_kotlin() {
        let snapshot = single(meta(5), "x/é", "a.jpg");
        let hex: String = write_albums(&snapshot)
            .iter()
            .map(|byte| format!("{byte:02x}"))
            .collect();
        let cover = "050000000000000000f1536500000000 00000000000000000000000000000000";
        let expected = format!("0100 010061 02002f61 01000000 {cover} 01000000 0400782fc3a9");
        assert_eq!(hex, expected.replace(' ', ""));
    }

    #[test]
    fn unknown_items_have_no_path() {
        let snapshot = single(meta(5), "x", "a.jpg");
        assert_eq!(
            write_paths(&snapshot, "a", &[5, 6]),
            b"\x0a\0/a/x/a.jpg\0\0"
        );
        assert_eq!(write_paths(&snapshot, "b", &[5]), [0, 0]);
    }
}
