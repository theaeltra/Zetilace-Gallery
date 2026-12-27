---
name: github-actions-build
description: Build APK Zetilace Gallery di GitHub Actions dari Termux, mencakup workflow, NDK, signing, emulator, memantau run, memperbaiki build gagal, dan mengunduh APK. Pakai saat menyentuh .github/workflows, konfigurasi Gradle, atau setelah push.
---

# Build di GitHub Actions

HP tidak punya Java atau Android SDK. CI adalah satu-satunya tempat Kotlin dikompilasi dan APK dibuat.

## Push dan pantau

```sh
git push origin main
gh run list --commit "$(git rev-parse HEAD)" --json databaseId,name,status
gh run watch <ID> --exit-status --interval 20
```

Jalankan `gh run watch` sebagai perintah latar (`background: true`) dan tunggu notifikasi. Run baru bisa perlu beberapa detik sebelum muncul di daftar. Pastikan ID milik commit yang benar.

## Jika gagal

```sh
gh run view <ID> --log-failed > "$PREFIX/tmp/opencode/ci.log"
grep -nE "^.*(e: |error(\[|:)|FAILED|What went wrong|Caused by)" "$PREFIX/tmp/opencode/ci.log" | head -40
```

1. Cari error **pertama**. Sisanya sering hanya akibat.
2. Perbaiki semua error sejenis sekaligus supaya hemat putaran CI.
3. `gh run rerun <ID> --failed` hanya untuk gangguan jaringan atau runner, bukan untuk error kode.
4. Jangan menghapus langkah pemeriksaan supaya hijau.

| Gejala | Penyebab umum |
| --- | --- |
| `Cannot add extension with name 'kotlin'` | Plugin `org.jetbrains.kotlin.android` terpasang. AGP 9 tidak memerlukannya |
| `Unresolved reference: kotlinOptions` | Pakai `kotlin { compilerOptions {} }`. `jvmTarget` mengikuti `compileOptions` |
| `requires compileSdk` lebih tinggi | Turunkan library atau naikkan `compileSdk`, sesuaikan tabel ARCHITECTURE |
| `UnsatisfiedLinkError` | `.so` tidak masuk APK, nama fungsi JNI beda, atau R8 mengganti nama kelas |
| `linker ... not found` | Target rustup belum dipasang atau tidak lewat `cargo ndk` |
| Crash hanya di release | Aturan keep R8 kurang |

## Workflow

`ci.yml` berjalan pada push ke `main`, pull request, dan `workflow_dispatch`, dengan `permissions: contents: read` dan `concurrency` yang membatalkan run lama.

| Job | Isi |
| --- | --- |
| `rust` | fmt, clippy, test di `ubuntu-24.04` |
| `build` | `cargo ndk`, Gradle, lint, unit test, tanda tangan, periksa APK, unggah |
| `emulator` | pasang APK, isi media uji, test, screenshot, logcat |

`matrix.yml` menjalankan emulator pada API 26, 29, 30, 33, dan 36. Pemicunya `workflow_dispatch`, dipakai di akhir fase besar.

Kerangka job `build` berikut belum pernah dijalankan. Verifikasi di Fase 0:

```yaml
build:
  runs-on: ubuntu-24.04
  timeout-minutes: 40
  steps:
    - uses: actions/checkout@v7
    - uses: actions/setup-java@v6
      with: { distribution: temurin, java-version: "21" }
    - uses: gradle/actions/setup-gradle@v6
      with: { gradle-version: "9.6.0" }
    - uses: dtolnay/rust-toolchain@master
      with:
        toolchain: "1.100.1"
        targets: aarch64-linux-android,armv7-linux-androideabi,x86_64-linux-android,i686-linux-android
    - uses: Swatinem/rust-cache@v2
      with: { workspaces: rust }
    - run: cargo install cargo-ndk --version 4.1.2 --locked
    - name: Build Rust
      working-directory: rust
      env:
        ANDROID_NDK_HOME: /usr/local/lib/android/sdk/ndk/29.0.14206865
      run: >
        cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -t x86 -P 26
        -o ../app/src/main/jniLibs build --release --locked -p zg-jni
    - run: gradle :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --stacktrace
```

