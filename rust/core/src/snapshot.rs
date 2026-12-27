use std::collections::HashMap;

use crate::error::{IndexError, Result};
use crate::model::{self, Kind, Meta};
use crate::user::Place;

/// A storage volume and how far it has been synchronised.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Volume {
    pub name: String,
    pub root: String,
    /// `MediaStore.getVersion` at the last complete sync, empty if there was none.
    pub version: String,
    /// `MediaStore.getGeneration` at the last complete sync.
    pub generation: i64,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Folder {
    pub volume: u16,
    /// Relative to the volume root, without leading or trailing `/`.
    pub path: String,
}

/// Immutable media index, stored as one array per field.
///
/// Items are ordered by `(volume, id)`, folders by `(volume, path)` and volumes by name, so two
/// snapshots with the same media are identical.
pub struct Snapshot {
    pub(crate) volumes: Vec<Volume>,
    pub(crate) folders: Vec<Folder>,
    pub(crate) id: Vec<i64>,
    pub(crate) taken_ms: Vec<i64>,
    pub(crate) modified_s: Vec<i64>,
    pub(crate) size: Vec<u64>,
    pub(crate) duration_ms: Vec<u32>,
    pub(crate) width: Vec<u32>,
    pub(crate) height: Vec<u32>,
    pub(crate) flags: Vec<u16>,
    pub(crate) kind: Vec<Kind>,
    pub(crate) folder: Vec<u32>,
    /// `len + 1` offsets into `names`.
    pub(crate) name_offsets: Vec<u32>,
    pub(crate) names: String,
}

/// One item before it is placed in a snapshot. `volume` indexes the new volume list.
pub(crate) struct NewItem<'a> {
    pub volume: u16,
    pub meta: Meta,
    pub folder: &'a str,
    pub name: &'a str,
}

impl Default for Snapshot {
    fn default() -> Self {
        Self {
            volumes: Vec::new(),
            folders: Vec::new(),
            id: Vec::new(),
            taken_ms: Vec::new(),
            modified_s: Vec::new(),
            size: Vec::new(),
            duration_ms: Vec::new(),
            width: Vec::new(),
            height: Vec::new(),
            flags: Vec::new(),
            kind: Vec::new(),
            folder: Vec::new(),
            name_offsets: vec![0],
            names: String::new(),
        }
    }
}

impl Snapshot {
    pub fn len(&self) -> usize {
        self.id.len()
    }

    pub fn is_empty(&self) -> bool {
        self.id.is_empty()
    }

    pub fn volumes(&self) -> &[Volume] {
        &self.volumes
    }

    pub fn folders(&self) -> &[Folder] {
        &self.folders
    }

    pub fn volume(&self, name: &str) -> Option<&Volume> {
        self.volumes.iter().find(|volume| volume.name == name)
    }

    pub fn meta(&self, index: usize) -> Meta {
        Meta {
            id: self.id[index],
            taken_ms: self.taken_ms[index],
            modified_s: self.modified_s[index],
            size: self.size[index],
            duration_ms: self.duration_ms[index],
            width: self.width[index],
            height: self.height[index],
            flags: self.flags[index],
            kind: self.kind[index],
        }
    }

    pub fn name(&self, index: usize) -> &str {
        let start = self.name_offsets[index] as usize;
        let end = self.name_offsets[index + 1] as usize;
        &self.names[start..end]
    }

    pub fn folder_of(&self, index: usize) -> &Folder {
        &self.folders[self.folder[index] as usize]
    }

    /// Absolute path of an item.
    pub fn path(&self, index: usize) -> String {
        let folder = self.folder_of(index);
        let root = &self.volumes[folder.volume as usize].root;
        let name = self.name(index);
        if folder.path.is_empty() {
            format!("{root}/{name}")
        } else {
            format!("{root}/{}/{name}", folder.path)
        }
    }

    pub fn find(&self, volume: u16, id: i64) -> Option<usize> {
        let range = self.volume_range(volume);
        let start = range.start;
        self.id[range].binary_search(&id).ok().map(|at| start + at)
    }

    /// Where the items with these ids are. Unknown ones are left out.
    pub fn places(&self, volume: &str, ids: &[i64]) -> Vec<Place> {
        let Some(at) = self.volumes.iter().position(|it| it.name == volume) else {
            return Vec::new();
        };
        ids.iter()
            .filter_map(|&id| self.find(at as u16, id))
            .map(|index| {
                let folder = &self.folders[self.folder[index] as usize].path;
                let name = self.name(index);
                let path = if folder.is_empty() {
                    name.to_owned()
                } else {
                    format!("{folder}/{name}")
                };
                Place::new(volume, path)
            })
            .collect()
    }

