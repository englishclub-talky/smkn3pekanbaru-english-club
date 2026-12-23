# English Club SMKN 3 — APK Android

Aplikasi Android resmi English Club SMKN 3 Pekanbaru. Isinya WebView yang membungkus
dua halaman yang sudah live di GitHub Pages:

- **Poin** (`admin.html`): login token, scan QR anggota, pilih aturan merit/pengurangan, simpan poin.
- **Peringkat** (`index.html`): leaderboard anggota, grade, dan riwayat poin.

## Spesifikasi

- Package: `id.smkn3pekanbaru.englishclub`
- Versi: `0.1.0-beta` (versionCode 1)
- Minimum Android 8.0 (API 26), target Android 14 (API 34)
- Izin: INTERNET, ACCESS_NETWORK_STATE, CAMERA

## Riwayat versi

| Versi | Tanggal | Catatan |
| --- | --- | --- |
| 0.1.0-beta | 2026-12-23 | Rilis beta pertama: tab Poin + Peringkat, scan QR kamera, fallback offline. |

## Build

Butuh JDK 17, Android SDK (`platforms;android-34`, `build-tools;34.0.0`), dan `zip`.

```bash
ANDROID_SDK_ROOT=/path/to/sdk \
KEYSTORE=/path/to/ec-release.jks \
KEYSTORE_PASS='...' \
VERSION_CODE=1 VERSION_NAME=0.1.0-beta \
bash android/build.sh
```

Hasil ada di `android/dist/english-club-<versi>.apk`.

File keystore dan password tidak disimpan di repo publik ini. Simpan baik-baik:
versi berikutnya (1.0.0) harus ditandatangani dengan keystore yang sama supaya bisa
update di atas versi lama.
