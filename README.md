# Fokus Stack

Aplikasi kamera Android (Android 8.0 ke atas, HP 64-bit maupun 32-bit) untuk foto makro *focus stacking*, awalnya dibuat untuk Xiaomi 15T Pro, dengan alur kerja meniru Reeflex Pro Camera 3.5.

## Fitur
- Kontrol ala Reeflex: label **ISO · SS · EV · MF · WB**, ketuk label lalu atur lewat satu dial, tombol Auto per kontrol
- Ketuk pratinjau = fokus otomatis di titik itu (lalu terkunci manual), ketuk dua kali = eksposur & WB kembali Auto, tekan lama = lupa
- **Lupa fokus 4x** (otomatis menyala saat menggeser fokus), **focus peaking**, **zebra**, **histogram**, **grid**, **waterpas**
- **Rentang fokus 0–1** dengan penanda D (dekat) dan J (jauh), 3–100 foto, info kedalaman & langkah per foto
- **Kecepatan bracketing** Cepat/Seimbang/Lambat, **penyelarasan** Cepat/Seimbang/Presisi
- **Pilih anchor** (foto acuan penyelarasan), dengan saran otomatis foto paling tajam di tengah
- Pemindaian ketajaman per foto, peta kedalaman, hasil bisa di-zoom sampai 12x
- Simpan JPEG atau **PNG lossless**, opsi simpan juga foto mentah (bracket)
- **Stack dari Galeri**: gabungkan foto bracket yang sudah ada kapan saja
- Tombol volume sebagai shutter, timer 2/5/10 detik, senter, foto tegak/miring otomatis benar

## Unduh
APK terbaru: https://github.com/pakde-afk/fokus-stack/releases/latest/download/FokusStack.apk

Setiap perubahan di cabang `main` otomatis dirakit oleh GitHub Actions.

## Kompatibilitas
- Android 8.0 (2017) ke atas, prosesor ARM 64-bit dan 32-bit
- Resolusi foto otomatis menyesuaikan RAM HP (±5 MP untuk RAM 2–3 GB, ±8 MP untuk 4 GB, ±12 MP untuk 6 GB ke atas)
- Focus bracketing butuh kamera yang mengizinkan fokus manual (Camera2). Di HP yang tidak mengizinkannya, aplikasi tetap bisa dipakai untuk memotret biasa dan **Stack dari Galeri**
