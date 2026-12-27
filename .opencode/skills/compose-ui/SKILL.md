---
name: compose-ui
description: Pola layar, komponen, gestur, tema, dan navigasi Jetpack Compose untuk Zetilace Gallery dengan rasa galeri iOS. Pakai saat membuat atau mengubah tampilan, animasi, seleksi, penampil, atau teks UI.
---

# UI Compose

Baca `docs/DESIGN.md` lebih dulu. Untuk grid dan gambar, muat juga skill `gallery-performance`.

## Pola layar

- Satu Activity. Setiap layar punya ViewModel dengan satu `StateFlow<UiState>`, dibaca dengan `collectAsStateWithLifecycle()`.
- Composable layar dipisah: `LibraryRoute` memegang ViewModel, `LibraryScreen` hanya menerima state dan lambda sehingga bisa dipratinjau dan diuji.
- `UiState` mencakup memuat, kosong, gagal, dan isi. Tangani semuanya dengan `when`.
- Kejadian sekali jalan (snackbar, minta izin) menjadi bagian state yang ditandai selesai, bukan `SharedFlow` yang bisa hilang.
- Navigasi: state layar sederhana dengan `rememberSaveable` dan `BackHandler`/predictive back. Tambahkan pustaka navigasi hanya jika terbukti perlu.
- Simpan posisi scroll, tab, dan seleksi saat layar diputar atau proses dimatikan sistem. Untuk seleksi besar, simpan di ViewModel atau file, bukan Bundle, karena batas ukurannya sekitar 1 MB.

## Tema

- Token dari DESIGN disediakan lewat `ZetilaceTheme` dan `CompositionLocal`, dipetakan juga ke `MaterialTheme.colorScheme` agar komponen Material selaras.
- Tidak ada `Color(0x...)` di luar paket `ui/theme`.
- Komponen Material 3 dipakai sebagai dasar (sheet, dialog, switch), lalu disesuaikan. Tampilan akhir tidak boleh terlihat seperti Material bawaan.
- Ikon: `ImageVector` milik proyek dengan ketebalan garis seragam. Jangan memakai pustaka `material-icons-extended`.

## Edge-to-edge

- `enableEdgeToEdge()` di Activity. Grid memakai `contentPadding` dari `WindowInsets.safeDrawing`, bukan padding luar, supaya foto berjalan di belakang bar sistem.
- Uji navigasi tiga tombol, gestur, dan layar berponi.

## Gestur

- **Cubit kolom:** hitung skala selama gestur, ubah kolom saat melewati ambang, dan pertahankan item di bawah titik cubit. Satu jari tetap untuk scroll.
- **Seret untuk memilih:** aktif setelah tekan lama. Simpan indeks awal dan status sebelum seret, lalu hitung rentang dari awal ke posisi sekarang supaya menyeret balik membatalkan pilihan. Gulir otomatis di dekat tepi.
- **Zoom penampil:** titik di bawah jari harus tetap di tempat. Saat skala 1, geser horizontal milik pager. Saat diperbesar, geser milik foto sampai tepinya, lalu diteruskan ke pager.
- **Tarik untuk menutup:** hanya saat skala 1 dan arah dominan vertikal. Latar memudar sesuai jarak. Lepas dengan kecepatan atau jarak cukup = tutup, selain itu kembali.
- Pakai `pointerInput(key)` dengan key yang benar, dan `rememberUpdatedState` untuk lambda di dalamnya.
- Konsumsi event hanya setelah gestur dikenali, supaya scroll tidak mati.

## Transisi thumbnail ke penampil

Catat batas sel saat diketuk, lalu animasikan satu lapisan di atas grid memakai bitmap thumbnail yang sudah ada di cache. Setelah selesai, serahkan ke penampil. Saat menutup, gulirkan grid ke item terakhir yang dilihat, ambil batas selnya, dan animasikan balik. Jangan menunggu gambar resolusi penuh sebelum animasi dimulai.

## Teks

- Semua lewat `strings.xml` dan `values-in/strings.xml`. Pakai `plurals` untuk jumlah.
- Tanggal, angka, dan ukuran file mengikuti locale (`DateFormat`, `Formatter.formatFileSize`).
- Teks tombol menyebutkan aksi: "Pindahkan", bukan "OK".

## Aksi merusak

- Hapus permanen dan "Ganti" selalu meminta konfirmasi yang menyebut jumlah dan akibat. Tombol amannya yang lebih mudah dijangkau.
- Tombol dinonaktifkan setelah ditekan supaya operasi tidak berjalan dua kali.

## Memeriksa hasil

Tidak ada emulator di HP. Test CI mengambil screenshot. Unduh artifact `screenshots`, buka PNG dengan tool `read`, lalu bandingkan dengan DESIGN: terang dan gelap, bahasa Indonesia, font 200%, serta landscape. Perbaiki teks terpotong, tumpang tindih, dan kontras sebelum mencentang tugas.
