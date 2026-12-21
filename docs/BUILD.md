# Build guide

## Android ARM64 (recommended)

GitHub Actions is the canonical Android build environment and requires no local Android Studio installation:

1. Push to `main`/`master`, open a pull request, or run **Android ARM64 APK** manually from the Actions tab.
2. Wait for the `Build and verify Zetilace Gallery APK` job.
3. Download the `zetilace-gallery-android-arm64` artifact. It contains the APK, SHA-256 checksum, and metadata.

The job provisions Java 21, Android SDK platform/build tools 36, NDK `30.0.16248370`, the stable Rust ARM64 Android target, and `cargo-apk2` 1.6.0. It produces a release-profile APK. Without signing secrets it generates a temporary development key (installable, but later builds cannot update that installation); configure both `ANDROID_RELEASE_KEYSTORE_BASE64` and `ANDROID_RELEASE_KEYSTORE_PASSWORD` repository secrets for stable signing. Never commit the keystore.

## Local host checks

```sh
cargo fmt --all -- --check
cargo clippy --all-targets -- -D warnings
cargo test --all-targets
```

## Local Android build (optional)

With Rust 1.100.1, Android SDK and NDK installed/configured:

```sh
rustup target add aarch64-linux-android
cargo install cargo-apk2 --version 1.6.0
cargo apk2 build --target aarch64-linux-android --lib --release
```

The exact APK output location is determined by `cargo-apk2`; the workflow locates the generated APK and validates the package id, app label, ZIP structure, and `lib/arm64-v8a/libzetilace_gallery.so` before upload.

## Release

Push a `v*` tag to start a release. The reusable Android build workflow creates the verified artifact; the release workflow attaches the APK, checksum, and metadata to a GitHub Release. Release APKs use the default debug signing unless a future secure signing configuration is added.
