# Testing

## Automated checks

The CI workflow runs on Linux host:

- `cargo fmt --all -- --check`
- `cargo metadata --locked --format-version 1 --no-deps`
- `cargo clippy --locked --all-targets -- -D warnings`
- `cargo test --locked --all-targets`

Current unit/integration coverage in the Rust modules exercises MIME/extension classification and exclusion, case-insensitive search, filters and sorting, date buckets, Android provider JSON payload parsing (including skipping invalid rows), SQLite migration/upsert/favorites/settings/playback/search/reconciliation, a 1,500-row batch, thumbnail key invalidation, asynchronous thumbnail output, and corrupt-image recovery.

The Android workflow builds the release-profile `aarch64-linux-android` library, packages the APK with the Java `GalleryActivity` sources, and verifies APK ZIP integrity, `classes.dex`, the ARM64 `.so`, package/application labels, min/target SDK, the `GalleryActivity` launcher entry, and declared media permissions (`READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED`). It then uploads the APK, checksum, and commit metadata.

## Not validated by compilation

No Android emulator or physical device is attached to this environment. APK compilation and headless Slint rendering do **not** prove real-device permission prompts (including Android 14+ selected-media access), MediaStore/SAF provider behavior, JNI callback behavior across OEM WebViews/providers, actual photo/GIF preview playback, video composition, orientation changes, or long-run device memory behavior. Those tests remain mandatory and should be performed on device before calling the gallery runtime-complete. Video playback and animated GIF playback are intentionally not implemented yet.
