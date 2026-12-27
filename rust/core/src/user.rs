//! What the user decided about media: favorites, pinned albums and hidden albums. Unlike the index,
//! this cannot be built again, so there is a second copy, and a damaged file is set aside instead of
//! replaced.
//!
//! Marks follow a moved file or folder in two steps. The new place is marked before anything moves,
//! and the old place keeps its mark until the index knows about the move. So nothing is lost if the
//! process ends in between, and what is on screen stays marked.
//!
//! Payload: favorites, pinned, hidden. Each is a count u32, then volume and path of every place,
//! with a u16 length in front.

use std::collections::{BTreeSet, HashSet};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, PoisonError};

use crate::bytes::Reader;
use crate::container::{Format, put_len, put_str};
use crate::error::{IndexError, Result};
use crate::snapshot::Snapshot;

const FORMAT: Format = Format {
    magic: *b"ZGUD",
    version: 1,
};

/// A file or folder. The path is relative to the root of the volume, whose name stays the same when
/// a card is mounted elsewhere.
#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct Place {
    pub volume: String,
    pub path: String,
}

impl Place {
    pub fn new(volume: impl Into<String>, path: impl Into<String>) -> Self {
        Self {
            volume: volume.into(),
            path: path.into(),
        }
    }

    /// Where this is after the folder `old` became `new`. `None` if it is not affected.
    fn after_rename(&self, volume: &str, old: &str, new: &str) -> Option<Self> {
        if self.volume != volume {
            return None;
        }
        let rest = self.path.strip_prefix(old)?;
        (rest.is_empty() || rest.starts_with('/'))
            .then(|| Self::new(volume, format!("{new}{rest}")))
    }
}

/// Places that do not exist are kept, because their card may only be unplugged.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct UserData {
    favorites: BTreeSet<Place>,
    /// In the order in which they were pinned.
    pinned: Vec<Place>,
    hidden: BTreeSet<Place>,
}

impl UserData {
    pub fn pinned(&self) -> &[Place] {
        &self.pinned
    }

    pub fn hidden(&self) -> impl ExactSizeIterator<Item = &Place> {
        self.hidden.iter()
    }

    pub fn set_favorites(&mut self, places: impl IntoIterator<Item = Place>, on: bool) {
        for place in places {
            if on {
                self.favorites.insert(place);
            } else {
                self.favorites.remove(&place);
            }
        }
    }

    pub fn set_pinned(&mut self, folder: Place, on: bool) {
        if !on {
            self.pinned.retain(|pinned| *pinned != folder);
        } else if !self.pinned.contains(&folder) {
            self.pinned.push(folder);
        }
    }

    /// Hides the media directly in `folder` from the library, not those in folders inside of it.
    pub fn set_hidden(&mut self, folder: Place, on: bool) {
        if on {
            self.hidden.insert(folder);
        } else {
            self.hidden.remove(&folder);
        }
    }

    /// Marks the new place of a file as well.
    pub fn file_moves(&mut self, from: &Place, to: Place) {
        if self.favorites.contains(from) {
            self.favorites.insert(to);
        }
    }

    /// Leaves the mark only at the new place of a file.
    pub fn file_moved(&mut self, from: &Place, to: Place) {
        if self.favorites.remove(from) {
            self.favorites.insert(to);
        }
    }

    /// Marks the new places of a folder and of everything inside of it as well. There must not be a
    /// folder at `new` yet.
    pub fn folder_moves(&mut self, volume: &str, old: &str, new: &str) {
        self.forget_folder(volume, new);
        let follow = |place: &Place| place.after_rename(volume, old, new);
        let favorites: Vec<_> = self.favorites.iter().filter_map(follow).collect();
        self.favorites.extend(favorites);
        let hidden: Vec<_> = self.hidden.iter().filter_map(follow).collect();
        self.hidden.extend(hidden);
        self.pinned = self
            .pinned
            .iter()
            .flat_map(|place| [Some(place.clone()), follow(place)])
            .flatten()
            .collect();
    }

    /// Removes all marks of a folder that does not exist.
    pub fn forget_folder(&mut self, volume: &str, folder: &str) {
        let stays = |place: &Place| place.after_rename(volume, folder, "").is_none();
        self.favorites.retain(stays);
        self.hidden.retain(stays);
        self.pinned.retain(stays);
    }

