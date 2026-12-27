---
name: rust-core
description: Aturan menulis inti Rust Zetilace Gallery dan jembatan JNI. Pakai saat membuat atau mengubah apa pun di rust/, NativeCore.kt, format index.zgi, atau tata letak data Rust-Kotlin.
---

# Rust Core dan JNI

## Batas crate

- `zg-core`: logika murni. Tidak ada `jni`, tidak ada tipe Android. Semua fungsi bisa diuji dengan `cargo test` di Termux.
- `zg-jni`: hanya mengubah tipe, memvalidasi masukan, dan memanggil `zg-core`. Tidak ada logika bisnis.

Termux adalah target Android asli (`aarch64-linux-android`), jadi test dan benchmark lokal cukup mewakili HP sungguhan. ABI 32-bit hanya diperiksa di CI, jadi jangan mengasumsikan `usize` 64-bit. Ukuran dan offset file selalu `u64`.

## Aturan kode

- `#![forbid(unsafe_code)]` di `zg-core`. `unsafe` hanya di `zg-jni`, sekecil mungkin, dengan komentar `// SAFETY:`.
- Tidak ada `unwrap`, `expect`, atau indeks tanpa pengecekan pada data dari luar: file, MediaStore, dan nilai dari Kotlin.
- Error memakai enum `thiserror`. Sertakan jenis operasi. Jangan membuang `errno`.
- Path adalah byte. Pakai `Path`/`OsStr`, jangan memaksa UTF-8 untuk operasi file.
- Jangan memegang lock saat I/O.

## JNI dengan crate `jni` 0.22

API 0.22 berbeda jauh dari 0.21. Contoh lama di internet dengan `JNIEnv` sebagai parameter tidak berlaku. Panduan: <https://github.com/jni-rs/jni-rs/blob/master/crates/jni/docs/0.22-MIGRATION.md>

```rust
use jni::{errors::ThrowRuntimeExAndDefault, objects::JClass, sys::jlong, EnvUnowned};

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_zetilace_gallery_core_NativeCore_nativeExample<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    handle: jlong,
) -> jlong {
    env.with_env(|_env| -> jni::errors::Result<_> { Ok(handle) })
        .resolve::<ThrowRuntimeExAndDefault>()
}
```

`with_env` menangkap error dan panic lalu mengubahnya menjadi exception Java. Ini hanya bekerja dengan `panic = "unwind"`, jadi **jangan** memakai `panic = "abort"` di profil release.

- Handle adalah kunci ke registry (`Mutex<HashMap<u64, Arc<T>>>` atau slab bergenerasi), bukan pointer mentah. Handle tidak dikenal menghasilkan error, bukan crash.
- Ambil `Arc`, lepas lock registry, baru bekerja.
- Kirim data massal dengan direct `ByteBuffer`. Periksa kapasitas sebelum membaca atau menulis. Urutan byte: little-endian, dan set `ByteOrder.nativeOrder()` di Kotlin.
- Tata letak buffer didefinisikan sebagai konstanta di satu modul Rust dan satu objek Kotlin, dilindungi test dengan data contoh yang sama.
- String dari Kotlin untuk path: kirim sebagai `ByteArray` UTF-8. Modified UTF-8 milik JNI merusak emoji di nama file jika ditangani sendiri.

## Snapshot dan file indeks

- Snapshot immutable di dalam `Arc`. Perubahan membuat snapshot baru.
- Pengurutan memakai array indeks `u32`, bukan memindahkan data. Kunci kedua selalu `id` agar hasil stabil.
- Urutan nama: angka dibandingkan sebagai angka, `IMG_2` sebelum `IMG_10`.
- Kelompok tanggal memakai offset zona waktu per tanggal yang dikirim Kotlin. Jangan menghitung zona waktu sendiri. Hitung ulang saat zona waktu berubah.
- `date_taken` kosong atau tidak masuk akal: pakai `date_modified`.
- Pembaca `index.zgi` memeriksa magic, versi, panjang, jumlah item, dan checksum **sebelum** alokasi. Data rusak menghasilkan error biasa dan indeks dibangun ulang.
- Perubahan tata letak wajib menaikkan versi format.

## Kemajuan pekerjaan panjang

Pekerjaan menyimpan penghitung atomik (byte dan item selesai, status). Kotlin membacanya berkala. Pembatalan memakai `AtomicBool` yang diperiksa di setiap blok data. Jangan memanggil Kotlin dari thread Rust.

## Profil release

```toml
[profile.release]
opt-level = 3
lto = "thin"
codegen-units = 1
strip = "symbols"
```

## Sebelum commit

```sh
cargo fmt --manifest-path rust/Cargo.toml --all -- --check
cargo clippy --manifest-path rust/Cargo.toml --all-targets -- -D warnings
cargo test --manifest-path rust/Cargo.toml
```

Test wajib untuk indeks: kosong, 1 item, tanggal sama, 100.000 item, file terpotong di posisi acak, byte acak berubah, versi tidak dikenal. Test operasi file memakai folder sementara, tidak pernah media pengguna.
