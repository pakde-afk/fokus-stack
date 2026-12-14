package id.rafli.fokusstack;

import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfDouble;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.core.TermCriteria;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.Video;

import java.util.ArrayList;
import java.util.List;

/**
 * Menggabungkan foto-foto dengan titik fokus berbeda menjadi satu foto tajam.
 *
 * Tahap A: penyelarasan berantai (ECC) antarfoto bertetangga, lalu semua dirujuk ke foto ANCHOR.
 * Tahap B: ukur ketajaman tiap foto (Laplacian) dan catat foto tertajam untuk tiap piksel.
 * Tahap C: gabungkan bagian tertajam dengan tepi yang dihaluskan.
 */
public class FocusStacker {

    public interface Listener {
        void progress(String msg, int pct);
        void heatmap(Mat bgr);
    }

    public static final int ALIGN_FAST = 0, ALIGN_BALANCED = 1, ALIGN_PRECISE = 2;

    public volatile boolean cancelled = false;
    private Mat finalHeat;
    private final int rotation;
    private final boolean applyExif;

    /**
     * @param rotation  putaran searah jarum jam untuk foto kamera (0/90/180/270)
     * @param applyExif true untuk foto dari Galeri (ikuti tag orientasi EXIF, rotation diabaikan)
     */
    public FocusStacker(int rotation, boolean applyExif) {
        this.rotation = rotation;
        this.applyExif = applyExif;
    }

    public Mat getHeatmap() { return finalHeat; }

    private Mat rotate(Mat m) {
        if (applyExif) return m;
        int code = -1;
        if (rotation == 90) code = Core.ROTATE_90_CLOCKWISE;
        else if (rotation == 180) code = Core.ROTATE_180;
        else if (rotation == 270) code = Core.ROTATE_90_COUNTERCLOCKWISE;
        if (code < 0) return m;
        Mat r = new Mat();
        Core.rotate(m, r, code);
        m.release();
        return r;
    }

    private int flags(int base) {
        return applyExif ? base : (base | Imgcodecs.IMREAD_IGNORE_ORIENTATION);
    }

    public Mat loadColor(String path) {
        Mat m = Imgcodecs.imread(path, flags(Imgcodecs.IMREAD_COLOR));
        if (m.empty()) throw new RuntimeException("Foto tidak terbaca: " + path);
        return rotate(m);
    }

    /** Foto kecil abu-abu (untuk thumbnail anchor & penyelarasan). */
    public Mat loadSmallGray(String path, int reduceFlag) {
        Mat m = Imgcodecs.imread(path, flags(reduceFlag));
        if (m.empty()) throw new RuntimeException("Foto tidak terbaca: " + path);
        return rotate(m);
    }

    private static int reduceFor(int alignMode) {
        return alignMode == ALIGN_FAST ? Imgcodecs.IMREAD_REDUCED_GRAYSCALE_8
                : alignMode == ALIGN_PRECISE ? Imgcodecs.IMREAD_REDUCED_GRAYSCALE_2
                : Imgcodecs.IMREAD_REDUCED_GRAYSCALE_4;
    }

    private static Mat fit(Mat m, Size size) {
        if (m.cols() == (int) size.width && m.rows() == (int) size.height) return m;
        Mat r = new Mat();
        Imgproc.resize(m, r, size, 0, 0, Imgproc.INTER_AREA);
        m.release();
        return r;
    }

    private static Mat warp(Mat src, Mat m3, Size size) {
        Mat out = new Mat();
        Mat m2 = m3.rowRange(0, 2);
        Imgproc.warpAffine(src, out, m2, size, Imgproc.INTER_LINEAR | Imgproc.WARP_INVERSE_MAP,
                Core.BORDER_REPLICATE, new Scalar(0));
        return out;
    }

    private static Mat measure(Mat gray, double sigma) {
        Mat g = new Mat();
        Imgproc.GaussianBlur(gray, g, new Size(3, 3), 0);
        Mat lap = new Mat();
        Imgproc.Laplacian(g, lap, CvType.CV_32F, 3, 1, 0);
        g.release();
        Core.absdiff(lap, new Scalar(0), lap);
        Imgproc.GaussianBlur(lap, lap, new Size(0, 0), sigma);
        return lap;
    }