    /// Leaves the marks only at the new places of a folder and of everything inside of it.
    pub fn folder_moved(&mut self, volume: &str, old: &str, new: &str) {
        let follow = |place: &Place| {
            place
                .after_rename(volume, old, new)
                .unwrap_or_else(|| place.clone())
        };
        self.favorites = self.favorites.iter().map(follow).collect();
        self.hidden = self.hidden.iter().map(follow).collect();
        let mut seen = HashSet::new();
        self.pinned = self
            .pinned
            .iter()
            .map(follow)
            .filter(|place| seen.insert(place.clone()))
            .collect();
    }

    /// Hidden folders, as positions in the folders of `snapshot`.
    pub(crate) fn hidden_in(&self, snapshot: &Snapshot) -> HashSet<u32> {
        self.hidden
            .iter()
            .filter_map(|place| snapshot.find_folder(&place.volume, &place.path))
            .collect()
    }

    /// Whether each item of `snapshot` is a favorite. Empty if none is.
    pub(crate) fn favorites_in(&self, snapshot: &Snapshot) -> Vec<bool> {
        let mut names = HashSet::new();
        let mut folders = HashSet::new();
        for place in &self.favorites {
            let (folder, name) = place.path.rsplit_once('/').unwrap_or(("", &place.path));
            if let Some(folder) = snapshot.find_folder(&place.volume, folder) {
                folders.insert(folder);
                names.insert((folder, name));
            }
        }
        if names.is_empty() {
            return Vec::new();
        }
        snapshot
            .folder
            .iter()
            .enumerate()
            .map(|(index, folder)| {
                folders.contains(folder) && names.contains(&(*folder, snapshot.name(index)))
            })
            .collect()
    }

    fn encode(&self) -> Result<Vec<u8>> {
        let mut out = Vec::new();
        put_places(&mut out, self.favorites.iter())?;
        put_places(&mut out, self.pinned.iter())?;
        put_places(&mut out, self.hidden.iter())?;
        Ok(out)
    }

    fn decode(payload: &[u8]) -> Option<Self> {
        let mut reader = Reader::new(payload);
        let data = Self {
            favorites: places(&mut reader)?.into_iter().collect(),
            pinned: places(&mut reader)?,
            hidden: places(&mut reader)?.into_iter().collect(),
        };
        reader.is_empty().then_some(data)
    }
}

fn put_places<'a>(
    out: &mut Vec<u8>,
    places: impl ExactSizeIterator<Item = &'a Place>,
) -> Result<()> {
    put_len(out, places.len())?;
    for place in places {
        put_str(out, &place.volume)?;
        put_str(out, &place.path)?;
    }
    Ok(())
}

fn places(reader: &mut Reader) -> Option<Vec<Place>> {
    let count = reader.u32()?;
    (0..count)
        .map(|_| Some(Place::new(reader.str()?, reader.str()?)))
        .collect()
}

/// Keeps [`UserData`] in a file. A change counts only once it is saved.
#[derive(Debug)]
pub struct UserStore {
    path: PathBuf,
    current: Mutex<Arc<UserData>>,
}

impl UserStore {
    /// Fails if the file cannot be read right now or comes from a newer version of the app. Starting
    /// empty would then lose its content with the next change.
    pub fn open(path: PathBuf) -> Result<Self> {
        let data = match read(&path) {
            Err(IndexError::Corrupt(_)) => {
                set_aside(&path)?;
                from_backup(&path)?
            }
            data => match data? {
                Some(data) => data,
                None => from_backup(&path)?,
            },
        };
        Ok(Self {
            path,
            current: Mutex::new(Arc::new(data)),
        })
    }

    pub fn current(&self) -> Arc<UserData> {
        Arc::clone(&self.current.lock().unwrap_or_else(PoisonError::into_inner))
    }

    /// Returns whether anything is different now.
    pub fn change(&self, edit: impl FnOnce(&mut UserData)) -> Result<bool> {
        let mut current = self.current.lock().unwrap_or_else(PoisonError::into_inner);
        let mut data = UserData::clone(&current);
        edit(&mut data);
        if data == **current {
            return Ok(false);
        }
        let payload = data.encode()?;
        FORMAT.save(&self.path, &payload)?;
        // Only needed if the file is damaged later, so the change counts without it.
        let _ = FORMAT.save(&backup(&self.path), &payload);
        *current = Arc::new(data);
        Ok(true)
    }
}

/// `None` if there is no file.
fn read(path: &Path) -> Result<Option<UserData>> {
    let Some(file) = Format::read(path)? else {
        return Ok(None);
    };
    UserData::decode(FORMAT.payload(&file)?)
        .ok_or(IndexError::Corrupt("user data"))
        .map(Some)
}

