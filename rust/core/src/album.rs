use crate::natural::NameKeys;
use crate::snapshot::Snapshot;

/// A folder that directly contains media.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Album {
    pub folder: u32,
    /// Snapshot index of the newest item.
    pub cover: u32,
    pub count: u32,
}

/// All folders with media, by volume and then by folder name.
pub fn albums(snapshot: &Snapshot) -> Vec<Album> {
    let mut albums: Vec<Option<(i64, Album)>> = vec![None; snapshot.folders.len()];
    for (at, &folder) in snapshot.folder.iter().enumerate() {
        let date = snapshot.date_ms(at);
        let cover = at as u32;
        match &mut albums[folder as usize] {
            Some((newest, album)) => {
                album.count += 1;
                if date >= *newest {
                    *newest = date;
                    album.cover = cover;
                }
            }
            empty => {
                let count = 1;
                *empty = Some((
                    date,
                    Album {
                        folder,
                        cover,
                        count,
                    },
                ));
            }
        }
    }
    let mut albums: Vec<Album> = albums.into_iter().flatten().map(|(_, it)| it).collect();
    albums.sort_by_cached_key(|album| {
        let folder = &snapshot.folders[album.folder as usize];
        let mut keys = NameKeys::default();
        keys.push(folder.path.rsplit('/').next().unwrap_or_default());
        (folder.volume, keys.get(0).to_vec(), album.folder)
    });
    albums
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::Meta;
    use crate::snapshot::{NewItem, Volume};
    use crate::testing::{meta, sample};

    #[test]
    fn albums_have_the_newest_item_as_cover() {
        let volume = |name: &str| Volume {
            name: name.to_owned(),
            root: format!("/{name}"),
            version: String::new(),
            generation: 0,
        };
        let item = |volume, id, taken_ms, folder| NewItem {
            volume,
            meta: Meta {
                taken_ms,
                ..meta(id)
            },
            folder,
            name: "a.jpg",
        };
        let day = 1_600_000_000_000;
        let items = vec![
            item(1, 1, day, "Trip 10"),
            item(1, 2, day + 2, "x/trip 2"),
            item(1, 3, day + 1, "x/trip 2"),
            item(0, 1, day, "Z"),
            item(1, 4, day, ""),
        ];
        let snapshot = Snapshot::build(vec![volume("a"), volume("b")], items).unwrap();
        let found: Vec<_> = albums(&snapshot)
            .iter()
            .map(|album| {
                let folder = &snapshot.folders()[album.folder as usize];
                let cover = snapshot.meta(album.cover as usize).id;
                (folder.volume, folder.path.as_str(), cover, album.count)
            })
            .collect();
        assert_eq!(
            found,
            [
                (0, "Z", 1, 1),
                (1, "", 4, 1),
                (1, "x/trip 2", 2, 2),
                (1, "Trip 10", 1, 1),
            ]
        );
    }

    #[test]
    fn every_item_is_counted_once() {
        for count in [0, 1, 5_000] {
            let snapshot = sample(count);
            let total: u32 = albums(&snapshot).iter().map(|album| album.count).sum();
            assert_eq!(total as usize, count);
        }
    }
}
