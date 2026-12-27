# Security policy

**English** · [Bahasa Indonesia](#bahasa-indonesia)

## Supported versions

| Version | Security fixes |
| --- | --- |
| 1.0.x (LTS) | Yes |
| Builds before 1.0.0 | No |

LTS means that the 1.0 line keeps getting fixes for security, data loss and crashes, without new features. This is a personal project, so there is no guaranteed end date or response time.

## Report a vulnerability

Please do not open a public issue. Use [private vulnerability reporting](https://github.com/theaeltra/Zetilace-Gallery/security/advisories/new) and include:

- the app version, Android version and phone model
- the steps to reproduce it, and what an attacker could do
- no personal photos, passwords or keys

Of particular interest: lost or overwritten files, other apps reading media through this app, commands run with root, and crafted media or file names that cause harm.

## Verify an APK

Official APKs are only published on the [releases page](https://github.com/theaeltra/Zetilace-Gallery/releases). Compare the file with `SHA256SUMS.txt`, or check the certificate with `apksigner verify --print-certs <file>`. The SHA-256 digest of the certificate is:

```text
d2d68ab4813c7ab7f1bd5b6719cb23722ef8ad33600f77c5159641a589c1ea85
```

---

## Bahasa Indonesia

### Versi yang didukung

| Versi | Perbaikan keamanan |
| --- | --- |
| 1.0.x (LTS) | Ya |
| Build sebelum 1.0.0 | Tidak |

LTS berarti jalur 1.0 terus mendapat perbaikan untuk keamanan, kehilangan data, dan crash, tanpa fitur baru. Ini proyek pribadi, jadi tidak ada jaminan tanggal akhir atau waktu tanggapan.

### Laporkan celah keamanan

Jangan membuka issue publik. Pakai [laporan privat GitHub](https://github.com/theaeltra/Zetilace-Gallery/security/advisories/new) dan sertakan:

- versi aplikasi, versi Android, dan model HP
- langkah untuk mengulanginya, serta apa yang bisa dilakukan penyerang
- tanpa foto pribadi, kata sandi, atau kunci

Yang paling penting: file hilang atau tertimpa, aplikasi lain membaca media lewat aplikasi ini, perintah yang dijalankan dengan root, serta media atau nama file yang sengaja dibuat berbahaya.

### Periksa APK

APK resmi hanya diterbitkan di [halaman rilis](https://github.com/theaeltra/Zetilace-Gallery/releases). Bandingkan file dengan `SHA256SUMS.txt`, atau periksa sertifikatnya dengan `apksigner verify --print-certs <file>`. Sidik jari SHA-256 sertifikatnya sama dengan yang tertulis di atas.
