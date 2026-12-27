//! Finds media on storage that MediaStore does not know, such as USB drives.

use std::fs;
use std::io;
use std::os::unix::fs::MetadataExt;
use std::path::Path;

use crate::model::{Kind, Meta, NO_DATE};

/// Deeper folders are most likely an accident, such as a drive that contains itself.
const MAX_DEPTH: usize = 32;

/// Calls `found` with every photo and video below `root` and its path relative to `root`. Skips what
/// MediaStore would skip as well: hidden files, folders with a `.nomedia` file, and app data.
///
/// Fails if something could not be read for another reason than missing permission, because the
/// result would look as if files were deleted.
pub(crate) fn scan(root: &Path, mut found: impl FnMut(Meta, &str)) -> io::Result<()> {
    let mut folders = vec![(String::new(), 0)];
    while let Some((folder, depth)) = folders.pop() {
        let is_root = depth == 0;
        let entries = match list(&root.join(&folder)) {
            Ok(entries) => entries,
            Err(error) if !is_root && is_skipped(&error) => continue,
            Err(error) => return Err(error),
        };
        // The user looks for media here, whatever the root says.
        if !is_root && entries.iter().any(|(name, _)| name == ".nomedia") {
            continue;
        }
        for (name, entry) in entries {
            if name.starts_with('.') || (is_root && name == "Android") {
                continue;
            }
            let path = if is_root {
                name
            } else {
                format!("{folder}/{name}")
            };
            let kind = match entry.file_type() {
                Ok(kind) => kind,
                Err(error) if is_skipped(&error) => continue,
                Err(error) => return Err(error),
            };
            if kind.is_dir() {
                if depth < MAX_DEPTH {
                    folders.push((path, depth + 1));
                }
                continue;
            }
            let Some(media) = media_kind(&path).filter(|_| kind.is_file()) else {
                continue;
            };
            match entry.metadata() {
                Ok(metadata) => found(meta(&path, media, &metadata), &path),
                Err(error) if is_skipped(&error) => {}
                Err(error) => return Err(error),
            }
        }
    }
    Ok(())
}

/// Leaves out names that are not UTF-8, because the index cannot hold them.
fn list(folder: &Path) -> io::Result<Vec<(String, fs::DirEntry)>> {
    let mut entries = Vec::new();
    for entry in fs::read_dir(folder)? {
        let entry = entry?;
        if let Ok(name) = entry.file_name().into_string() {
            entries.push((name, entry));
        }
    }
    Ok(entries)
}

/// Deleted in the meantime, or not meant for this app.
fn is_skipped(error: &io::Error) -> bool {
    matches!(
        error.kind(),
        io::ErrorKind::NotFound | io::ErrorKind::PermissionDenied
    )
}

fn meta(path: &str, kind: Kind, metadata: &fs::Metadata) -> Meta {
    Meta {
        id: path_id(path),
        taken_ms: NO_DATE,
        modified_s: metadata.mtime(),
        size: metadata.len(),
        duration_ms: 0,
        width: 0,
        height: 0,
        flags: 0,
        kind,
    }
}

/// The same for every scan, and never negative (FNV-1a).
fn path_id(path: &str) -> i64 {
    let hash = path.bytes().fold(0xcbf2_9ce4_8422_2325_u64, |hash, byte| {
        (hash ^ u64::from(byte)).wrapping_mul(0x0000_0100_0000_01b3)
    });
    (hash >> 1) as i64
}

pub(crate) fn media_kind(path: &str) -> Option<Kind> {
    let (_, extension) = path.rsplit_once('.')?;
    match extension.to_ascii_lowercase().as_str() {
        "jpg" | "jpeg" | "png" | "webp" | "heic" | "heif" | "avif" | "bmp" | "dng" => {
            Some(Kind::Photo)
        }
        "gif" => Some(Kind::Animation),
        "mp4" | "m4v" | "mkv" | "webm" | "3gp" | "3g2" | "mov" | "avi" | "ts" | "mts" | "m2ts"
        | "mpg" | "mpeg" | "wmv" | "flv" => Some(Kind::Video),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use std::os::unix::fs::symlink;
    use std::path::PathBuf;

    use super::*;

    struct Folder(PathBuf);

    impl Folder {
        fn new(name: &str) -> Self {
            let path = std::env::temp_dir().join(format!("zg-scan-{name}-{}", std::process::id()));
            let _ = fs::remove_dir_all(&path);
            fs::create_dir_all(&path).unwrap();
            Self(path)
        }

        fn file(&self, path: &str) {
            let path = self.0.join(path);
            fs::create_dir_all(path.parent().unwrap()).unwrap();
            fs::write(path, "data").unwrap();
        }

        fn scan(&self) -> Vec<(String, Meta)> {
            let mut found = Vec::new();
            scan(&self.0, |meta, path| found.push((path.to_owned(), meta))).unwrap();
            found.sort_by(|a, b| a.0.cmp(&b.0));
            found
        }
    }

    impl Drop for Folder {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    #[test]
    fn finds_media_and_skips_the_rest() {
        let folder = Folder::new("media");
        for path in [
            "a.JPG",
            "notes.txt",
            "jpg",
            ".nomedia",
            ".hidden.jpg",
            "DCIM/Kamera Ü/b.mp4",
            "DCIM/c.gif",
            "DCIM/Android/d.png",
            "Android/data/e.jpg",
            ".thumbnails/f.jpg",
            "Private/.nomedia",
            "Private/g.jpg",
            "Private/Deeper/h.jpg",
        ] {
            folder.file(path);
        }
        symlink(&folder.0, folder.0.join("loop")).unwrap();
        symlink(folder.0.join("a.JPG"), folder.0.join("link.jpg")).unwrap();
        fs::create_dir(folder.0.join("folder.jpg")).unwrap();

        let found = folder.scan();
        let kinds: Vec<_> = found
            .iter()
            .map(|(path, meta)| (path.as_str(), meta.kind))
            .collect();
        assert_eq!(
            kinds,
            [
                ("DCIM/Android/d.png", Kind::Photo),
                ("DCIM/Kamera Ü/b.mp4", Kind::Video),
                ("DCIM/c.gif", Kind::Animation),
                ("a.JPG", Kind::Photo),
            ]
        );
        assert!(found.iter().all(|(_, meta)| meta.size == 4 && meta.id >= 0));
        assert!(
            found
                .iter()
                .all(|(_, meta)| meta.modified_s > 1_600_000_000)
        );
        assert_eq!(found, folder.scan());
    }

    #[test]
    fn missing_storage_is_an_error() {
        let folder = Folder::new("missing");
        assert!(scan(&folder.0.join("gone"), |_, _| {}).is_err());
    }
}
