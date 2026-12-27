# Zetilace Gallery: Panduan AI Agent

Aplikasi galeri foto dan video Android. Inti (indeks, urutan, operasi file) ditulis dengan **Rust**, tampilan dengan **Kotlin + Jetpack Compose**. APK di-build di **GitHub Actions**. Pemilik proyek bekerja dari HP Android (Termux) dan menguji APK secara manual.

Jawab pengguna dalam Bahasa Indonesia yang ringkas dan tidak terlalu teknis. Kode, nama file kode, dan pesan commit memakai Bahasa Inggris.

## Prioritas produk (urut)

1. **Data pengguna aman.** Tidak boleh ada foto atau video yang hilang atau rusak.
2. **Cepat dengan puluhan ribu media.** Acuan uji: 50.000 item.
3. **Copy, pindah, dan buat folder** berjalan benar, termasuk antar penyimpanan (internal, SD card, USB).
4. **Tampilan modern** dengan rasa galeri iOS.

Jika dua hal bertentangan, yang nomornya lebih kecil menang.

## Mulai setiap sesi

1. Baca `docs/PROGRESS.md` untuk tahu posisi terakhir.
2. Baca fase yang aktif di `docs/ROADMAP.md`.
3. Jalankan `git status` dan `git log --oneline -5`.
4. Muat skill yang sesuai dengan tugas (tabel di bawah) **sebelum** menulis kode.

| Dokumen | Isi |
| --- | --- |
| `docs/SPEC.md` | Fitur, perilaku, dan yang di luar cakupan |
| `docs/ARCHITECTURE.md` | Struktur folder, batas Rust/Kotlin, versi toolchain, alur data |
| `docs/DESIGN.md` | Warna, layout, gestur, animasi, teks UI |
| `docs/ROADMAP.md` | Fase kerja dan syarat selesai |
| `docs/PROGRESS.md` | Status terkini, keputusan, masalah terbuka |
| `docs/TESTING.md` | Checklist uji manual untuk pemilik proyek |

| Skill | Muat saat |
| --- | --- |
| `rust-core` | Menyentuh `rust/` atau jembatan JNI |
| `android-storage` | Izin, MediaStore, SD card/USB, copy/pindah/hapus, buat folder |
| `gallery-performance` | Startup, grid, thumbnail, scroll, memori |
| `compose-ui` | Layar, komponen, gestur, tema |
| `github-actions-build` | Workflow, signing, build gagal, unduh APK |
| `root-access` | Fitur root opsional |

## Lingkungan kerja

- Tersedia di Termux: `rustc`, `cargo`, `clippy`, `rustfmt`, `git`, `gh`, `python3`, `node`, `clang`.
- **Tidak** tersedia: Java, Gradle, Android SDK, `adb`, emulator. Jangan mencoba build APK di HP.
- Kode Rust diuji lokal. Kode Kotlin hanya bisa dikompilasi di CI, jadi baca ulang seluruh diff Kotlin (import, tipe, nama API) sebelum push agar tidak membuang putaran CI.
- RAM HP terbatas. Jika cargo dihentikan sistem, pakai `cargo test -j 2`.

```sh
cargo fmt --manifest-path rust/Cargo.toml --all -- --check
cargo clippy --manifest-path rust/Cargo.toml --all-targets -- -D warnings
cargo test --manifest-path rust/Cargo.toml
```

## Alur kerja

1. Ambil tugas pertama yang belum dicentang di fase aktif. Selesaikan fase secara berurutan.
2. Tulis kode dan test-nya.
3. Jalankan tiga perintah Rust di atas jika `rust/` berubah.
4. Untuk perubahan pada operasi file, JNI, atau indeks, minta review dari subagent `reviewer`.
5. Commit kecil dan jelas, push ke `main`, lalu pantau CI sampai selesai (skill `github-actions-build`).
6. Jika CI merah, perbaiki sampai hijau sebelum mengambil tugas baru.
7. Centang tugas di `docs/ROADMAP.md` dan perbarui `docs/PROGRESS.md` di commit yang sama atau berikutnya.

Kerjakan terus tanpa meminta konfirmasi untuk keputusan teknis kecil. Catat keputusan di `docs/PROGRESS.md`. Berhenti dan tanya pengguna hanya jika:

- perlu mengubah fitur, arsitektur, atau keputusan yang sudah tertulis di `docs/`;
- perlu aksi yang hanya bisa dilakukan pengguna (kata sandi, uji di HP, pembayaran);
- penyebab CI merah yang sama tidak terpecahkan setelah tiga perbaikan berbeda.

## Larangan keras

- **Jangan** menjalankan `su`, atau menguji copy/pindah/hapus pada media asli di HP pengguna. Pakai folder sementara buatan test sendiri.
- **Jangan** menghapus file sumber sebelum salinannya terverifikasi. Jangan menimpa file yang sudah ada tanpa pilihan eksplisit pengguna.
- **Jangan** commit keystore, kata sandi, token, atau foto pribadi. Repo ini publik.
- **Jangan** `git push --force`, mengubah riwayat `main`, membuat tag, atau membuat GitHub Release tanpa permintaan pengguna.
- **Jangan** menambah izin `INTERNET`, analitik, iklan, atau pelacak. Galeri ini sepenuhnya offline.
- **Jangan** melakukan I/O, query, atau decode di main thread.
- **Jangan** melemahkan test, lint, atau workflow supaya CI hijau.
- **Jangan** mengklaim sesuatu "sudah jalan" kalau baru lolos kompilasi. Sebutkan apa yang diuji dan apa yang belum.

## Kode

- Ikuti pola yang sudah ada. Perubahan sekecil mungkin, tanpa abstraksi untuk kebutuhan yang belum ada.
- Dependency baru hanya jika daftar di `docs/ARCHITECTURE.md` tidak mencukupi. Catat alasannya di `docs/PROGRESS.md`.
- API library sering berubah. Cek dokumentasi terbaru (Context7 atau situs resmi) sebelum memakainya, jangan mengandalkan ingatan.
- Semua teks UI ada di `strings.xml`: Inggris sebagai bawaan, Indonesia di `values-in`.
- Komentar hanya untuk alasan yang tidak terlihat dari kodenya.

## Definisi selesai

Sebuah tugas selesai jika syaratnya di roadmap terpenuhi, CI hijau pada commit tersebut, dan tidak ada larangan yang dilanggar. Proyek selesai jika semua fase dicentang, APK release yang ditandatangani tersedia sebagai artifact CI, dan `docs/TESTING.md` siap dipakai pengguna.
