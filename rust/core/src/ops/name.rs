use std::ffi::{OsStr, OsString};
use std::os::unix::ffi::{OsStrExt, OsStringExt};
use std::path::{Path, PathBuf};

use super::{Failure, Reason};

const MAX_LEN: usize = 255;

/// Accepts folder names that work on every volume, including FAT32 and exFAT cards.
pub fn check_name(name: &str) -> Result<(), Failure> {
    let problem = if name.is_empty() {
        "empty"
    } else if name.starts_with('.') {
        "starts with a dot"
    } else if name.starts_with(char::is_whitespace) || name.ends_with(char::is_whitespace) {
        "space at the edge"
    } else if name.ends_with('.') {
        "ends with a dot"
    } else if name.contains(|c: char| c.is_control() || "/\\:*?\"<>|".contains(c)) {
        "forbidden character"
    } else if name.len() > MAX_LEN {
        "too long"
    } else {
        return Ok(());
    };
    Err(Failure::new(Reason::BadName, format!("name: {problem}")))
}

/// `photo.jpg` becomes `photo (2).jpg`. Only the part before the extension is shortened.
pub(super) fn numbered(path: &Path, number: u32) -> PathBuf {
    let name = path.file_name().unwrap_or_default().as_bytes();
    let suffix = format!(" ({number})");
    let dot = name
        .iter()
        .rposition(|&byte| byte == b'.')
        .filter(|&dot| dot > 0 && name.len() - dot + suffix.len() < MAX_LEN)
        .unwrap_or(name.len());
    let (stem, extension) = name.split_at(dot);
    let mut end = stem.len().min(MAX_LEN - suffix.len() - extension.len());
    while end > 0 && end < stem.len() && stem[end] & 0xc0 == 0x80 {
        end -= 1;
    }
    let result = [&stem[..end], suffix.as_bytes(), extension].concat();
    path.with_file_name(OsString::from_vec(result))
}

/// The same for all spellings that a case-insensitive card treats as one name.
pub(super) fn folded(path: &Path) -> String {
    let path: &OsStr = path.as_os_str();
    path.to_string_lossy().to_lowercase()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn number(name: &str, number: u32) -> String {
        let path = numbered(&Path::new("/a").join(name), number);
        assert_eq!(path.parent(), Some(Path::new("/a")));
        path.file_name().unwrap().to_str().unwrap().to_owned()
    }

    #[test]
    fn numbers_go_before_the_extension() {
        assert_eq!(number("a.jpg", 1), "a (1).jpg");
        assert_eq!(number("a.b.jpg", 12), "a.b (12).jpg");
        assert_eq!(number("noext", 1), "noext (1)");
        assert_eq!(number(".hidden", 1), ".hidden (1)");
        assert_eq!(number("liburan 😀.jpg", 1), "liburan 😀 (1).jpg");
    }

    #[test]
    fn long_names_are_cut_between_characters() {
        let name = number(&format!("{}.jpeg", "é".repeat(125)), 1);
        assert!(name.len() <= 255 && name.len() > 250);
        assert!(name.ends_with("é (1).jpeg"));
        let name = number(&format!("a.{}", "x".repeat(253)), 1);
        assert_eq!(name.len(), 255);
        assert!(name.ends_with(" (1)"));
    }

    #[test]
    fn names_are_checked() {
        for name in ["Liburan", "Foto 2026", "a.b", "日本 😀", "O'Neil (1)"] {
            assert!(check_name(name).is_ok(), "{name}");
        }
        let long = "é".repeat(128);
        for name in [
            "", ".", "..", ".a", " a", "a ", "a.", "a/b", "a\\b", "a:b", "a?", "a\nb", &long,
        ] {
            assert!(check_name(name).is_err(), "{name}");
        }
    }
}
