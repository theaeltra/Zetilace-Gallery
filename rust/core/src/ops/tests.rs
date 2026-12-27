use std::cell::{Cell, RefCell};
use std::collections::BTreeMap;
use std::fs::{self, File, Metadata};
use std::io;
use std::os::unix::fs::PermissionsExt;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU32, Ordering};
use std::time::{Duration, SystemTime};

use rustix::io::Errno;

use super::disk::{Step, System};
use super::transfer::run_on;
use super::*;

const STEPS: [Step; 10] = [
    Step::Started,
    Step::PartCreated,
    Step::Copying,
    Step::Synced,
    Step::Verified,
    Step::Reserved,
    Step::NameHeld,
    Step::OldKept,
    Step::Placed,
    Step::SourceDeleted,
];

/// A folder of its own for every test, never the media of the user.
struct Place {
    root: PathBuf,
    /// Folders that are on a card, as of the last job.
    card: Cell<&'static [&'static str]>,
    /// Which rename on the card of the next job reports an error although it worked.
    lie: Cell<Option<usize>>,
}

impl Place {
    fn new() -> Self {
        static NEXT: AtomicU32 = AtomicU32::new(0);
        let name = format!(
            "zg-ops-{}-{}",
            std::process::id(),
            NEXT.fetch_add(1, Ordering::Relaxed)
        );
        let place = Self {
            root: std::env::temp_dir().join(name),
            card: Cell::new(&[]),
            lie: Cell::new(None),
        };
        for folder in ["from", "to"] {
            fs::create_dir_all(place.path(folder)).unwrap();
        }
        place
    }

    fn path(&self, path: &str) -> PathBuf {
        self.root.join(path)
    }

    fn write(&self, path: &str, content: &str) {
        fs::write(self.path(path), content).unwrap();
    }

    fn item(&self, source: &str, target: &str, conflict: Conflict) -> Item {
        Item {
            source: self.path(source),
            target: self.path(target),
            conflict,
        }
    }

    /// Names, including hidden ones, and contents of a folder.
    fn list(&self, folder: &str) -> BTreeMap<String, String> {
        fs::read_dir(self.path(folder))
            .unwrap()
            .map(|entry| {
                let entry = entry.unwrap();
                let name = entry.file_name().into_string().unwrap();
                (name, fs::read_to_string(entry.path()).unwrap())
            })
            .collect()
    }

    /// Makes the folders on the card read-only for as long as the result lives.
    fn insert_card(&self) -> Card {
        let folders = self.card.get().iter().map(|folder| self.path(folder));
        let card = Card {
            folders: folders.collect(),
            renames: Cell::new(0),
            lie: self.lie.take(),
        };
        card.set_mode(0o555);
        card
    }

    fn run(&self, fake: &Fake, job: &Job) -> Vec<Outcome> {
        let progress = Progress::default();
        self.card.set(fake.card);
        let card = self.insert_card();
        let outcomes = run_on(fake, job, &progress, &self.path("journal"), &card).unwrap();
        assert_eq!(progress.items() as usize, job.items.len());
        assert_eq!(progress.bytes(), progress.total_bytes());
        assert_eq!(self.journals(), 0);
        outcomes
    }

    fn journals(&self) -> usize {
        fs::read_dir(self.path("journal")).map_or(0, Iterator::count)
    }

    fn recover(&self) -> Recovery {
        let roots = std::slice::from_ref(&self.root);
        recover(&self.path("journal"), roots, &self.insert_card()).unwrap()
    }

    /// Runs a job that may stop suddenly. Returns whether it did.
    fn crash(&self, fake: &Fake, job: &Job) -> bool {
        self.card.set(fake.card);
        let card = self.insert_card();
        let journals = self.path("journal");
        catch_unwind(AssertUnwindSafe(|| {
            run_on(fake, job, &Progress::default(), &journals, &card)
        }))
        .is_err()
    }

    /// The unfinished copy of the first item of the job that was stopped.
    fn part(&self) -> String {
        let journal = fs::read_dir(self.path("journal")).unwrap().next().unwrap();
        let job = journal.unwrap().file_name().into_string().unwrap();
        format!("to/.zg-{job}-0.part")
    }
}

impl Drop for Place {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.root);
    }
}

fn files(pairs: &[(&str, &str)]) -> BTreeMap<String, String> {
    pairs
        .iter()
        .map(|(name, content)| (name.to_string(), content.to_string()))
        .collect()
}

