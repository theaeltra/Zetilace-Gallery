# Arsitektur

## Pembagian tugas

| Rust (`rust/`) | Kotlin (`app/`) |
| --- | --- |
| Indeks media di memori dan snapshot di disk | Izin dan siklus hidup Android |
| Urut, filter, cari, kelompok tanggal | Query MediaStore dan ContentObserver |
| Menyusun baris grid | Semua tampilan (Compose) |
| Pemindai folder untuk penyimpanan tanpa MediaStore | Decode gambar dan thumbnail (decoder sistem) |
| Copy, pindah, verifikasi, jurnal, Sampah | Video (Media3), foreground service, notifikasi |
| Data pengguna: favorit, sematan, folder tersembunyi | SAF untuk SD card di Android 8–10 |

Alasan: decoder gambar dan video perangkat sudah memakai akselerasi perangkat keras dan mendukung HEIC/AVIF. Rust dipakai di tempat yang benar-benar memberi keuntungan, yaitu data besar dan operasi file.

## Struktur folder

```text
.
├── AGENTS.md
├── docs/
├── .opencode/{skills,agents,commands}/
├── .github/workflows/
├── settings.gradle.kts, build.gradle.kts, gradle.properties
├── gradle/libs.versions.toml        # satu-satunya tempat versi library Kotlin
├── app/                             # satu modul Android
│   ├── build.gradle.kts
│   └── src/
│       ├── main/kotlin/com/zetilace/gallery/
│       │   ├── core/                # NativeCore.kt (JNI), model
│       │   ├── data/                # MediaRepository, MediaStoreSync, StorageVolumes
│       │   ├── ops/                 # FileOpsService, SAF, undo
│       │   ├── image/               # Coil: fetcher, keyer, ImageLoader
│       │   ├── root/
│       │   └── ui/                  # theme, components, library, albums, viewer,
│       │                            # picker, search, trash, edit, settings, permission
│       ├── test/                    # unit test JVM
│       └── androidTest/             # test di emulator CI
├── rust/
│   ├── Cargo.toml                   # workspace
│   ├── core/                        # crate `zg-core`: logika murni, tanpa JNI
│   └── jni/                         # crate `zg-jni`: cdylib `libzetilace.so`, lapisan tipis
└── scripts/                         # skrip CI dan pembuat media uji
```

`zg-core` tidak boleh bergantung pada `jni` atau Android, sehingga semua logikanya bisa diuji di Termux.

## Toolchain

Diperiksa 27 Desember 2026. Fase 0 wajib membuktikan kombinasi ini di CI. Setelah hijau, jangan menaikkan versi tanpa alasan.

| Komponen | Versi | Catatan |
| --- | --- | --- |
| Rust | 1.100.1 | Sama di Termux dan runner GitHub |
| cargo-ndk | 4.1.2 | |
| NDK | 29.0.14206865 | Sudah ada di runner `ubuntu-24.04`. r28+ otomatis selaras 16 KB |
| JDK | 21 | AGP 9.5 minimal 17 |
| Gradle | 9.6.0 | Versi bawaan AGP 9.5 |
| Android Gradle Plugin | 9.5.3 | Kotlin sudah menyatu, **jangan** pasang plugin `org.jetbrains.kotlin.android` |
| Kotlin + plugin Compose | 2.5.0 | Lewat `org.jetbrains.kotlin.plugin.compose` |
| compileSdk / targetSdk / minSdk | 37.1 / 36 / 26 | Compose 1.13 mewajibkan compileSdk 37.1 |
| Compose BOM | 2026.12.00 | |
| activity-compose | 1.13.1 | |
| lifecycle-runtime-compose | 2.11.1 | |
| core-ktx | 1.20.0 | |
| exifinterface | 1.4.2 | |
| Media3 | 1.11.2 | `exoplayer` dan `ui-compose` |
| Coil | 3.7.0 | `coil-compose`, `coil-gif`. Tanpa modul network |
| coroutines | 1.11.0 | |
| libsu | 6.0.0 | JitPack, hanya untuk fase root |

Crate Rust: `jni` 0.22, `rustix` 1.1 (syscall file), `thiserror` 2. `rayon` 1.12 hanya jika benchmark membuktikan perlu.

Injeksi dependency dibuat manual lewat satu `AppContainer`. Tidak memakai Hilt, Room, atau KSP.

## Indeks media

Item disimpan sebagai kolom terpisah (struct-of-arrays) agar pengurutan dan filter hemat cache:

