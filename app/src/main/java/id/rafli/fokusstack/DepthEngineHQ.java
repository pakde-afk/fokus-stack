package id.rafli.fokusstack;

import android.content.Context;
import android.util.Log;

import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * Kedalaman kualitas tinggi untuk foto: Depth Anything 3 Base (Apache-2.0, ByteDance Seed;
 * ekspor ONNX Heliosoph/da3-base-onnx), dijalankan dengan ONNX Runtime.
 * Hasil: peta 0..1 ukuran 504x504, 1 = paling dekat (sama seperti DepthEngine).
 */
public final class DepthEngineHQ {
    private static final String TAG = "DepthEngineHQ";
    private static final String ASSET = "da3_base_fp32.onnx";
    private static final int IN = 504;
    private static final float[] MEAN = {0.485f, 0.456f, 0.406f}, STD = {0.229f, 0.224f, 0.225f};
    private static DepthEngineHQ inst;

    private final OrtEnvironment env;
    private final OrtSession sess;

    private DepthEngineHQ(OrtEnvironment e, OrtSession s) { env = e; sess = s; }

    /** Memuat model (sekali; pertama kali menyalin Â±200 MB). Jangan dari thread UI. */
    public static synchronized DepthEngineHQ get(Context c) throws Exception {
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
                byte[] buf = new byte[1 << 20];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
            if (!tmp.renameTo(f)) throw new IllegalStateException("model HQ tidak bisa disalin");
        }
        long t0 = System.currentTimeMillis();
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        int th = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()));
        // CPU biasa (MLAS) paling cepat di HP ini; XNNPACK diuji malah 3x lebih lambat
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        o.setIntraOpNumThreads(th);
        OrtSession s = env.createSession(f.getAbsolutePath(), o);
        Log.i(TAG, "model dimuat " + (System.currentTimeMillis() - t0) + " ms");
        inst = new DepthEngineHQ(env, s);
        return inst;
    }

    /** @param img BGR (CV_8UC3). @return CV_32F 504x504, 0..1 (1 = dekat). Pemanggil wajib release(). */
    public synchronized Mat infer(Mat img) throws Exception {
        long t0 = System.currentTimeMillis();
        Mat rgb = new Mat();
        Imgproc.resize(img, rgb, new Size(IN, IN), 0, 0, Imgproc.INTER_AREA);
        Imgproc.cvtColor(rgb, rgb, img.channels() == 1 ? Imgproc.COLOR_GRAY2RGB : Imgproc.COLOR_BGR2RGB);
        byte[] px = new byte[IN * IN * 3];
        rgb.get(0, 0, px);
        rgb.release();
        float[] chw = new float[3 * IN * IN];
        int plane = IN * IN;
        for (int i = 0; i < plane; i++)
            for (int c = 0; c < 3; c++)
                chw[c * plane + i] = ((px[i * 3 + c] & 255) / 255f - MEAN[c]) / STD[c];
        float[] depth;
        try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), new long[]{1, 3, IN, IN})) {
            Map<String, OnnxTensor> in = Collections.singletonMap(sess.getInputNames().iterator().next(), t);
            try (OrtSession.Result r = sess.run(in, Collections.singleton("depth"))) {
                OnnxTensor out = (OnnxTensor) r.get(0);
                FloatBuffer fb = out.getFloatBuffer();
                depth = new float[fb.remaining()];
                fb.get(depth);
            }
        }
        // model memberi jarak (besar = jauh) -> ubah ke kebalikan jarak (dekat = besar), lalu 0..1
        for (int i = 0; i < depth.length; i++) depth[i] = 1f / Math.max(1e-4f, depth[i]);
        // rentang 1%..99% supaya titik ekstrem (noise) tidak memampatkan peta
        float[] s = new float[depth.length / 16];
        for (int i = 0; i < s.length; i++) s[i] = depth[i * 16];
        java.util.Arrays.sort(s);
        float lo = s[s.length / 100], hi = s[s.length - 1 - s.length / 100];
        float span = Math.max(1e-6f, hi - lo);
        for (int i = 0; i < depth.length; i++) depth[i] = Math.max(0f, Math.min(1f, (depth[i] - lo) / span));
        Mat res = new Mat(IN, IN, CvType.CV_32F);
        res.put(0, 0, depth);
        Log.i(TAG, "kedalaman HQ " + (System.currentTimeMillis() - t0) + " ms");
        return res;
    }
}
