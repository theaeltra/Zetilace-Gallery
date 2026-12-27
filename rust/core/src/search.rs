use crate::bytes::Reader;
use crate::snapshot::Snapshot;
use crate::view::TimeZone;

/// One word of a search. It matches items with [`text`](Self::text) in the name of the file or its
/// folder, and those of the kinds, months or year that it stands for.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Term {
    /// In lower case.
    pub text: String,
    /// Bit `n` stands for the kind with the value `n`.
    pub kinds: u8,
    /// Bit 0 stands for January.
    pub months: u16,
    /// 0 for none.
    pub year: u16,
}

/// Reads terms from Kotlin: each has kinds u8, months u16, year u16, and the text with a u16 length
/// in front. Little-endian. `None` if the data is incomplete.
pub fn read_terms(data: &[u8]) -> Option<Vec<Term>> {
    let mut reader = Reader::new(data);
    let mut terms = Vec::new();
    while !reader.is_empty() {
        terms.push(Term {
            kinds: reader.u8()?,
            months: reader.u16()?,
            year: reader.u16()?,
            text: reader.str()?.to_owned(),
        });
    }
    Some(terms)
}

/// Finds the items that match all terms.
pub(crate) struct Search<'a> {
    snapshot: &'a Snapshot,
    zone: &'a TimeZone,
    terms: &'a [Term],
    has_dates: bool,
    /// Whether the name of a folder has the text, for each term by folder.
    folders: Vec<Vec<bool>>,
    /// Reused for each item.
    name: String,
}

impl<'a> Search<'a> {
    pub fn new(snapshot: &'a Snapshot, zone: &'a TimeZone, terms: &'a [Term]) -> Self {
        let mut name = String::new();
        let mut folders = vec![Vec::with_capacity(snapshot.folders().len()); terms.len()];
        if !terms.is_empty() {
            for folder in snapshot.folders() {
                lower(
                    folder.path.rsplit('/').next().unwrap_or_default(),
                    &mut name,
                );
                for (matches, term) in folders.iter_mut().zip(terms) {
                    matches.push(term.is_in(&name));
                }
            }
        }
        Self {
            snapshot,
            zone,
            terms,
            has_dates: terms.iter().any(|term| term.months != 0 || term.year != 0),
            folders,
            name,
        }
    }

    pub fn matches(&mut self, at: u32) -> bool {
        if self.terms.is_empty() {
            return true;
        }
        let index = at as usize;
        lower(self.snapshot.name(index), &mut self.name);
        let kind = 1 << self.snapshot.kind[index] as u8;
        let folder = self.snapshot.folder[index] as usize;
        let (year, month) = if self.has_dates {
            year_and_month(self.zone.local_day(self.snapshot.date_ms(index)))
        } else {
            (0, 1)
        };
        self.terms.iter().zip(&self.folders).all(|(term, folders)| {
            folders[folder]
                || term.kinds & kind != 0
                || term.months & (1 << (month - 1)) != 0
                || (term.year != 0 && i32::from(term.year) == year)
                || term.is_in(&self.name)
        })
    }
}

impl Term {
    fn is_in(&self, name: &str) -> bool {
        !self.text.is_empty() && name.contains(&self.text)
    }
}

fn lower(text: &str, into: &mut String) {
    into.clear();
    if text.is_ascii() {
        into.push_str(text);
        into.make_ascii_lowercase();
    } else {
        into.extend(text.chars().flat_map(char::to_lowercase));
    }
}

