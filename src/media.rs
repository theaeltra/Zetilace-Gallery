use std::path::Path;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum MediaKind {
    Photo,
    Video,
    Gif,
}

impl MediaKind {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Photo => "photo",
            Self::Video => "video",
            Self::Gif => "gif",
        }
    }

    pub fn parse(value: &str) -> Option<Self> {
        match value {
            "photo" => Some(Self::Photo),
            "video" => Some(Self::Video),
            "gif" => Some(Self::Gif),
            _ => None,
        }
    }
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct MediaItem {
    pub id: String,
    pub uri: String,
    pub source_id: String,
    pub filename: String,
    pub mime_type: String,
    pub kind: MediaKind,
    pub file_size: u64,
    pub date_added: i64,
    pub date_modified: i64,
    pub date_taken: Option<i64>,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub duration_ms: Option<u64>,
    pub album: String,
    pub is_favorite: bool,
    pub playback_position_ms: u64,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum MediaFilter {
    All,
    Photos,
    Videos,
    Gifs,
    Favorites,
}

impl MediaFilter {
    pub fn parse(value: &str) -> Self {
        match value {
            "photos" => Self::Photos,
            "videos" => Self::Videos,
            "gifs" => Self::Gifs,
            "favorites" => Self::Favorites,
            _ => Self::All,
        }
    }

    pub const fn as_str(self) -> &'static str {
        match self {
            Self::All => "all",
            Self::Photos => "photos",
            Self::Videos => "videos",
            Self::Gifs => "gifs",
            Self::Favorites => "favorites",
        }
    }

    fn includes(self, item: &MediaItem) -> bool {
        match self {
            Self::All => true,
            Self::Photos => item.kind == MediaKind::Photo,
            Self::Videos => item.kind == MediaKind::Video,
            Self::Gifs => item.kind == MediaKind::Gif,
            Self::Favorites => item.is_favorite,
        }
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum SortOrder {
    Newest,
    Oldest,
    NameAscending,
    NameDescending,
    Largest,
    Smallest,
}

impl SortOrder {
    pub fn parse(value: &str) -> Self {
        match value {
            "oldest" => Self::Oldest,
            "name_asc" => Self::NameAscending,
            "name_desc" => Self::NameDescending,
            "largest" => Self::Largest,
            "smallest" => Self::Smallest,
            _ => Self::Newest,
        }
    }

    pub const fn next(self) -> Self {
        match self {
            Self::Newest => Self::Oldest,
            Self::Oldest => Self::NameAscending,
            Self::NameAscending => Self::NameDescending,
            Self::NameDescending => Self::Largest,
            Self::Largest => Self::Smallest,
            Self::Smallest => Self::Newest,
        }
    }

    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Newest => "newest",
            Self::Oldest => "oldest",
            Self::NameAscending => "name_asc",
            Self::NameDescending => "name_desc",
            Self::Largest => "largest",
            Self::Smallest => "smallest",
        }
    }
}

/// Classify using the provider's MIME type first; use an extension only when
/// MIME metadata is absent. This prevents a misleading filename from turning
/// documents or archives into gallery media.
pub fn classify_media(mime_type: Option<&str>, filename: &str) -> Option<MediaKind> {
    if let Some(mime) = mime_type.map(str::trim).filter(|mime| !mime.is_empty()) {
        let normalized = mime.to_ascii_lowercase();
        return match normalized.as_str() {
            "image/gif" => Some(MediaKind::Gif),
            "image/svg+xml" => None,
            mime if mime.starts_with("video/") => Some(MediaKind::Video),
            mime if mime.starts_with("image/") => Some(MediaKind::Photo),
            _ => None,
        };
    }

    let extension = Path::new(filename)
        .extension()?
        .to_str()?
        .to_ascii_lowercase();
    match extension.as_str() {
        "gif" => Some(MediaKind::Gif),
        "jpg" | "jpeg" | "png" | "webp" | "heic" | "heif" | "avif" | "bmp" | "tif" | "tiff" => {
            Some(MediaKind::Photo)
        }
        "mp4" | "m4v" | "mov" | "mkv" | "webm" | "3gp" | "avi" => Some(MediaKind::Video),
        _ => None,
    }
}