/// Folders on a memory card before Android 11: the app can only read them, and the system changes
/// files on its behalf.
struct Card {
    folders: Vec<PathBuf>,
    renames: Cell<usize>,
    lie: Option<usize>,
}

impl Card {
    fn set_mode(&self, mode: u32) {
        for folder in &self.folders {
            fs::set_permissions(folder, fs::Permissions::from_mode(mode)).unwrap();
        }
    }

    fn as_system<T>(&self, act: impl FnOnce() -> io::Result<T>) -> io::Result<T> {
        self.set_mode(0o755);
        let result = act();
        self.set_mode(0o555);
        result
    }
}

impl Drop for Card {
    fn drop(&mut self) {
        self.set_mode(0o755);
    }
}

impl Documents for Card {
    fn covers(&self, path: &Path) -> bool {
        self.folders.iter().any(|folder| path.starts_with(folder))
    }

    fn create(&self, path: &Path) -> io::Result<File> {
        assert!(self.covers(path));
        self.as_system(|| File::create_new(path))
    }

    fn rename(&self, from: &Path, to: &Path) -> io::Result<()> {
        assert!(self.covers(from) && self.covers(to));
        if from.parent() != to.parent() && from.file_name() != to.file_name() {
            return Err(Errno::XDEV.into());
        }
        if fs::symlink_metadata(to).is_ok() {
            return Err(io::ErrorKind::AlreadyExists.into());
        }
        self.as_system(|| fs::rename(from, to))?;
        let count = self.renames.replace(self.renames.get() + 1);
        if self.lie == Some(count) {
            return Err(Errno::NOENT.into());
        }
        Ok(())
    }

    fn remove(&self, path: &Path) -> io::Result<()> {
        assert!(self.covers(path));
        self.as_system(|| fs::remove_file(path))
    }

    fn create_folder(&self, path: &Path) -> io::Result<()> {
        assert!(self.covers(path));
        self.as_system(|| fs::create_dir(path))
    }
}

#[derive(Default)]
struct Fake {
    other_volume: bool,
    card: &'static [&'static str],
    free: Option<u64>,
    on_step: Option<Box<dyn Fn(Step) -> io::Result<()>>>,
}

impl System for Fake {
    fn step(&self, step: Step) -> io::Result<()> {
        self.on_step.as_ref().map_or(Ok(()), |act| act(step))
    }

    fn free_space(&self, _folder: &Path) -> io::Result<u64> {
        Ok(self.free.unwrap_or(u64::MAX))
    }

    fn is_same_volume(&self, _a: &Metadata, _b: &Metadata) -> bool {
        !self.other_volume
    }
}

fn across() -> Fake {
    Fake {
        other_volume: true,
        ..Fake::default()
    }
}

fn job(action: Action, items: Vec<Item>) -> Job {
    Job {
        action,
        items,
        atomic_rename: false,
    }
}

/// Every way to do a job: within or across volumes, with and without `renameat2`, and with memory
/// cards that only the system can write.
fn each_way(test: impl Fn(&Fake, bool)) {
    for other_volume in [false, true] {
        for atomic_rename in [false, true] {
            let fake = Fake {
                other_volume,
                ..Fake::default()
            };
            test(&fake, atomic_rename);
        }
    }
    let on_cards: [(bool, &[&str]); 4] = [
        (false, &["from", "to"]),
        (true, &["from", "to"]),
        (true, &["from"]),
        (true, &["to"]),
    ];
    for (other_volume, card) in on_cards {
        let fake = Fake {
            other_volume,
            card,
            ..Fake::default()
        };
        test(&fake, false);
    }
}

fn reason(outcome: &Outcome) -> Reason {
    match outcome {
        Outcome::Failed(failure) | Outcome::CopiedOnly(_, failure) => failure.reason,
        other => panic!("{other:?}"),
    }
}

