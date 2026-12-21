use std::fs;
use std::path::{Path, PathBuf};
use std::sync::mpsc::{self, Receiver, SyncSender, TrySendError};
use std::thread::{self, JoinHandle};

use image::{ImageFormat, ImageReader, Limits};
use sha2::{Digest, Sha256};

const MAX_IMAGE_DIMENSION: u32 = 12_000;
const MAX_DECODE_BYTES: u64 = 64 * 1024 * 1024;
const MAX_CACHE_FILES: usize = 256;
const MAX_CACHE_BYTES: u64 = 64 * 1024 * 1024;
const MAX_PENDING: usize = 6;

struct Request {
    source: PathBuf,
    cache_file: PathBuf,
    response: SyncSender<Result<PathBuf, String>>,
}

/// One worker and a bounded queue keep thumbnail decoding off the UI thread
/// without allowing an unbounded number of image buffers or jobs to accumulate.
pub struct ThumbnailEngine {
    sender: Option<SyncSender<Request>>,
    worker: Option<JoinHandle<()>>,
}

impl ThumbnailEngine {
    pub fn new(cache_dir: impl Into<PathBuf>) -> Result<Self, std::io::Error> {
        let cache_dir = cache_dir.into();
        fs::create_dir_all(&cache_dir)?;
        let (sender, receiver) = mpsc::sync_channel::<Request>(MAX_PENDING);
        let worker = thread::Builder::new()
            .name("gallery-thumbnail".into())
            .spawn(move || {
                while let Ok(request) = receiver.recv() {
                    let result = create_thumbnail(&request.source, &request.cache_file);
                    let _ = request.response.send(result);
                    prune_cache(&cache_dir);
                }
            })?;
        Ok(Self {
            sender: Some(sender),
            worker: Some(worker),
        })
    }

    pub fn request(
        &self,
        source: impl AsRef<Path>,
        modified: i64,
        cache_dir: impl AsRef<Path>,
    ) -> Result<Receiver<Result<PathBuf, String>>, ThumbnailQueueError> {
        let source = source.as_ref().to_path_buf();
        let cache_identity = source.to_string_lossy();
        let cache_file = cache_dir.as_ref().join(format!(
            "{}.jpg",
            cache_key(cache_identity.as_ref(), modified)
        ));
        let (response, receiver) = mpsc::sync_channel(1);
        let request = Request {
            source,
            cache_file,
            response,
        };
        let sender = self.sender.as_ref().ok_or(ThumbnailQueueError::Stopped)?;
        sender.try_send(request).map_err(|error| match error {
            TrySendError::Full(_) => ThumbnailQueueError::Busy,
            TrySendError::Disconnected(_) => ThumbnailQueueError::Stopped,
        })?;
        Ok(receiver)
    }
}

impl Drop for ThumbnailEngine {
    fn drop(&mut self) {
        // Close the queue before joining, otherwise the worker would block in
        // recv() while this Drop implementation still owns the sender.
        drop(self.sender.take());
        if let Some(worker) = self.worker.take() {
            let _ = worker.join();
        }
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum ThumbnailQueueError {
    Busy,
    Stopped,
}

impl std::fmt::Display for ThumbnailQueueError {
    fn fmt(&self, formatter: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::Busy => formatter.write_str("thumbnail queue is full"),
            Self::Stopped => formatter.write_str("thumbnail worker has stopped"),
        }
    }
}

impl std::error::Error for ThumbnailQueueError {}

pub fn cache_key(uri_or_path: &str, modified: i64) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut hasher = Sha256::new();
    hasher.update(uri_or_path.as_bytes());
    hasher.update(modified.to_le_bytes());
    let digest = hasher.finalize();
    let mut encoded = String::with_capacity(digest.len() * 2);
    for &byte in digest.iter() {
        encoded.push(HEX[(byte >> 4) as usize] as char);
        encoded.push(HEX[(byte & 0x0f) as usize] as char);
    }
    encoded
}

