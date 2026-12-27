---
name: android-storage
description: Izin penyimpanan, MediaStore, SD card, USB OTG, SAF, dan aturan aman untuk copy, pindah, hapus, serta buat folder di Android 8 sampai terbaru. Pakai untuk setiap kode yang membaca atau menulis file media.
---

# Penyimpanan Android

Bagian ini menyentuh foto milik orang. Kesalahan di sini tidak bisa diurungkan.

## Izin per versi

| API | Baca | Tulis |
| --- | --- | --- |
| 26–28 | `READ_EXTERNAL_STORAGE` | `WRITE_EXTERNAL_STORAGE`. SD card perlu SAF |
| 29 | sama, dengan `requestLegacyExternalStorage="true"` | sama. SD card perlu SAF |
| 30+ | `MANAGE_EXTERNAL_STORAGE` | sama, mencakup SD card dan root USB OTG |
| 30–32, jika ditolak | `READ_EXTERNAL_STORAGE` | hanya lihat |
| 33+, jika ditolak | `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO` | hanya lihat |
| 34+, akses sebagian | `READ_MEDIA_VISUAL_USER_SELECTED` | hanya lihat |

- Beri `maxSdkVersion="29"` pada `WRITE_EXTERNAL_STORAGE` dan `maxSdkVersion="32"` pada `READ_EXTERNAL_STORAGE`.
- `MANAGE_EXTERNAL_STORAGE` diminta lewat `Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`. Jika tidak ada di perangkat, pakai `ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION`. Periksa dengan `Environment.isExternalStorageManager()` di setiap `onResume`, karena pengguna bisa mencabutnya.
- Minta juga `ACCESS_MEDIA_LOCATION` (API 29+). Tanpa izin ini sistem dapat menghapus lokasi GPS dari data yang dibaca, sehingga salinan kehilangan lokasinya. Pengecualian: aplikasi dengan `MANAGE_EXTERNAL_STORAGE` (API 30+) selalu membaca data asli, jadi izin ini hanya berpengaruh pada mode lihat saja. `scripts/ci/files.sh` membuktikannya dengan checksum JPEG ber-GPS.
- `POST_NOTIFICATIONS` (API 33+) diminta saat operasi panjang pertama, bukan saat aplikasi dibuka. Jika ditolak, operasi tetap berjalan.
- Bahkan dengan akses penuh, `Android/data` dan `Android/obb` milik aplikasi lain tetap tertutup. Itu normal.

## Query MediaStore

- Gunakan `MediaStore.Files` dengan `MEDIA_TYPE` gambar dan video. API 29+: iterasi `MediaStore.getExternalVolumeNames()`.
- Ambil kolom yang dibutuhkan saja, baca di `Dispatchers.IO`, simpan indeks kolom di luar loop, tutup cursor dengan `use`.
- `DATE_TAKEN` dalam milidetik. `DATE_MODIFIED` dan `DATE_ADDED` dalam detik.
- `DATE_TAKEN`, `WIDTH`, dan `HEIGHT` bisa null atau nol.
- `RELATIVE_PATH`, `IS_PENDING`, dan `VOLUME_NAME` ada sejak API 29. `GENERATION_MODIFIED` dan `getGeneration` sejak API 30.
- `_ID` hanya unik di dalam satu volume. Kunci item = volume + id.
- Abaikan item `IS_PENDING = 1` dan Sampah sistem.

## Volume

- Daftar: `StorageManager.storageVolumes`. Path: `StorageVolume.directory` pada API 30+. API 26–29: ambil dari `context.getExternalFilesDirs(null)` dan potong sebelum `/Android/`.
- Identitas SD/USB adalah UUID, bukan path.
- Pantau `ACTION_MEDIA_MOUNTED`, `ACTION_MEDIA_UNMOUNTED`, `ACTION_MEDIA_EJECT`, dan `ACTION_MEDIA_BAD_REMOVAL` dengan data scheme `file`.
- USB OTG tidak selalu masuk MediaStore dan tidak selalu punya path. Urutan: MediaStore, lalu path langsung (pemindai Rust), lalu SAF.
- Pemindai: lewati `Android/`, folder bertitik, folder ber-`.nomedia`, dan symlink. Batasi kedalaman.

## Copy yang aman

1. Periksa: sumber ada dan bisa dibaca, tujuan bisa ditulis, tujuan bukan folder yang sama, ruang cukup (`statvfs`, sisakan minimal 50 MB).
2. Tulis catatan jurnal lalu `fsync` jurnal.
3. Tulis ke file sementara `.zg-<job>-<n>.part` di folder tujuan, dibuat dengan `O_CREAT | O_EXCL`.
4. Salin dengan baca-tulis biasa, buffer 1 MiB.
5. `fsync` file. Periksa jumlah byte sama dengan sumber, dan ukuran serta mtime sumber tidak berubah selama penyalinan.
6. Pertahankan mtime (nanodetik). Jika ditolak filesystem, catat dan lanjutkan.
7. Ganti nama ke nama akhir **tanpa menimpa**:
   - API 30+: `renameat2` dengan `RENAME_NOREPLACE`.
   - API 26–29, atau filesystem menolak dengan `EINVAL`: pesan nama akhir dengan membuat file kosong (`O_CREAT | O_EXCL`), catat di jurnal, lalu `rename` file `.part` ke atasnya. `EEXIST` berarti nama bentrok.