#[test]
fn content_and_date_survive() {
    let date = SystemTime::UNIX_EPOCH + Duration::new(1_000_000_000, 123_456_000);
    let content = "0123456".repeat(400_000);
    for action in [Action::Copy, Action::Move] {
        each_way(|fake, atomic_rename| {
            let place = Place::new();
            place.write("from/Liburan 😀 é.jpg", &content);
            let file = File::options()
                .write(true)
                .open(place.path("from/Liburan 😀 é.jpg"))
                .unwrap();
            file.set_modified(date).unwrap();
            drop(file);
            let item = place.item(
                "from/Liburan 😀 é.jpg",
                "to/Liburan 😀 é.jpg",
                Conflict::KeepBoth,
            );
            let outcomes = place.run(
                fake,
                &Job {
                    action,
                    items: vec![item.clone()],
                    atomic_rename,
                },
            );
            assert!(matches!(&outcomes[..], [Outcome::Done(path)] if *path == item.target));
            assert!(fs::read_to_string(&item.target).unwrap() == content);
            assert_eq!(
                fs::metadata(&item.target).unwrap().modified().unwrap(),
                date
            );
            assert_eq!(item.source.exists(), action == Action::Copy);
            assert_eq!(place.list("to").len(), 1);
        });
    }
}

#[test]
fn taken_names_are_kept_skipped_or_replaced() {
    for (conflict, expected, is_moved) in [
        (
            Conflict::KeepBoth,
            files(&[
                ("a.jpg", "old"),
                ("a (1).jpg", "old 1"),
                ("a (2).jpg", "new"),
            ]),
            true,
        ),
        (
            Conflict::Skip,
            files(&[("a.jpg", "old"), ("a (1).jpg", "old 1")]),
            false,
        ),
        (
            Conflict::Replace,
            files(&[("a.jpg", "new"), ("a (1).jpg", "old 1")]),
            true,
        ),
    ] {
        each_way(|fake, atomic_rename| {
            let place = Place::new();
            place.write("from/a.jpg", "new");
            place.write("to/a.jpg", "old");
            place.write("to/a (1).jpg", "old 1");
            let job = Job {
                action: Action::Move,
                items: vec![place.item("from/a.jpg", "to/a.jpg", conflict)],
                atomic_rename,
            };
            let found = check(&job).unwrap();
            assert_eq!(found.conflicts, [0]);
            assert_eq!(found.needed, 0);
            place.run(fake, &job);
            assert_eq!(place.list("to"), expected);
            assert_eq!(place.path("from/a.jpg").exists(), !is_moved);
        });
    }
}

#[test]
fn files_of_the_same_job_never_replace_each_other() {
    each_way(|fake, atomic_rename| {
        let place = Place::new();
        fs::create_dir(place.path("from/b")).unwrap();
        place.write("from/a.jpg", "first");
        place.write("from/b/A.jpg", "second");
        place.write("to/a.jpg", "old");
        place.write("to/A.jpg", "also selected");
        let job = Job {
            action: Action::Move,
            items: vec![
                place.item("from/a.jpg", "to/a.jpg", Conflict::Replace),
                place.item("from/b/A.jpg", "to/a.jpg", Conflict::Replace),
                place.item("to/A.jpg", "to/A.jpg", Conflict::Replace),
            ],
            atomic_rename,
        };
        let outcomes = place.run(fake, &job);
        assert_eq!(reason(&outcomes[2]), Reason::SameFile);
        let contents: Vec<_> = place.list("to").into_values().collect();
        for content in ["first", "second", "also selected"] {
            assert!(
                contents.iter().any(|found| found == content),
                "{contents:?}"
            );
        }
    });
}

#[test]
fn empty_files_are_moved_too() {
    each_way(|fake, atomic_rename| {
        let place = Place::new();
        place.write("from/a.jpg", "");
        let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
        let job = Job {
            action: Action::Move,
            items,
            atomic_rename,
        };
        place.run(fake, &job);
        assert_eq!(place.list("to"), files(&[("a.jpg", "")]));
        assert_eq!(place.list("from"), files(&[]));
    });
}

#[test]
fn bad_sources_and_targets_are_reported() {
    let place = Place::new();
    place.write("from/a.jpg", "a");
    std::os::unix::fs::symlink(place.path("from/a.jpg"), place.path("from/link.jpg")).unwrap();
    let keep = Conflict::KeepBoth;
    let items = vec![
        place.item("from/gone.jpg", "to/gone.jpg", keep),
        place.item("from/link.jpg", "to/link.jpg", keep),
        place.item("from/a.jpg", "gone/a.jpg", keep),
        place.item("from/a.jpg", "from/a.jpg", keep),
        place.item("from/a.jpg", "to/a.jpg", keep),
    ];
    let outcomes = place.run(&Fake::default(), &job(Action::Copy, items));
    let reasons: Vec<_> = outcomes[..4].iter().map(reason).collect();
    assert_eq!(
        reasons,
        [
            Reason::SourceMissing,
            Reason::Unreadable,
            Reason::TargetMissing,
            Reason::SameFile
        ]
    );
    assert!(matches!(outcomes[4], Outcome::Done(_)));
    assert_eq!(place.list("to"), files(&[("a.jpg", "a")]));
}

