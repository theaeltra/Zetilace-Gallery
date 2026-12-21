# Known limitations

This is the first buildable release foundation, not yet a full replacement for the Android system gallery. Features below are intentionally reported as incomplete rather than represented as working:

- **MediaStore indexing and runtime permissions:** media-read permissions appear in the manifest, but there is no runtime permission request or provider query. The UI therefore shows an empty state and does not access device media.
- **SAF and external storage:** folder picker, persisted URI grants, removable storage reconciliation, and USB OTG access are not connected. The folder action reports the limitation.
- **Photo viewer and media operations:** fullscreen image viewer, zoom/swipe, metadata/EXIF, sharing, wallpaper, rename/copy/move, and Android deletion confirmation are not implemented.
- **GIF playback:** GIF MIME classification and first-frame thumbnail decoding are available in Rust; animated fullscreen playback and lifecycle pause/resume are not implemented.
- **Video playback:** the project contains no Android MediaPlayer/MediaCodec backend, video surface prototype, timeline, speed controls, or recovery integration. Do not rely on this APK to play videos.
- **Albums and favorites UI:** album grouping and favorite persistence/query foundations exist in the core/database, but are not populated from Android media or exposed as a complete management flow in the app.
- **Persistence wiring:** SQLite and settings operations are implemented and tested but not yet connected to Android app startup, which currently has no indexed library. The theme toggle is session-only.
- **Thumbnail engine wiring:** the bounded worker/cache is implemented and tested for local image paths, but Android content-URI decoding, visible-grid scheduling, and cache cleanup controls are not wired into the UI.
- **Visual/runtime verification:** no APK runtime test has been done on an emulator or physical Android device. NativeActivity/Slint rendering, touch layout, and Android 8+ compatibility still need device confirmation.
- **Release signing:** without secrets, each workflow run creates a temporary signing key so the APK is installable; it cannot be used to update an APK signed by a later run. Stable release signing requires the `ANDROID_RELEASE_KEYSTORE_BASE64` and `ANDROID_RELEASE_KEYSTORE_PASSWORD` GitHub Actions secrets. Do not treat the fallback as a production signing key.

The app requests no network permission and does not upload media. The next required engineering stage is a minimal, tested Android MediaStore/SAF bridge; video rendering should follow only after a Slint/native surface integration prototype is verified.