- Gradle dipasang oleh `setup-gradle`, jadi wrapper tidak diperlukan. Jangan membuat `gradle-wrapper.jar` palsu.
- `Cargo.lock` di-commit.
- APK dibuat per ABI ditambah satu universal lewat `splits.abi`. Artifact bernama `apk-release`.
- Jangan memasukkan `${{ }}` dari judul PR atau nama branch langsung ke `run:`.

## Pemeriksaan APK

CI harus gagal jika salah satu tidak terpenuhi:

- `zipalign -c -P 16 -v 4` berhasil dan segmen LOAD `.so` 64-bit selaras minimal `2**14` (`llvm-objdump -p`).
- APK universal berisi `libzetilace.so` untuk keempat ABI.
- `apksigner verify --print-certs` berhasil dengan sidik jari yang tetap.
- `aapt2 dump permissions` tidak memuat `android.permission.INTERNET`.

## Signing

Kunci harus **sama** di setiap build. Jika berubah, APK baru tidak bisa dipasang di atas yang lama dan pengguna harus mencopot aplikasi, sehingga data favorit hilang.

Dibuat sekali di Fase 0. Periksa `gh secret list` lebih dulu. Jika secret sudah ada, **jangan membuat ulang**.

```sh
pkg install -y openssl-tool
umask 077
mkdir -p ~/.zetilace-keys && cd ~/.zetilace-keys
test ! -e release.p12 || { echo "Keystore sudah ada"; exit 1; }
openssl rand -hex 24 > password.txt
export ZG_PW="$(cat password.txt)"
openssl req -x509 -newkey rsa:4096 -sha256 -days 10950 \
  -subj "/CN=Zetilace Gallery" -keyout key.pem -out cert.pem -passout env:ZG_PW
openssl pkcs12 -export -name zetilace -inkey key.pem -in cert.pem \
  -out release.p12 -passin env:ZG_PW -passout env:ZG_PW
openssl pkcs12 -in release.p12 -passin env:ZG_PW -noout || exit 1
unset ZG_PW
rm key.pem
R=theaeltra/Zetilace-Gallery
base64 -w0 release.p12 | gh secret set SIGNING_KEYSTORE_BASE64 -R "$R"
tr -d '\n' < password.txt | gh secret set SIGNING_PASSWORD -R "$R"
```

- Jangan menampilkan isi `password.txt` atau keystore di terminal, log, atau chat.
- Di CI: tulis keystore ke `$RUNNER_TEMP`, `storeType = "pkcs12"`, alias `zetilace`, dan kata sandi dari environment.
- Pull request dari fork tidak menerima secret. Untuk kasus itu, build tanpa tanda tangan release.
- Setelah selesai, minta pengguna mencadangkan folder `~/.zetilace-keys` ke tempat pribadi. Kunci yang hilang tidak bisa dipulihkan.

## Emulator

- Aktifkan KVM dengan aturan udev dari README `ReactiveCircus/android-emulator-runner@v2`, `arch: x86_64`.
- Opsi: `-no-window -gpu swiftshader_indirect -noaudio -no-boot-anim`. Tambahkan `-sdcard` untuk uji Fase 5.
- Uji APK **release** untuk smoke test, karena masalah R8 dan JNI hanya muncul di sana.
- Beri akses file: `adb shell appops set --uid com.zetilace.gallery MANAGE_EXTERNAL_STORAGE allow` (API 30+), atau `pm grant` untuk versi lama.
- Media uji dibuat skrip di `scripts/` dan dipindai ke MediaStore. Pastikan jumlahnya lewat `content query` sebelum test dimulai.
- Test gagal jika proses mati, atau logcat memuat `FATAL EXCEPTION`, `ANR in com.zetilace.gallery`, atau `Fatal signal`.
- Unggah `screenshots` dan `logcat` dengan `if: always()`.

## Unduh hasil

```sh
gh run download <ID> --name screenshots --dir "$PREFIX/tmp/opencode/shots"
gh run download <ID> --name apk-release --dir ~/storage/downloads/zetilace
```

Lihat screenshot dengan tool `read`. Setelah APK siap, beri tahu pengguna nomor run, lokasi file, dan bagian `docs/TESTING.md` yang perlu diuji.
