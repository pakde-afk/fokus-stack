package id.rafli.fokusstack;

import android.content.Context;
import android.util.Log;

import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.dnn.Dnn;
import org.opencv.dnn.Net;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Perkiraan kedalaman dari satu gambar dengan model MiDaS v2.1 small (MIT, isl-org/MiDaS),
 * dijalankan lewat OpenCV DNN. Hasil: peta 0..1, 1 = paling dekat.
 */
public final class DepthEngine {
    private static final String TAG = "DepthEngine";
    private static final String ASSET = "midas_small.onnx";
    private static final int IN = 256;
    private static DepthEngine inst;

    private final Net net;

    private DepthEngine(Net n) { net = n; }

    /** Memuat model (sekali, ±0.5 dtk). Jangan dipanggil dari thread UI. */
    public static synchronized DepthEngine get(Context c) throws Exception {
        if (inst != null) return inst;
        File f = new File(c.getFilesDir(), ASSET);
        long assetLen;
        try (android.content.res.AssetFileDescriptor afd = c.getAssets().openFd(ASSET)) {
            assetLen = afd.getLength();
        } catch (Exception e) {
            assetLen = -1;
        }
        if (!f.exists() || (assetLen > 0 && f.length() != assetLen)) {
            File tmp = new File(c.getFilesDir(), ASSET + ".tmp");
            try (InputStream in = c.getAssets().open(ASSET); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[1 << 16];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
            if (!tmp.renameTo(f)) throw new IllegalStateException("model tidak bisa disalin");
        }
        long t0 = System.currentTimeMillis();
        Net n = Dnn.readNetFromONNX(f.getAbsolutePath());
        n.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);
        n.setPreferableTarget(Dnn.DNN_TARGET_CPU);
        Log.i(TAG, "model dimuat " + (System.currentTimeMillis() - t0) + " ms");
        inst = new DepthEngine(n);
        return inst;
    }

    /**
     * @param img gambar BGR (CV_8UC3) atau abu-abu (CV_8UC1), ukuran bebas
     * @return CV_32F ukuran IN x IN, 0..1 (1 = dekat). Pemanggil wajib release().
     */
    public synchronized Mat infer(Mat img) {
        Mat bgr = img;
        if (img.channels() == 1) { bgr = new Mat(); Imgproc.cvtColor(img, bgr, Imgproc.COLOR_GRAY2BGR); }
        // normalisasi ImageNet (std rata-rata 0.226), urutan RGB
        Mat blob = Dnn.blobFromImage(bgr, 1.0 / (255.0 * 0.226), new Size(IN, IN),
                new Scalar(123.7, 116.3, 103.5), true, false);
        if (bgr != img) bgr.release();
        net.setInput(blob);
        Mat out = net.forward();
        blob.release();
        Mat d = out.reshape(1, IN);   // 1x256x256 -> 256x256
        Mat res = new Mat();
        d.convertTo(res, CvType.CV_32F);
        out.release();
        Core.MinMaxLocResult mm = Core.minMaxLoc(res);
        double span = Math.max(1e-6, mm.maxVal - mm.minVal);
        Core.subtract(res, new Scalar(mm.minVal), res);
        Core.multiply(res, new Scalar(1.0 / span), res);
        return res;
    }

    /** Nilai kedalaman di titik (u,v 0..1), median kotak kecil agar stabil. */
    public static float sample(Mat depth, float u, float v) {
        int w = depth.cols(), h = depth.rows();
        int cx = Math.max(0, Math.min(w - 1, Math.round(u * (w - 1)))), cy = Math.max(0, Math.min(h - 1, Math.round(v * (h - 1))));
        int r = Math.max(2, w / 40);
        float[] vals = new float[(2 * r + 1) * (2 * r + 1)];
        int n = 0;
        float[] px = new float[1];
        for (int y = cy - r; y <= cy + r; y++)
            for (int x = cx - r; x <= cx + r; x++) {
                if (x < 0 || y < 0 || x >= w || y >= h) continue;
                depth.get(y, x, px);
                vals[n++] = px[0];
            }
        java.util.Arrays.sort(vals, 0, n);
        return n == 0 ? 0.5f : vals[n / 2];
    }
}