    /// Index of a folder with media.
    pub fn find_folder(&self, volume: &str, path: &str) -> Option<u32> {
        let volume = self.volumes.iter().position(|it| it.name == volume)? as u16;
        self.folders
            .binary_search_by(|folder| (folder.volume, folder.path.as_str()).cmp(&(volume, path)))
            .ok()
            .map(|at| at as u32)
    }

    /// Items of one volume. They are contiguous and sorted by id.
    pub(crate) fn volume_range(&self, volume: u16) -> std::ops::Range<usize> {
        let of = |folder: &u32| self.folders[*folder as usize].volume;
        let start = self.folder.partition_point(|folder| of(folder) < volume);
        let end = self.folder.partition_point(|folder| of(folder) <= volume);
        start..end
    }

    pub(crate) fn date_ms(&self, index: usize) -> i64 {
        model::date_ms(self.taken_ms[index], self.modified_s[index])
    }

    /// Whether both snapshots hold the same media. Sync positions are ignored.
    pub fn same_media(&self, other: &Self) -> bool {
        let same_place = |(a, b): (&Volume, &Volume)| a.name == b.name && a.root == b.root;
        self.volumes.len() == other.volumes.len()
            && self.volumes.iter().zip(&other.volumes).all(same_place)
            && self.id == other.id
            && self.modified_s == other.modified_s
            && self.taken_ms == other.taken_ms
            && self.size == other.size
            && self.duration_ms == other.duration_ms
            && self.width == other.width
            && self.height == other.height
            && self.flags == other.flags
            && self.kind == other.kind
            && self.folder == other.folder
            && self.name_offsets == other.name_offsets
            && self.names == other.names
            && self.folders == other.folders
    }

    /// Builds a snapshot from volumes sorted by name and items in any order.
    /// The last item wins if a `(volume, id)` pair is repeated.
    pub(crate) fn build(volumes: Vec<Volume>, mut items: Vec<NewItem<'_>>) -> Result<Self> {
        u32::try_from(items.len()).map_err(|_| IndexError::TooMany("items"))?;
        // Stable, so repeated keys stay in insertion order.
        items.sort_by_key(|item| (item.volume, item.meta.id));

        let mut order: Vec<usize> = Vec::with_capacity(items.len());
        for (at, item) in items.iter().enumerate() {
            match order.last_mut() {
                Some(last)
                    if (items[*last].volume, items[*last].meta.id)
                        == (item.volume, item.meta.id) =>
                {
                    *last = at;
                }
                _ => order.push(at),
            }
        }

        let mut folder_ids: HashMap<(u16, &str), u32> = HashMap::new();
        for &at in &order {
            folder_ids.insert((items[at].volume, items[at].folder), 0);
        }
        let mut places: Vec<(u16, &str)> = folder_ids.keys().copied().collect();
        places.sort_unstable();
        for (at, place) in places.iter().enumerate() {
            folder_ids.insert(*place, at as u32);
        }

        let count = order.len();
        let mut out = Self {
            volumes,
            folders: places
                .iter()
                .map(|&(volume, path)| Folder {
                    volume,
                    path: path.to_owned(),
                })
                .collect(),
            ..Self::default()
        };
        out.reserve(count);
        for at in order {
            let item = &items[at];
            out.id.push(item.meta.id);
            out.taken_ms.push(item.meta.taken_ms);
            out.modified_s.push(item.meta.modified_s);
            out.size.push(item.meta.size);
            out.duration_ms.push(item.meta.duration_ms);
            out.width.push(item.meta.width);
            out.height.push(item.meta.height);
            out.flags.push(item.meta.flags);
            out.kind.push(item.meta.kind);
            out.folder.push(folder_ids[&(item.volume, item.folder)]);
            out.names.push_str(item.name);
            let end = u32::try_from(out.names.len()).map_err(|_| IndexError::TooMany("names"))?;
            out.name_offsets.push(end);
        }
        Ok(out)
    }

    fn reserve(&mut self, count: usize) {
        self.id.reserve_exact(count);
        self.taken_ms.reserve_exact(count);
        self.modified_s.reserve_exact(count);
        self.size.reserve_exact(count);
        self.duration_ms.reserve_exact(count);
        self.width.reserve_exact(count);
        self.height.reserve_exact(count);
        self.flags.reserve_exact(count);
        self.kind.reserve_exact(count);
        self.folder.reserve_exact(count);
        self.name_offsets.reserve_exact(count);
    }
}
