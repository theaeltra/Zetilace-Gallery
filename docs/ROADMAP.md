# Roadmap

Kerjakan berurutan. Centang tugas setelah CI hijau pada commit yang memuatnya. **Syarat selesai** harus terbukti sebelum pindah fase. Bagian yang hanya bisa dibuktikan di HP pengguna dicatat di `docs/PROGRESS.md` sebagai "menunggu uji manual" dan tidak menahan fase berikutnya.

## Fase 0: Fondasi dan CI

- [x] `.gitignore` (build, target, keystore, `local.properties`, `jniLibs`)
- [x] Workspace Rust `zg-core` dan `zg-jni` dengan satu fungsi versi
- [x] Proyek Gradle satu modul dengan version catalog
- [x] Aplikasi Compose kosong bertema Zetilace yang menampilkan versi dari Rust
- [x] Workflow `ci.yml`: cek Rust, build APK, lint, unit test, unggah artifact
- [x] Keystore tetap dan GitHub Secrets (skill `github-actions-build`)
- [x] Verifikasi keselarasan 16 KB dan kelengkapan 4 ABI di CI
- [x] Smoke test emulator: pasang APK, buka, pastikan proses hidup, simpan screenshot dan logcat

**Syarat selesai:** CI hijau, APK release bertanda tangan bisa diunduh, screenshot emulator menampilkan versi dari Rust.

## Fase 1: Izin dan indeks

- [x] Layar izin untuk API 26–28, 29, 30–32, 33, dan 34+, termasuk akses sebagian
- [x] Indeks struct-of-arrays, snapshot, urut, filter, kelompok tanggal di Rust
- [x] Simpan dan muat `index.zgi` secara atomik, tahan file rusak
- [x] Jembatan JNI berkelompok beserta test tata letak data
- [x] Sinkronisasi MediaStore penuh, bertahap, dan delta
- [x] ContentObserver
- [x] Benchmark Rust 50.000 dan 100.000 item

**Syarat selesai:** test indeks lolos, termasuk file terpotong dan rusak. Hasil benchmark tercatat di PROGRESS dan memenuhi target Rust di SPEC.

## Fase 2: Grid Pustaka

- [x] Penyusun baris di Rust dan `LazyColumn` di Kotlin
- [x] Coil dengan fetcher thumbnail sistem, keyer, dan pembatalan saat scroll
- [x] Header tanggal, scrollbar cepat, lencana
- [x] Cubit ubah kolom, posisi foto tetap di bawah jari
- [x] Posisi scroll bertahan saat data berubah atau layar diputar
- [x] Navigasi pil, tema terang dan gelap, edge-to-edge
- [x] Mode data uji 50.000 item, hanya di build debug
- [x] Baseline profile atau startup profile

**Syarat selesai:** emulator CI menggulir data uji 50.000 item sampai ujung tanpa crash atau ANR. Screenshot sesuai DESIGN.

## Fase 3: Penampil

- [ ] Pager, zoom, ketuk dua kali, tarik untuk menutup
- [ ] Transisi dari dan ke thumbnail
- [ ] Decode bertahap dan per ubin untuk foto besar
- [ ] GIF dan WebP animasi
- [ ] Video dengan Media3, satu player yang dilepas dengan benar
- [ ] Strip thumbnail, info EXIF, bagikan, wallpaper, buka dengan
- [ ] Menerima `ACTION_VIEW`

**Syarat selesai:** foto 100 MP terbuka tanpa kehabisan memori, 100 kali geser tanpa kebocoran player atau bitmap.

## Fase 4: Folder, copy, dan pindah

- [ ] Layar Album dan isi album
- [ ] Buat folder, ganti nama folder, validasi nama
- [ ] Mesin copy dan pindah di Rust sesuai aturan skill `android-storage`
- [ ] Jurnal dan pemulihan setelah aplikasi mati di tengah proses
- [ ] Foreground service, notifikasi, kemajuan, batal
- [ ] Seleksi banyak dengan seret
- [ ] Pemilih tujuan, dialog konflik, ringkasan, Urungkan
- [ ] Test: konflik nama, ruang habis, batal, sumber hilang, mati mendadak di setiap tahap, nama Unicode, file > 4 GB

**Syarat selesai:** semua test di atas lolos. Test emulator membandingkan checksum sebelum dan sesudah copy serta pindah.

## Fase 5: Penyimpanan eksternal

- [ ] Deteksi volume pasang dan lepas
- [ ] SD card di Android 11+ lewat path langsung
- [ ] SD card di Android 8–10 lewat SAF, copy memakai file descriptor di Rust
- [ ] USB OTG: pemindai Rust dan thumbnail sendiri
- [ ] Penanganan dilepas saat operasi berjalan
- [ ] Batas FAT32 4 GB dan karakter terlarang

**Syarat selesai:** test emulator dengan SD card virtual lolos pada API 29 dan 36. USB dicatat menunggu uji manual.

## Fase 6: Fitur umum

- [ ] Sampah: pulihkan, hapus permanen, bersih otomatis 30 hari
- [ ] Favorit dan filter
- [ ] Pencarian
- [ ] Sembunyikan dan sematkan album
- [ ] Potong, putar, balik sebagai salinan
- [ ] Pengaturan, Tentang, terjemahan Indonesia dan Inggris

**Syarat selesai:** setiap fitur di SPEC F1–F10 punya jalur kode dan minimal satu test atau screenshot.

## Fase 7: Root opsional

- [ ] Sakelar di Pengaturan, mati secara bawaan
- [ ] Jelajah, lihat, dan salin dari folder terkunci
- [ ] Penolakan root ditangani dengan jelas

**Syarat selesai:** tanpa mengaktifkan sakelar, tidak ada pemanggilan `su`. Emulator non-root lolos semua test.

## Fase 8: Pemantapan

- [ ] Matriks emulator API 26, 28, 29, 30, 33, 36
- [ ] Layar kecil, tablet, landscape, font 200%, TalkBack
- [ ] R8 aktif, aturan keep untuk JNI, ukuran APK dicatat
- [ ] Audit: tidak ada izin internet, tidak ada rahasia di repo
- [ ] Review menyeluruh oleh subagent `reviewer`, semua temuan berat diperbaiki
- [ ] Ikon aplikasi, README, dan `docs/TESTING.md` sesuai perilaku akhir

**Syarat selesai:** CI dan matriks hijau pada commit yang sama. Beri tahu pengguna nomor run, cara mengunduh APK, dan hal yang perlu diuji manual.
