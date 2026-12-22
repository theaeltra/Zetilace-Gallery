# Known limitations

This is a working gallery foundation, not yet a full replacement for the Android system gallery. Features below are intentionally reported as incomplete rather than represented as working:

- **Device verification:** the Rust/Java/Slint code compiles in CI and the UI can be checked with a local headless render, but no physical Android device or emulator is attached to this workspace. Permission dialogs, MediaStore/SAF behavior on specific OEM skins, touch layout, and long-run memory use still need on-device testing.
- **Video playback:** videos are indexed with kind badges and preview frames, but there is no MediaPlayer/MediaCodec playback surface, timeline, or audio. The viewer shows a preview frame and an explicit notice.
- **Animated GIFs:** GIFs are classified and previewed as static frames; animation playback is not implemented.
- **Viewer gestures and metadata:** pinch zoom, swipe between items, rotation, EXIF detail panels, and filmstrip navigation are not implemented; previous/next buttons and favorite toggling are.
- **Media operations:** sharing, wallpaper, rename/copy/move, delete (with system confirmation), and editing are not implemented. Only favorites and local metadata persist.
- **Folders and storage:** the SAF folder picker browses one selected document tree and caps traversal at 600 directories / 5,000 items. Removable-storage browsing outside the chosen tree, USB OTG-specific flows, and multi-folder libraries are not implemented. Partial-access **Manage** re-requests permissions; if Android has permanently denied them, use **Open app settings**.
- **Library scale and caching:** MediaStore and SAF results are capped at 5,000 items per refresh, albums are grouped from folder names only, and thumbnails are held only for the visible grid window (no persistent disk cache, so scrolling reloads them). Large-library scrolling performance still needs on-device measurement.
- **Thumbnail/preview pipeline:** the Rust `src/thumbnails.rs` module remains tested core code for local paths, while Android content URIs are decoded by Java `ContentResolver`/`BitmapFactory` and re-encoded as JPEG for Slint. Unsupported formats fall back to placeholders or an error message.
- **Release signing:** without secrets, each workflow run creates a temporary signing key so the APK is installable; it cannot be used to update an APK signed by a later run. Stable release signing requires the `ANDROID_RELEASE_KEYSTORE_BASE64` and `ANDROID_RELEASE_KEYSTORE_PASSWORD` GitHub Actions secrets. Do not treat the fallback as a production signing key.

The app requests no network permission and does not upload media. Prioritize on-device verification of the permission/MediaStore/SAF flows before adding video playback and destructive media actions.
