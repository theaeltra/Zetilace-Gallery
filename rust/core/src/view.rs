use std::sync::Arc;

use crate::error::{IndexError, Result};
use crate::model::Kind;
use crate::natural::NameKeys;
use crate::search::{Search, Term};
use crate::snapshot::Snapshot;
use crate::user::UserData;

const DAY_MS: i64 = 86_400_000;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum SortBy {
    Taken,
    Modified,
    Name,
    Size,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Filter {
    All,
    Photos,
    Videos,
    Favorites,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Query {
    pub sort_by: SortBy,
    pub descending: bool,
    pub filter: Filter,
    /// Index of the only folder to show, or `None` for all that are not hidden. Unknown folders are
    /// empty.
    pub folder: Option<u32>,
    /// Only items that match all of them.
    pub search: Vec<Term>,
}

/// UTC offsets of the device time zone: `(from_utc_ms, offset_ms)`, sorted by time.
pub struct TimeZone(Vec<(i64, i64)>);

impl TimeZone {
    pub fn new(offsets: Vec<(i64, i64)>) -> Result<Self> {
        let valid = |&(_, offset): &(i64, i64)| (-DAY_MS..=DAY_MS).contains(&offset);
        if !offsets.is_sorted_by_key(|(from, _)| *from) || !offsets.iter().all(valid) {
            return Err(IndexError::BadBatch("invalid time zone"));
        }
        Ok(Self(offsets))
    }

    /// Days since 1970-01-01 in local time.
    pub(crate) fn local_day(&self, ms: i64) -> i32 {
        let after = self.0.partition_point(|(from, _)| *from <= ms);
        let offset = match after.checked_sub(1) {
            Some(at) => self.0[at].1,
            None => self.0.first().map_or(0, |(_, offset)| *offset),
        };
        let day = ms.saturating_add(offset).div_euclid(DAY_MS);
        day.clamp(i32::MIN.into(), i32::MAX.into()) as i32
    }
}

/// Consecutive items of the same day.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Section {
    /// Days since 1970-01-01, or `None` if the order is not by date.
    pub day: Option<i32>,
    pub start: u32,
    pub count: u32,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Row {
    Header { section: u32 },
    Items { start: u32, count: u8 },
}

/// A sorted, filtered and grouped list of items from one snapshot.
pub struct View {
    snapshot: Arc<Snapshot>,
    order: Vec<u32>,
    sections: Vec<Section>,
    /// By snapshot index. Empty if there are none.
    favorites: Vec<bool>,
}

impl View {
    pub fn new(snapshot: Arc<Snapshot>, query: Query, zone: &TimeZone, user: &UserData) -> Self {
        let hidden = user.hidden_in(&snapshot);
        let favorites = user.favorites_in(&snapshot);
        let is_favorite = |at: u32| favorites.get(at as usize).copied().unwrap_or(false);
        let mut search = Search::new(&snapshot, zone, &query.search);
        let mut order: Vec<u32> = (0..snapshot.len() as u32)
            .filter(|&at| match query.folder {
                Some(folder) => snapshot.folder[at as usize] == folder,
                None => !hidden.contains(&snapshot.folder[at as usize]),
            })
            .filter(|&at| {
                let kind = snapshot.kind[at as usize];
                match query.filter {
                    Filter::All => true,
                    Filter::Photos => kind != Kind::Video,
                    Filter::Videos => kind == Kind::Video,
                    Filter::Favorites => is_favorite(at),
                }
            })
            .filter(|&at| search.matches(at))
            .collect();

        // Snapshots are ordered by id, so the index is a stable second key.
        let date = |at: u32| match query.sort_by {
            SortBy::Modified => snapshot.modified_s[at as usize].saturating_mul(1000),
            _ => snapshot.date_ms(at as usize),
        };
        match query.sort_by {
            SortBy::Taken | SortBy::Modified => sort_by_key(&mut order, date),
            SortBy::Size => sort_by_key(&mut order, |at| snapshot.size[at as usize]),
            SortBy::Name => sort_by_name(&mut order, &snapshot),
        }
        if query.descending {
            order.reverse();
        }

        let sections = match query.sort_by {
            SortBy::Taken | SortBy::Modified => {
                let days = order.iter().map(|&at| zone.local_day(date(at)));
                group_by_day(days, query.descending)
            }
            _ if order.is_empty() => Vec::new(),
            _ => vec![Section {
                day: None,
                start: 0,
                count: order.len() as u32,
            }],
        };
        Self {
            snapshot,
            order,
            sections,
            favorites,
        }
    }

    pub fn is_favorite(&self, index: u32) -> bool {
        self.favorites.get(index as usize).copied().unwrap_or(false)
    }

    pub fn snapshot(&self) -> &Arc<Snapshot> {
        &self.snapshot
    }

    /// Snapshot indices in display order.
    pub fn order(&self) -> &[u32] {
        &self.order
    }

    pub fn sections(&self) -> &[Section] {
        &self.sections
    }

    /// Grid rows for a number of columns.
    pub fn rows(&self, columns: u8) -> Vec<Row> {
        let columns = columns.max(1);
        let mut rows =
            Vec::with_capacity(self.order.len() / usize::from(columns) + 2 * self.sections.len());
        for (at, section) in self.sections.iter().enumerate() {
            if section.day.is_some() {
                rows.push(Row::Header { section: at as u32 });
            }
            let end = section.start + section.count;
            let mut start = section.start;
            while start < end {
                let count = (end - start).min(columns.into()) as u8;
                rows.push(Row::Items { start, count });
                start += u32::from(count);
            }
        }
        rows
    }
}

fn sort_by_key<K: Ord + Copy>(order: &mut [u32], key: impl Fn(u32) -> K) {
    let mut keyed: Vec<(K, u32)> = order.iter().map(|&at| (key(at), at)).collect();
    keyed.sort_unstable();
    for (slot, (_, at)) in order.iter_mut().zip(keyed) {
        *slot = at;
    }
}

fn sort_by_name(order: &mut [u32], snapshot: &Snapshot) {
    let mut keys = NameKeys::default();
    for &at in order.iter() {
        keys.push(snapshot.name(at as usize));
    }
    // Comparing the first bytes as one integer avoids most reads of the full key.
    let prefix = |key: &[u8]| {
        let mut bytes = [0; 16];
        let len = key.len().min(16);
        bytes[..len].copy_from_slice(&key[..len]);
        u128::from_be_bytes(bytes)
    };
    let mut keyed: Vec<(u128, u32, u32)> = order
        .iter()
        .enumerate()
        .map(|(slot, &at)| (prefix(keys.get(slot)), slot as u32, at))
        .collect();
    keyed.sort_unstable_by(|a, b| {
        a.0.cmp(&b.0)
            .then_with(|| keys.get(a.1 as usize).cmp(keys.get(b.1 as usize)))
            .then(a.2.cmp(&b.2))
    });
    for (slot, (.., at)) in order.iter_mut().zip(keyed) {
        *slot = at;
    }
}

/// Each day appears once, even where clocks went back past midnight.
fn group_by_day(days: impl Iterator<Item = i32>, descending: bool) -> Vec<Section> {
    let mut sections: Vec<Section> = Vec::new();
    for (at, mut day) in days.enumerate() {
        if let Some(last) = sections.last().and_then(|section| section.day) {
            day = if descending {
                day.min(last)
            } else {
                day.max(last)
            };
        }
        match sections.last_mut() {
            Some(last) if last.day == Some(day) => last.count += 1,
            _ => sections.push(Section {
                day: Some(day),
                start: at as u32,
                count: 1,
            }),
        }
    }
    sections
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::Folder;
    use crate::model::Meta;
    use crate::snapshot::{NewItem, Volume};
    use crate::testing::{Random, meta, sample};

    const NEWEST: Query = Query {
        sort_by: SortBy::Taken,
        descending: true,
        filter: Filter::All,
        folder: None,
        search: Vec::new(),
    };

    fn utc() -> TimeZone {
        TimeZone::new(Vec::new()).unwrap()
    }

    fn snapshot(items: Vec<(Meta, &str)>) -> Arc<Snapshot> {
        let volume = Volume {
            name: "a".to_owned(),
            root: "/a".to_owned(),
            version: String::new(),
            generation: 0,
        };
        let items = items
            .into_iter()
            .map(|(meta, name)| NewItem {
                volume: 0,
                meta,
                folder: "",
                name,
            })
            .collect();
        Arc::new(Snapshot::build(vec![volume], items).unwrap())
    }

    fn check_rows(view: &View, columns: u8) {
        let mut next = 0;
        let mut headers = 0;
        for row in view.rows(columns) {
            match row {
                Row::Header { section } => {
                    assert_eq!(section, headers);
                    assert_eq!(view.sections()[section as usize].start, next);
                    headers += 1;
                }
                Row::Items { start, count } => {
                    assert_eq!(start, next);
                    assert!((1..=columns).contains(&count));
                    next += u32::from(count);
                }
            }
        }
        assert_eq!(next as usize, view.order().len());
    }

    #[test]
    fn rows_cover_every_item_once() {
        for count in [0, 1, 7, 3000, 100_000] {
            let snapshot = Arc::new(sample(count));
            for sort_by in [SortBy::Taken, SortBy::Modified, SortBy::Name, SortBy::Size] {
                let query = Query { sort_by, ..NEWEST };
                let view = View::new(snapshot.clone(), query, &utc(), &UserData::default());
                for columns in [0, 1, 3, 7] {
                    check_rows(&view, columns.max(1));
                    assert_eq!(view.rows(columns), view.rows(columns.max(1)));
                }
                let mut seen = view.order().to_vec();
                seen.sort_unstable();
                assert!(seen.into_iter().eq(0..count as u32));
            }
        }
    }

    #[test]
    fn equal_dates_are_ordered_by_id() {
        let snapshot = snapshot(vec![(meta(3), "a"), (meta(1), "b"), (meta(2), "c")]);
        let view = View::new(snapshot.clone(), NEWEST, &utc(), &UserData::default());
        assert_eq!(view.order(), [2, 1, 0]);
        let oldest = Query {
            descending: false,
            ..NEWEST
        };
        assert_eq!(
            View::new(snapshot, oldest, &utc(), &UserData::default()).order(),
            [0, 1, 2]
        );
        assert_eq!(view.sections().len(), 1);
    }

    #[test]
    fn days_follow_the_offset_valid_at_that_time() {
        let hour = 3_600_000;
        // Offset changes from +1 to +2 hours at ms 1000 days.
        let change = 1000 * DAY_MS;
        let zone = TimeZone::new(vec![(i64::MIN, hour), (change, 2 * hour)]).unwrap();
        assert_eq!(zone.local_day(500 * DAY_MS + 22 * hour), 500);
        assert_eq!(zone.local_day(500 * DAY_MS + 23 * hour), 501);
        assert_eq!(zone.local_day(2000 * DAY_MS + 22 * hour), 2001);
        assert_eq!(zone.local_day(-1 - hour), -1);
        assert!(TimeZone::new(vec![(5, 0), (1, 0)]).is_err());
        assert!(TimeZone::new(vec![(0, DAY_MS + 1)]).is_err());
    }

    #[test]
    fn filters_by_kind() {
        let kind = |id, kind| (Meta { kind, ..meta(id) }, "x");
        let snapshot = snapshot(vec![
            kind(1, Kind::Photo),
            kind(2, Kind::Video),
            kind(3, Kind::Animation),
        ]);
        let order = |filter| {
            let query = Query {
                filter,
                descending: false,
                ..NEWEST
            };
            View::new(snapshot.clone(), query, &utc(), &UserData::default())
                .order()
                .to_vec()
        };
        assert_eq!(order(Filter::All), [0, 1, 2]);
        assert_eq!(order(Filter::Photos), [0, 2]);
        assert_eq!(order(Filter::Videos), [1]);
    }

    #[test]
    fn a_folder_shows_only_its_items() {
        let snapshot = Arc::new(sample(500));
        for folder in 0..snapshot.folders().len() as u32 {
            let query = Query {
                folder: Some(folder),
                ..NEWEST
            };
            let mut order = View::new(snapshot.clone(), query, &utc(), &UserData::default())
                .order()
                .to_vec();
            order.sort_unstable();
            let expected = (0..500).filter(|&at| snapshot.folder[at as usize] == folder);
            assert!(order.into_iter().eq(expected));
            let Folder { volume, path } = &snapshot.folders()[folder as usize];
            let volume = &snapshot.volumes()[*volume as usize].name;
            assert_eq!(snapshot.find_folder(volume, path), Some(folder));
        }
        assert_eq!(snapshot.find_folder("external_primary", "DCIM"), None);
        let query = Query {
            folder: Some(u32::MAX),
            ..NEWEST
        };
        assert!(
            View::new(snapshot, query, &utc(), &UserData::default())
                .order()
                .is_empty()
        );
    }

    #[test]
    fn names_sort_naturally_without_headers() {
        let snapshot = snapshot(vec![
            (meta(1), "IMG_10.jpg"),
            (meta(2), "img_2.jpg"),
            (meta(3), "IMG_0123456789_0123456789_2.jpg"),
            (meta(4), "IMG_0123456789_0123456789_10.jpg"),
        ]);
        let query = Query {
            sort_by: SortBy::Name,
            descending: false,
            ..NEWEST
        };
        let view = View::new(snapshot, query, &utc(), &UserData::default());
        assert_eq!(view.order(), [1, 0, 2, 3]);
        assert!(
            !view
                .rows(3)
                .iter()
                .any(|row| matches!(row, Row::Header { .. }))
        );
    }

    #[test]
    fn a_day_appears_once_when_clocks_go_back_past_midnight() {
        let hour = 3_600_000;
        let zone = TimeZone::new(vec![(i64::MIN, 0), (20_000 * DAY_MS, -hour)]).unwrap();
        let midnight = 20_000 * DAY_MS;
        let at = |id, taken_ms| Meta {
            taken_ms,
            ..meta(id)
        };
        // Local days 19999, 19999, 19999 and 20000. Then the same with a day that repeats.
        let late = TimeZone::new(vec![(i64::MIN, hour), (midnight, -hour)]).unwrap();
        let items = vec![
            (at(1, midnight - 2 * hour), "1"),
            (at(2, midnight - hour / 2), "2"),
            (at(3, midnight + hour / 2), "3"),
            (at(4, midnight + 2 * hour), "4"),
        ];
        for zone in [zone, late] {
            for descending in [true, false] {
                let query = Query {
                    descending,
                    ..NEWEST
                };
                let view = View::new(snapshot(items.clone()), query, &zone, &UserData::default());
                let days: Vec<_> = view.sections().iter().map(|s| s.day).collect();
                let mut unique = days.clone();
                unique.dedup();
                unique.sort();
                unique.dedup();
                assert_eq!(days.len(), unique.len());
                assert_eq!(view.sections().iter().map(|s| s.count).sum::<u32>(), 4);
            }
        }
    }

    #[test]
    fn extreme_offsets_are_rejected() {
        assert!(TimeZone::new(vec![(0, i64::MIN)]).is_err());
        assert!(TimeZone::new(vec![(0, DAY_MS + 1)]).is_err());
    }

    #[test]
    fn random_names_match_a_plain_sort() {
        let mut random = Random::new(3);
        let names: Vec<String> = (0..2000)
            .map(|_| {
                let prefix = ["", "Screenshot_app_", "Screenshot_app_name_"][random.below(3)];
                let letter = ["a", "B", "\u{e9}", "_"][random.below(4)];
                format!("{prefix}{letter}{}", random.below(300))
            })
            .collect();
        let mut keys = NameKeys::default();
        names.iter().for_each(|name| keys.push(name));
        let mut expected: Vec<u32> = (0..names.len() as u32).collect();
        expected.sort_by_key(|&at| (keys.get(at as usize), at));

        let items = names.iter().enumerate();
        let items = items.map(|(at, name)| (meta(at as i64), name.as_str()));
        let query = Query {
            sort_by: SortBy::Name,
            descending: false,
            ..NEWEST
        };
        let view = View::new(
            snapshot(items.collect()),
            query,
            &utc(),
            &UserData::default(),
        );
        assert_eq!(view.order(), expected);
    }
}
