//! `cargo run --release --example bench`

use std::sync::Arc;
use std::time::Instant;

use zg_core::testing::sample;
use zg_core::{Filter, Library, Query, SortBy, Term, TimeZone, UserData, View};

fn best_ms<T>(mut work: impl FnMut() -> T) -> f64 {
    let times = (0..10).map(|_| {
        let start = Instant::now();
        std::hint::black_box(work());
        start.elapsed().as_secs_f64() * 1000.0
    });
    times.fold(f64::INFINITY, f64::min)
}

fn main() -> zg_core::Result<()> {
    let dir = std::env::temp_dir().join(format!("zg-bench-{}", std::process::id()));
    std::fs::create_dir_all(&dir).expect("temporary folder");
    let path = dir.join("index.zgi");
    let zone = TimeZone::new(vec![(i64::MIN, 7 * 3_600_000)])?;
    for count in [50_000, 100_000] {
        let snapshot = Arc::new(sample(count));
        zg_core::testing::save(&snapshot, &path)?;
        println!("{count} items");
        println!(
            "  load       {:6.1} ms",
            best_ms(|| Library::open(path.clone()))
        );
        let user = UserData::default();
        let time = |sort_by, search: &[Term]| {
            let query = Query {
                sort_by,
                descending: true,
                filter: Filter::All,
                folder: None,
                search: search.to_vec(),
            };
            best_ms(|| View::new(snapshot.clone(), query.clone(), &zone, &user).rows(4))
        };
        for sort_by in [SortBy::Taken, SortBy::Name, SortBy::Size] {
            println!(
                "  {:10} {:6.1} ms",
                format!("{sort_by:?}"),
                time(sort_by, &[])
            );
        }
        let search = Term {
            text: "1".into(),
            months: 1,
            ..Term::default()
        };
        println!("  Search     {:6.1} ms", time(SortBy::Taken, &[search]));
    }
    std::fs::remove_dir_all(&dir).expect("temporary folder");
    Ok(())
}
