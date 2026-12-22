# Changelog

## Unreleased — Android media bridge and UI overhaul

- Added a JNI runtime bridge to a custom `GalleryActivity` (`NativeActivity` subclass) with API-appropriate media permission requests (including Android 14+ selected-media access), open-settings fallback, MediaStore queries, and a SAF folder picker with persisted URI grants and grant cleanup.
- Wired SQLite favorites/settings and on-device thumbnail/preview decoding into the Android app; added bounded, viewport-windowed thumbnail scheduling and a full-screen preview viewer with previous/next navigation and favorite toggling.
- Rebuilt the Slint UI with responsive gallery grid, albums, videos, settings, search, filters, sorting, permission/partial-access/error states, centralized light/dark tokens, adaptive launcher icon, and a custom SVG icon set replacing glyph icons.
- Fixed icon centering and label sizing in non-layout containers, scroll view sizing, and added Android workflow checks for `classes.dex`, the launcher activity, and `READ_MEDIA_VISUAL_USER_SELECTED`.
- Still intentionally not implemented: video playback, animated GIF playback, zoom/swipe gestures, share/delete media actions, and persistent thumbnail disk caching; see `docs/KNOWN_LIMITATIONS.md`.

## 0.1.0 — initial implementation

- Created the Zetilace Gallery Rust/Slint Android application shell and Android ARM64 packaging workflow.
- Added tested media classification, query/filter/sort/date-grouping logic, SQLite persistence and migrations, and bounded image-thumbnail generation/cache logic.
- Added centralized light/dark warm-neutral and terracotta UI tokens, interactive navigation/search/filter/sort/settings controls, and an honest no-media state.
- Added CI, Android APK artifact, and tag-based GitHub Release workflows plus architecture/build/testing/limitations documentation.
- Android media-provider access, SAF, actual viewers, and media actions are explicitly pending; see `docs/KNOWN_LIMITATIONS.md`.
