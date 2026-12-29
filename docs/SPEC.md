# Spesifikasi Produk

## Ringkasan

- **Nama:** Zetilace Gallery
- **Application ID:** `com.zetilace.gallery` (debug: `com.zetilace.gallery.debug`)
- **Android:** 8.0 (API 26) ke atas, HP dan tablet, root maupun non-root
- **ABI:** `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`
- **Distribusi:** APK langsung dari GitHub, bukan Google Play
- **Jaringan:** tidak ada. Aplikasi tidak meminta izin internet.

## Fitur

### F1. Pustaka (Library)

- Semua foto dan video dalam satu grid, dikelompokkan per tanggal, terbaru di bawah atau di atas sesuai pengaturan (bawaan: terbaru di atas).
- Cubit untuk mengubah jumlah kolom: 3, 4, 5, 7 pada HP. Jumlah kolom menyesuaikan lebar layar pada tablet dan landscape.
- Scrollbar cepat dengan label bulan dan tahun.
- Filter: semua, foto, video, favorit.
- Urutkan: tanggal diambil, tanggal diubah, nama, ukuran.
- Lencana: durasi video, GIF, favorit.
- Perubahan dari aplikasi lain (kamera, unduhan) muncul otomatis tanpa memindahkan posisi scroll.

### F2. Album dan folder

- Album = folder nyata di penyimpanan, dengan sampul, nama, dan jumlah item.
- Dikelompokkan menurut penyimpanan: Internal, SD card, USB.
- Sematkan, urutkan, sembunyikan, dan ganti nama folder. Album tersembunyi hanya terlihat di halaman "Album tersembunyi".
- Favorit punya tempat sendiri di bagian atas layar Album.
- **Buat folder baru** di penyimpanan mana pun yang bisa ditulis. Folder kosong buatan aplikasi tetap terlihat di daftar.

### F3. Copy dan pindah media (fitur utama)

- Pilih satu atau banyak media, lalu **Salin ke** atau **Pindahkan ke**.
- Pemilih tujuan menampilkan semua folder, pencarian folder, folder terakhir dipakai, dan tombol **Folder baru**.
- Bekerja dalam satu penyimpanan dan antar penyimpanan.
- Konflik nama: **Simpan keduanya** (bawaan, menjadi `nama (1).jpg`), **Lewati**, atau **Ganti**. Ada opsi terapkan ke semua.
- Kemajuan terlihat di aplikasi dan notifikasi, bisa dibatalkan, dan tetap berjalan saat aplikasi di latar belakang.
- Isi file, metadata EXIF, dan waktu ubah file dipertahankan.
- Ringkasan akhir menyebutkan jumlah berhasil, dilewati, dan gagal beserta alasannya.
- Setelah pindah dalam satu penyimpanan, tersedia **Urungkan**.

### F4. Penampil

- Ketuk thumbnail untuk membuka dengan transisi dari posisi thumbnail, geser untuk berpindah.
- Cubit dan ketuk dua kali untuk zoom. Foto resolusi besar tetap tajam saat diperbesar tanpa kehabisan memori.
- Tarik ke bawah untuk menutup. Ketuk untuk menyembunyikan kontrol.
- Strip thumbnail di bagian bawah untuk berpindah cepat.
- Video: putar/jeda, geser waktu, bisu, kecepatan, ulang. Ketuk dua kali sisi kanan/kiri untuk maju/mundur (5–60 detik, bawaan 10). Putar otomatis bisa dinyalakan di Pengaturan, bawaannya mati. GIF dan WebP animasi berjalan.
- Aksi: bagikan, favorit, hapus, info, salin, pindahkan, edit, pasang sebagai wallpaper, buka dengan aplikasi lain.
- Info: nama, lokasi folder, ukuran, resolusi, tanggal, kamera, dan koordinat jika ada.
- Bisa menjadi pembuka foto/video dari aplikasi lain (`ACTION_VIEW`).

### F5. Seleksi banyak

- Tekan lama untuk mulai, lalu seret untuk memilih rentang. Layar bergulir otomatis di tepi.
- Pilih per tanggal dan pilih semua.
- Tetap lancar dengan ribuan item terpilih.

### F6. Hapus dan Sampah

- Hapus memindahkan ke Sampah aplikasi selama 30 hari, bisa dipulihkan ke folder asal.
- Hapus permanen selalu meminta konfirmasi dengan jumlah item.
- Isi Sampah tetap ada di penyimpanan jika aplikasi dicopot.

### F7. Pencarian

- Cari berdasarkan nama file, nama folder, jenis, serta bulan atau tahun. Hasil muncul saat mengetik.

### F8. Penyimpanan eksternal

- SD card dan USB OTG terdeteksi saat dipasang dan hilang dengan rapi saat dilepas.
- Media di USB yang tidak dibaca MediaStore dipindai langsung oleh aplikasi.
- Melepas penyimpanan saat operasi berjalan tidak merusak file sumber.

### F9. Edit dasar

- Potong, putar, dan balik. Hasil disimpan sebagai salinan, file asli tidak diubah.

### F10. Pengaturan

- Tema: ikuti sistem, terang, gelap. Bahasa: Indonesia dan Inggris.
- Urutan bawaan, folder tersembunyi, Sampah, akses root, tentang aplikasi.

### F11. Root (opsional)

- Mati secara bawaan. Semua fitur F1 sampai F10 harus berjalan penuh tanpa root.
- Jika diaktifkan pengguna, membuka folder media yang terkunci bagi aplikasi biasa.
- Aplikasi tidak pernah meminta root saat dibuka.

## Format

| Jenis | Format |
| --- | --- |
| Foto | JPEG, PNG, WebP, GIF, BMP, HEIC/HEIF (API 28+), AVIF (API 31+), DNG (pratinjau) |
| Video | Semua yang didukung Media3/ExoPlayer dan decoder perangkat |

File yang tidak bisa ditampilkan tetap muncul dengan ikon pengganti dan tetap bisa disalin, dipindahkan, atau dihapus.

## Izin ditolak

- Tanpa "Akses semua file" tetapi izin baca media diberikan: galeri bisa melihat. Aksi tulis menampilkan penjelasan dan tombol ke pengaturan.
- Hanya sebagian foto yang diizinkan (Android 14+): tampilkan foto tersebut dan tombol untuk menambah akses.
- Semua ditolak: satu layar penjelasan dengan tombol, bukan crash atau layar kosong.

## Target performa

Diukur pada build release, HP kelas menengah, 50.000 item. Ini target yang harus diukur, bukan klaim.

| Ukuran | Target |
| --- | --- |
| Buka aplikasi (cold start) sampai grid terlihat, setelah indeks pernah dibuat | ≤ 700 ms |
| Pertama kali membuat indeks, item pertama terlihat | ≤ 1,5 detik |
| Pertama kali membuat indeks, selesai | ≤ 10 detik |
| Memuat snapshot indeks di Rust | ≤ 50 ms |
| Mengurutkan dan menyusun ulang baris di Rust | ≤ 30 ms |
| Frame lambat saat scroll cepat | < 5% |
| Memori aplikasi saat menjelajah grid | ≤ 300 MB |

## Di luar cakupan versi 1

Cloud dan sinkronisasi, pengenalan wajah atau objek, filter dan stiker, potong video, peta, brankas terenkripsi, kolase, dan rilis Google Play.
