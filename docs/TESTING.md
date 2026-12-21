# Testing

## Automated checks

The CI workflow runs:

- `cargo fmt --all -- --check`
- `cargo metadata --locked --format-version 1 --no-deps`
- `cargo clippy --locked --all-targets -- -D warnings`
- `cargo test --locked --all-targets`

Current unit/integration coverage in the Rust modules exercises MIME/extension classification and exclusion, case-insensitive search, filters and sorting, date buckets, SQLite migration/upsert/favorites/settings/playback/search/reconciliation, a 1,500-row batch, thumbnail key invalidation, asynchronous thumbnail output, and corrupt-image recovery.

The Android workflow builds the release-profile `aarch64-linux-android` library, packages an APK, checks APK ZIP integrity, package/application labels, min/target SDK, declared read permissions, and the ARM64 `.so`, then uploads a checksum and commit metadata.

## Not validated by compilation

No Android emulator or physical device is attached to this environment. APK compilation does **not** prove first-launch rendering, permission prompts, MediaStore access, SAF access, actual photo/GIF playback, video composition, orientation changes, or long-run device memory behavior. Those tests remain mandatory when the corresponding Android integrations exist.
