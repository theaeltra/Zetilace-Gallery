# Direct dependency and license inventory

Versions are pinned exactly in `Cargo.toml` and `Cargo.lock`.

| Component | Version | Role | Published license metadata |
|---|---:|---|---|
| Slint (`slint`) | 1.19.1 | Android UI/runtime backend | GPL-3.0-only OR Slint Royalty-free 2.0 OR Slint Software 3.0 |
| Slint (`slint-build`) | 1.19.1 | Compile `.slint` UI during Cargo build | GPL-3.0-only OR Slint Royalty-free 2.0 OR Slint Software 3.0 |
| `rusqlite` | 0.44.0 | SQLite persistence | MIT |
| `image` | 0.25.10 | Supported raster decoding and thumbnails | MIT OR Apache-2.0 |
| `serde` | 1.0.230 | Payload deserialization derives | MIT OR Apache-2.0 |
| `serde_json` | 1.0.157 | Parse Android provider JSON payloads | MIT OR Apache-2.0 |
| `sha2` | 0.11.0 | Stable thumbnail cache keys | MIT OR Apache-2.0 |
| `jni` | 0.21.1 | Android JNI calls and callbacks (Android target only) | MIT OR Apache-2.0 |
| `ndk-context` | 0.1.1 | Access Android VM/context for JNI (Android target only) | MIT OR Apache-2.0 |
| `thiserror` | 2.0.21 | Typed database errors | MIT OR Apache-2.0 |
| `cargo-apk2` (CI tool) | 1.6.0 | Android APK packaging | MIT OR Apache-2.0 |

The repository's `LICENSE` covers this project's own source code; it does not replace third-party license obligations. Slint's published alternatives are not interchangeable legal advice: select and follow a Slint license that applies to the intended distribution before publishing binaries. The workflows do not bundle a license report for all transitive crates yet.
