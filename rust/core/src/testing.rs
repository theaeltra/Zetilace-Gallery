//! Generated data for tests and benchmarks.

use std::sync::Arc;

use crate::model::{Kind, Meta, NO_DATE};
use crate::snapshot::{NewItem, Snapshot, Volume};

pub fn save(snapshot: &Snapshot, path: &std::path::Path) -> crate::Result<()> {
    crate::format::save(snapshot, path)
}

/// Small deterministic generator (xorshift).
pub struct Random(u64);

impl Random {
    pub fn new(seed: u64) -> Self {
        Self(seed.max(1))
    }

    #[allow(clippy::should_implement_trait)]
    pub fn next(&mut self) -> u64 {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        self.0
    }

    pub fn below(&mut self, limit: usize) -> usize {
        (self.next() % limit as u64) as usize
    }
}

pub fn meta(id: i64) -> Meta {
    Meta {
        id,
        taken_ms: NO_DATE,
        modified_s: 1_700_000_000,
        size: 100,
        duration_ms: 0,
        width: 0,
        height: 0,
        flags: 0,
        kind: Kind::Photo,
    }
}

/// A library with one item on a volume mounted at `/a`.
pub fn single(meta: Meta, folder: &str, name: &str) -> Arc<Snapshot> {
    let volume = Volume {
        name: "a".to_owned(),
        root: "/a".to_owned(),
        version: String::new(),
        generation: 0,
    };
    let item = NewItem {
        volume: 0,
        meta,
        folder,
        name,
    };
    Arc::new(Snapshot::build(vec![volume], vec![item]).expect("sample data is valid"))
}

/// A library with `count` items spread over two volumes, 200 folders and about eight years.
pub fn sample(count: usize) -> Snapshot {
    let mut random = Random::new(42);
    let volume = |name: &str, root: &str| Volume {
        name: name.to_owned(),
        root: root.to_owned(),
        version: "v1".to_owned(),
        generation: 10,
    };
    let volumes = vec![
        volume("1a2b-3c4d", "/storage/1A2B-3C4D"),
        volume("external_primary", "/storage/emulated/0"),
    ];
    let names: Vec<(String, String)> = (0..count)
        .map(|at| {
            (
                format!("DCIM/Folder {}", random.below(100)),
                format!("IMG_{:05}_{at}.jpg", random.below(100_000)),
            )
        })
        .collect();
    let items = names
        .iter()
        .enumerate()
        .map(|(at, (folder, name))| {
            let modified_s = 1_500_000_000 + random.below(250_000_000) as i64;
            NewItem {
                volume: u16::from(random.below(4) > 0),
                meta: Meta {
                    id: at as i64,
                    taken_ms: match random.below(10) {
                        0 => NO_DATE,
                        _ => modified_s * 1000 + random.below(1000) as i64,
                    },
                    modified_s,
                    size: random.below(8_000_000) as u64,
                    duration_ms: 0,
                    width: 4000,
                    height: 3000,
                    flags: 0,
                    kind: match random.below(12) {
                        0 => Kind::Video,
                        1 => Kind::Animation,
                        _ => Kind::Photo,
                    },
                },
                folder,
                name,
            }
        })
        .collect();
    Snapshot::build(volumes, items).expect("sample data is valid")
}