#[test]
fn a_full_volume_changes_nothing() {
    let place = Place::new();
    place.write("from/a.jpg", "a");
    let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
    let full = Fake {
        free: Some(1000),
        ..across()
    };
    let outcomes = place.run(&full, &job(Action::Move, items));
    assert_eq!(reason(&outcomes[0]), Reason::NoSpace);
    assert_eq!(place.list("to"), files(&[]));
    assert_eq!(place.list("from"), files(&[("a.jpg", "a")]));
}

/// Either the original is untouched, or there is a complete copy.
fn assert_safe(place: &Place, context: &str) {
    let (from, to) = (place.list("from"), place.list("to"));
    let content = "content".repeat(200_000);
    let original = from.get("a.jpg").is_some_and(|found| *found == content);
    let copy = to.values().any(|found| *found == content);
    assert!(original || copy, "{context}: nothing left");
    assert!(
        to.values().any(|found| found == "old"),
        "{context}: overwritten"
    );
}

fn risky_place() -> Place {
    let place = Place::new();
    place.write("from/a.jpg", &"content".repeat(200_000));
    place.write("to/a.jpg", "old");
    place
}

#[test]
fn an_error_at_any_step_loses_nothing() {
    for action in [Action::Copy, Action::Move] {
        for step in STEPS {
            for errno in [Errno::NOSPC, Errno::IO, Errno::FBIG] {
                each_way(|fake, atomic_rename| {
                    let place = risky_place();
                    let fake = Fake {
                        other_volume: fake.other_volume,
                        card: fake.card,
                        on_step: Some(Box::new(move |now| {
                            if now == step {
                                Err(errno.into())
                            } else {
                                Ok(())
                            }
                        })),
                        ..Fake::default()
                    };
                    let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
                    let job = Job {
                        action,
                        items,
                        atomic_rename,
                    };
                    let outcomes = place.run(&fake, &job);
                    let context = format!("{action:?} {step:?} {errno:?} {outcomes:?}");
                    assert_safe(&place, &context);
                    let files = place.list("to").len();
                    match &outcomes[0] {
                        Outcome::Failed(_) => assert_eq!(files, 1, "{context}"),
                        _ => assert_eq!(files, 2, "{context}"),
                    }
                });
            }
        }
    }
}

#[test]
fn a_crash_at_any_step_loses_nothing() {
    for action in [Action::Copy, Action::Move] {
        for step in STEPS {
            for conflict in [Conflict::KeepBoth, Conflict::Replace] {
                each_way(|fake, atomic_rename| {
                    let place = risky_place();
                    let target = match conflict {
                        Conflict::Replace => "to/new.jpg",
                        _ => "to/a.jpg",
                    };
                    let fake = Fake {
                        other_volume: fake.other_volume,
                        card: fake.card,
                        on_step: Some(Box::new(move |now| {
                            if now == step {
                                panic!("power loss");
                            }
                            Ok(())
                        })),
                        ..Fake::default()
                    };
                    let job = Job {
                        action,
                        items: vec![place.item("from/a.jpg", target, conflict)],
                        atomic_rename,
                    };
                    let is_stopped = place.crash(&fake, &job);
                    let context =
                        format!("{action:?} {step:?} {} {:?}", fake.other_volume, fake.card);
                    assert_eq!(place.journals(), usize::from(is_stopped));
                    assert_safe(&place, &context);
                    assert_eq!(place.recover(), Recovery::default());
                    assert_eq!(place.journals(), 0);
                    assert_safe(&place, &context);
                    for (name, content) in place.list("to") {
                        assert!(
                            !name.starts_with('.') && !content.is_empty(),
                            "{context}: {name}"
                        );
                    }
                });
            }
        }
    }
}

