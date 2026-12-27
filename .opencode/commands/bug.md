---
description: Perbaiki masalah yang ditemukan saat uji manual
---

Pengguna menemukan masalah saat menguji APK:

$ARGUMENTS

1. Cocokkan dengan perilaku di `docs/SPEC.md` dan muat skill yang sesuai.
2. Jika laporan menyangkut foto hilang atau rusak, perlakukan sebagai prioritas tertinggi. Minta pengguna berhenti memakai fitur itu sampai diperbaiki.
3. Cari akar masalah di kode. Tanyakan hal yang benar-benar kurang saja, misalnya versi Android atau langkah kejadian.
4. Tulis test yang gagal karena masalah ini bila memungkinkan, lalu perbaiki dengan perubahan sekecil mungkin.
5. Push, pantau CI sampai hijau, lalu perbarui `docs/PROGRESS.md`.
6. Jelaskan penyebab dan perbaikannya dengan bahasa sederhana, lalu sebutkan langkah untuk menguji ulang. Jangan menyatakan masalah selesai sebelum pengguna memastikannya, kecuali test sudah mereproduksinya.