/// Year and month (1 to 12) of a day since 1970-01-01 in the Gregorian calendar.
fn year_and_month(day: i32) -> (i32, u32) {
    // Counts from March 1 of year 0, so that leap days are at the end of a year.
    let day = i64::from(day) + 719_468;
    let era = day.div_euclid(146_097);
    let day = day.rem_euclid(146_097);
    let year = (day - day / 1460 + day / 36_524 - day / 146_096) / 365;
    let day_of_year = day - (365 * year + year / 4 - year / 100);
    let month = (5 * day_of_year + 2) / 153;
    let (month, next_year) = if month < 10 {
        (month + 3, 0)
    } else {
        (month - 9, 1)
    };
    ((year + era * 400 + next_year) as i32, month as u32)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::{Kind, Meta};
    use crate::snapshot::{NewItem, Volume};
    use crate::testing::meta;

    #[test]
    fn days_have_a_year_and_a_month() {
        assert_eq!(year_and_month(0), (1970, 1));
        assert_eq!(year_and_month(-1), (1969, 12));
        assert_eq!(year_and_month(11_016), (2000, 2)); // February 29
        assert_eq!(year_and_month(11_017), (2000, 3));
        assert_eq!(year_and_month(20_818), (2026, 12)); // December 31
        assert_eq!(year_and_month(20_819), (2027, 1));
        let mut last = year_and_month(-800_000);
        for day in -799_999..800_000 {
            let next = year_and_month(day);
            let follows = next == last
                || next == (last.0, last.1 + 1)
                || (last.1 == 12 && next == (last.0 + 1, 1));
            assert!(follows, "{last:?} {next:?}");
            last = next;
        }
        year_and_month(i32::MIN);
        year_and_month(i32::MAX);
    }

    fn item<'a>(id: i64, folder: &'a str, name: &'a str, kind: Kind, day: i64) -> NewItem<'a> {
        NewItem {
            volume: 0,
            meta: Meta {
                kind,
                taken_ms: day * 86_400_000,
                ..meta(id)
            },
            folder,
            name,
        }
    }

    #[test]
    fn terms_match_names_folders_kinds_and_dates() {
        let volume = Volume {
            name: "a".into(),
            root: "/a".into(),
            version: String::new(),
            generation: 0,
        };
        let snapshot = Snapshot::build(
            vec![volume],
            vec![
                item(1, "Trips/BALI", "IMG_1.jpg", Kind::Photo, 20_818),
                item(2, "Bali/Other", "Sunset É.mp4", Kind::Video, 20_819),
                item(3, "", "bali 2026.gif", Kind::Animation, 14_610),
            ],
        )
        .unwrap();
        let zone = TimeZone::new(Vec::new()).unwrap();
        let find = |terms: &[Term]| -> Vec<i64> {
            let mut search = Search::new(&snapshot, &zone, terms);
            (0..3)
                .filter(|&at| search.matches(at))
                .map(|at| snapshot.id[at as usize])
                .collect()
        };
        let text = |text: &str| Term {
            text: text.into(),
            ..Term::default()
        };
        assert_eq!(find(&[]), [1, 2, 3]);
        assert_eq!(
            find(&[text("bali")]),
            [1, 3],
            "only the folder itself counts"
        );
        assert_eq!(find(&[text("é")]), [2]);
        assert_eq!(find(&[text("bali"), text("img")]), [1]);
        assert_eq!(find(&[text("")]), []);
        let video = Term {
            kinds: 1 << Kind::Video as u8,
            ..text("video")
        };
        assert_eq!(find(&[video]), [2]);
        let year = Term {
            year: 2026,
            ..text("2026")
        };
        assert_eq!(find(std::slice::from_ref(&year)), [1, 3]);
        let january = Term {
            months: 1,
            ..text("jan")
        };
        assert_eq!(find(std::slice::from_ref(&january)), [2, 3]);
        assert_eq!(find(&[year, january]), [3]);
    }

    /// The same bytes are in `SearchTest` in Kotlin.
    #[test]
    fn terms_are_read() {
        let data = [
            6, 1, 8, 0xEA, 7, 2, 0, 0xC3, 0xA9, // é
            0, 0, 0, 0, 0, 1, 0, b'x',
        ];
        let terms = read_terms(&data).unwrap();
        assert_eq!(
            terms,
            [
                Term {
                    text: "é".into(),
                    kinds: 6,
                    months: 0x801,
                    year: 2026
                },
                Term {
                    text: "x".into(),
                    ..Term::default()
                },
            ]
        );
        assert_eq!(read_terms(&[]), Some(Vec::new()));
        for len in [1, 8, 10, data.len() - 1] {
            assert_eq!(read_terms(&data[..len]), None);
        }
    }
}