/// Not `with_extension("tmp")`, which is where [`Format::save`] writes.
fn backup(path: &Path) -> PathBuf {
    path.with_extension("backup")
}

/// Empty if there is none. Fails like [`UserStore::open`], because the next change replaces it.
fn from_backup(path: &Path) -> Result<UserData> {
    match read(&backup(path)) {
        Err(IndexError::Corrupt(_)) => Ok(UserData::default()),
        data => Ok(data?.unwrap_or_default()),
    }
}

fn set_aside(path: &Path) -> Result<()> {
    let io = |source| IndexError::Io {
        op: "set aside user data",
        source,
    };
    for number in 1.. {
        let free = path.with_extension(format!("damaged-{number}"));
        if !free.try_exists().map_err(io)? {
            return fs::rename(path, free).map_err(io);
        }
    }
    unreachable!("a free number is always found")
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::snapshot::{NewItem, Volume};
    use crate::testing::meta;
    use crate::{Filter, Query, SortBy, TimeZone, View};

    fn place(path: &str) -> Place {
        Place::new("a", path)
    }

    fn temp(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("zg-user-{name}-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn favorites(data: &UserData) -> Vec<&str> {
        data.favorites
            .iter()
            .map(|place| place.path.as_str())
            .collect()
    }

    #[test]
    fn changes_survive_a_restart() {
        let dir = temp("restart");
        let file = dir.join("user.zgu");
        let store = UserStore::open(file.clone()).unwrap();
        assert!(
            store
                .change(|data| {
                    data.set_favorites([place("x/ä.jpg"), place("b.jpg")], true);
                    data.set_pinned(place("z"), true);
                    data.set_pinned(place("x"), true);
                    data.set_pinned(place("z"), true);
                    data.set_hidden(place("x"), true);
                })
                .unwrap()
        );
        assert!(
            !store
                .change(|data| data.set_pinned(place("x"), true))
                .unwrap()
        );

        let again = UserStore::open(file).unwrap().current();
        assert_eq!(again, store.current());
        assert_eq!(favorites(&again), ["b.jpg", "x/ä.jpg"]);
        assert_eq!(again.pinned(), [place("z"), place("x")]);
        assert_eq!(again.hidden().collect::<Vec<_>>(), [&place("x")]);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn damaged_files_are_set_aside() {
        let dir = temp("damaged");
        let file = dir.join("user.zgu");
        let mut longer = UserData::default().encode().unwrap();
        longer.push(0);
        let damaged = [
            b"nonsense".to_vec(),
            FORMAT.file(&longer),
            FORMAT.file(&[255; 4]),
        ];
        for content in &damaged {
            fs::write(&file, content).unwrap();
            let store = UserStore::open(file.clone()).unwrap();
            assert_eq!(*store.current(), UserData::default());
            assert!(!file.exists());
        }
        for (at, content) in damaged.iter().enumerate() {
            let kept = file.with_extension(format!("damaged-{}", at + 1));
            assert_eq!(fs::read(kept).unwrap(), *content);
        }
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn a_backup_replaces_a_damaged_or_missing_file() {
        let dir = temp("backup");
        let file = dir.join("user.zgu");
        let store = UserStore::open(file.clone()).unwrap();
        store
            .change(|data| data.set_pinned(place("x"), true))
            .unwrap();
        let mut content = fs::read(&file).unwrap();
        *content.last_mut().unwrap() ^= 1;
        fs::write(&file, content).unwrap();
        for _ in 0..2 {
            let again = UserStore::open(file.clone()).unwrap();
            assert_eq!(*again.current(), *store.current());
            assert!(!file.exists());
        }
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn files_of_a_newer_version_are_left_alone() {
        let dir = temp("newer");
        let file = dir.join("user.zgu");
        let newer = Format {
            version: 2,
            ..FORMAT
        };
        fs::write(&file, newer.file(&[])).unwrap();
        assert!(UserStore::open(file.clone()).is_err());
        assert_eq!(fs::read(&file).unwrap(), newer.file(&[]));
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn a_change_that_cannot_be_saved_does_not_count() {
        let dir = temp("unsaved");
        let store = UserStore::open(dir.join("user.zgu")).unwrap();
        fs::remove_dir_all(&dir).unwrap();
        assert!(
            store
                .change(|data| data.set_pinned(place("x"), true))
                .is_err()
        );
        assert_eq!(*store.current(), UserData::default());
    }

    #[test]
    fn an_unreadable_file_is_not_replaced() {
        let dir = temp("unreadable");
        let file = dir.join("user.zgu");
        fs::create_dir(&file).unwrap();
        assert!(UserStore::open(file.clone()).is_err());
        assert!(file.is_dir());
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn favorites_follow_moved_files() {
        let mut data = UserData::default();
        let (old, new) = (place("x/a.jpg"), Place::new("card", "a.jpg"));
        data.set_favorites([old.clone()], true);
        for (from, to) in [(&old, &new), (&place("x/b.jpg"), &place("y/b.jpg"))] {
            data.file_moves(from, to.clone());
            data.file_moves(from, to.clone());
        }
        assert_eq!(favorites(&data), ["x/a.jpg", "a.jpg"]);

        // Marked by the user in the meantime.
        data.set_favorites([place("y/b.jpg")], true);
        data.file_moved(&place("x/b.jpg"), place("y/b.jpg"));
        for _ in 0..2 {
            data.file_moved(&old, new.clone());
            assert_eq!(favorites(&data), ["y/b.jpg", "a.jpg"]);
        }
        data.file_moved(&new, new.clone());
        assert_eq!(favorites(&data), ["y/b.jpg", "a.jpg"]);
    }

    #[test]
    fn everything_follows_a_renamed_folder() {
        let mut data = UserData::default();
        let other = Place::new("card", "x/a.jpg");
        data.set_favorites(
            [
                place("x/a.jpg"),
                place("x/in/b.jpg"),
                place("xy/c.jpg"),
                other.clone(),
            ],
            true,
        );
        for folder in ["x", "x/in", "xy", "new"] {
            data.set_pinned(place(folder), true);
            data.set_hidden(place(folder), true);
        }
        let before = data.clone();
        data.folder_moves("a", "x", "new");
        assert_eq!(
            favorites(&data),
            [
                "new/a.jpg",
                "new/in/b.jpg",
                "x/a.jpg",
                "x/in/b.jpg",
                "xy/c.jpg",
                "x/a.jpg"
            ]
        );
        let pinned: Vec<_> = data.pinned().iter().map(|place| &*place.path).collect();
        assert_eq!(pinned, ["x", "new", "x/in", "new/in", "xy"]);
        assert_eq!(data.hidden().len(), 5);

        let mut failed = data.clone();
        failed.forget_folder("a", "new");
        assert_eq!(failed.favorites, before.favorites);
        assert_eq!(failed.pinned(), [place("x"), place("x/in"), place("xy")]);

        data.folder_moved("a", "x", "new");
        assert_eq!(
            favorites(&data),
            ["new/a.jpg", "new/in/b.jpg", "xy/c.jpg", "x/a.jpg"]
        );
        assert!(data.favorites.contains(&other));
        assert_eq!(data.pinned(), [place("new"), place("new/in"), place("xy")]);
        assert_eq!(data.hidden().len(), 3);
    }

    #[test]
    fn views_know_favorites_and_hidden_folders() {
        let item = |id, folder, name| NewItem {
            volume: 0,
            meta: meta(id),
            folder,
            name,
        };
        let snapshot = Arc::new(
            Snapshot::build(
                vec![Volume {
                    name: "a".into(),
                    root: "/a".into(),
                    version: String::new(),
                    generation: 0,
                }],
                vec![
                    item(1, "x", "a.jpg"),
                    item(2, "x", "b.jpg"),
                    item(3, "y", "a.jpg"),
                    item(4, "", "a.jpg"),
                ],
            )
            .unwrap(),
        );
        let mut data = UserData::default();
        data.set_favorites([place("gone/a.jpg")], true);
        data.set_favorites(snapshot.places("a", &[1, 4, 99]), true);
        assert_eq!(snapshot.places("other", &[1]), []);
        data.set_hidden(place("y"), true);

        let zone = TimeZone::new(Vec::new()).unwrap();
        let ids = |filter, folder| {
            let query = Query {
                sort_by: SortBy::Name,
                descending: false,
                filter,
                folder,
                search: Vec::new(),
            };
            let view = View::new(Arc::clone(&snapshot), query, &zone, &data);
            let mut ids: Vec<_> = view
                .order()
                .iter()
                .map(|&index| (snapshot.id[index as usize], view.is_favorite(index)))
                .collect();
            ids.sort_unstable();
            ids
        };
        assert_eq!(ids(Filter::All, None), [(1, true), (2, false), (4, true)]);
        assert_eq!(ids(Filter::Favorites, None), [(1, true), (4, true)]);
        let hidden = snapshot.find_folder("a", "y");
        assert_eq!(ids(Filter::All, hidden), [(3, false)]);
        assert_eq!(ids(Filter::Favorites, hidden), []);
    }
}
