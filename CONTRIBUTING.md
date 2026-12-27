# Contributing

**English** · [Bahasa Indonesia](#bahasa-indonesia)

Bug reports, translations and ideas are welcome. For a larger change, open an issue first so that nobody works in vain.

The project has no license yet, so please ask in an issue before you send code. Report security problems privately, as described in [SECURITY.md](SECURITY.md).

## Rules

- The safety of the user's files comes first, then speed, then looks. Never delete a source before its copy is verified, and never overwrite without being asked.
- No internet permission, ads, analytics or trackers.
- No keys, passwords, tokens or personal photos in the repository.
- Text in the interface goes into `strings.xml`, in English and Indonesian.
- Code and commit messages are in English. [`docs/`](docs/) is in Indonesian; start with [ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Check your change

```sh
cargo fmt --manifest-path rust/Cargo.toml --all -- --check
cargo clippy --manifest-path rust/Cargo.toml --all-targets -- -D warnings
cargo test --manifest-path rust/Cargo.toml
```

These run in Termux too. Kotlin is compiled by GitHub Actions, where the `rust` and `build` jobs must pass. Say in the pull request what you tested on a device and what you did not. Use test files, never the only copy of your photos.

By taking part you agree to the [code of conduct](CODE_OF_CONDUCT.md).

---

## Bahasa Indonesia

Laporan bug, terjemahan, dan ide sangat diterima. Untuk perubahan besar, buka issue lebih dulu supaya pekerjaanmu tidak sia-sia.

Proyek ini belum punya lisensi, jadi tanyakan dulu lewat issue sebelum mengirim kode. Laporkan masalah keamanan secara privat seperti dijelaskan di [SECURITY.md](SECURITY.md#bahasa-indonesia).

- Keamanan file pengguna nomor satu, lalu kecepatan, lalu tampilan. Jangan menghapus sumber sebelum salinannya terverifikasi, dan jangan menimpa tanpa diminta.
- Tanpa izin internet, iklan, analitik, atau pelacak.
- Tanpa kunci, kata sandi, token, atau foto pribadi di repositori.
- Teks tampilan ditulis di `strings.xml`, dalam bahasa Inggris dan Indonesia.
- Kode dan pesan commit memakai bahasa Inggris.

Jalankan tiga perintah di atas sebelum mengirim perubahan. Kotlin dikompilasi oleh GitHub Actions, dan job `rust` serta `build` harus lolos. Tulis di pull request apa yang sudah dan belum kamu uji di perangkat. Pakai file uji, jangan satu-satunya salinan fotomu.

Dengan ikut serta, kamu menyetujui [kode etik](CODE_OF_CONDUCT.md#bahasa-indonesia).
