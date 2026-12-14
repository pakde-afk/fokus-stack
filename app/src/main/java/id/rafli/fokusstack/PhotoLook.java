package id.rafli.fokusstack;

import android.graphics.Bitmap;
import android.media.ExifInterface;

import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfInt;
import org.opencv.core.Rect;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Menerapkan warna (Fake Log, LUT, kurva) dan watermark ke foto JPEG, sama seperti pratinjau. */
public final class PhotoLook {
    private PhotoLook() {}

    private static final String[] EXIF_TAGS = {
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_ISO_SPEED_RATINGS, ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_FLASH, ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL};

    /**
     * Hasil disimpan sudah tegak (putaran dari tag EXIF diterapkan ke piksel).
     * @param lut LUT akhir (boleh null), @param log Fake Log, @param mark watermark (boleh null)
     */
    /** Bokeh foto: kekuatan (sigma maks / sisi pendek) dan titik fokus pada foto tegak (0..1). */
    public static class Bokeh {
        /** Pemberi peta kedalaman: CV_32F 0..1, 1 = dekat. */
        public interface Depther { Mat infer(Mat bgr) throws Exception; }
        final Depther engine;
        final float strength, u, v;
        final boolean hq;
        public Bokeh(Depther e, boolean hq, float strength, float u, float v) {
            engine = e; this.hq = hq; this.strength = strength; this.u = u; this.v = v;
        }
    }

    public static byte[] apply(byte[] jpeg, Luts.Lut lut, boolean log, Bitmap mark, File cacheDir)
            throws Exception {
        return apply(jpeg, lut, log, mark, null, cacheDir);
    }