/// Replacing must leave the old or the new file under the name, and never lose the new content.
#[test]
fn replacing_loses_nothing_at_any_step() {
    let content = "content".repeat(200_000);
    for action in [Action::Copy, Action::Move] {
        for step in STEPS {
            for is_crash in [false, true] {
                each_way(|fake, atomic_rename| {
                    let place = risky_place();
                    let fake = Fake {
                        other_volume: fake.other_volume,
                        card: fake.card,
                        on_step: Some(Box::new(move |now| {
                            if now != step {
                                return Ok(());
                            }
                            assert!(!is_crash, "power loss");
                            Err(Errno::IO.into())
                        })),
                        ..Fake::default()
                    };
                    let job = Job {
                        action,
                        items: vec![place.item("from/a.jpg", "to/a.jpg", Conflict::Replace)],
                        atomic_rename,
                    };
                    if is_crash {
                        place.crash(&fake, &job);
                        assert_eq!(place.recover().waiting, 0);
                    } else {
                        place.run(&fake, &job);
                    }
                    let context = format!(
                        "{action:?} {step:?} {is_crash} {} {:?}",
                        fake.other_volume, fake.card
                    );
                    assert_eq!(place.journals(), 0, "{context}");
                    let (from, to) = (place.list("from"), place.list("to"));
                    assert_eq!(to.keys().collect::<Vec<_>>(), ["a.jpg"], "{context}");
                    let is_new = to["a.jpg"] == content;
                    assert!(is_new || to["a.jpg"] == "old", "{context}");
                    let original = from.get("a.jpg").is_some_and(|found| *found == content);
                    assert!(is_new || original, "{context}: nothing left");
                });
            }
        }
    }
}

/// Android 9 renames a file on a card and then reports that it does not exist.
#[test]
fn a_rename_that_works_but_reports_an_error_loses_nothing() {
    let content = "content".repeat(200_000);
    for action in [Action::Copy, Action::Move] {
        for lie in 0..3 {
            for fails in [false, true] {
                each_way(|fake, atomic_rename| {
                    let place = risky_place();
                    let fake = Fake {
                        other_volume: fake.other_volume,
                        card: fake.card,
                        on_step: Some(Box::new(move |now| {
                            if fails && now == Step::OldKept {
                                return Err(Errno::IO.into());
                            }
                            Ok(())
                        })),
                        ..Fake::default()
                    };
                    let job = Job {
                        action,
                        items: vec![place.item("from/a.jpg", "to/a.jpg", Conflict::Replace)],
                        atomic_rename,
                    };
                    place.lie.set(Some(lie));
                    assert!(!place.crash(&fake, &job));
                    place.recover();
                    let context = format!(
                        "{action:?} {lie} {fails} {} {:?}",
                        fake.other_volume, fake.card
                    );
                    assert_eq!(place.journals(), 0, "{context}");
                    let (from, to) = (place.list("from"), place.list("to"));
                    assert_eq!(to.keys().collect::<Vec<_>>(), ["a.jpg"], "{context}");
                    let is_new = to["a.jpg"] == content;
                    assert!(is_new || to["a.jpg"] == "old", "{context}");
                    let original = from.get("a.jpg").is_some_and(|found| *found == content);
                    assert!(is_new || original, "{context}: nothing left");
                });
            }
        }
    }
}

#[test]
fn recovery_waits_for_volumes_and_spares_other_files() {
    let place = Place::new();
    place.write("from/a.jpg", "a");
    place.write("to/.zg-1-0.part", "of another job");
    place.write("to/empty.jpg", "");
    let fake = Fake {
        on_step: Some(Box::new(|step| {
            if step == Step::NameHeld {
                panic!("power loss");
            }
            Ok(())
        })),
        ..across()
    };
    let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
    let job = job(Action::Move, items);
    let journals = place.path("journal");
    assert!(place.crash(&fake, &job));
    assert_eq!(place.list("to").len(), 4);

    fs::rename(place.path("to"), place.path("unplugged")).unwrap();
    assert_eq!(recover(&journals, &[], &NoDocuments).unwrap().waiting, 1);
    assert_eq!(place.journals(), 1);
    fs::rename(place.path("unplugged"), place.path("to")).unwrap();
    assert_eq!(place.recover(), Recovery::default());
    assert_eq!(
        place.list("to"),
        files(&[(".zg-1-0.part", "of another job"), ("empty.jpg", "")])
    );
    assert_eq!(place.list("from"), files(&[("a.jpg", "a")]));
}

#[test]
fn a_damaged_journal_is_harmless() {
    let place = Place::new();
    place.write("to/a.jpg", "");
    fs::create_dir(place.path("journal")).unwrap();
    place.write("journal/123", "\u{1}\0\0\0 garbage that is no record");
    assert_eq!(place.recover(), Recovery::default());
    assert_eq!(place.journals(), 0);
    assert_eq!(place.list("to"), files(&[("a.jpg", "")]));
}

