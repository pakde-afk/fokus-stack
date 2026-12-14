package id.rafli.fokusstack;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;

/**
 * Stabilisasi video elektronik berbasis giroskop (EIS perangkat lunak).
 *
 * Orientasi HP dibaca dari sensor "game rotation vector" (gabungan giroskop + akselerometer).
 * Orientasi itu dihaluskan (goyangan tangan dibuang, gerakan sengaja tetap diikuti).
 * Untuk setiap frame dihitung matriks putar dari "kamera virtual yang halus" ke "kamera asli",
 * lalu shader membengkokkan gambar dengan matriks itu dan memotong sedikit tepinya.
 *
 * Koordinat kamera (mode potret, kamera belakang): x = kanan gambar, y = atas gambar, z = arah pandang.
 */
public class Stabilizer implements SensorEventListener {

    public static final int HORIZON_OFF = 0, HORIZON_45 = 1, HORIZON_360 = 2;

    private final SensorManager sm;
    private HandlerThread thread;
    private Sensor sensor;

    // pengaturan
    private volatile boolean enabled = false;
    private volatile float tau = 0.5f;          // detik; makin besar makin halus
    private volatile float crop = 0.85f;        // bagian gambar yang dipakai (sisanya cadangan gerak)
    private volatile int horizon = HORIZON_OFF;

    // keadaan (dijaga oleh lock)
    private final Object lock = new Object();
    private final float[] qRaw = {1, 0, 0, 0};   // w, x, y, z
    private final float[] qSmooth = {1, 0, 0, 0};
    private boolean have = false;
    private long lastTs = 0;
    private float liveRollDeg = 0f;

    // riwayat untuk mencocokkan waktu frame kamera
    private static final int N = 64;
    private final long[] histTs = new long[N];
    private final float[][] histRaw = new float[N][4];
    private int head = 0, count = 0;

    public Stabilizer(SensorManager sm) { this.sm = sm; }

    public boolean available() {
        return sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null
                || sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null;
    }

    public void configure(boolean on, float tauSec, float cropScale, int horizonMode) {
        enabled = on;
        tau = tauSec;
        horizon = horizonMode;
        float c = cropScale;
        if (horizonMode == HORIZON_360) c = Math.min(c, 0.5f);
        else if (horizonMode == HORIZON_45) c = Math.min(c, 0.8f);
        crop = c;
    }

    public boolean isEnabled() { return enabled || horizon != HORIZON_OFF; }
    public float getCrop() { return isEnabled() ? crop : 1f; }
    public float getLiveRollDeg() { return liveRollDeg; }

