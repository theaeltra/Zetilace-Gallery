# Zetilace Gallery

**English** · [Bahasa Indonesia](README.id.md)

A fast, offline photo and video gallery for Android 8.0 and later. The core (index, sorting, search and file operations) is written in Rust, the interface in Kotlin with Jetpack Compose.

**[Download the latest APK](https://github.com/theaeltra/Zetilace-Gallery/releases/latest)**

## Built on Android

This app was developed entirely on an Android phone, without a PC or laptop. The code was written, reviewed and managed with Git in [Termux](https://termux.dev), with the help of an AI coding agent ([OpenCode](https://opencode.ai)). The Rust tests also run right on the phone.

The Android SDK does not run in Termux, so the APKs are compiled and signed by [GitHub Actions](.github/workflows/ci.yml), started from the same phone.

## Features

- **Library:** every photo and video by date, with pinch to change the grid size, a fast scroller, filters and sort orders
- **Albums:** create, rename, pin, sort and hide folders. Favorites have their own place at the top
- **Copy and move:** between folders and between internal storage, SD cards and USB drives, with progress, undo for moves within one storage, and a choice for names that are taken
- **Viewer:** deep zoom into very large photos, video playback, and details such as resolution, camera and location
- **Editing:** crop, turn and flip. The result is always a new copy
- **Trash:** restore within 30 days. The trash stays on the device even if the app is removed
- **Search:** by file name, folder, kind, month or year
- **Settings:** light and dark theme, English and Indonesian
- **Root (optional, off by default):** view and copy media from locked `Android/data` folders. Everything else works without root

## Safe with your files

- A move to another storage deletes the original only after the copy has been read back and compared.
- Existing files are never overwritten unless you choose Replace and confirm it.
- Interrupted jobs are recorded, and cleaned up the next time the app opens.

Even so, keep a backup of photos you cannot replace.

## Private

No internet permission, ads, analytics or trackers. See the [privacy policy](PRIVACY.md).

## Install

1. Open the [latest release](https://github.com/theaeltra/Zetilace-Gallery/releases/latest) and download the APK for your phone:

   | File ends with | For |
   | --- | --- |
   | `arm64-v8a.apk` | Most phones of recent years |
   | `armeabi-v7a.apk` | Older 32-bit phones |
   | `x86_64.apk`, `x86.apk` | Emulators and some Chromebooks |
   | `universal.apk` | All of them, if you are not sure |

2. Open the file and allow installing from this source if Android asks.
3. Open the app and allow access to files. It is needed to copy, move and delete media.

To verify a download, compare it with `SHA256SUMS.txt` in the same release, or check the signing certificate as described in [SECURITY.md](SECURITY.md).

## Speed

Measured in the Rust core on an arm64 phone with Android 16 and an index of 50,000 items. This does not include drawing the screen.

| Task | Time |
| --- | --- |
| Load the index | 4.0 ms |
| Sort by date | 4.9 ms |
| Search | 27.6 ms |

## Known limits

- USB drives need Android 11 or later. They were tested with a simulated drive only, not with a real one.
- Writing to SD cards on Android 8 to 10 uses a separate path that has not been proven on a device yet. Try it with files you have a copy of first.
- Media on drives that Android does not index have no duration, resolution or date taken in the app. The file date is used instead.

## Development

| Part | Location |
| --- | --- |
| Rust core and JNI bridge | `rust/` |
| Android app | `app/` |
| Emulator tests | `scripts/ci/` |
| Specification, architecture, design and progress (in Indonesian) | [`docs/`](docs/) |

The Rust tests run anywhere, including Termux:

```sh
cargo test --manifest-path rust/Cargo.toml
```

APKs are built by GitHub Actions on every push to `main`. See [CONTRIBUTING.md](CONTRIBUTING.md) to take part and [CHANGELOG.md](CHANGELOG.md) for what changed.

## License

No license has been chosen yet. The source code is public to read, but all rights remain with the owner until a license is added. Libraries used by the app keep their own licenses.
