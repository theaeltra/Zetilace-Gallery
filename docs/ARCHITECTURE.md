# Architecture

Zetilace Gallery is a Rust-first application. Slint presents the Android-native activity UI; the core models, query rules, SQLite persistence, and thumbnail work are Rust modules.

## Layers

1. **Presentation (`src/ui`, `src/android_app.rs`)** — Slint screens (Gallery, Albums, Videos, Settings, full-screen preview overlay), theme tokens, SVG icon set, navigation, search/filter/sort controls, permission/partial-access notices, and explicit empty/error feedback.
2. **Media model (`src/media.rs`)** — visual-media classification based on MIME metadata first, safe extension fallback only when MIME is absent, combined search/filter/sort, and date buckets.
3. **Persistence (`src/database.rs`)** — SQLite versioned migration, unique media IDs, indexes for filtering and search, favorite/playback/settings persistence, transactional batch upserts, and per-source reconciliation.
4. **Thumbnail subsystem (`src/thumbnails.rs`)** — one worker thread, a bounded request queue, decode limits, 512px thumbnails, SHA-256 cache keys, and bounded cache pruning.
5. **Android bridge (`android/java/.../GalleryActivity.java`, `src/android_bridge.rs`, `src/library.rs`)** — `NativeActivity` subclass requesting API-appropriate media permissions, querying MediaStore or SAF document trees, decoding provider thumbnails and preview frames off the UI thread, and sending metadata/images back to Rust through static JNI callbacks and a bounded event channel queued on the Slint UI thread.
6. **Android packaging** — Slint's `android-activity` backend, custom `NativeActivity` subclass with Java sources packaged into `classes.dex`, `cargo-apk2`, and an ARM64-only package.

## Data and safety decisions

- Original media is never copied into the database or thumbnail cache.
- Provider URIs and source IDs are modeled separately from file paths.
- A MIME type that says PDF/audio/archive is rejected even if the filename ends in `.jpg`.
- Batch indexing uses a SQLite transaction. Reconciliation deletes only rows associated with the selected source.
- Thumbnail jobs and disk cache are bounded; corrupt images report errors rather than panic.
- MediaStore queries are capped at 5,000 items and SAF tree traversal at 600 directories; truncated results are reported in the UI instead of silently implying a complete library.
- SAF tree URIs are persisted only when the provider grants persistable permission; otherwise the grant stays valid for the current session only. Clearing or replacing a folder releases the old persisted read grant.

## Android bridge boundary

`android_main` creates the JNI bridge before `slint::android::init` consumes the activity handle, then opens the in-app SQLite database and starts the Slint event loop. Java handles Android's UI-thread APIs (`requestPermissions`, SAF picker, MediaStore/ContentResolver) and posts results through `nativeGalleryLoaded`, `nativeThumbnailReady`/`nativeThumbnailFailed`, and `nativePreviewReady`/`nativePreviewFailed`. Rust drains those events and decodes JPEG payloads into Slint images on its timer.

Thumbnail work is windowed: the Slint grid reports the visible item range (plus a prefetch margin), Rust requests only that range, and rows that scroll out of the window release their decoded images. This keeps memory bounded for large libraries instead of holding every thumbnail for up to 5,000 items.

Not yet implemented behind this boundary: video playback surfaces/MediaPlayer, animated GIF decode/playback, share/delete intents, zoom/swipe viewer gestures, EXIF details, and write operations. Video items show a decoded preview frame with a notice; GIFs show a static preview frame.
