use std::path::PathBuf;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use crate::error::Result;
use crate::format;
use crate::snapshot::Snapshot;
use crate::sync::Sync;

/// The current snapshot together with its cache file.
pub struct Library {
    path: PathBuf,
    current: Mutex<Published>,
    /// Snapshot last written to disk. Held during writes so that they never overlap.
    saved: Mutex<Option<Arc<Snapshot>>>,
}

#[derive(Clone)]
pub struct Published {
    /// Increases whenever the media changes.
    pub generation: u64,
    pub snapshot: Arc<Snapshot>,
}

impl Library {
    /// Loads the cached index. An unreadable cache is treated as empty and rebuilt by the next
    /// sync, so this never fails.
    pub fn open(path: PathBuf) -> Self {
        let cached = format::load(&path).ok().flatten().map(Arc::new);
        Self {
            path,
            current: Mutex::new(Published {
                generation: 0,
                snapshot: cached.clone().unwrap_or_default(),
            }),
            saved: Mutex::new(cached),
        }
    }

    pub fn current(&self) -> Published {
        lock(&self.current).clone()
    }

    /// Applies a sync and returns the generation, which is unchanged if no media changed.
    pub fn commit(&self, sync: Sync, drop_missing: bool) -> Result<u64> {
        let mut current = lock(&self.current);
        let next = sync.apply(&current.snapshot, drop_missing)?;
        if !next.same_media(&current.snapshot) {
            current.generation += 1;
        } else if next.volumes() == current.snapshot.volumes() {
            // Nothing to publish or to write.
            return Ok(current.generation);
        }
        current.snapshot = Arc::new(next);
        Ok(current.generation)
    }

    /// Writes the index to disk unless it is already there.
    pub fn save(&self) -> Result<()> {
        let mut saved = lock(&self.saved);
        let snapshot = self.current().snapshot;
        if !saved
            .as_ref()
            .is_some_and(|last| Arc::ptr_eq(last, &snapshot))
        {
            format::save(&snapshot, &self.path)?;
            *saved = Some(snapshot);
        }
        Ok(())
    }
}

/// Values are replaced as a whole, so a panic elsewhere cannot leave them half-written.
fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::batch::encode;
    use crate::sync::Existing;
    use crate::testing::meta;
    use std::fs;

    fn scan(name: &str, generation: i64) -> Sync {
        let mut sync = Sync::default();
        let at = sync.volume("a", "/a");
        sync.add(at, &encode(&meta(1), name)).unwrap();
        sync.finish(at, Existing::Replace, "v1", generation)
            .unwrap();
        sync
    }

    #[test]
    fn commits_are_published_and_survive_a_restart() {
        let dir = std::env::temp_dir().join(format!("zg-library-{}", std::process::id()));
        fs::create_dir_all(&dir).unwrap();
        let path = dir.join("index.zgi");

        let library = Library::open(path.clone());
        assert!(library.current().snapshot.is_empty());
        assert_eq!(library.commit(scan("1.jpg", 1), true).unwrap(), 1);
        let first = library.current().snapshot;
        assert_eq!(library.commit(scan("1.jpg", 1), true).unwrap(), 1);
        assert!(Arc::ptr_eq(&library.current().snapshot, &first));
        assert_eq!(library.commit(scan("1.jpg", 2), true).unwrap(), 1);
        assert_eq!(
            library.current().snapshot.volume("a").unwrap().generation,
            2
        );
        assert_eq!(library.commit(scan("2.jpg", 3), true).unwrap(), 2);
        library.save().unwrap();

        let reopened = Library::open(path.clone()).current().snapshot;
        assert_eq!(reopened.path(0), "/a/2.jpg");
        assert_eq!(reopened.volume("a").unwrap().generation, 3);

        fs::write(&path, b"garbage").unwrap();
        assert!(Library::open(path).current().snapshot.is_empty());
        fs::remove_dir_all(&dir).unwrap();
    }
}