    /** Peta ketajaman satu foto: bagian tajam kuning terang, bagian blur ungu gelap. */
    private static Mat scan(Mat measure) {
        double s = Math.min(1.0, 1200.0 / Math.max(measure.cols(), measure.rows()));
        Mat small = new Mat();
        Imgproc.resize(measure, small, new Size(), s, s, Imgproc.INTER_AREA);
        Core.MinMaxLocResult mm = Core.minMaxLoc(small);
        double top = Math.max(1e-3, mm.maxVal * 0.6);
        Mat u8 = new Mat();
        small.convertTo(u8, CvType.CV_8U, 255.0 / top, 0);
        small.release();
        Mat col = new Mat();
        Imgproc.applyColorMap(u8, col, Imgproc.COLORMAP_PLASMA);
        u8.release();
        return col;
    }

    /** Peta kedalaman: foto ke-0 (titik dekat) kuning, foto terakhir (titik jauh) ungu. */
    public static Mat heat(Mat idx, int n) {
        double s = Math.min(1.0, 1200.0 / Math.max(idx.cols(), idx.rows()));
        Mat small = new Mat();
        Imgproc.resize(idx, small, new Size(), s, s, Imgproc.INTER_NEAREST);
        Mat scaled = new Mat();
        double k = n > 1 ? 255.0 / (n - 1) : 0;
        small.convertTo(scaled, CvType.CV_8U, -k, 255);
        small.release();
        Mat col = new Mat();
        Imgproc.applyColorMap(scaled, col, Imgproc.COLORMAP_PLASMA);
        scaled.release();
        return col;
    }

    /** Skor ketajaman bagian tengah foto (untuk menyarankan anchor). */
    public static double centerSharpness(Mat gray) {
        int w = gray.cols(), h = gray.rows();
        Mat roi = gray.submat(h / 4, h * 3 / 4, w / 4, w * 3 / 4);
        Mat lap = new Mat();
        Imgproc.Laplacian(roi, lap, CvType.CV_64F);
        MatOfDouble mean = new MatOfDouble();
        MatOfDouble std = new MatOfDouble();
        Core.meanStdDev(lap, mean, std);
        double v = std.toArray()[0];
        lap.release();
        roi.release();
        return v * v;
    }

    private void checkCancel() {
        if (cancelled) throw new RuntimeException("dibatalkan");
    }

    public static final int METHOD_PYRAMID = 0, METHOD_DEPTHMAP = 1;

    public Mat run(List<String> files, int anchor, int alignMode, Listener l) {
        return run(files, anchor, alignMode, METHOD_PYRAMID, l);
    }

