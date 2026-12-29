# Progres

Catatan serah terima antar sesi agent. Jaga tetap pendek: tulis keadaan sekarang, hapus yang sudah tidak berlaku. Riwayat lengkap ada di git.

## Sekarang

- **Fase aktif:** 3 sampai 8. Kode Fase 3–7 sudah ditulis, tetapi belum ada fase yang memenuhi semua syaratnya
- **Terbukti di emulator API 34** (run 52150516622): `smoke.sh`, `viewer.sh`, `files.sh`, `trash.sh`, `search.sh`, `usb.sh`, `scroll.sh`. Belum pernah lolos: `card.sh` secara utuh, `edit.sh`, `settings.sh`, `root.sh`, `screens.sh`
- **Rilis:** 1.0.0 LTS sudah terbit dari run 52161241937 (commit 4a625aa). Unduhannya cocok dengan `SHA256SUMS.txt`
- **Langkah berikutnya:** pemilik menguji APK 1.1.0 (putar otomatis, ketuk dua kali, ikon baru), lalu rilis dengan tag `v1.1.0` jika diminta. Masih menunggu masukan pemilik dan pilihan lisensi. Uji emulator yang belum lolos dan matriks (`gh workflow run matrix.yml -f run_id=<run>`) tidak menahan rilis
- **CI terakhir:** lihat `gh run list --limit 3`
- **Penghalang:** tidak ada

## Keputusan

| Tanggal | Keputusan | Alasan |
| --- | --- | --- |
| 2026-12-27 | Rust untuk inti, Kotlin + Compose untuk UI | Pilihan pemilik. Scroll, video, dan izin paling stabil dengan UI native |
| 2026-12-27 | Abaikan deskripsi "dibangun dengan Slint" di portofolio pemilik | Penegasan pemilik. Yang berlaku adalah dokumen di repo ini |
| 2026-12-27 | Distribusi APK langsung, memakai "Akses semua file" | Pilihan pemilik. Copy dan pindah tanpa dialog berulang |
| 2026-12-27 | Minimum Android 8.0 (API 26) | Pilihan pemilik |
| 2026-12-27 | Root opsional dan mati secara bawaan | Pilihan pemilik |
| 2026-12-27 | JNI manual dengan crate `jni`, bukan UniFFI | UniFFI menambah JNA. Panggilan kita sedikit dan berkelompok |
| 2026-12-27 | Kunci tanda tangan ada di `~/.zetilace-keys` di HP pemilik dan di GitHub Secrets | Jangan dibuat ulang. CI mencocokkan sidik jari dengan `scripts/ci/release-cert.sha256` |
| 2026-12-28 | Tidak ada dialog `ACCESS_MEDIA_LOCATION` sebelum copy | Android 11+ tidak menyembunyikan lokasi dari aplikasi dengan akses semua file. Android 10 memintanya bersama izin penyimpanan. `scripts/ci/files.sh` membuktikannya dengan checksum JPEG ber-GPS saat izin itu dicabut |
| 2026-12-27 | Coil tanpa cache disk, thumbnail hanya 256 dan 512 px | Thumbnail sudah disimpan sistem. Dua ukuran membuat cache memori tetap berguna saat kolom berubah |
| 2026-12-27 | Data uji 50.000 item hanya di APK debug, aktif jika file `test-items` ada | APK release tidak memuat kode uji |
| 2026-12-28 | Sesudah operasi file, indeks diperbarui lewat pindai MediaStore lalu sinkron, bukan diedit langsung | Satu sumber kebenaran, dan indeks tidak bisa berbeda dari isi penyimpanan |
| 2026-12-28 | Urungkan hanya untuk pindah dalam satu penyimpanan tanpa Ganti | Hanya itu yang bisa dikembalikan utuh tanpa menyalin ulang |
| 2026-12-28 | Folder baru dibuat di `Pictures` pada penyimpanan yang dipilih | Terlihat oleh semua aplikasi galeri |
| 2026-12-28 | `FileJobService` dimulai dengan `startService` biasa saat aplikasi terlihat | Sesudah `startForegroundService`, sistem mematikan aplikasi bila notifikasinya ditolak |
| 2026-12-28 | Ganti meminta konfirmasi, dan hanya berlaku untuk file yang tadi dilihat pengguna | Ukuran dan tanggal file lama dicatat. Jika berubah saat pekerjaan mengantre, keduanya disimpan |
| 2026-12-28 | `ScanLog` mencatat path yang akan berubah sebelum operasi | Jika aplikasi mati di tengah jalan, MediaStore tetap diberi tahu saat aplikasi dibuka lagi |
| 2026-12-28 | Volume yang tidak dikenal MediaStore dipindai Rust, id dari hash path, dibaca lewat `FilesProvider` | USB OTG biasanya tidak masuk MediaStore |
| 2026-12-28 | Kartu di Android 8–10: mesin Rust tetap sama, hanya langkah yang mengubah file dialihkan ke SAF lewat trait `Documents` | Disetujui pemilik sebagai satu-satunya pengecualian dari "Rust tidak memanggil balik Kotlin". Jurnal, verifikasi, dan pemulihan tidak perlu ditulis dua kali |
| 2026-12-28 | Sampah: satu folder per penghapusan dan folder asal, dengan satu catatan `.origin`. Nama file tidak diubah | Di kartu Android 8–10, SAF bisa memindahkan file ke folder lain, tetapi tidak sekaligus mengganti namanya |
| 2026-12-28 | Sampah dibersihkan hanya jika 30 hari lewat menurut jam **dan** menurut umur yang dikumpulkan aplikasi (`trash.ages`) | Jam perangkat yang salah tidak boleh mengosongkan Sampah. Akibatnya file bisa bertahan lebih lama jika aplikasi jarang dibuka |
| 2026-12-28 | Favorit tetap tercatat di tempat asal saat file masuk Sampah | Tandanya kembali sendiri saat file dipulihkan |
| 2026-12-28 | Saat pindah, tanda favorit dipasang di tujuan sebelum file dipindah dan dilepas dari asal sesudah indeks menyusul | Aplikasi yang mati di tengah jalan tidak menghilangkan favorit |
| 2026-12-28 | Hasil edit ditulis ke `noBackupFilesDir/edit`, lalu disalin dengan mesin copy yang biasa | Verifikasi, nama bentrok, dan kartu SD tidak perlu ditulis dua kali |
| 2026-12-28 | Putar dan balik JPEG tanpa potong hanya mengubah tag orientasi | Tidak ada mutu yang hilang |
| 2026-12-28 | Bahasa: `LocaleManager` di Android 13+, konfigurasi activity di bawahnya | Tidak perlu menambah AppCompat |
| 2026-12-28 | Root memakai libsu, hanya membaca, dan hanya lewat `root/RootFiles.kt` | Folder terkunci milik aplikasi lain tidak boleh berubah |
| 2026-12-27 | Foto dari aplikasi lain dibuka di `ViewerActivity` terpisah | Tidak perlu izin penyimpanan atau indeks |
| 2026-12-27 | Video tidak diputar otomatis dari pustaka, kecuali dinyalakan di Pengaturan (sejak 1.1.0) | Player baru dibuat saat tombol putar ditekan, jadi menggeser tetap ringan |
| 2026-12-28 | Album tersembunyi juga hilang dari layar Album dan pindah ke halaman "Album tersembunyi". Favorit punya baris sendiri di atas layar Album | Masukan pemilik sesudah mencoba APK di HP |
| 2026-12-28 | Uji emulator tidak lagi menahan pekerjaan. Yang wajib hijau: job `rust` dan `build` | Pilihan pemilik: ia menguji APK di HP-nya sendiri |
| 2026-12-28 | Rilis pertama: versi 1.0.0, tag `v1.0.0-lts`. LTS berarti jalur 1.0 hanya mendapat perbaikan keamanan, kehilangan data, dan crash. Lisensi belum dipilih | Permintaan pemilik |
| 2026-12-30 | Versi aplikasi dibaca Gradle dari `rust/Cargo.toml`. Tag rilis harus `v<versi>` | Permintaan pemilik: versi di aplikasi dan GitHub harus sama |
| 2026-12-30 | Lompatan video lewat ketuk dua kali, pilihan 5, 10, 15, 20, 30, 60 detik. Ketuk sekali pada video kini menunggu sebentar | Permintaan pemilik |
| 2026-12-30 | Ikon baru: dua kartu foto di latar terakota | Permintaan pemilik |

