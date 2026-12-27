---
name: root-access
description: Fitur root opsional Zetilace Gallery dengan libsu untuk membuka folder media terkunci. Pakai hanya untuk pekerjaan Fase 7 atau kode di paket root.
---

# Root Opsional

Aplikasi harus lengkap tanpa root. Root hanya menambah akses ke folder terkunci, contohnya media di `Android/data` milik aplikasi lain.

## Aturan

- Sakelar di Pengaturan, mati secara bawaan. Sebelum sakelar dinyalakan, tidak ada kode yang memanggil `su`, memeriksa root, atau membuat shell libsu.
- Dialog izin root hanya muncul sebagai akibat langsung dari pengguna menyalakan sakelar.
- Jika root ditolak, tidak ada, atau dicabut: sakelar kembali mati, tampilkan satu kalimat penjelasan, dan fitur lain tetap normal.
- Jangan pernah menjalankan `su` di Termux milik pengguna untuk mencoba-coba.
- Cakupan versi 1: **jelajah, lihat, dan salin keluar**. Tidak ada tulis, pindah, atau hapus di folder terkunci, karena dapat merusak data aplikasi lain.
- Jangan me-remount partisi, mengubah SELinux, atau menyentuh `/data/data` dan `/system`.

## Implementasi

- `com.github.topjohnwu.libsu:core` 6.0.0 dari JitPack. Batasi repositori JitPack ke grup tersebut dengan `exclusiveContent`. Cek README libsu sebelum memakai API-nya.
- Semua akses lewat satu antarmuka `RootFiles` di paket `root/`. UI tidak menyusun perintah shell.
- Nama file bisa berisi spasi, kutip, `$`, baris baru, atau diawali `-`. Bungkus dengan kutip tunggal, ubah `'` menjadi `'\''`, dan pakai `--` sebelum path. Uji fungsi ini secara khusus.
- Daftar file dibaca dengan pemisah NUL, bukan baris baru.
- Tolak path yang setelah diselesaikan (`readlink -f`) berada di luar folder media yang diizinkan.
- Namespace mount shell root dapat berbeda, sehingga `/storage/emulated/0` mungkin tidak terlihat. Siapkan jalur `/data/media/0` dan pilih yang terbukti ada.
- Melihat foto: alirkan isi file dari root ke cache aplikasi dengan batas ukuran, lalu buka dari sana. Bersihkan cache saat keluar.
- Salin keluar: root hanya **membaca** sumber. Penulisan tujuan tetap memakai mesin copy Rust, supaya pemilik file, izin, dan verifikasinya benar.
- Jalankan di luar main thread dengan batas waktu.

## Test

- Unit test untuk pengutipan path dan validasi folder.
- Emulator CI tanpa root: sakelar gagal dengan rapi.
- Uji pada HP root dilakukan pengguna. Catat di `docs/PROGRESS.md` sebagai menunggu uji manual.