#[test]
fn a_source_that_changes_is_never_deleted() {
    for step in [Step::Copying, Step::Synced, Step::Placed] {
        let place = Place::new();
        place.write("from/a.jpg", "before");
        let source = place.path("from/a.jpg");
        let fake = Fake {
            on_step: Some(Box::new(move |now| {
                if now == step {
                    fs::write(&source, "after, longer")?;
                }
                Ok(())
            })),
            ..across()
        };
        let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
        let outcomes = place.run(&fake, &job(Action::Move, items));
        assert_eq!(reason(&outcomes[0]), Reason::SourceChanged, "{step:?}");
        assert_eq!(place.list("from"), files(&[("a.jpg", "after, longer")]));
    }
}

#[test]
fn a_damaged_copy_is_noticed_before_the_source_is_deleted() {
    let place = Place::new();
    place.write("from/a.jpg", "content");
    let folder = place.path("to");
    let fake = Fake {
        on_step: Some(Box::new(move |now| {
            if now == Step::Synced {
                let part = fs::read_dir(&folder)?.next().unwrap()?.path();
                fs::write(part, "c0ntent")?;
            }
            Ok(())
        })),
        ..across()
    };
    let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
    let outcomes = place.run(&fake, &job(Action::Move, items));
    assert_eq!(reason(&outcomes[0]), Reason::Damaged);
    assert_eq!(place.list("from"), files(&[("a.jpg", "content")]));
    assert_eq!(place.list("to"), files(&[]));
}

#[test]
fn a_name_taken_in_the_meantime_is_not_overwritten() {
    let place = Place::new();
    place.write("from/a.jpg", "a");
    let target = place.path("to/a.jpg");
    let is_first = Cell::new(true);
    let fake = Fake {
        on_step: Some(Box::new(move |now| {
            if now == Step::NameHeld && is_first.replace(false) {
                fs::write(&target, "other app")?;
            }
            Ok(())
        })),
        ..across()
    };
    let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
    place.run(&fake, &job(Action::Move, items));
    assert_eq!(
        place.list("to"),
        files(&[("a.jpg", "other app"), ("a (1).jpg", "a")])
    );
}

#[test]
fn cancelling_keeps_finished_files_and_cleans_up() {
    let place = Place::new();
    for name in ["a", "b", "c"] {
        place.write(&format!("from/{name}"), name);
    }
    let progress = std::rc::Rc::new(Progress::default());
    let seen = RefCell::new(0);
    let shared = progress.clone();
    let fake = Fake {
        on_step: Some(Box::new(move |now| {
            if now == Step::Copying {
                *seen.borrow_mut() += 1;
                if *seen.borrow() == 2 {
                    shared.cancel();
                }
            }
            Ok(())
        })),
        ..across()
    };
    let items = ["a", "b", "c"]
        .map(|name| {
            place.item(
                &format!("from/{name}"),
                &format!("to/{name}"),
                Conflict::KeepBoth,
            )
        })
        .to_vec();
    let journals = place.path("journal");
    let outcomes = run_on(
        &fake,
        &job(Action::Move, items),
        &progress,
        &journals,
        &NoDocuments,
    )
    .unwrap();
    assert!(matches!(outcomes[0], Outcome::Done(_)));
    assert_eq!(reason(&outcomes[1]), Reason::Cancelled);
    assert_eq!(reason(&outcomes[2]), Reason::Cancelled);
    assert_eq!(place.list("to"), files(&[("a", "a")]));
    assert_eq!(place.list("from"), files(&[("b", "b"), ("c", "c")]));
    assert_eq!(place.journals(), 0);
}

/// Waits for the jobs of other tests, which run at the same time.
fn rename(folder: &Path, name: &str, documents: &dyn Documents) -> Result<PathBuf, Failure> {
    loop {
        match rename_folder(folder, name, documents) {
            Err(failure) if failure.reason == Reason::Busy => std::thread::yield_now(),
            result => return result,
        }
    }
}