## Hasil ukur

Tulis perangkat, commit, jumlah item, dan angkanya.

**Indeks Rust**, HP pemilik (arm64, Android 16), build release, `cargo run --release --example bench`, terbaik dari 10. Target SPEC: muat ≤ 50 ms, urut ≤ 30 ms.

| Item | Kondisi HP | Muat | Urut tanggal + baris | Nama | Ukuran |
| --- | --- | --- | --- | --- | --- |
| 50.000 | senggang | 4,0 ms | 4,9 ms | 13,6 ms | 2,6 ms |
| 50.000 | sibuk | 9,1 ms | 18,3 ms | **47,5 ms** | 8,3 ms |
| 100.000 | senggang | 12,4 ms | 12,8 ms | 28,5 ms | 5,5 ms |
| 100.000 | sibuk | 27,0 ms | 32,7 ms | 75,6 ms | 14,2 ms |

Sibuk = load average sekitar 18. Urut nama untuk 50.000 item melewati target saat HP sibuk. Urutan bawaan (tanggal) tetap memenuhi target.

Pencarian (`Search` di bench yang sama): 27,6 ms untuk 50.000 item, 47,6 ms untuk 100.000 item.

**Ukuran APK release** (run 52154708402, R8 aktif): arm64-v8a 3,5 MB, armeabi-v7a 3,2 MB, x86 3,6 MB, x86_64 3,6 MB, universal 6,6 MB.

## Menunggu uji manual

- Pemilik perlu mencadangkan folder `~/.zetilace-keys` ke tempat pribadi
- Kelancaran gulir dan cubit ubah kolom di HP asli. Emulator CI memakai render perangkat lunak dan build debug, jadi angka frame-nya tidak mewakili HP. Cubit hanya diuji lewat unit test
- Pemilik sudah mencoba APK run 52154708402 di HP-nya: semua fitur termasuk root berfungsi baik menurutnya
- Drive USB asli: aturan `/storage` dan `/mnt/media_rw` untuk mengenalinya belum pernah diuji di perangkat. CI hanya memakai folder yang diperlakukan sebagai drive

## Masalah terbuka

- USB di bawah Android 11 tidak didukung, karena sistem tidak memberi path
- Media di drive yang dipindai sendiri tidak punya durasi, resolusi, dan tanggal EXIF. Tanggal file yang dipakai
- Belum diketahui apakah tanggal file bertahan saat disalin ke kartu di Android 8–10. `card.sh` mencetaknya
- Di folder terkunci, video hanya tampil sebagai ikon dan urutannya menurut nama
- Foto yang baru dihapus masih tampil sesaat sampai indeks menyusul
