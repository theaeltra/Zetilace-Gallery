# Progres

Catatan serah terima antar sesi agent. Jaga tetap pendek: tulis keadaan sekarang, hapus yang sudah tidak berlaku. Riwayat lengkap ada di git.

## Sekarang

- **Fase aktif:** 1, semua kode sudah ditulis
- **Langkah berikutnya:** buat CI hijau, jalankan `matrix.yml` untuk API lain, centang Fase 1, lalu Fase 2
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
| 2026-12-27 | `ACCESS_MEDIA_LOCATION` pada akses penuh diminta saat copy pertama (Fase 4) | Tidak perlu untuk melihat, dan dialognya tidak menghalangi awal pemakaian |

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

## Masalah terbuka

_Belum ada._
