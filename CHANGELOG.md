# Changelog

## 0.1.0 — initial implementation

- Created the Zetilace Gallery Rust/Slint Android application shell and Android ARM64 packaging workflow.
- Added tested media classification, query/filter/sort/date-grouping logic, SQLite persistence and migrations, and bounded image-thumbnail generation/cache logic.
- Added centralized light/dark warm-neutral and terracotta UI tokens, interactive navigation/search/filter/sort/settings controls, and an honest no-media state.
- Added CI, Android APK artifact, and tag-based GitHub Release workflows plus architecture/build/testing/limitations documentation.
- Android media-provider access, SAF, actual viewers, and media actions are explicitly pending; see `docs/KNOWN_LIMITATIONS.md`.
