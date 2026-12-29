# Desain

Acuan rasa: galeri iOS. Yang diambil adalah **prinsipnya**: foto menjadi pusat, kontrol mengambang dan minim, gestur langsung mengikuti jari. Jangan menyalin ikon SF Symbols, font San Francisco, logo, atau aset Apple.

## Warna

Mengikuti palet Zetilace. Definisikan sebagai token tema, tidak ada warna langsung di komponen.

| Token | Terang | Gelap |
| --- | --- | --- |
| `background` | `#FAF9F5` | `#141413` |
| `surface` | `#FFFFFF` | `#1C1B19` |
| `surfaceSubtle` | `#E8DFD5` | `#2C2A27` |
| `textPrimary` | `#141413` | `#FAF9F5` |
| `textSecondary` | `#5C5A55` | `#A39F96` |
| `accent` | `#D97757` | `#D97757` |
| `danger` | `#B84A39` | `#E0705E` |
| `viewerBackground` | `#FAF9F5`, hitam `#000000` saat kontrol tersembunyi | `#000000` |

- Aksen hanya untuk status aktif, pilihan, dan aksi utama. Foto adalah warna utama layar.
- Teks kecil di atas aksen memakai `#141413`, karena putih di atas `#D97757` kurang kontras.
- Jangan memakai warna dinamis Material You.
- Tanpa gradien hias, glow, atau bayangan tebal. Gradien tipis di belakang teks di atas foto diperbolehkan demi keterbacaan.

## Tipografi dan ukuran

- Font sistem. Judul layar 32sp tebal, judul bagian 20sp semi-tebal, isi 16sp, keterangan 13sp.
- Jarak kelipatan 4dp. Tepi layar 16dp, kecuali grid yang penuh sampai tepi.
- Sudut: sampul album 12dp, sheet 24dp, bar mengambang berbentuk pil. Sel grid tanpa sudut membulat.
- Area sentuh minimal 48dp.

## Navigasi

Bar pil mengambang di bawah dengan dua tab, **Pustaka** dan **Album**, serta tombol bundar **Cari** di sampingnya. Pengaturan dan Sampah ada di layar Album.

Bar memakai permukaan semi-transparan (alpha ±0,92). Jangan memakai blur langsung di atas grid yang bergulir karena mengganggu performa dan tidak tersedia sebelum Android 12.

Pada layar lebar (≥ 840dp), bar menjadi rel di sisi kiri.

## Layar

**Pustaka.** Grid persegi penuh sampai tepi, jarak 2dp. Judul besar mengecil saat digulir. Label tanggal di atas grid. Konten berjalan di belakang status bar dan navigation bar.

**Album.** Kisi 2 kolom dengan sampul persegi, nama, dan jumlah. Bagian per penyimpanan. Tombol `+` di kanan atas untuk folder baru.

**Penampil.** Satu foto penuh. Baris atas: kembali, tanggal dan jam, menu. Baris bawah: bagikan, favorit, info, hapus. Strip thumbnail di atasnya. Info muncul sebagai sheet saat digeser ke atas.

**Seleksi.** Item terpilih mendapat lingkaran centang aksen dan sedikit mengecil. Bar navigasi berubah menjadi bar aksi: Bagikan, Salin, Pindahkan, Hapus. Jumlah terpilih di atas.

**Pilih tujuan.** Sheet hampir setinggi layar: pencarian, **Folder baru**, terakhir dipakai, lalu semua folder per penyimpanan beserta ruang kosong. Tombol konfirmasi menyebut aksi dan tujuan, contoh "Pindahkan 12 item ke Liburan".

**Kemajuan.** Kartu kecil di atas bar navigasi, tidak memblokir aplikasi.

**Kosong, memuat, gagal.** Setiap layar wajib punya ketiganya. Saat memuat, tampilkan kotak `surfaceSubtle`, bukan spinner di tiap sel.

## Gerak

- Gestur mengikuti jari 1:1 dan bisa dibatalkan di tengah jalan. Kecepatan jari diteruskan ke animasi.
- Pakai spring tanpa pantulan berlebih. Perpindahan biasa terasa ±250–350 ms.
- Penampil membuka dari posisi thumbnail dan kembali ke sana. Jika thumbnail tidak terlihat, pudar saja.
- Dukung predictive back.
- Getaran halus saat mulai memilih dan saat jumlah kolom berubah.
- Jika animasi sistem dimatikan, ganti dengan pudar singkat.

## Teks UI

Ringkas, lugas, dan hangat. Sebutkan akibat dan jalan keluarnya.

| Hindari | Pakai |
| --- | --- |
| "Error: ENOSPC" | "Ruang di SD card tidak cukup. Butuh 1,2 GB lagi." |
| "Operasi berhasil" | "12 item dipindahkan ke Liburan" |
| "Izin diperlukan" | "Izinkan akses file supaya kamu bisa menyalin dan memindahkan foto." |

## Ikon aplikasi

Datar, geometris, memakai palet di atas. Ciri khas Zetilace Gallery: dua kartu foto bertumpuk (yang belakang miring) dengan matahari dan bukit, di atas latar terakota. Harus berbeda jelas dari ikon Zefold (folder berhuruf Z). Sediakan adaptive icon dan versi monokrom.

## Aksesibilitas

- Setiap tombol ikon punya deskripsi. Sel grid dibaca sebagai jenis, tanggal, dan status terpilih.
- Kontras teks minimal 4,5:1. Status tidak boleh hanya dibedakan dengan warna.
- Layar tetap terpakai pada ukuran font 200%.
- Semua aksi gestur punya jalan lain lewat tombol atau menu.
