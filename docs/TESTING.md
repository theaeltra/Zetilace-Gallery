# Testing

## Automated checks

The CI workflow runs on Linux host:

- `cargo fmt --all -- --check`
- `cargo metadata --locked --format-version 1 --no-deps`
- `cargo clippy --locked --all-targets -- -D warnings`
- `cargo test --locked --all-targets`

Current unit/integration coverage in the Rust modules exercises MIME/extension classification and exclusion, case-insensitive search, filters and sorting, date buckets, Android provider JSON payload parsing (including skipping invalid rows), SQLite migration/upsert/favorites/settings/playback/search/reconciliation, a 1,500-row batch, thumbnail key invalidation, asynchronous thumbnail output, and corrupt-image recovery.

The Android workflow builds the release-profile `aarch64-linux-android` library, packages the APK with the Java `GalleryActivity` sources, and verifies APK ZIP integrity, `classes.dex`, the ARM64 `.so`, package/application labels, min/target SDK, the `GalleryActivity` launcher entry, and declared media permissions (`READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED`). It then uploads the APK, checksum, and commit metadata.

## Verified builds

- **2026-12-22 — commit `5753521`:** CI run [51007093522](https://github.com/theaeltra/Zetilace-Gallery/actions/runs/51007093522) passed formatting, metadata, Clippy, and all Rust tests. Android run [51007093502](https://github.com/theaeltra/Zetilace-Gallery/actions/runs/51007093502) passed APK packaging and the `aapt` checks for package id, label, min/target SDK, launcher activity, and media permissions.
- Artifact `zetilace-gallery-android-arm64` from that run: APK SHA-256 `98b540bacbe6a05bc6ab5ee3ae1085d40a5d6c0145002c414da63ece8f95b5b5`. Independent inspection confirmed ZIP integrity, `classes.dex` containing `GalleryActivity` plus the five native callback declarations, and an ELF64 AArch64 `lib/arm64-v8a/libzetilace_gallery.so` exporting `Java_com_zetilace_gallery_GalleryActivity_nativeGalleryLoaded`, `..._nativeThumbnailReady`, `..._nativeThumbnailFailed`, `..._nativePreviewReady`, and `..._nativePreviewFailed`.
- **2026-12-22 — final commit `8ab2f75`:** CI run [51008772433](https://github.com/theaeltra/Zetilace-Gallery/actions/runs/51008772433) and Android run [51008772420](https://github.com/theaeltra/Zetilace-Gallery/actions/runs/51008772420) both passed after the small-screen label adjustments. APK SHA-256 `de805db1d313170c4630d3f8b2540ed3109588f96fad015bf00845dc81d66edf` was downloaded and independently rechecked (ZIP integrity, AArch64 ELF exports, `classes.dex` contents).
- These checks prove build and packaging integration only. They do not prove runtime permission dialogs, MediaStore/SAF behavior, JNI delivery on a device, touch layout, or memory behavior.

## Not validated by compilation

No Android emulator or physical device is attached to this environment. APK compilation and headless Slint rendering do **not** prove real-device permission prompts (including Android 14+ selected-media access), MediaStore/SAF provider behavior, JNI callback behavior across OEM WebViews/providers, actual photo/GIF preview playback, video composition, orientation changes, or long-run device memory behavior. Those tests remain mandatory and should be performed on device before calling the gallery runtime-complete. Video playback and animated GIF playback are intentionally not implemented yet.