    public Mat run(List<String> files, int anchor, int alignMode, int method, Listener l) {
        final int n = files.size();
        anchor = Math.max(0, Math.min(n - 1, anchor));

        // Ukuran penuh mengikuti foto anchor.
        Size size;
        {
            Mat a = loadColor(files.get(anchor));
            size = a.size();
            a.release();
        }

        // ---------- Tahap A: penyelarasan ----------
        Mat[] chain = new Mat[n];
        Mat prevSmall = null;
        Size smallSize = null;
        double scale = 1;
        int iters = alignMode == ALIGN_FAST ? 30 : alignMode == ALIGN_PRECISE ? 120 : 60;
        double eps = alignMode == ALIGN_FAST ? 1e-4 : alignMode == ALIGN_PRECISE ? 1e-6 : 1e-5;
        int motion = alignMode == ALIGN_FAST ? Video.MOTION_TRANSLATION : Video.MOTION_AFFINE;
        for (int i = 0; i < n; i++) {
            checkCancel();
            l.progress("Menyelaraskan " + (i + 1) + "/" + n, (int) (i * 20.0 / n));
            Mat small = loadSmallGray(files.get(i), reduceFor(alignMode));
            if (smallSize == null) {
                smallSize = small.size();
                scale = smallSize.width / size.width;
            } else {
                small = fit(small, smallSize);
            }
            if (i == 0) {
                chain[0] = Mat.eye(3, 3, CvType.CV_64F);
            } else {
                Mat w = Mat.eye(2, 3, CvType.CV_32F);
                boolean ok;
                try {
                    Video.findTransformECC(prevSmall, small, w, motion,
                            new TermCriteria(TermCriteria.COUNT + TermCriteria.EPS, iters, eps), new Mat(), 5);
                    double a = w.get(0, 0)[0], b = w.get(0, 1)[0], c = w.get(1, 0)[0], d = w.get(1, 1)[0];
                    double tx = w.get(0, 2)[0], ty = w.get(1, 2)[0];
                    ok = Math.abs(a - 1) < 0.08 && Math.abs(d - 1) < 0.08 && Math.abs(b) < 0.05 && Math.abs(c) < 0.05
                            && Math.abs(tx) < small.cols() * 0.1 && Math.abs(ty) < small.rows() * 0.1;
                } catch (Throwable t) {
                    ok = false;
                }
                Mat w3 = Mat.eye(3, 3, CvType.CV_64F);
                if (ok) {
                    for (int r = 0; r < 2; r++) {
                        for (int c = 0; c < 3; c++) {
                            double v = w.get(r, c)[0];
                            if (c == 2) v /= scale;
                            w3.put(r, c, v);
                        }
                    }
                }
                w.release();
                Mat comp = new Mat();
                Core.gemm(w3, chain[i - 1], 1, new Mat(), 0, comp);
                w3.release();
                chain[i] = comp;
            }
            if (prevSmall != null) prevSmall.release();
            prevSmall = small;
        }
        if (prevSmall != null) prevSmall.release();

        // Rujuk semua ke anchor: R_i = C_i * inv(C_anchor)
        Mat invA = new Mat();
        Core.invert(chain[anchor], invA);
        Mat[] warps = new Mat[n];
        for (int i = 0; i < n; i++) {
            Mat r = new Mat();
            Core.gemm(chain[i], invA, 1, new Mat(), 0, r);
            warps[i] = r;
            chain[i].release();
        }
        invA.release();

        if (method == METHOD_PYRAMID) return fusePyramid(files, warps, size, l);

        // ---------- Tahap B: ukur ketajaman ----------
        double sigma = Math.max(2.0, Math.max(size.width, size.height) / 600.0);
        Mat best = null;
        Mat indexMap = null;
        for (int i = 0; i < n; i++) {
            checkCancel();
            l.progress("Mengukur ketajaman " + (i + 1) + "/" + n, 20 + (int) (i * 40.0 / n));
            Mat img = fit(loadColor(files.get(i)), size);
            Mat gray = new Mat();
            Imgproc.cvtColor(img, gray, Imgproc.COLOR_BGR2GRAY);
            img.release();
            Mat ag = warp(gray, warps[i], size);
            gray.release();
            Mat m = measure(ag, sigma);
            ag.release();
            Mat sc = scan(m);
            l.heatmap(sc);
            sc.release();
            if (best == null) {
                best = m;
                indexMap = Mat.zeros(size, CvType.CV_8U);
            } else {
                Mat mask = new Mat();
                Core.compare(m, best, mask, Core.CMP_GT);
                m.copyTo(best, mask);
                indexMap.setTo(new Scalar(i), mask);
                mask.release();
                m.release();
            }
        }
        if (best != null) best.release();

        // Haluskan peta pilihan agar tidak ada bintik-bintik.
        Mat idx = new Mat();
        {
            Mat sm = new Mat();
            Imgproc.resize(indexMap, sm, new Size(Math.max(1, size.width / 2), Math.max(1, size.height / 2)),
                    0, 0, Imgproc.INTER_NEAREST);
            Imgproc.medianBlur(sm, sm, 5);
            Imgproc.resize(sm, idx, size, 0, 0, Imgproc.INTER_NEAREST);
            sm.release();
            indexMap.release();
        }
        finalHeat = heat(idx, n);
        l.heatmap(finalHeat);

        // ---------- Tahap C: gabungkan ----------
        double blendSigma = Math.max(1.5, Math.max(size.width, size.height) / 1500.0);
        List<Mat> acc = new ArrayList<>();
        for (int c = 0; c < 3; c++) acc.add(Mat.zeros(size, CvType.CV_32F));
        Mat wsum = Mat.zeros(size, CvType.CV_32F);
        for (int i = 0; i < n; i++) {
            checkCancel();
            l.progress("Menggabungkan " + (i + 1) + "/" + n, 60 + (int) (i * 38.0 / n));
            Mat mask = new Mat();
            Core.compare(idx, new Scalar(i), mask, Core.CMP_EQ);
            if (Core.countNonZero(mask) == 0) { mask.release(); continue; }
            Mat wf = new Mat();
            mask.convertTo(wf, CvType.CV_32F, 1.0 / 255.0);
            mask.release();
            Imgproc.GaussianBlur(wf, wf, new Size(0, 0), blendSigma);

            Mat img = fit(loadColor(files.get(i)), size);
            Mat al = warp(img, warps[i], size);
            img.release();
            List<Mat> ch = new ArrayList<>();
            Core.split(al, ch);
            al.release();
            Mat tmp = new Mat();
            for (int c = 0; c < 3; c++) {
                ch.get(c).convertTo(tmp, CvType.CV_32F);
                Core.multiply(tmp, wf, tmp);
                Core.add(acc.get(c), tmp, acc.get(c));
                ch.get(c).release();
            }
            tmp.release();
            Core.add(wsum, wf, wsum);
            wf.release();
        }
        idx.release();
        for (Mat w : warps) if (w != null) w.release();

        l.progress("Menyelesaikan…", 99);
        Core.max(wsum, new Scalar(1e-6), wsum);
        for (int c = 0; c < 3; c++) Core.divide(acc.get(c), wsum, acc.get(c));
        wsum.release();
        Mat f32 = new Mat();
        Core.merge(acc, f32);
        for (Mat a : acc) a.release();
        Mat out = new Mat();
        f32.convertTo(out, CvType.CV_8UC3);
        f32.release();
        return out;
    }