    public void start() {
        if (thread != null) return;
        sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (sensor == null) sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (sensor == null) return;
        thread = new HandlerThread("stabil");
        thread.start();
        synchronized (lock) { have = false; count = 0; }
        sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_FASTEST, new Handler(thread.getLooper()));
    }

    public void stop() {
        sm.unregisterListener(this);
        if (thread != null) { thread.quitSafely(); thread = null; }
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float[] q = new float[4];
        SensorManager.getQuaternionFromVector(q, e.values);
        synchronized (lock) {
            // jaga agar tanda kuaternion konsisten (q dan -q sama)
            if (have && dot(q, qRaw) < 0) for (int i = 0; i < 4; i++) q[i] = -q[i];
            System.arraycopy(q, 0, qRaw, 0, 4);
            if (!have) {
                System.arraycopy(q, 0, qSmooth, 0, 4);
                have = true;
            } else {
                float dt = Math.max(0f, Math.min(0.1f, (e.timestamp - lastTs) / 1e9f));
                float a = 1f - (float) Math.exp(-dt / Math.max(0.02f, tau));
                slerp(qSmooth, qRaw, a, qSmooth);
            }
            lastTs = e.timestamp;
            histTs[head] = e.timestamp;
            System.arraycopy(q, 0, histRaw[head], 0, 4);
            head = (head + 1) % N;
            count = Math.min(N, count + 1);
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int a) {}

    /**
     * Matriks 3x3 (kolom-utama, untuk glUniformMatrix3fv) yang memetakan arah sinar di kamera virtual
     * ke arah sinar di kamera asli. halfX/halfY = tan(setengah sudut pandang) potret.
     * frameTsBoot = waktu frame dalam basis elapsedRealtimeNanos (0 = pakai sampel terbaru).
     */
    public float[] warp(long frameTsBoot, float halfX, float halfY) {
        float[] id = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        if (!isEnabled()) return id;
        float[] raw = new float[4], sm4 = new float[4];
        synchronized (lock) {
            if (!have) return id;
            pickRaw(frameTsBoot, raw);
            System.arraycopy(qSmooth, 0, sm4, 0, 4);
        }
        if (!enabled) System.arraycopy(raw, 0, sm4, 0, 4);   // hanya horizon lock

        float[] W = null;
        for (int iter = 0; iter < 10; iter++) {
            float[] virt = applyHorizon(sm4);
            W = camWarp(raw, virt);
            if (cornersInside(W, halfX, halfY)) break;
            // tepi gambar akan terlihat: dekatkan orientasi halus ke orientasi asli
            slerp(sm4, raw, 0.3f, sm4);
            if (iter == 9) W = camWarp(raw, applyHorizon(raw));
        }
        if (enabled) synchronized (lock) { System.arraycopy(sm4, 0, qSmooth, 0, 4); }
        return toColumnMajor(W);
    }

    // ---------------------------------------------------------------- matematika

    private void pickRaw(long ts, float[] out) {
        if (ts <= 0 || count == 0) { System.arraycopy(qRaw, 0, out, 0, 4); return; }
        long best = Long.MAX_VALUE;
        int bi = -1;
        for (int k = 0; k < count; k++) {
            int i = (head - 1 - k + N) % N;
            long d = Math.abs(histTs[i] - ts);
            if (d < best) { best = d; bi = i; }
        }
        if (bi < 0 || best > 50_000_000L) System.arraycopy(qRaw, 0, out, 0, 4);
        else System.arraycopy(histRaw[bi], 0, out, 0, 4);
    }

    /** Putar kamera virtual pada sumbu pandangnya supaya cakrawala lurus. */
    private float[] applyHorizon(float[] q) {
        int h = horizon;
        float roll = rollOf(q);
        liveRollDeg = (float) Math.toDegrees(roll);
        if (h == HORIZON_OFF) return q.clone();
        double target = 0;
        if (h == HORIZON_45) target = Math.round(roll / (Math.PI / 2)) * (Math.PI / 2);
        // HP mendatar (kamera menghadap ke bawah/atas): cakrawala tak terdefinisi, lemahkan koreksi
        float[] R = rot(q);
        double flat = Math.sqrt(R[6] * R[6] + R[7] * R[7]);
        double w = Math.max(0, Math.min(1, (flat - 0.25) / 0.25));
        double corr = (roll - target) * w * w * (3 - 2 * w);
        // coba dua arah, pilih yang benar-benar meluruskan
        float[] a = mul(q, axisZ((float) corr)), b = mul(q, axisZ((float) -corr));
        double ra = Math.abs(wrap(rollOf(a) - roll + corr)), rb = Math.abs(wrap(rollOf(b) - roll + corr));
        return ra <= rb ? a : b;
    }

    private static double wrap(double a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }

    /** Kemiringan HP (rad) dari arah gravitasi di koordinat perangkat. 0 = tegak potret. */
    private static float rollOf(float[] q) {
        float[] R = rot(q);
        // arah atas dunia (0,0,1) dinyatakan di koordinat perangkat = baris ke-3 R
        float gx = R[6], gy = R[7];
        return (float) Math.atan2(gx, gy);
    }

    private static float[] axisZ(float ang) {
        return new float[]{(float) Math.cos(ang / 2), 0, 0, (float) Math.sin(ang / 2)};
    }

    /** W = F · Rraw^T · Rvirt · F, F = diag(1,1,-1): dari perangkat ke kamera belakang. */
    private static float[] camWarp(float[] raw, float[] virt) {
        float[] Rr = rot(raw), Rv = rot(virt);
        float[] M = new float[9];
        for (int i = 0; i < 3; i++)
            for (int j = 0; j < 3; j++) {
                float s = 0;
                for (int k = 0; k < 3; k++) s += Rr[k * 3 + i] * Rv[k * 3 + j];
                M[i * 3 + j] = s;
            }
        float[] F = {1, 1, -1};
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) M[i * 3 + j] *= F[i] * F[j];
        return M;
    }

    private boolean cornersInside(float[] W, float hx, float hy) {
        float c = crop;
        float[][] pts = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}, {0, 1}, {0, -1}, {1, 0}, {-1, 0}};
        for (float[] p : pts) {
            float x = p[0] * hx * c, y = p[1] * hy * c, z = 1;
            float rx = W[0] * x + W[1] * y + W[2] * z;
            float ry = W[3] * x + W[4] * y + W[5] * z;
            float rz = W[6] * x + W[7] * y + W[8] * z;
            if (rz < 0.2f) return false;
            if (Math.abs(rx / rz) > hx * 1.001f || Math.abs(ry / rz) > hy * 1.001f) return false;
        }
        return true;
    }

    private static float[] toColumnMajor(float[] m) {
        return new float[]{m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]};
    }

    /** Matriks rotasi baris-utama dari kuaternion (w,x,y,z): v_dunia = R · v_perangkat. */
    private static float[] rot(float[] q) {
        float w = q[0], x = q[1], y = q[2], z = q[3];
        return new float[]{
                1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w),
                2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w),
                2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)};
    }

    private static float[] mul(float[] a, float[] b) {
        return new float[]{
                a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
                a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
                a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
                a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0]};
    }

    private static float dot(float[] a, float[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]; }

    private static void slerp(float[] a, float[] b, float t, float[] out) {
        float d = dot(a, b);
        float[] bb = b.clone();
        if (d < 0) { d = -d; for (int i = 0; i < 4; i++) bb[i] = -bb[i]; }
        float s0, s1;
        if (d > 0.9995f) { s0 = 1 - t; s1 = t; }
        else {
            double th = Math.acos(d), sn = Math.sin(th);
            s0 = (float) (Math.sin((1 - t) * th) / sn);
            s1 = (float) (Math.sin(t * th) / sn);
        }
        float[] r = new float[4];
        float n = 0;
        for (int i = 0; i < 4; i++) { r[i] = s0 * a[i] + s1 * bb[i]; n += r[i] * r[i]; }
        n = (float) Math.sqrt(n);
        for (int i = 0; i < 4; i++) out[i] = r[i] / n;
    }
}