fn create_thumbnail(source: &Path, destination: &Path) -> Result<PathBuf, String> {
    if destination.is_file() {
        return Ok(destination.to_path_buf());
    }
    let mut reader = ImageReader::open(source)
        .map_err(|error| format!("cannot open source: {error}"))?
        .with_guessed_format()
        .map_err(|error| format!("cannot identify image: {error}"))?;
    let mut limits = Limits::default();
    limits.max_image_width = Some(MAX_IMAGE_DIMENSION);
    limits.max_image_height = Some(MAX_IMAGE_DIMENSION);
    limits.max_alloc = Some(MAX_DECODE_BYTES);
    reader.limits(limits);
    let image = reader
        .decode()
        .map_err(|error| format!("cannot decode image: {error}"))?;
    let thumbnail = image.thumbnail(512, 512);
    thumbnail
        .save_with_format(destination, ImageFormat::Jpeg)
        .map_err(|error| format!("cannot write thumbnail: {error}"))?;
    Ok(destination.to_path_buf())
}

fn prune_cache(cache_dir: &Path) {
    let Ok(entries) = fs::read_dir(cache_dir) else {
        return;
    };
    let mut files = entries
        .filter_map(Result::ok)
        .filter_map(|entry| {
            let metadata = entry.metadata().ok()?;
            if !metadata.is_file() {
                return None;
            }
            Some((entry.path(), metadata.len(), metadata.modified().ok()))
        })
        .collect::<Vec<_>>();
    let mut total_bytes = files.iter().map(|(_, size, _)| *size).sum::<u64>();
    if files.len() <= MAX_CACHE_FILES && total_bytes <= MAX_CACHE_BYTES {
        return;
    }
    files.sort_by_key(|(_, _, modified)| *modified);
    while files.len() > MAX_CACHE_FILES || total_bytes > MAX_CACHE_BYTES {
        let Some((path, size, _)) = files.first().cloned() else {
            break;
        };
        files.remove(0);
        total_bytes = total_bytes.saturating_sub(size);
        let _ = fs::remove_file(path);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn temp_dir(label: &str) -> PathBuf {
        let nonce = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|duration| duration.as_nanos())
            .unwrap_or_default();
        std::env::temp_dir().join(format!("zetilace-gallery-{label}-{nonce}"))
    }

    #[test]
    fn cache_key_is_stable_and_invalidates_on_change() {
        assert_eq!(
            cache_key("content://media/1", 42),
            cache_key("content://media/1", 42)
        );
        assert_ne!(
            cache_key("content://media/1", 42),
            cache_key("content://media/1", 43)
        );
        assert_ne!(
            cache_key("content://media/1", 42),
            cache_key("content://media/2", 42)
        );
    }

    #[test]
    fn thumbnail_generation_is_async_and_corrupt_media_is_an_error() {
        let root = temp_dir("thumbnail");
        let cache = root.join("cache");
        fs::create_dir_all(&root).unwrap();
        let image_path = root.join("source.png");
        image::RgbaImage::from_pixel(800, 600, image::Rgba([180, 90, 60, 255]))
            .save(&image_path)
            .unwrap();
        let engine = ThumbnailEngine::new(&cache).unwrap();
        let receiver = engine.request(&image_path, 1, &cache).unwrap();
        let result = receiver.recv().unwrap().unwrap();
        assert!(result.is_file());
        let decoded = image::open(&result).unwrap();
        assert_eq!((decoded.width(), decoded.height()), (512, 384));

        let corrupt = root.join("bad.jpg");
        fs::write(&corrupt, b"not an image").unwrap();
        let receiver = engine.request(&corrupt, 1, &cache).unwrap();
        assert!(receiver.recv().unwrap().is_err());
        drop(engine);
        let _ = fs::remove_dir_all(root);
    }
}
