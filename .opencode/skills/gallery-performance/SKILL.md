---
name: gallery-performance
description: Cara menjaga galeri tetap cepat dengan puluhan ribu media, mencakup startup, grid Compose, thumbnail, foto besar, dan memori. Pakai saat menulis atau memperbaiki grid, pemuatan gambar, sinkronisasi, atau ketika aplikasi terasa lambat.
---

# Performa Galeri

Target angka ada di `docs/SPEC.md`. Ukur dulu, baru optimalkan. Catat hasil ukur di `docs/PROGRESS.md`.

## Startup

- Frame pertama digambar dari `index.zgi`, bukan dari hasil query MediaStore.
- `Application.onCreate` tidak membaca file, tidak membuat ImageLoader, dan tidak memuat pustaka native di main thread.
- Pakai `androidx.core:core-splashscreen` hanya sampai snapshot termuat, dengan batas waktu. Jangan menahan splash untuk sinkronisasi.
- Panggil `reportFullyDrawn()` saat thumbnail pertama terlihat.
- Sinkronisasi dimulai setelah frame pertama. Jika hasilnya sama, jangan menerbitkan snapshot baru.

## Grid

- Satu item `LazyColumn` = satu baris hasil Rust. Sel di dalamnya adalah `Row` dengan ukuran tetap yang dihitung sekali.
- `key` stabil dan unik (jenis baris + volume + id item pertama) dengan tipe yang bisa disimpan di Bundle. `contentType` berbeda untuk header dan baris foto.
- Metadata diambil per jendela (misalnya 200 item di sekitar layar) lewat satu panggilan JNI, lalu disimpan di cache kecil. Jangan membuat 50.000 objek Kotlin.
- Jangan menyimpan `List<MediaItem>` seluruh pustaka di state Compose.
- State seleksi memakai himpunan rentang atau bitset. Sel membaca statusnya sendiri lewat `derivedStateOf`, sehingga memilih satu item tidak menggambar ulang seluruh layar.
- Baca nilai scroll di dalam `graphicsLayer {}` atau `Modifier.layout {}`, bukan di komposisi.
- Tidak ada `BoxWithConstraints`, bayangan, blur, atau animasi per sel.
- Lencana digambar dengan `drawWithContent` jika terbukti lebih murah.
- Saat snapshot berganti, cari kembali item jangkar (volume + id), lalu pulihkan posisi dan offset scroll.

## Thumbnail

Fetcher Coil khusus untuk tipe data `MediaThumb(volume, id, dateModified, size)`:

| Kondisi | Sumber |
| --- | --- |
| API 29+, ada di MediaStore | `ContentResolver.loadThumbnail(uri, size, signal)` |
| API 26–28 | `MediaStore.Images/Video.Thumbnails.getThumbnail` ukuran `MINI_KIND` |
| Tidak ada di MediaStore (USB) | `ThumbnailUtils` atau decode kecil, simpan di cache disk aplikasi |

- Tipe data khusus **wajib** punya `Keyer`, jika tidak Coil tidak menyimpannya di memori. Kunci harus memuat `dateModified`, karena URI saja tidak berubah saat isi file berubah.
- `loadThumbnail` memblokir. Jalankan di dispatcher terbatas (4–6 paralel) dan hubungkan `CancellationSignal` dengan pembatalan coroutine.
- `getThumbnail` lama mengabaikan rotasi EXIF pada sebagian perangkat. Periksa dan putar bila perlu.
- Bulatkan ukuran ke beberapa kelas (128, 256, 512 px) supaya cache tetap berguna saat kolom berubah.
- Saat scroll sangat cepat, tunda permintaan baru sampai melambat. Tampilkan thumbnail kelas lebih kecil dari cache jika ada.
- Matikan crossfade untuk hasil dari cache memori.
- Batasi cache memori Coil ±20% memori aplikasi. Bersihkan pada `onTrimMemory`.
- Gagal decode: tampilkan ikon pengganti dan ingat kegagalannya, jangan mencoba ulang setiap kali terlihat.

## Foto besar

- Tampilkan thumbnail dulu, lalu versi seukuran layar, lalu ubin resolusi penuh saat diperbesar.
- Ubin memakai `BitmapRegionDecoder` di thread latar dengan `inSampleSize`. Hanya ubin yang terlihat. Terapkan rotasi EXIF.
- Format yang tidak didukung region decoder dibatasi ke resolusi yang aman untuk memori dan ukuran tekstur.
- Jangan decode foto 100 MP secara utuh. ARGB_8888 memakan sekitar 400 MB.
- Muat awal hanya satu halaman di kiri dan kanan.

## Video

Satu `ExoPlayer` untuk seluruh penampil, dipasang pada halaman aktif. Lepas saat keluar dan jeda pada `onStop`. Halaman tetangga hanya menampilkan thumbnail.

## Mengukur

- **Rust:** benchmark dengan 50.000 dan 100.000 item sintetis, build release, langsung di HP lewat Termux.
- **Aplikasi:** `adb shell am start -W` dan `dumpsys gfxinfo` di emulator CI untuk membandingkan antar commit. Emulator tidak mewakili kecepatan HP, jadi jangan melaporkan angkanya sebagai angka HP.
- **Data uji:** mode debug yang menggandakan item asli menjadi 50.000 baris indeks, sehingga tidak perlu 50.000 file.
- Bandingkan hanya build release. Compose pada build debug jauh lebih lambat.
- StrictMode aktif di build debug untuk menangkap I/O di main thread.

## Jika terasa lambat

Periksa berurutan: build debug atau release, I/O di main thread, jumlah rekomposisi per frame, permintaan thumbnail yang tidak dibatalkan, snapshot yang diterbitkan berulang, lalu GC karena alokasi per sel.
