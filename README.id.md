# Zetilace Gallery

[English](README.md) · **Bahasa Indonesia**

Galeri foto dan video yang cepat dan sepenuhnya offline untuk Android 8.0 ke atas. Intinya (indeks, urutan, pencarian, dan operasi file) ditulis dengan Rust, tampilannya dengan Kotlin dan Jetpack Compose.

**[Unduh APK terbaru](https://github.com/theaeltra/Zetilace-Gallery/releases/latest)**

## Dibangun di Android

Aplikasi ini dikembangkan sepenuhnya dari HP Android, tanpa PC atau laptop. Kode ditulis, diperiksa, dan dikelola dengan Git di [Termux](https://termux.dev), dibantu agen AI ([OpenCode](https://opencode.ai)). Test Rust juga dijalankan langsung di HP.

Android SDK tidak berjalan di Termux, jadi APK dikompilasi dan ditandatangani oleh [GitHub Actions](.github/workflows/ci.yml), yang dijalankan dari HP yang sama.

## Fitur

- **Pustaka:** semua foto dan video menurut tanggal, cubit untuk mengubah ukuran kisi, gulir cepat, filter, dan pilihan urutan
- **Album:** buat, ganti nama, sematkan, urutkan, dan sembunyikan folder. Favorit punya tempat sendiri di bagian atas
- **Salin dan pindah:** antar folder serta antara penyimpanan internal, SD card, dan drive USB, dengan kemajuan, Urungkan untuk pemindahan dalam satu penyimpanan, dan pilihan bila nama sudah dipakai
- **Penampil:** perbesar foto yang sangat besar, putar video, dan lihat info seperti resolusi, kamera, serta lokasi
- **Edit:** potong, putar, dan balik. Hasilnya selalu berupa salinan baru
- **Sampah:** pulihkan dalam 30 hari. Isi Sampah tetap ada di perangkat walau aplikasi dicopot
- **Pencarian:** menurut nama file, folder, jenis, bulan, atau tahun
- **Pengaturan:** tema terang dan gelap, bahasa Indonesia dan Inggris
- **Root (opsional, mati secara bawaan):** lihat dan salin media dari folder `Android/data` yang terkunci. Semua fitur lain berjalan tanpa root

## Aman untuk file kamu

- Saat memindahkan ke penyimpanan lain, file asli baru dihapus setelah salinannya dibaca ulang dan dibandingkan.
- File yang sudah ada tidak pernah ditimpa, kecuali kamu memilih Ganti dan mengonfirmasinya.
- Pekerjaan yang terputus tercatat, lalu dibereskan saat aplikasi dibuka lagi.

Walau begitu, tetap simpan cadangan untuk foto yang tidak tergantikan.

## Privat

Tanpa izin internet, iklan, analitik, atau pelacak. Baca [kebijakan privasi](PRIVACY.md#bahasa-indonesia).

## Pasang

1. Buka [rilis terbaru](https://github.com/theaeltra/Zetilace-Gallery/releases/latest) dan unduh APK yang sesuai:

   | Akhiran file | Untuk |
   | --- | --- |
   | `arm64-v8a.apk` | Kebanyakan HP beberapa tahun terakhir |
   | `armeabi-v7a.apk` | HP lama 32-bit |
   | `x86_64.apk`, `x86.apk` | Emulator dan sebagian Chromebook |
   | `universal.apk` | Semuanya, bila kamu ragu |

2. Buka file itu, lalu izinkan pemasangan dari sumber tersebut bila Android bertanya.
3. Buka aplikasi dan izinkan akses file. Izin ini dibutuhkan untuk menyalin, memindahkan, dan menghapus media.

Untuk memeriksa hasil unduhan, bandingkan dengan `SHA256SUMS.txt` di rilis yang sama, atau periksa sertifikatnya seperti dijelaskan di [SECURITY.md](SECURITY.md#bahasa-indonesia).

## Kecepatan

Diukur pada inti Rust di HP arm64 dengan Android 16 dan indeks berisi 50.000 item. Waktu menggambar layar tidak termasuk.

| Pekerjaan | Waktu |
| --- | --- |
| Memuat indeks | 4,0 ms |
| Mengurutkan menurut tanggal | 4,9 ms |
| Mencari | 27,6 ms |

## Batasan yang diketahui

- Drive USB membutuhkan Android 11 ke atas. Baru diuji dengan drive tiruan, belum dengan drive asli.
- Menulis ke SD card di Android 8 sampai 10 memakai jalur tersendiri yang belum terbukti di perangkat. Coba dulu dengan file yang ada salinannya.
- Media di drive yang tidak diindeks Android tidak punya durasi, resolusi, atau tanggal pengambilan di aplikasi. Tanggal file yang dipakai.

## Pengembangan

| Bagian | Lokasi |
| --- | --- |
| Inti Rust dan jembatan JNI | `rust/` |
| Aplikasi Android | `app/` |
| Uji emulator | `scripts/ci/` |
| Spesifikasi, arsitektur, desain, dan kemajuan | [`docs/`](docs/) |

Test Rust bisa dijalankan di mana saja, termasuk Termux:

```sh
cargo test --manifest-path rust/Cargo.toml
```

APK di-build oleh GitHub Actions setiap kali ada push ke `main`. Baca [CONTRIBUTING.md](CONTRIBUTING.md#bahasa-indonesia) untuk ikut serta dan [CHANGELOG.md](CHANGELOG.md) untuk daftar perubahan.

## Lisensi

Lisensi belum dipilih. Kode sumber terbuka untuk dibaca, tetapi semua hak tetap pada pemilik sampai lisensi ditambahkan. Pustaka yang dipakai aplikasi tetap mengikuti lisensinya masing-masing.
