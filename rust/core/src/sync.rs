use std::collections::HashMap;
use std::path::Path;

use crate::batch::Batch;
use crate::error::{IndexError, Result};
use crate::scan::scan;
use crate::snapshot::{NewItem, Snapshot, Volume};

/// What happens to the items already known for a volume.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Existing {
    /// Keep all of them. Used for partial results.
    Keep,
    /// Keep only the listed ids. Used for changes made after generation `since`.
    Retain { ids: Vec<i64>, since: i64 },
    /// Drop all of them. Used for a full scan.
    Replace,
}

/// Changes to a set of volumes, applied to the index in one step.
#[derive(Default)]
pub struct Sync {
    volumes: Vec<VolumeSync>,
}

struct VolumeSync {
    name: String,
    root: String,
    batch: Batch,
    existing: Existing,
    /// New `(version, generation)` once the volume was read completely.
    position: Option<(String, i64)>,
}

impl Sync {
    /// Registers a volume. Its known items are kept until `finish` says otherwise.
    pub fn volume(&mut self, name: &str, root: &str) -> usize {
        let root = root.trim_end_matches('/');
        if let Some(at) = self.volumes.iter().position(|volume| volume.name == name) {
            self.volumes[at].root = root.to_owned();
            return at;
        }
        self.volumes.push(VolumeSync {
            name: name.to_owned(),
            root: root.to_owned(),
            batch: Batch::default(),
            existing: Existing::Keep,
            position: None,
        });
        self.volumes.len() - 1
    }

    /// Adds new or changed items, encoded as described in `batch`.
    pub fn add(&mut self, volume: usize, records: &[u8]) -> Result<usize> {
        self.get(volume)?.batch.extend(records)
    }

    /// Adds all media found in the folders of a volume, for volumes that MediaStore does not know.
    pub fn scan(&mut self, volume: usize) -> Result<()> {
        let volume = self.get(volume)?;
        let batch = &mut volume.batch;
        scan(Path::new(&volume.root), |meta, path| batch.push(meta, path)).map_err(|source| {
            IndexError::Io {
                op: "scan storage",
                source,
            }
        })
    }

    /// Marks a volume as completely read.
    pub fn finish(
        &mut self,
        volume: usize,
        existing: Existing,
        version: &str,
        generation: i64,
    ) -> Result<()> {
        let volume = self.get(volume)?;
        volume.existing = existing;
        volume.position = Some((version.to_owned(), generation));
        Ok(())
    }

    fn get(&mut self, volume: usize) -> Result<&mut VolumeSync> {
        self.volumes
            .get_mut(volume)
            .ok_or(IndexError::BadBatch("unknown volume"))
    }

    /// Applies the changes. Volumes that were not registered are unmounted: their items are
    /// dropped when `drop_missing` is set and kept otherwise.
    pub(crate) fn apply(mut self, base: &Snapshot, drop_missing: bool) -> Result<Snapshot> {
        for sync in &mut self.volumes {
            if let Existing::Retain { ids, since } = &mut sync.existing {
                // Another sync got in between, so these changes alone would leave gaps.
                if base
                    .volume(&sync.name)
                    .is_none_or(|known| known.generation != *since)
                {
                    return Err(IndexError::Outdated);
                }
                ids.sort_unstable();
            }
        }
        if drop_missing && self.volumes.is_empty() {
            return Err(IndexError::BadBatch("no volumes"));
        }

        let mut volumes: Vec<Volume> = Vec::new();
        for sync in &self.volumes {
            let (version, generation) = match (&sync.position, base.volume(&sync.name)) {
                (Some((version, generation)), _) => (version.clone(), *generation),
                (None, Some(known)) => (known.version.clone(), known.generation),
                (None, None) => (String::new(), 0),
            };
            volumes.push(Volume {
                name: sync.name.clone(),
                root: sync.root.clone(),
                version,
                generation,
            });
        }
        if !drop_missing {
            for known in &base.volumes {
                if !self.volumes.iter().any(|sync| sync.name == known.name) {
                    volumes.push(known.clone());
                }
            }
        }
        volumes.sort_by(|a, b| a.name.cmp(&b.name));
        if volumes.len() > usize::from(u16::MAX) {
            return Err(IndexError::TooMany("volumes"));
        }
        let numbers: HashMap<String, u16> = volumes
            .iter()
            .enumerate()
            .map(|(at, volume)| (volume.name.clone(), at as u16))
            .collect();

        let mut items: Vec<NewItem<'_>> = Vec::with_capacity(base.len());
        for (at, known) in base.volumes.iter().enumerate() {
            let Some(&number) = numbers.get(&known.name) else {
                continue;
            };
            let existing = self
                .volumes
                .iter()
                .find(|sync| sync.name == known.name)
                .map_or(&Existing::Keep, |sync| &sync.existing);
            for index in base.volume_range(at as u16) {
                let keep = match existing {
                    Existing::Keep => true,
                    Existing::Retain { ids, .. } => ids.binary_search(&base.id[index]).is_ok(),
                    Existing::Replace => false,
                };
                if keep {
                    items.push(NewItem {
                        volume: number,
                        meta: base.meta(index),
                        folder: &base.folder_of(index).path,
                        name: base.name(index),
                    });
                }
            }
        }
        // Pushed after the known items, so changed items replace them.
        for sync in &self.volumes {
            let volume = numbers[&sync.name];
            for (meta, folder, name) in sync.batch.iter() {
                // Read before the id list was taken, then deleted.
                if let Existing::Retain { ids, .. } = &sync.existing
                    && ids.binary_search(&meta.id).is_err()
                {
                    continue;
                }
                items.push(NewItem {
                    volume,
                    meta: *meta,
                    folder,
                    name,
                });
            }
        }
        Snapshot::build(volumes, items)
    }
}

