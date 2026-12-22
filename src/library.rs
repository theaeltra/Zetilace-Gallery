use serde::Deserialize;

use crate::media::{MediaItem, MediaKind, classify_media};

/// JSON payload produced by `GalleryActivity` after querying MediaStore or a
/// SAF document tree.
#[derive(Clone, Debug, Deserialize)]
pub struct GalleryPayload {
    #[serde(default)]
    pub state: i32,
    #[serde(default)]
    pub source: String,
    #[serde(default)]
    pub truncated: bool,
    #[serde(default)]
    pub error: Option<String>,
    #[serde(default)]
    pub items: Vec<BridgeMedia>,
}

#[derive(Clone, Debug, Deserialize)]
pub struct BridgeMedia {
    #[serde(default)]
    pub uri: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub mime: String,
    #[serde(default)]
    pub kind: String,
    #[serde(default)]
    pub date: i64,
    #[serde(default)]
    pub size: u64,
    #[serde(default)]
    pub width: u32,
    #[serde(default)]
    pub height: u32,
    #[serde(default)]
    pub album: String,
}

impl BridgeMedia {
    fn into_media_item(self, source: &str) -> Option<MediaItem> {
        let uri = self.uri.trim().to_string();
        if uri.is_empty() {
            return None;
        }
        let mime = self.mime.trim().to_string();
        let kind = MediaKind::parse(self.kind.trim())
            .or_else(|| classify_media(Some(&mime), &self.name))?;
        let filename = if self.name.trim().is_empty() {
            "Untitled".to_string()
        } else {
            self.name.trim().to_string()
        };
        let album = if self.album.trim().is_empty() {
            "Other".to_string()
        } else {
            self.album.trim().to_string()
        };
        let source_id = if source.trim().is_empty() {
            "android".to_string()
        } else {
            source.trim().to_string()
        };
        Some(MediaItem {
            id: uri.clone(),
            uri,
            source_id,
            filename,
            mime_type: mime,
            kind,
            file_size: self.size,
            date_added: self.date,
            date_modified: self.date,
            date_taken: None,
            width: (self.width > 0).then_some(self.width),
            height: (self.height > 0).then_some(self.height),
            duration_ms: None,
            album,
            is_favorite: false,
            playback_position_ms: 0,
        })
    }
}

pub fn parse_payload(json: &str) -> Result<GalleryPayload, serde_json::Error> {
    serde_json::from_str(json)
}

impl GalleryPayload {
    pub fn into_media_items(self) -> Vec<MediaItem> {
        let source = self.source;
        self.items
            .into_iter()
            .filter_map(|item| item.into_media_item(&source))
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_provider_payload_and_skips_invalid_rows() {
        let json = r#"{
            "state": 1,
            "source": "library",
            "truncated": false,
            "items": [
                {"uri":"content://media/external/images/media/1","name":"Beach.JPG",
                 "mime":"image/jpeg","kind":"photo","date":1700000000,"size":12345,
                 "width":4000,"height":3000,"album":"Camera"},
                {"uri":"content://media/external/video/media/2","name":"clip.mp4",
                 "mime":"video/mp4","kind":"video","date":1700000100,"size":999999,
                 "width":1920,"height":1080,"album":"Movies"},
                {"uri":"content://media/external/images/media/3","name":"loop.gif",
                 "mime":"image/gif","kind":"gif","date":1700000200,"size":500,
                 "width":320,"height":240,"album":""},
                {"uri":"","name":"bad.jpg","kind":"photo"}
            ]
        }"#;
        let payload = parse_payload(json).unwrap();
        assert_eq!(payload.state, 1);
        assert_eq!(payload.source, "library");
        assert!(!payload.truncated);
        let items = payload.into_media_items();
        assert_eq!(items.len(), 3);
        assert_eq!(items[0].kind, MediaKind::Photo);
        assert_eq!(items[0].width, Some(4000));
        assert_eq!(items[0].source_id, "library");
        assert_eq!(items[1].kind, MediaKind::Video);
        assert_eq!(items[2].kind, MediaKind::Gif);
        assert_eq!(items[2].album, "Other");
    }

    #[test]
    fn rejects_malformed_payload() {
        assert!(parse_payload("{not json").is_err());
    }
}