    public static byte[] apply(byte[] jpeg, Luts.Lut lut, boolean log, Bitmap mark, Bokeh bokeh, File cacheDir)
            throws Exception {
        int rotation = 0;
        try {
            ExifInterface ei = new ExifInterface(new java.io.ByteArrayInputStream(jpeg));
            int o = ei.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            rotation = o == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : o == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : o == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
        } catch (Throwable ignored) {}
        Mat src = Imgcodecs.imdecode(new MatOfByte(jpeg), Imgcodecs.IMREAD_COLOR | Imgcodecs.IMREAD_IGNORE_ORIENTATION);
        if (src.empty()) throw new IllegalStateException("JPEG tidak terbaca");
        Mat img = src;
        if (rotation == 90) { img = new Mat(); Core.rotate(src, img, Core.ROTATE_90_CLOCKWISE); src.release(); }
        else if (rotation == 180) { img = new Mat(); Core.rotate(src, img, Core.ROTATE_180); src.release(); }
        else if (rotation == 270) { img = new Mat(); Core.rotate(src, img, Core.ROTATE_90_COUNTERCLOCKWISE); src.release(); }

        if (bokeh != null) bokeh(img, bokeh);
        if (lut != null || log) color(img, lut, log);
        if (mark != null) stamp(img, mark);

        MatOfByte out = new MatOfByte();
        Imgcodecs.imencode(".jpg", img, out, new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 95));
        img.release();
        byte[] res = out.toArray();
        out.release();
        return copyExif(jpeg, res, cacheDir);
    }

    // ---------------------------------------------------------------- warna

    private static void color(Mat img, Luts.Lut lut, boolean log) throws Exception {
        final int w = img.cols(), h = img.rows();
        final float[] logT = new float[256];
        for (int i = 0; i < 256; i++) {
            double lin = Math.pow(i / 255.0, 2.2);
            logT[i] = (float) (0.08 + 0.84 * (Math.log(1 + 60 * lin) / Math.log(61)));
        }
        final int n = lut == null ? 0 : lut.n;
        final float[] t = new float[n * n * n * 3];
        if (lut != null) for (int i = 0; i < t.length; i++) t[i] = (lut.rgb.get(i) & 255) / 255f;

        int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
        ExecutorService ex = Executors.newFixedThreadPool(threads);
        List<Future<?>> fs = new ArrayList<>();
        int band = (h + threads - 1) / threads;
        for (int k = 0; k < threads; k++) {
            final int y0 = k * band, y1 = Math.min(h, y0 + band);
            if (y0 >= y1) break;
            fs.add(ex.submit(() -> {
                byte[] row = new byte[w * 3];
                float[] o = new float[3];
                for (int y = y0; y < y1; y++) {
                    img.get(y, 0, row);
                    for (int x = 0, p = 0; x < w; x++, p += 3) {
                        float b = (row[p] & 255) / 255f, g = (row[p + 1] & 255) / 255f, r = (row[p + 2] & 255) / 255f;
                        if (log) { b = logT[row[p] & 255]; g = logT[row[p + 1] & 255]; r = logT[row[p + 2] & 255]; }
                        if (n > 0) {
                            float sr = r * (n - 1), sg = g * (n - 1), sb = b * (n - 1);
                            int r0 = Math.min((int) sr, n - 2), g0 = Math.min((int) sg, n - 2), b0 = Math.min((int) sb, n - 2);
                            float fr = sr - r0, fg = sg - g0, fb = sb - b0;
                            for (int c = 0; c < 3; c++) {
                                float c000 = t[((g0 * n + b0) * n + r0) * 3 + c], c100 = t[((g0 * n + b0) * n + r0 + 1) * 3 + c];
                                float c010 = t[(((g0 + 1) * n + b0) * n + r0) * 3 + c], c110 = t[(((g0 + 1) * n + b0) * n + r0 + 1) * 3 + c];
                                float c001 = t[((g0 * n + b0 + 1) * n + r0) * 3 + c], c101 = t[((g0 * n + b0 + 1) * n + r0 + 1) * 3 + c];
                                float c011 = t[(((g0 + 1) * n + b0 + 1) * n + r0) * 3 + c], c111 = t[(((g0 + 1) * n + b0 + 1) * n + r0 + 1) * 3 + c];
                                float a0 = c000 + (c100 - c000) * fr, a1 = c010 + (c110 - c010) * fr;
                                float a2 = c001 + (c101 - c001) * fr, a3 = c011 + (c111 - c011) * fr;
                                float b0v = a0 + (a1 - a0) * fg, b1v = a2 + (a3 - a2) * fg;
                                o[c] = b0v + (b1v - b0v) * fb;
                            }
                            r = o[0]; g = o[1]; b = o[2];
                        }
                        row[p] = (byte) Math.round(Math.max(0, Math.min(1, b)) * 255);
                        row[p + 1] = (byte) Math.round(Math.max(0, Math.min(1, g)) * 255);
                        row[p + 2] = (byte) Math.round(Math.max(0, Math.min(1, r)) * 255);
                    }
                    img.put(y, 0, row);
                }
            }));
        }
        try { for (Future<?> f : fs) f.get(); } finally { ex.shutdown(); }
    }

    // ---------------------------------------------------------------- bokeh (latar kabur dari peta kedalaman AI)

    private static void bokeh(Mat img, Bokeh b) throws Exception {
        final int w = img.cols(), h = img.rows();
        Mat depth = b.engine.infer(img);                       // 256/504 persegi, 1 = dekat
        float focus = DepthEngine.sample(depth, b.u, b.v);
        // haluskan peta lalu besarkan ke ukuran foto (model HQ: tepi dijaga lebih tajam)
        int div = b.hq ? 4 : 8;
        Mat dSmall = new Mat();
        Imgproc.resize(depth, dSmall, new org.opencv.core.Size(Math.max(64, w / div), Math.max(64, h / div)), 0, 0, Imgproc.INTER_CUBIC);
        depth.release();
        Imgproc.GaussianBlur(dSmall, dSmall, new org.opencv.core.Size(0, 0), b.hq ? 0.7 : 1.2);
        Mat dFull = new Mat();
        Imgproc.resize(dSmall, dFull, new org.opencv.core.Size(w, h), 0, 0, Imgproc.INTER_LINEAR);
        dSmall.release();

        // lapisan kabur bertingkat (dihitung di setengah resolusi supaya cepat)
        final int L = 4;
        float maxSigma = b.strength * Math.min(w, h);
        Mat half = new Mat();
        Imgproc.resize(img, half, new org.opencv.core.Size(w / 2, h / 2), 0, 0, Imgproc.INTER_AREA);
        final Mat[] layers = new Mat[L + 1];
        layers[0] = img;
        float[] f = {0.18f, 0.4f, 0.7f, 1f};
        for (int i = 1; i <= L; i++) {
            Mat bl = new Mat();
            double s = Math.max(0.8, maxSigma * f[i - 1] / 2.0);
            Imgproc.GaussianBlur(half, bl, new org.opencv.core.Size(0, 0), s);
            Mat up = new Mat();
            Imgproc.resize(bl, up, new org.opencv.core.Size(w, h), 0, 0, Imgproc.INTER_LINEAR);
            bl.release();
            layers[i] = up;
        }
        half.release();

        final Mat out = new Mat(h, w, img.type());
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
        ExecutorService ex = Executors.newFixedThreadPool(threads);
        List<Future<?>> fs = new ArrayList<>();
        int band = (h + threads - 1) / threads;
        for (int k = 0; k < threads; k++) {
            final int y0 = k * band, y1 = Math.min(h, y0 + band);
            if (y0 >= y1) break;
            fs.add(ex.submit(() -> {
                float[] d = new float[w];
                byte[][] rows = new byte[L + 1][w * 3];
                byte[] o = new byte[w * 3];
                for (int y = y0; y < y1; y++) {
                    dFull.get(y, 0, d);
                    for (int i = 0; i <= L; i++) layers[i].get(y, 0, rows[i]);
                    for (int x = 0; x < w; x++) {
                        float dd = focus - d[x];                 // >0 = di belakang subjek
                        float t = smooth(0.04f, 0.38f, Math.abs(dd));
                        if (dd < 0) t *= 0.7f;                   // depan subjek dikaburkan lebih lembut
                        float lv = t * L;
                        int a = Math.min(L - 1, (int) lv);
                        float fr = lv - a;
                        int p = x * 3;
                        for (int c = 0; c < 3; c++) {
                            float va = rows[a][p + c] & 255, vb = rows[a + 1][p + c] & 255;
                            o[p + c] = (byte) Math.round(va + (vb - va) * fr);
                        }
                    }
                    out.put(y, 0, o);
                }
            }));
        }
        try { for (Future<?> fu : fs) fu.get(); } finally { ex.shutdown(); }
        out.copyTo(img);
        out.release();
        dFull.release();
        for (int i = 1; i <= L; i++) layers[i].release();
    }

    private static float smooth(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }

    // ---------------------------------------------------------------- watermark

    private static void stamp(Mat img, Bitmap mark) {
        int w = img.cols(), h = img.rows();
        float scale = Math.min(w, h) / 1080f;
        int mw = Math.max(1, Math.round(mark.getWidth() * scale)), mh = Math.max(1, Math.round(mark.getHeight() * scale));
        int margin = Math.round(Math.min(w, h) * 0.035f);
        int x = w - mw - margin, y = h - mh - margin;
        if (x < 0 || y < 0) return;
        Mat rgba = new Mat();
        Utils.bitmapToMat(mark, rgba);           // RGBA, alpha tidak dikalikan
        Mat sized = new Mat();
        Imgproc.resize(rgba, sized, new org.opencv.core.Size(mw, mh), 0, 0, Imgproc.INTER_AREA);
        rgba.release();
        Mat roi = img.submat(new Rect(x, y, mw, mh));
        byte[] m = new byte[mw * 4], d = new byte[mw * 3];
        for (int r = 0; r < mh; r++) {
            sized.get(r, 0, m);
            roi.get(r, 0, d);
            for (int c = 0; c < mw; c++) {
                int a = m[c * 4 + 3] & 255;
                if (a == 0) continue;
                for (int k = 0; k < 3; k++) {
                    int dst = d[c * 3 + k] & 255, s = m[c * 4 + (2 - k)] & 255;   // BGR <- RGB
                    d[c * 3 + k] = (byte) ((s * a + dst * (255 - a)) / 255);
                }
            }
            roi.put(r, 0, d);
        }
        sized.release();
    }

    // ---------------------------------------------------------------- EXIF

    private static byte[] copyExif(byte[] orig, byte[] res, File cacheDir) {
        File a = new File(cacheDir, "look_src_" + System.nanoTime() + ".jpg");
        File b = new File(cacheDir, "look_dst_" + System.nanoTime() + ".jpg");
        try {
            try (FileOutputStream o = new FileOutputStream(a)) { o.write(orig); }
            try (FileOutputStream o = new FileOutputStream(b)) { o.write(res); }
            ExifInterface src = new ExifInterface(a.getAbsolutePath());
            ExifInterface dst = new ExifInterface(b.getAbsolutePath());
            for (String tag : EXIF_TAGS) {
                String v = src.getAttribute(tag);
                if (v != null) dst.setAttribute(tag, v);
            }
            dst.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(ExifInterface.ORIENTATION_NORMAL));
            dst.setAttribute(ExifInterface.TAG_SOFTWARE, "Fokus Stack");
            dst.saveAttributes();
            return Util.readFile(b);
        } catch (Throwable t) {
            return res;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            a.delete();
            //noinspection ResultOfMethodCallIgnored
            b.delete();
        }
    }
}