pub fn filter_sort_search<'a>(
    items: &'a [MediaItem],
    query: &str,
    filter: MediaFilter,
    sort: SortOrder,
) -> Vec<&'a MediaItem> {
    let query = query.trim().to_lowercase();
    let mut result: Vec<_> = items
        .iter()
        .filter(|item| filter.includes(item))
        .filter(|item| {
            query.is_empty()
                || item.filename.to_lowercase().contains(&query)
                || item.album.to_lowercase().contains(&query)
        })
        .collect();

    result.sort_by(|left, right| {
        let order = match sort {
            SortOrder::Newest => right.date_added.cmp(&left.date_added),
            SortOrder::Oldest => left.date_added.cmp(&right.date_added),
            SortOrder::NameAscending => left
                .filename
                .to_lowercase()
                .cmp(&right.filename.to_lowercase()),
            SortOrder::NameDescending => right
                .filename
                .to_lowercase()
                .cmp(&left.filename.to_lowercase()),
            SortOrder::Largest => right.file_size.cmp(&left.file_size),
            SortOrder::Smallest => left.file_size.cmp(&right.file_size),
        };
        order.then_with(|| left.id.cmp(&right.id))
    });
    result
}

pub fn date_group(timestamp_seconds: i64, now_seconds: i64) -> &'static str {
    const DAY: i64 = 86_400;
    let age = now_seconds.saturating_sub(timestamp_seconds);
    if age < DAY {
        "Today"
    } else if age < 2 * DAY {
        "Yesterday"
    } else if age < 7 * DAY {
        "This week"
    } else if age < 30 * DAY {
        "This month"
    } else {
        "Earlier"
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn item(id: &str, filename: &str, kind: MediaKind, added: i64, size: u64) -> MediaItem {
        MediaItem {
            id: id.into(),
            uri: format!("content://media/{id}"),
            source_id: "primary".into(),
            filename: filename.into(),
            mime_type: match kind {
                MediaKind::Photo => "image/jpeg",
                MediaKind::Video => "video/mp4",
                MediaKind::Gif => "image/gif",
            }
            .into(),
            kind,
            file_size: size,
            date_added: added,
            date_modified: added,
            date_taken: None,
            width: None,
            height: None,
            duration_ms: None,
            album: "Camera".into(),
            is_favorite: false,
            playback_position_ms: 0,
        }
    }

    #[test]
    fn mime_type_takes_precedence_over_filename() {
        assert_eq!(
            classify_media(Some("image/gif"), "movie.mp4"),
            Some(MediaKind::Gif)
        );
        assert_eq!(classify_media(Some("application/pdf"), "photo.jpg"), None);
        assert_eq!(classify_media(Some("image/svg+xml"), "vector.svg"), None);
        assert_eq!(
            classify_media(Some(" VIDEO/MP4 "), "clip.bin"),
            Some(MediaKind::Video)
        );
    }

    #[test]
    fn extension_fallback_is_case_insensitive_and_visual_only() {
        assert_eq!(classify_media(None, "PHOTO.JPEG"), Some(MediaKind::Photo));
        assert_eq!(classify_media(None, "loop.GIF"), Some(MediaKind::Gif));
        for name in [
            "manual.pdf",
            "voice.mp3",
            "app.apk",
            "archive.zip",
            "unknown",
        ] {
            assert_eq!(classify_media(None, name), None, "{name}");
        }
    }

    #[test]
    fn search_filter_and_sort_are_combined() {
        let items = vec![
            item("1", "Beach.jpg", MediaKind::Photo, 100, 8),
            item("2", "clip.mp4", MediaKind::Video, 300, 30),
            item("3", "beach-night.gif", MediaKind::Gif, 200, 15),
        ];
        let matching = filter_sort_search(&items, "BEACH", MediaFilter::All, SortOrder::Newest);
        assert_eq!(
            matching
                .iter()
                .map(|item| item.id.as_str())
                .collect::<Vec<_>>(),
            ["3", "1"]
        );
        let videos = filter_sort_search(&items, "", MediaFilter::Videos, SortOrder::Largest);
        assert_eq!(
            videos
                .iter()
                .map(|item| item.id.as_str())
                .collect::<Vec<_>>(),
            ["2"]
        );
    }

    #[test]
    fn date_group_handles_future_dates_without_overflow() {
        assert_eq!(date_group(1_000, 1_000), "Today");
        assert_eq!(date_group(1_000, 1_000 + 86_400), "Yesterday");
        assert_eq!(date_group(0, i64::MAX), "Earlier");
    }
}
