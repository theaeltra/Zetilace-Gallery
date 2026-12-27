---
description: Cek build terakhir dan unduh APK ke folder Download
---

Muat skill `github-actions-build`, lalu:

1. Cari run `ci.yml` terakhir di branch `main`. Jika masih berjalan, pantau sampai selesai.
2. Jika berhasil, unduh artifact `apk-release` ke `~/storage/downloads/zetilace` dan sebutkan file yang cocok untuk HP ini berdasarkan `getprop ro.product.cpu.abi`.
3. Jika gagal, jelaskan penyebabnya dengan bahasa sederhana, lalu perbaiki. Jika ada run berhasil sebelumnya, tawarkan APK dari run itu.
4. Sebutkan commit yang dipakai, perubahan sejak APK sebelumnya, dan bagian `docs/TESTING.md` yang perlu diuji.

$ARGUMENTS
