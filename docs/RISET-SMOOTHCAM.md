# Riset: SmoothCam v5.0 (com.ellioxf.smoothcam)

Ringkasan hasil membedah APK SmoothCam v5.0 (versionCode 9, 118 MB) pada 13 Des 2026.
Sumber: isi APK (manifest, nama kelas & fungsi, teks antarmuka). Aplikasi tidak dijalankan.
Dokumen ini hanya referensi fitur dan pendekatan teknis. **Jangan menyalin kode SmoothCam**
(milik developer ellioxf); tulis implementasi sendiri.

## Gambaran teknis
- Satu Activity (`MainActivity`, ±300 fungsi), seluruh UI dibuat lewat kode (tanpa layout XML).
- minSdk 26, targetSdk 34, **hanya arm64-v8a**. Bahasa: Java (dex 738 KB).
- Library: hanya TensorFlow Lite (+ GPU delegate). Tidak memakai OpenCV atau CameraX: semua Camera2 langsung.
- Aset: `depth_anything_v2_small.tflite` (48 MB), `midas_small.tflite` (66 MB), LUT `Apple_Log2_Restore.cube`.
- Izin: CAMERA, RECORD_AUDIO, VIBRATE, HIGH_SAMPLING_RATE_SENSORS (giroskop cepat), storage (≤ Android 9/12).
- `uses-native-library` OpenCL (Qualcomm/Mali/PowerVR) opsional, untuk akselerasi GPU.

## Mode kamera
Foto, Video, Pro (Pro Video), Potret, Night, Sinematik, Gerak Lambat, Selang Waktu (timelapse).
Pemilih mode bisa digeser seperti iOS ("LiquidModeSwitcher").

## Fitur foto
- **HDR+**: gabungan 5 foto (detail lebih halus, noise lebih rendah). Pesan: "Tahan HP sebentar".
- **Night**: gabungan 4–6 foto ("tahan HP atau pakai tripod").
- **HDR** bracket eksposur + fusi eksposur (`captureHdrBracket`, `fuseExposures`).
- Live Photo: merekam klip video sebelum & sesudah shutter (pre-roll), lalu digabung jadi Motion Photo
  (JPEG + MP4, metadata EXIF/XMP). HDR dan Live Photo tidak bisa aktif bersamaan.
- Tone/warna ala "GCam/iPhone" saat memproses foto; filter & palet warna; watermark (bingkai, teks).
- Timer, kunci AE/AF, flash (termasuk flash layar untuk kamera depan), rasio (termasuk Rasio Emas pada grid).

## Fitur video
- Resolusi 720p/1080p/4K, H.264/H.265 (HEVC), bitrate dihitung otomatis, audio AAC.
- **Stabilisasi**: EIS bawaan HP + **Soft EIS** sendiri dari giroskop/vektor rotasi (crop + warp),
  plus **Kunci Horizon 360°**. Kalau HAL diam-diam menolak EIS, aplikasi beralih ke Soft EIS.
- **Sinematik AI**: AI menebak kedalaman tiap frame (Depth Anything V2, cadangan MiDaS), lalu latar
  diburamkan di GPU (OpenGL). Ketuk objek untuk rack focus, slider bukaan ƒ. Versi "Lite" tanpa AI untuk HP lemah/32-bit.
- **Fake Log** (rekaman flat ala Apple Log) + **LUT .cube** (bisa impor sendiri) diterapkan real-time lewat shader.
- Gerak lambat (memilih FPS tinggi yang didukung), timelapse (kecepatan bisa diatur), monitor audio pro.

## Cara menyesuaikan diri dengan banyak HP (paling relevan untuk Fokus Stack)
- **Device Inspector** saat pertama dibuka: memeriksa SoC/CPU (frekuensi maks), RAM, GPU & OpenGL ES,
  OpenCL, encoder video, sensor gerak, semua kamera & level HAL. Hasilnya dipakai untuk profil
  **"Hemat RAM" / "High-RAM"** dan menyalakan/mematikan fitur. Log lengkap bisa disimpan sebagai .txt.
- **Mode Lensa** (pilihan pengguna):
  1. *Logical*: semua lensa digabung di satu ID kamera, zoom mulus 0.6x/1x/2x tanpa membuka ulang kamera.
  2. *ID terpisah*: tiap lensa dibuka dengan ID-nya sendiri (di sebagian HP lebih stabil).
  Kalau ultrawide tidak tersedia di ID0, otomatis memakai ID terpisah. Pengguna bisa mengisi
  **ID kamera ultrawide manual** (`custom_ultra_id`), dan ada daftar ID yang diblokir.
- **Kunci vendor tersembunyi** (dibaca/diset lewat CameraCharacteristics/CaptureRequest Key dengan nama string):
  - Xiaomi: `xiaomi.video.recordControl`, `xiaomi.capabilities.videoStabilization.previewSupported`,
    `xiaomi.capabilities.videoStabilization.60fpsSupported`, `xiaomi.capabilities.videoStabilization.PreviewZoomEIS`
  - MediaTek: `com.mediatek.eisfeature.eismode`, `com.mediatek.eisfeature.previeweis`,
    `com.mediatek.streamingfeature.recordState`, `com.mediatek.streamingfeature.availableRecordStates`
  - Qualcomm: `org.codeaurora.qcamera3.sessionParameters.EISMode`
  - Deteksi khusus untuk HP Transsion (Infinix/Tecno/itel).
- Fallback otomatis: kombinasi FPS/resolusi yang gagal diturunkan ke 30 fps; sesi gagal → saran turunkan resolusi/EIS OFF.
- `isSessionConfigSupported` dicek sebelum membuat sesi; stream use case diset bila didukung.

## Antarmuka
- Gaya **Liquid Glass** (iOS 26): panel & tombol kaca blur (versi OpenGL untuk GPU kuat, versi biasa untuk HP lemah),
  zoom pill yang bisa digeser, roda zoom, cincin fokus, panel histogram, pita audio.
- Tombol shutter beranimasi pegas (spring), **haptic** halus (tick, detent, konfirmasi).
- Bisa diatur pengguna: warna aksen (roda warna), tingkat "bounciness" animasi, kecepatan animasi, kurva zoom,
  susunan ikon di bar atas (mode edit), kontrol tambahan untuk foto/video.
- Focus peaking, histogram, grid, waterpas, zebra (eksposur).
- Banyak bahasa: Indonesia, Melayu, Jawa, Inggris, Spanyol, Portugis, Prancis, Jerman, Turki, Vietnam,
  Filipino, Jepang, Korea, Mandarin, dll.

## Ide yang bisa diterapkan ke Fokus Stack
1. Mode Lensa logical/ID terpisah + isian ID kamera manual → jalan keluar jika lensa 5x Xiaomi tidak terbuka.
2. Device Inspector + profil RAM yang lebih lengkap (sekarang baru batas resolusi menurut RAM).
3. Haptic halus pada dial, shutter, dan saat fokus terkunci.
4. Tampilan kaca blur (Liquid Glass) untuk panel & tombol.
5. Pilihan bahasa.
6. Night/HDR+ multi-frame memakai pipeline penyelarasan yang sudah ada di FocusStacker.