#[test]
fn folders_are_created_and_renamed() {
    for card in [&[][..], &[""]] {
        let place = Place::new();
        place.card.set(card);
        let card = place.insert_card();
        let create = |name| create_folder(&place.root, name, &card);
        let made = create("Liburan 😀").unwrap();
        assert!(made.is_dir());
        assert_eq!(create("Liburan 😀").unwrap_err().reason, Reason::NameTaken);
        assert_eq!(create("a/b").unwrap_err().reason, Reason::BadName);
        fs::write(made.join("a.jpg"), "a").unwrap();
        let taken = rename(&made, "to", &card).unwrap_err();
        assert_eq!(taken.reason, Reason::NameTaken);
        let renamed = rename(&made, "Bali", &card).unwrap();
        assert_eq!(place.list("Bali"), files(&[("a.jpg", "a")]));
        assert!(!made.exists() && renamed.is_dir());
        let gone = rename(&made, "Lagi", &card).unwrap_err();
        assert_eq!(gone.reason, Reason::SourceMissing);
    }
}

/// A move across volumes that stops right after the original is deleted, on a volume that then
/// loses the new name of the copy.
fn lost_rename() -> Place {
    let place = Place::new();
    place.write("from/a.jpg", "content");
    let fake = Fake {
        on_step: Some(Box::new(|step| {
            if step == Step::SourceDeleted {
                panic!("power loss");
            }
            Ok(())
        })),
        ..across()
    };
    let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
    assert!(place.crash(&fake, &job(Action::Move, items)));
    assert_eq!(place.list("from"), files(&[]));
    fs::rename(place.path("to/a.jpg"), place.path(&place.part())).unwrap();
    place
}

#[test]
fn the_last_copy_is_restored() {
    let place = lost_rename();
    place.write("to/a.jpg", "other file");
    let recovery = place.recover();
    assert_eq!(recovery.waiting, 0);
    assert_eq!(recovery.restored, [place.path("to/a (1).jpg")]);
    assert_eq!(
        place.list("to"),
        files(&[("a.jpg", "other file"), ("a (1).jpg", "content")])
    );
    assert_eq!(place.journals(), 0);
}

#[test]
fn a_copy_is_kept_while_its_original_cannot_be_checked() {
    let place = lost_rename();
    let recovery = recover(&place.path("journal"), &[place.path("to")], &NoDocuments).unwrap();
    assert_eq!((recovery.waiting, recovery.restored.len()), (1, 0));
    assert_eq!(
        place.list("to").into_values().collect::<Vec<_>>(),
        ["content"]
    );
    assert_eq!(place.recover().restored, [place.path("to/a.jpg")]);
}

#[test]
fn a_volume_that_disappears_is_cleaned_up_later() {
    let place = Place::new();
    place.write("from/a.jpg", "content");
    let (to, unplugged) = (place.path("to"), place.path("unplugged"));
    let fake = Fake {
        on_step: Some(Box::new(move |now| {
            if now == Step::Synced {
                fs::rename(&to, &unplugged)?;
                return Err(Errno::IO.into());
            }
            Ok(())
        })),
        ..across()
    };
    let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
    let journals = place.path("journal");
    let job = job(Action::Move, items);
    let outcomes = run_on(&fake, &job, &Progress::default(), &journals, &NoDocuments).unwrap();
    assert!(matches!(outcomes[0], Outcome::Failed(_)));
    assert_eq!(place.journals(), 1);
    fs::rename(place.path("unplugged"), place.path("to")).unwrap();
    assert_eq!(place.list("to").len(), 1);
    assert_eq!(place.recover(), Recovery::default());
    assert_eq!(place.list("to"), files(&[]));
    assert_eq!(place.list("from"), files(&[("a.jpg", "content")]));
}

#[test]
fn a_source_replaced_by_a_similar_file_is_not_deleted() {
    let place = Place::new();
    place.write("from/a.jpg", "before");
    let source = place.path("from/a.jpg");
    let fake = Fake {
        on_step: Some(Box::new(move |now| {
            if now == Step::Placed {
                let date = fs::metadata(&source)?.modified()?;
                let other = source.with_file_name("other");
                fs::write(&other, "after!")?;
                File::options()
                    .write(true)
                    .open(&other)?
                    .set_modified(date)?;
                fs::rename(other, &source)?;
            }
            Ok(())
        })),
        ..across()
    };
    let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
    let outcomes = place.run(&fake, &job(Action::Move, items));
    assert_eq!(reason(&outcomes[0]), Reason::SourceChanged);
    assert_eq!(place.list("from"), files(&[("a.jpg", "after!")]));
}

