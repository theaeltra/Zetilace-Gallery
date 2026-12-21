# Zetilace Gallery

A privacy-first Android gallery foundation built with Rust and Slint. The application is designed to work offline and keeps media processing and metadata on-device.

> **Current status:** The Android app shell and tested Rust media/database/thumbnail components are in place. The Android MediaStore/SAF bridge and in-app viewers are not yet implemented; this build currently presents an honest empty state rather than fake media.

## Project structure

- `src/media.rs` — media types, MIME/extension classification, search, filtering, sorting, and date grouping.
- `src/database.rs` — versioned SQLite schema, indexed queries, favorites, playback positions, settings, batch indexing, and source reconciliation.
- `src/thumbnails.rs` — bounded background thumbnail worker, content-addressed cache keys, image decode limits, and disk cache pruning.
- `src/ui/` — Slint application screen and centralized warm-neutral/terracotta light and dark palette.
- `src/android_app.rs` — Slint NativeActivity entry point and navigation/control callbacks.
- `.github/workflows/` — Rust checks, Android ARM64 APK build, and tag-based release automation.

## Build and test

Host-compatible Rust checks (requires the pinned Rust 1.100.1 toolchain and Cargo):

```sh
cargo fmt --all -- --check
cargo clippy --all-targets -- -D warnings
cargo test --all-targets
```

Build the Android ARM64 APK on a machine with Android SDK/NDK configured:

```sh
rustup target add aarch64-linux-android
cargo install cargo-apk2 --version 1.6.0
cargo apk2 build --target aarch64-linux-android --lib --release
```

The supported, reproducible path is the **Android ARM64 APK** workflow. It verifies the APK package id and ARM64 native library, then uploads `zetilace-gallery-android-arm64` with checksum and build metadata. Open the Actions tab in GitHub and download that artifact. Builds without signing secrets use a temporary key, so they cannot update APKs from a later run; see [docs/BUILD.md](docs/BUILD.md) for stable signing.

## Android compatibility

- Package: `com.zetilace.gallery`
- App label: **Zetilace Gallery**
- ABI: `arm64-v8a`
- Minimum SDK: 26 (Android 8.0), required by the Slint Android backend.
- Target SDK: 36.

## Privacy

No account, cloud service, advertising, analytics, or network permission is configured. The manifest declares Android media-read permissions for the future native provider integration; this version does not yet request them at runtime or read device media.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/BUILD.md](docs/BUILD.md), [docs/TESTING.md](docs/TESTING.md), [docs/DEPENDENCIES.md](docs/DEPENDENCIES.md), and [docs/KNOWN_LIMITATIONS.md](docs/KNOWN_LIMITATIONS.md).
