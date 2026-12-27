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
//! | 31 | rotation in quarter turns: `u8` |

use crate::error::{IndexError, Result};
use crate::view::{Row, View};

pub const ITEM_LEN: usize = 32;
/// Day value of a section that is not grouped by date.
pub const NO_DAY: i64 = i64::MIN;
const HEADER_ROW: i64 = 1 << 62;

impl View {
    /// Writes all items in display order. `out` must hold `ITEM_LEN` bytes per item.
    pub fn write_items(&self, out: &mut [u8]) -> Result<()> {
        let (records, _) = out.as_chunks_mut::<ITEM_LEN>();
        if records.len() < self.order().len() {
            return Err(IndexError::BadBatch("item buffer is too small"));
        }
        let snapshot = self.snapshot();
        for (record, &index) in records.iter_mut().zip(self.order()) {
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
    use crate::{Kind, Meta};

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
        };
        let zone = TimeZone::new(Vec::new()).unwrap();
        let view = View::new(single(item, "x", "a.mp4"), query, &zone);

        let mut out = [0; ITEM_LEN];
        view.write_items(&mut out).unwrap();
        let hex: String = out.iter().map(|byte| format!("{byte:02x}")).collect();
        assert_eq!(
            hex,
            "040302010000000000f153650000000000000000dc05000000000000 00000103".replace(' ', "")
        );
        assert_eq!(view.packed_rows(4), [1 << 62, 1 << 32]);
        assert_eq!(view.packed_sections(), [19_675, 1 << 32]);
        assert!(view.write_items(&mut out[1..]).is_err());
    }
}
