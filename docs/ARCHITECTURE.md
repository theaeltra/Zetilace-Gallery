# Architecture

Zetilace Gallery is a Rust-first application. Slint presents the Android-native activity UI; the core models, query rules, SQLite persistence, and thumbnail work are Rust modules.

## Layers

1. **Presentation (`src/ui`, `src/android_app.rs`)** — Slint screen, theme tokens, navigation, search/filter/sort controls, settings, and explicit empty/error feedback.
2. **Media model (`src/media.rs`)** — visual-media classification based on MIME metadata first, safe extension fallback only when MIME is absent, combined search/filter/sort, and date buckets.
3. **Persistence (`src/database.rs`)** — SQLite versioned migration, unique media IDs, indexes for filtering and search, favorite/playback/settings persistence, transactional batch upserts, and per-source reconciliation.
4. **Thumbnail subsystem (`src/thumbnails.rs`)** — one worker thread, a bounded request queue, decode limits, 512px thumbnails, SHA-256 cache keys, and bounded cache pruning.
5. **Android packaging** — Slint's `android-activity` backend, `NativeActivity`, `cargo-apk2`, and an ARM64-only package.

## Data and safety decisions

- Original media is never copied into the database or thumbnail cache.
- Provider URIs and source IDs are modeled separately from file paths.
- A MIME type that says PDF/audio/archive is rejected even if the filename ends in `.jpg`.
- Batch indexing uses a SQLite transaction. Reconciliation deletes only rows associated with the selected source.
- Thumbnail jobs and disk cache are bounded; corrupt images report errors rather than panic.
- Android media-provider calls are deliberately not simulated. The Android screen currently has no indexed records until the native MediaStore/SAF integration is implemented.

## Android bridge boundary

The current APK uses Slint's documented Android `NativeActivity` integration. Android MediaStore permission prompts/queries, SAF document-tree access, share/delete intents, and the native video surface/player must be added behind a platform adapter before those features can be claimed as available. Native playback needs a device integration prototype to verify composition with Slint.