#[test]
fn folders_are_not_renamed_while_a_job_runs() {
    let place = Place::new();
    place.write("from/a.jpg", "a");
    let folder = place.path("to");
    let fake = Fake {
        on_step: Some(Box::new(move |_| {
            assert_eq!(
                rename_folder(&folder, "b", &NoDocuments)
                    .unwrap_err()
                    .reason,
                Reason::Busy
            );
            Ok(())
        })),
        ..across()
    };
    let items = vec![place.item("from/a.jpg", "to/a.jpg", Conflict::KeepBoth)];
    place.run(&fake, &job(Action::Copy, items));
}

#[test]
fn many_files_can_want_the_same_name() {
    each_way(|fake, atomic_rename| {
        let place = Place::new();
        let mut items = Vec::new();
        for number in 0..300 {
            let source = format!("from/{number}");
            place.write(&source, &source);
            items.push(place.item(&source, "to/a.jpg", Conflict::KeepBoth));
        }
        let job = Job {
            action: Action::Move,
            items,
            atomic_rename,
        };
        place.run(fake, &job);
        let found = place.list("to");
        let contents: std::collections::BTreeSet<_> = found.values().collect();
        assert_eq!((found.len(), contents.len()), (300, 300));
        assert!(found.contains_key("a (299).jpg"));
    });
}

/// Needs 9 GB of free space, so it only runs in CI.
#[test]
#[ignore]
fn files_over_4_gb_are_moved_completely() {
    use std::os::unix::fs::FileExt;
    let place = Place::new();
    let size = 4 * 1024 * 1024 * 1024 + 12_345;
    let file = File::create(place.path("from/a.mp4")).unwrap();
    file.set_len(size).unwrap();
    file.write_all_at(b"end", size - 3).unwrap();
    drop(file);
    let items = vec![place.item("from/a.mp4", "to/a.mp4", Conflict::KeepBoth)];
    place.run(&across(), &job(Action::Move, items));
    let moved = File::open(place.path("to/a.mp4")).unwrap();
    let mut end = [0; 3];
    moved.read_exact_at(&mut end, size - 3).unwrap();
    assert_eq!(&end, b"end");
    assert_eq!(moved.metadata().unwrap().len(), size);
    assert!(!place.path("from/a.mp4").exists());
}

#[test]
fn the_trash_works_on_cards() {
    let place = Place::new();
    place.card.set(&["from"]);
    let roots = [place.path("from")];
    let journals = place.path("journal");
    let progress = Progress::default();
    fs::create_dir(place.path("from/DCIM")).unwrap();
    let files = ["from/DCIM/a.jpg", "from/DCIM/b.jpg"].map(|name| {
        place.write(name, name);
        place.path(name)
    });
    let card = place.insert_card();
    let trash = Trash {
        roots: &roots,
        atomic_rename: false,
        journals: &journals,
        documents: &card,
    };
    let done = |outcomes: Vec<Outcome>| -> Vec<PathBuf> {
        let paths = outcomes.into_iter().map(|outcome| match outcome {
            Outcome::Done(path) => path,
            other => panic!("{other:?}"),
        });
        paths.collect()
    };

    let now = 1_800_000_000_000;
    let first = done(move_to_trash(&trash, &files, now, &progress).unwrap());
    assert_eq!(list_trash(&roots).len(), 2);
    assert_eq!(
        done(restore_trashed(&trash, &first, &progress).unwrap()),
        files
    );
    assert_eq!(fs::read_to_string(&files[0]).unwrap(), "from/DCIM/a.jpg");
    assert_eq!(list_trash(&roots), []);

    // The empty folder is used again, with a new name and record.
    let second = done(move_to_trash(&trash, &files, now + 1, &progress).unwrap());
    assert_ne!(second, first);
    let bin = fs::read_dir(place.path("from/.zetilace-trash")).unwrap();
    let dirs = bin.filter(|entry| entry.as_ref().unwrap().path().is_dir());
    assert_eq!(dirs.count(), 1);
    assert_eq!(list_trash(&roots)[0].deleted_ms, now + 1);
    assert_eq!(
        done(delete_trashed(&trash, &second[..1], &progress)),
        second[..1]
    );
    let week = 7 * 24 * 60 * 60 * 1000;
    let ages = place.path("ages");
    let cleaned = (0..6).map(|weeks| clean_trash(&trash, now + 1 + weeks * week, &ages));
    assert_eq!(cleaned.sum::<usize>(), 1);
    assert_eq!(list_trash(&roots), []);
    assert!(!files[0].exists() && !files[1].exists());
}