- `id: i64`, `date_taken_ms: i64`, `date_modified_s: i64`, `size: u64`, `duration_ms: u32`, `width/height: u32`
- `kind: u8` (foto, video, animasi), `folder: u32`, `flags: u16`. Volume diketahui dari folder
- nama file di satu buffer string dengan offset

**Snapshot tidak berubah (immutable).** Setiap perubahan menghasilkan `Arc<Snapshot>` baru dengan nomor generasi. UI memegang satu snapshot sampai menerima yang baru, jadi indeks baris tidak pernah menunjuk data yang salah.

**File cache:** `filesDir/index.zgi`, berisi magic, versi format, checksum, lalu kolom data. Ditulis ke file sementara, `fsync`, lalu `rename`. Jika rusak atau versinya beda, buang dan bangun ulang dari MediaStore. Cache ini boleh hilang kapan saja.

**Data pengguna** (favorit, sematan, folder tersembunyi) disimpan di file terpisah `filesDir/user.zgu` karena tidak bisa dibangun ulang. Kuncinya path relatif + ID volume, dan ikut diperbarui saat file dipindah atau diganti nama lewat aplikasi.

## Baris grid

Rust menghitung daftar baris untuk jumlah kolom tertentu. Setiap baris adalah header tanggal atau rentang `[start, count]`. Kotlin menampilkannya dengan `LazyColumn`, satu item per baris.

Alasan tidak memakai `LazyVerticalGrid` dengan span: melompat jauh pada puluhan ribu item dengan header selebar layar memaksa perhitungan span. Dengan baris siap pakai, lompatan dan scrollbar cepat cukup mencari indeks.

## Jembatan JNI

- Panggilan sedikit dan berkelompok. Jangan satu panggilan JNI per item atau per sel.
- Data massal lewat direct `ByteBuffer` atau `LongArray`, dengan tata letak yang ditulis di satu tempat pada tiap sisi dan diuji.
- Kotlin memegang `Long` handle yang dibungkus kelas `AutoCloseable`. Rust memvalidasi handle, bukan langsung mengubahnya menjadi pointer.
- Rust tidak memanggil balik Kotlin, dengan satu pengecualian: mengubah file di kartu SD pada Android 8–10. Di sana hanya SAF yang boleh menulis, jadi mesin operasi file memanggil `CardFiles` lewat trait `Documents` untuk membuat, mengganti nama, dan menghapus. Panggilan terjadi di thread pekerjaan itu sendiri. Jangan memakai jalur ini untuk hal lain.
- Kemajuan operasi dibaca Kotlin secara berkala (±100 ms) dari penghitung atomik.
- Panic tidak boleh melewati batas JNI. Error menjadi kode dan pesan yang jelas.

## Alur buka aplikasi

1. `Application.onCreate`: tidak mengerjakan hal berat.
2. Muat `libzetilace.so` dan snapshot di thread latar.
3. Tampilkan grid dari snapshot.
4. Setelah frame pertama, sinkronkan dengan MediaStore. Terbitkan snapshot baru hanya jika ada perubahan.
5. Jika belum ada snapshot, terbitkan hasil bertahap: 500 item terbaru dulu, sisanya menyusul.

## Sinkronisasi MediaStore

- API 30+: bandingkan `MediaStore.getVersion` dan `getGeneration` per volume. Jika hanya generasi yang berubah, ambil baris dengan `GENERATION_MODIFIED` lebih besar. Item terhapus ditemukan dengan membandingkan daftar `_ID`.
- API 26–29: pemindaian pertama tiap proses selalu penuh. Berikutnya ambil `_ID`, `DATE_MODIFIED`, `SIZE`, dan `DATA`, lalu ambil detail hanya untuk yang berbeda. Ganti nama terlihat dari hash path.
- Volume yang gagal dibaca mempertahankan item lamanya. Volume yang dilepas hilang dari indeks.
- `ContentObserver` dengan jeda gabung ±500 ms.
- Volume tanpa MediaStore dipindai Rust.

## Operasi file

Kotlin memanggil Rust dari thread I/O dan menunggu sampai pekerjaan selesai. Kemajuan dibaca dan pembatalan dikirim lewat handle terpisah. Jurnalnya ada di `filesDir/journal/`. Aturan keselamatan lengkap ada di skill `android-storage`. Kotlin menjalankannya di dalam foreground service dan memberi tahu MediaStore setelahnya.