8. `fsync` folder jika didukung. Beri tahu MediaStore.

**Syscall baru bisa mematikan aplikasi.** Filter seccomp Android dapat menghentikan proses dengan `SIGSYS`, bukan mengembalikan `ENOSYS`, untuk syscall yang belum dikenal versi itu. Karena itu "coba dulu, lalu fallback" tidak aman. Kotlin mengirim `SDK_INT` ke Rust saat inisialisasi, dan Rust memilih jalur berdasarkan angka itu. Ini juga berlaku untuk syscall yang dipanggil diam-diam oleh `std::fs::copy` atau crate lain.

"Ganti" menukar file setelah salinan baru lengkap dan terverifikasi. Jangan menghapus file lama lebih dulu.

## Pindah yang aman

- **Volume sama:** `rename` tanpa menimpa, dengan cara yang sama seperti langkah 7. Seketika, tanpa menyalin.
- **Volume beda, atau `rename` gagal dengan `EXDEV`:** seluruh langkah copy, lalu hitung hash sumber saat membaca dan baca ulang tujuan untuk membandingkan. Hapus sumber **hanya** jika cocok.
- Gagal menghapus sumber: laporkan "tersalin, tetapi file asli tidak bisa dihapus". Jangan menghapus salinan.
- Dibatalkan: file `.part` yang sedang ditulis dihapus, file yang sudah selesai tetap di tujuan, sisanya tetap di asal.

## Pemulihan

Saat aplikasi dibuka, baca jurnal yang belum selesai. Hapus hanya `.part` yang tercatat di jurnal, dan file pemesan nama yang tercatat **serta** masih berukuran 0 byte. Jika sumber dan tujuan sama-sama ada, **pertahankan keduanya**. Jangan pernah menebak dengan menghapus.

## Nama dan filesystem

- FAT32/exFAT: tidak membedakan huruf besar-kecil, melarang `\ / : * ? " < > |` dan karakter kontrol. FAT32 maksimal 4 GiB − 1 per file (`EFBIG`). Periksa sebelum mulai.
- Nama maksimal 255 byte UTF-8. Potong bagian nama, bukan ekstensi, dan jangan membelah karakter.
- Folder baru: tolak nama kosong, `.`, `..`, `/`, diawali titik, serta spasi atau titik di akhir. `mkdir` yang gagal dengan `EEXIST` berarti folder sudah ada, bukan berhasil dibuat.
- Pengganti nama bentrok: `nama (1).jpg`, `nama (2).jpg`. Cek ulang secara atomik saat finalisasi.

## SD card di API 26–29

- Minta akses root SD card dengan `StorageVolume.createOpenDocumentTreeIntent()` (API 29) atau `ACTION_OPEN_DOCUMENT_TREE` (26–28). Simpan dengan `takePersistableUriPermission`. Pastikan yang dipilih memang root volume tersebut.
- Kotlin membuat dokumen dengan `DocumentsContract.createDocument`, membuka `ParcelFileDescriptor`, lalu `detachFd()` ke Rust. Setelah itu Rust pemilik fd dan wajib menutupnya tepat sekali.
- Pindah dalam volume yang sama: `DocumentsContract.moveDocument`. Jika tidak didukung, copy, verifikasi, hapus.
- Hindari `DocumentFile.listFiles()` pada folder besar karena lambat. Pakai query `DocumentsContract` langsung.

## Setelah operasi

- `MediaScannerConnection.scanFile` untuk path tujuan **dan** path asal, dikelompokkan. Tanpa path asal, item hantu tertinggal di galeri.
- Perbarui indeks aplikasi langsung dari hasil operasi, jangan menunggu ContentObserver.
- Pindahkan data favorit dan sematan ke path baru.

## Foreground service

- Tipe `dataSync`, dengan izin `FOREGROUND_SERVICE` dan `FOREGROUND_SERVICE_DATA_SYNC`. Dimulai saat pengguna menekan tombol.
- Android 15+ membatasi `dataSync` 6 jam per hari. Tangani `onTimeout`: hentikan rapi, jurnal menyimpan sisa pekerjaan.
- Satu pekerjaan tulis pada satu waktu. Berikutnya antre.

## Sampah

- Lokasi: `<volume>/.zetilace-trash/` dengan `.nomedia`. Hapus = pindah dalam volume yang sama, jadi seketika dan tidak memakan ruang.
- Setiap item punya catatan pendamping: path asal, waktu hapus, dan ukuran. Daftar Sampah dibangun dari catatan ini, sehingga tetap terbaca setelah aplikasi dipasang ulang.
- Pulihkan: buat kembali folder asal bila hilang, dan pakai aturan nama bentrok.
- Bersih otomatis hanya menghapus item dengan catatan valid yang berumur lebih dari 30 hari. Jika jam perangkat mundur atau catatan rusak, jangan menghapus.

## Test

Gunakan folder sementara dan media buatan. Suntikkan kegagalan di setiap langkah copy dan pindah, lalu pastikan: minimal satu salinan utuh selalu ada, tidak ada `.part` tersisa setelah pemulihan, dan tidak ada file yang tertimpa.