    // ================================================================== metode piramida (anti-halo)

    /**
     * Penggabungan piramida Laplacian: detail tiap skala diambil dari foto yang paling "berenergi" di
     * skala itu, lapisan paling kasar dirata-rata. Tepi benda dekat-vs-latar terang tidak berbayang
     * seperti metode peta kedalaman, karena kabur lebar (skala kasar) dan tepi halus (skala halus)
     * dipilih terpisah.
     */
    private Mat fusePyramid(List<String> files, Mat[] warps, Size size, Listener l) {
        final int n = files.size();
        int levels = 0;
        for (double s = Math.min(size.width, size.height); s >= 64 && levels < 7; s /= 2) levels++;
        levels = Math.max(2, levels);

        Mat[] fused = new Mat[levels];      // koefisien Laplacian terpilih (CV_32FC3)
        Mat[] bestE = new Mat[levels];      // energi terbaik per skala (CV_32F)
        Mat topSum = null;                  // jumlah lapisan teratas (dirata-rata)
        Mat idx0 = null;                    // foto terpilih di skala terhalus (untuk peta warna)

        for (int i = 0; i < n; i++) {
            checkCancel();
            l.progress("Menggabungkan " + (i + 1) + "/" + n, 20 + (int) (i * 75.0 / n));
            Mat img = fit(loadColor(files.get(i)), size);
            Mat al = warp(img, warps[i], size);
            img.release();
            Mat g = new Mat();
            al.convertTo(g, CvType.CV_32FC3);
            al.release();

            for (int k = 0; k < levels; k++) {
                Mat down = new Mat();
                Imgproc.pyrDown(g, down, new Size((g.cols() + 1) / 2, (g.rows() + 1) / 2));
                Mat up = new Mat();
                Imgproc.pyrUp(down, up, g.size());
                Mat lap = new Mat();
                Core.subtract(g, up, lap);
                up.release();
                g.release();
                g = down;

                // energi lokal: |detail| (luma) dihaluskan sedikit supaya pilihan tidak berbintik
                Mat abs = new Mat();
                Core.absdiff(lap, new Scalar(0, 0, 0), abs);
                Mat e = new Mat();
                Imgproc.cvtColor(abs, e, Imgproc.COLOR_BGR2GRAY);
                abs.release();
                Imgproc.GaussianBlur(e, e, new Size(5, 5), 0);

                if (fused[k] == null) {
                    fused[k] = lap;
                    bestE[k] = e;
                    if (k == 0) idx0 = Mat.zeros(e.size(), CvType.CV_8U);
                } else {
                    Mat mask = new Mat();
                    Core.compare(e, bestE[k], mask, Core.CMP_GT);
                    lap.copyTo(fused[k], mask);
                    e.copyTo(bestE[k], mask);
                    if (k == 0) idx0.setTo(new Scalar(i), mask);
                    mask.release();
                    lap.release();
                    e.release();
                }
                if (k == 0) {
                    Mat sc = scan(bestE[0]);
                    l.heatmap(sc);
                    sc.release();
                }
            }
            if (topSum == null) topSum = g;
            else { Core.add(topSum, g, topSum); g.release(); }
        }
        for (Mat w : warps) if (w != null) w.release();
        for (Mat e : bestE) if (e != null) e.release();

        if (idx0 != null) {
            Imgproc.medianBlur(idx0, idx0, 5);
            finalHeat = heat(idx0, n);
            l.heatmap(finalHeat);
            idx0.release();
        }

        l.progress("Menyelesaikan…", 97);
        Core.multiply(topSum, new Scalar(1.0 / n, 1.0 / n, 1.0 / n), topSum);
        Mat cur = topSum;
        for (int k = levels - 1; k >= 0; k--) {
            Mat up = new Mat();
            Imgproc.pyrUp(cur, up, fused[k].size());
            cur.release();
            Core.add(up, fused[k], up);
            fused[k].release();
            cur = up;
        }
        Mat out = new Mat();
        cur.convertTo(out, CvType.CV_8UC3);   // convertTo memotong otomatis ke 0..255
        cur.release();
        return out;
    }
}
