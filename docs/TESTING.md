# Uji Manual

Untuk pemilik proyek, setelah agent memberi tahu APK siap. Agent memperbarui file ini jika perilaku aplikasi berubah.

## Pasang APK

Di Termux, dari folder proyek:

```sh
gh run list --workflow ci.yml --branch main --limit 3
gh run download <NOMOR_RUN> --name apk-release --dir ~/storage/downloads/zetilace
```

Buka folder `Download/zetilace` di pengelola file, lalu pasang `app-arm64-v8a-release.apk`. Jika ragu dengan jenis HP, pakai `app-universal-release.apk`.

**Pakai salinan foto, bukan satu-satunya foto asli, saat menguji pindah dan hapus.**

## Checklist

### Dasar
- [ ] Aplikasi terbuka dan meminta izin dengan penjelasan yang jelas
- [ ] Semua foto dan video muncul, jumlahnya masuk akal
- [ ] Tutup total lalu buka lagi: grid langsung muncul
- [ ] Gulir cepat dari atas ke bawah tetap lancar
- [ ] Foto baru dari kamera muncul sendiri

### Penampil
- [ ] Geser, cubit, ketuk dua kali, dan tarik ke bawah terasa halus
- [ ] Video berputar dengan suara, GIF bergerak
- [ ] Bagikan ke aplikasi lain berhasil

### Copy dan pindah
- [ ] Buat folder baru
- [ ] Salin 10 foto: jumlah di tujuan benar, foto asli masih ada
- [ ] Pindahkan 10 foto: ada di tujuan, hilang dari asal
- [ ] Ulangi salin yang sama: muncul pilihan untuk nama yang bentrok
- [ ] Tanggal foto tidak berubah setelah disalin dan dipindahkan
- [ ] Batalkan di tengah penyalinan video besar: tidak ada file rusak tersisa
- [ ] Kunci layar saat menyalin: proses tetap selesai
- [ ] Urungkan setelah pindah

### SD card dan USB (jika punya)
- [ ] Terdeteksi dan medianya muncul
- [ ] Salin dan pindah: internal ke eksternal, dan sebaliknya
- [ ] Buat folder di penyimpanan eksternal
- [ ] Lepas penyimpanan saat aplikasi terbuka: tidak crash

### Hapus
- [ ] Hapus, buka Sampah, lalu pulihkan ke folder asal
- [ ] Hapus permanen meminta konfirmasi

### Root (jika HP di-root)
- [ ] Sebelum diaktifkan, aplikasi tidak pernah meminta root
- [ ] Setelah diaktifkan, folder terkunci bisa dibuka

## Melaporkan masalah

Di OpenCode, jalankan `/bug` diikuti cerita singkat. Contoh:

```text
/bug pindah 20 foto ke SD card berhenti di 50%, Samsung A54 Android 15
```

Sebutkan langkahnya, merek HP dan versi Android, serta kira-kira jumlah medianya. Tambahkan tangkapan layar jika ada.
