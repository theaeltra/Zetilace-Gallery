# Progres

Catatan serah terima antar sesi agent. Jaga tetap pendek: tulis keadaan sekarang, hapus yang sudah tidak berlaku. Riwayat lengkap ada di git.

## Sekarang

- **Fase aktif:** 3 (penampil) dan 4 (folder, copy, pindah), semua kode sudah ditulis
- **Langkah berikutnya:** buat CI hijau termasuk `scripts/ci/viewer.sh` dan `scripts/ci/files.sh`, jalankan `matrix.yml`, centang Fase 3 dan 4, lalu Fase 5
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
| 2026-12-27 | Foto dari aplikasi lain dibuka di `ViewerActivity` terpisah | Tidak perlu izin penyimpanan atau indeks |
| 2026-12-27 | Video tidak diputar otomatis dari pustaka | Player baru dibuat saat tombol putar ditekan, jadi menggeser tetap ringan |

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

## Menunggu uji manual

- Pemilik perlu mencadangkan folder `~/.zetilace-keys` ke tempat pribadi
- Kelancaran gulir dan cubit ubah kolom di HP asli. Emulator CI memakai render perangkat lunak dan build debug, jadi angka frame-nya tidak mewakili HP. Cubit hanya diuji lewat unit test

## Masalah terbuka

_Belum ada._
