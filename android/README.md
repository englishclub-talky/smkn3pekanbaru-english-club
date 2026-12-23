# English Club SMKN 3 — APK Android

Aplikasi Android resmi English Club SMKN 3 Pekanbaru. Isinya WebView yang membungkus
halaman yang sudah live di GitHub Pages:

- **Login** (`login.html`): masuk pakai email admin + password. Hanya melindungi halaman admin.
- **Poin** (`admin.html`): scan QR anggota, pilih aturan merit/pengurangan, simpan poin, dan batalkan entri yang salah.
- **Peringkat** (`index.html`): leaderboard publik untuk anggota, grade, dan riwayat poin.
- **Update** (tab di aplikasi): cek rilis baru di GitHub, unduh APK, lalu pasang langsung.

## Spesifikasi

- Package: `id.smkn3pekanbaru.englishclub`
- Versi: `0.3.0-beta` (versionCode 3)
- Minimum Android 8.0 (API 26), target Android 14 (API 34)
- Izin: INTERNET, ACCESS_NETWORK_STATE, CAMERA, REQUEST_INSTALL_PACKAGES

## Riwayat versi

| Versi | Tanggal | Catatan |
| --- | --- | --- |
| 0.1.0-beta | 2026-12-23 | Rilis beta pertama: tab Poin + Peringkat, scan QR kamera, fallback offline. |
| 0.2.0-beta | 2026-12-23 | Halaman login email + password, sesi 30 hari, tab Update untuk patch APK. |
| 0.3.0-beta | 2026-12-23 | Saluran update Stabil/Beta, tombol "Nanti" mengingat versi yang dilewati, halaman Peringkat jadi publik. |

## Update di dalam aplikasi

- Tab **Update** mengecek daftar rilis di GitHub sesuai saluran yang dipilih.
  - **Stabil** (default): hanya rilis final, tanpa akhiran seperti `-beta`.
  - **Beta**: termasuk rilis pra-rilis.
- Saluran diganti lewat tombol di dialog Update / "Sudah terbaru".
- Kalau ada versi lebih baru, aplikasi menawarkan unduh dan pasang APK. Tombol **Nanti** menyimpan versi itu supaya tidak ditawarkan lagi saat aplikasi dibuka; versi yang lebih baru akan ditawarkan lagi.
- Saat pertama kali, Android minta izin "Pasang aplikasi tak dikenal" untuk aplikasi ini.
- APK baru harus memakai package dan keystore yang sama supaya bisa update di atas versi lama.

## Build

Butuh JDK 17, Android SDK (`platforms;android-34`, `build-tools;34.0.0`), dan `zip`.

```bash
ANDROID_SDK_ROOT=/path/to/sdk \
KEYSTORE=/path/to/ec-release.jks \
KEYSTORE_PASS='...' \
VERSION_CODE=3 VERSION_NAME=0.3.0-beta \
bash android/build.sh
```

Hasil ada di `android/dist/english-club-<versi>.apk`.

File keystore dan password tidak disimpan di repo publik ini. Simpan baik-baik:
versi berikutnya (1.0.0) harus ditandatangani dengan keystore yang sama supaya bisa
update di atas versi lama.
