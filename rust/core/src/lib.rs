#![forbid(unsafe_code)]

mod album;
mod batch;
mod bytes;
mod checksum;
mod container;
mod error;
mod format;
mod library;
mod model;
mod natural;
pub mod ops;
mod scan;
mod search;
mod snapshot;
mod sync;
#[doc(hidden)]
pub mod testing;
mod user;
mod view;
pub mod wire;

pub use album::{Album, albums};
pub use error::{IndexError, Result};
pub use library::{Library, Published};
pub use model::{Kind, Meta, NO_DATE};
pub use search::{Term, read_terms};
pub use snapshot::{Folder, Snapshot, Volume};
pub use sync::{Existing, Stamp, Sync, missing_ids, path_hash, stale_ids};
pub use user::{Place, UserData, UserStore};
pub use view::{Filter, Query, Row, Section, SortBy, TimeZone, View};

/// Version of the native core, shown in the app and checked by the CI smoke test.
pub fn version() -> &'static str {
    env!("CARGO_PKG_VERSION")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn version_is_semver() {
        let parts: Vec<_> = version().split('.').map(str::parse::<u32>).collect();
        assert_eq!(parts.len(), 3);
        assert!(parts.iter().all(|part| part.is_ok()));
    }
}
