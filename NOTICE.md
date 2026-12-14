# Komponen pihak ketiga

Model AI berikut tidak ada di repo maupun di dalam APK (terlalu besar). Aplikasi mengunduhnya sekali
saat fitur Bokeh pertama kali dinyalakan, lalu mengecek SHA-256-nya (`ModelStore.java`):

- **Depth Anything 3 (Base), versi ONNX** — `Heliosoph/da3-base-onnx` di Hugging Face,
  lisensi Apache-2.0. Dipakai untuk efek bokeh foto kualitas tinggi.
- **MiDaS v2.1 small** — `isl-org/MiDaS`, lisensi MIT. Dipakai untuk bokeh cepat & video.

Pustaka: OpenCV (Apache-2.0), ONNX Runtime (MIT).
