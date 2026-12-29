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
- [ ] Ketuk dua kali sisi kanan video maju, sisi kiri mundur, sesuai durasi di Pengaturan
- [ ] Putar otomatis menyala: video langsung berputar saat dibuka dan saat digeser ke sana. Mati: menunggu tombol putar
- [ ] Ikon baru tampil benar di layar utama, juga sebagai ikon bertema
- [ ] Versi di Pengaturan > Tentang sama dengan versi rilis
- [ ] Bagikan ke aplikasi lain berhasil
- [ ] Favoritkan foto dengan ikon hati, lalu buka Favorit di bagian atas layar Album
- [ ] Putar atau potong foto lewat menu Edit: hasilnya file baru, foto asli tidak berubah

### Album dan pencarian
- [ ] Sematkan album: pindah ke atas
- [ ] Sembunyikan album: album dan fotonya hilang dari Pustaka, Album, dan pencarian. Buka lagi lewat menu Album, bagian "Album tersembunyi"
- [ ] Cari nama file, nama folder, "video", dan bulan atau tahun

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
- [ ] Urungkan langsung dari kartu yang muncul setelah menghapus
- [ ] Hapus permanen meminta konfirmasi dan menyebut jumlahnya

### Pengaturan
- [ ] Ganti tema dan bahasa: langsung berubah, dan tetap sama setelah aplikasi dibuka ulang
- [ ] Perbesar teks di pengaturan Android: tidak ada tombol yang hilang atau terpotong

### Root (jika HP di-root)
- [ ] Sebelum diaktifkan, aplikasi tidak pernah meminta root
- [ ] Setelah diaktifkan di Pengaturan, folder terkunci bisa dibuka
- [ ] Salin foto dari folder terkunci ke folder biasa berhasil
- [ ] Cabut izin root: aplikasi menjelaskan dan tetap berjalan normal

## Melaporkan masalah

Di OpenCode, jalankan `/bug` diikuti cerita singkat. Contoh:

```text
/bug pindah 20 foto ke SD card berhenti di 50%, Samsung A54 Android 15
```

Sebutkan langkahnya, merek HP dan versi Android, serta kira-kira jumlah medianya. Tambahkan tangkapan layar jika ada.
