# Fokus Stack — catatan untuk Claude Code

Aplikasi kamera Android untuk foto makro **focus stacking**, meniru alur Reeflex Pro Camera 3.5.
Pemilik: Rafli (pakde-afk). HP uji utama: **Xiaomi 15T Pro** (HyperOS, Android 15+).

## Bahasa & gaya
- Balas pengguna dalam **bahasa Indonesia**, sederhana (pengguna bukan programmer).
- Teks di aplikasi juga berbahasa Indonesia.

## Struktur
- Java + Camera2 + OpenCV (`org.opencv:opencv:4.10.0`), tanpa AndroidX. minSdk 26, ABI arm64-v8a & armeabi-v7a.
- `MainActivity` (kamera, kontrol ISO/SS/EV/MF/WB, peaking/zebra/histogram, bracketing),
  `StackActivity` (pilih anchor → stack → zoom hasil → simpan), `FocusStacker` (ECC align + Laplacian + blend),
  view kustom: `RulerView`, `RangeBarView`, `IconView`, `OverlayView`, `HistogramView`, `ZoomImageView`.
- Pengaturan di `Prefs`. Penyimpanan galeri di `Util`.

## Merakit & mengetes
- Rakit: `gradle assembleRelease` (atau `./gradlew` jika wrapper ditambahkan); APK di `app/build/outputs/apk/release/`.
  Ditandatangani dengan `app/fokusstack.keystore` supaya bisa diinstal menimpa versi lama.
- Tes di HP: `adb install -r <apk>`, `adb shell am start -n id.rafli.fokusstack/.MainActivity`,
  screenshot `adb exec-out screencap -p > layar.png`, error `adb logcat -d | grep -iE "fokusstack|AndroidRuntime"`.
- Setiap push ke `main` juga dirakit GitHub Actions dan dirilis ke
  https://github.com/pakde-afk/fokus-stack/releases/latest/download/FokusStack.apk

## Riset
- `docs/RISET-SMOOTHCAM.md`: bedah aplikasi SmoothCam (fitur, kunci vendor Xiaomi/MediaTek/Qualcomm, mode lensa).
  Gunakan sebagai referensi ide saja; jangan menyalin kodenya.
- Belum dicek: apakah lensa telefoto 5x Xiaomi 15T Pro + fokus manual terbuka untuk aplikasi pihak ketiga
  (cek lewat menu ⋯ → Info lensa, atau `adb shell dumpsys media.camera`).