/// What is needed to notice that an item in MediaStore changed.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Stamp {
    pub id: i64,
    pub modified_s: i64,
    pub size: u64,
    /// See [`path_hash`]. Moving a file changes neither its date nor its size.
    pub path_hash: i32,
}

/// Same value as `String.hashCode()` of the absolute path in Kotlin.
pub fn path_hash(path: &str) -> i32 {
    path.encode_utf16().fold(0, |hash: i32, unit| {
        hash.wrapping_mul(31).wrapping_add(i32::from(unit))
    })
}

/// Ids that are not in the index.
pub fn missing_ids(snapshot: &Snapshot, volume: &str, current: &[i64]) -> Vec<i64> {
    let number = snapshot.volumes.iter().position(|v| v.name == volume);
    let is_known = |id| number.is_some_and(|number| snapshot.find(number as u16, id).is_some());
    current
        .iter()
        .copied()
        .filter(|&id| !is_known(id))
        .collect()
}

/// Ids that are missing from the index or differ from it.
pub fn stale_ids(snapshot: &Snapshot, volume: &str, current: &[Stamp]) -> Vec<i64> {
    let number = snapshot.volumes.iter().position(|v| v.name == volume);
    current
        .iter()
        .filter(|stamp| {
            let known = number.and_then(|number| snapshot.find(number as u16, stamp.id));
            known.is_none_or(|at| {
                snapshot.modified_s[at] != stamp.modified_s
                    || snapshot.size[at] != stamp.size
                    || path_hash(&snapshot.path(at)) != stamp.path_hash
            })
        })
        .map(|stamp| stamp.id)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::batch::encode;
    use crate::model::Meta;
    use crate::testing::meta;

    fn records(items: &[(i64, &str)]) -> Vec<u8> {
        items
            .iter()
            .flat_map(|(id, path)| encode(&meta(*id), path))
            .collect()
    }

    fn full(volume: &str, items: &[(i64, &str)]) -> Sync {
        let mut sync = Sync::default();
        let at = sync.volume(volume, &format!("/storage/{volume}/"));
        sync.add(at, &records(items)).unwrap();
        sync.finish(at, Existing::Replace, "v1", 5).unwrap();
        sync
    }

    fn paths(snapshot: &Snapshot) -> Vec<String> {
        (0..snapshot.len()).map(|at| snapshot.path(at)).collect()
    }

    #[test]
    fn full_scan_replaces_the_volume() {
        let base = full("a", &[(1, "x/1.jpg"), (2, "x/2.jpg")])
            .apply(&Snapshot::default(), true)
            .unwrap();
        let next = full("a", &[(2, "y/2.jpg"), (3, "3.jpg")])
            .apply(&base, true)
            .unwrap();
        assert_eq!(paths(&next), ["/storage/a/y/2.jpg", "/storage/a/3.jpg"]);
        assert_eq!(next.folders().len(), 2);
        assert_eq!(next.volume("a").unwrap().generation, 5);
    }

    #[test]
    fn repeating_a_scan_changes_nothing() {
        let items = [(9, "x/9.jpg"), (1, "x/1.jpg"), (4, "z/4.jpg")];
        let base = full("a", &items).apply(&Snapshot::default(), true).unwrap();
        let reversed: Vec<_> = items.into_iter().rev().collect();
        let next = full("a", &reversed).apply(&base, true).unwrap();
        assert!(next.same_media(&base));
    }

    #[test]
    fn partial_results_do_not_mark_the_volume_as_synced() {
        let mut sync = Sync::default();
        let at = sync.volume("a", "/a");
        sync.add(at, &records(&[(7, "7.jpg")])).unwrap();
        let snapshot = sync.apply(&Snapshot::default(), true).unwrap();
        assert_eq!(snapshot.len(), 1);
        assert_eq!(snapshot.volume("a").unwrap().version, "");
    }

    #[test]
    fn incremental_sync_updates_adds_and_removes() {
        let base = full("a", &[(1, "1.jpg"), (2, "2.jpg"), (3, "3.jpg")])
            .apply(&Snapshot::default(), true)
            .unwrap();
        let mut sync = Sync::default();
        let at = sync.volume("a", "/storage/a");
        sync.add(
            at,
            &records(&[(2, "new/2.jpg"), (4, "4.jpg"), (5, "gone.jpg")]),
        )
        .unwrap();
        let ids = vec![4, 2, 1];
        sync.finish(at, Existing::Retain { ids, since: 5 }, "v1", 6)
            .unwrap();
        let next = sync.apply(&base, true).unwrap();
        assert_eq!(
            paths(&next),
            [
                "/storage/a/1.jpg",
                "/storage/a/new/2.jpg",
                "/storage/a/4.jpg"
            ]
        );
    }

    #[test]
    fn the_same_id_on_two_volumes_is_two_items() {
        let base = full("b", &[(1, "b.jpg")])
            .apply(&Snapshot::default(), true)
            .unwrap();
        let next = full("a", &[(1, "a.jpg")]).apply(&base, false).unwrap();
        assert_eq!(paths(&next), ["/storage/a/a.jpg", "/storage/b/b.jpg"]);
        assert_eq!(next.find(0, 1), Some(0));
        assert_eq!(next.find(1, 1), Some(1));
        assert_eq!(next.find(1, 2), None);
        assert_eq!(next.find(5, 1), None);
    }

    #[test]
    fn unmounted_volumes_are_dropped_on_request() {
        let base = full("b", &[(1, "b.jpg")])
            .apply(&Snapshot::default(), true)
            .unwrap();
        let next = full("a", &[(1, "a.jpg")]).apply(&base, true).unwrap();
        assert_eq!(paths(&next), ["/storage/a/a.jpg"]);
    }

    #[test]
    fn a_registered_volume_without_changes_is_kept() {
        let base = full("a", &[(1, "a.jpg")])
            .apply(&Snapshot::default(), true)
            .unwrap();
        let mut sync = Sync::default();
        sync.volume("a", "/storage/a");
        let next = sync.apply(&base, true).unwrap();
        assert!(next.same_media(&base));
        assert_eq!(next.volumes(), base.volumes());
    }

    #[test]
    fn stale_ids_are_new_or_changed() {
        let base = full("a", &[(1, "1.jpg"), (2, "2.jpg"), (3, "3.jpg")])
            .apply(&Snapshot::default(), true)
            .unwrap();
        let Meta {
            modified_s, size, ..
        } = meta(1);
        let stamp = |id: i64, path: &str| Stamp {
            id,
            modified_s,
            size,
            path_hash: path_hash(path),
        };
        let current = [
            stamp(1, "/storage/a/1.jpg"),
            stamp(2, "/storage/a/moved/2.jpg"),
            Stamp {
                size: size + 1,
                ..stamp(3, "/storage/a/3.jpg")
            },
            stamp(4, "/storage/a/4.jpg"),
        ];
        assert_eq!(stale_ids(&base, "a", &current), [2, 3, 4]);
        assert_eq!(stale_ids(&base, "other", &current).len(), 4);
        let touched = Stamp {
            modified_s: modified_s + 1,
            ..current[0]
        };
        assert_eq!(stale_ids(&base, "a", &[touched]), [1]);
    }

    #[test]
    fn missing_ids_are_not_in_the_index() {
        let base = full("a", &[(1, "1.jpg"), (3, "3.jpg")])
            .apply(&Snapshot::default(), true)
            .unwrap();
        assert_eq!(missing_ids(&base, "a", &[3, 2, 1, 4]), [2, 4]);
        assert_eq!(missing_ids(&base, "other", &[1]), [1]);
        assert!(missing_ids(&base, "a", &[]).is_empty());
    }

    /// The Kotlin side checks the same value, see `MediaBatchTest`.
    #[test]
    fn path_hash_matches_kotlin() {
        assert_eq!(path_hash("/storage/a/é😀.jpg"), -1_055_698_834);
    }

    #[test]
    fn changes_need_the_generation_they_were_read_from() {
        let base = full("a", &[(1, "1.jpg")])
            .apply(&Snapshot::default(), true)
            .unwrap();
        let changes = |since| {
            let mut sync = Sync::default();
            let at = sync.volume("a", "/storage/a");
            let ids = vec![1];
            sync.finish(at, Existing::Retain { ids, since }, "v1", 9)
                .unwrap();
            sync
        };
        assert!(changes(5).apply(&base, true).is_ok());
        assert!(matches!(
            changes(4).apply(&base, true),
            Err(IndexError::Outdated)
        ));
        // The volume was removed and is back.
        assert!(matches!(
            changes(5).apply(&Snapshot::default(), true),
            Err(IndexError::Outdated)
        ));
    }

    #[test]
    fn an_empty_sync_cannot_clear_the_library() {
        let base = full("a", &[(1, "1.jpg")])
            .apply(&Snapshot::default(), true)
            .unwrap();
        assert!(Sync::default().apply(&base, true).is_err());
        assert_eq!(Sync::default().apply(&base, false).unwrap().len(), 1);
    }
}
