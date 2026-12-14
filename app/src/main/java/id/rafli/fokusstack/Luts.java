package id.rafli.fokusstack;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Tabel warna 3D (LUT): preset bawaan buatan sendiri + file .cube yang diimpor pengguna. */
public final class Luts {
    private Luts() {}

    public static final int SIZE = 33;

    /** LUT siap diunggah ke GPU: tekstur RGB (n*n) x n, sumbu x = b*n + r, sumbu y = g. */
    public static class Lut {
        public final String name;
        public final int n;
        public final ByteBuffer rgb;
        Lut(String name, int n, ByteBuffer rgb) { this.name = name; this.n = n; this.rgb = rgb; }
    }

    public static final String[] PRESETS = {"Normal", "Sinematik (teal & oranye)", "Film hangat", "Sejuk",
            "Pudar vintage", "Hitam putih", "Kontras tinggi", "Hidup (vivid)", "Senja keemasan"};

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "luts");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Nama semua pilihan warna: preset lalu LUT impor. */
    public static List<String> names(Context c) {
        List<String> l = new ArrayList<>(Arrays.asList(PRESETS));
        File[] fs = dir(c).listFiles((d, n) -> n.toLowerCase(Locale.US).endsWith(".cube"));
        if (fs != null) {
            Arrays.sort(fs);
            for (File f : fs) l.add("LUT: " + f.getName().replaceAll("(?i)\\.cube$", ""));
        }
        return l;
    }

    /** null = Normal (tanpa LUT). */
    public static Lut load(Context c, int index) throws IOException {
        if (index <= 0) return null;
        if (index < PRESETS.length) return preset(index);
        File[] fs = dir(c).listFiles((d, n) -> n.toLowerCase(Locale.US).endsWith(".cube"));
        if (fs == null) return null;
        Arrays.sort(fs);
        int k = index - PRESETS.length;
        if (k >= fs.length) return null;
        try (InputStream in = new FileInputStream(fs[k])) { return parseCube(fs[k].getName(), in); }
    }

    // ---------------------------------------------------------------- penyesuaian (kurva, saturasi, suhu)

    /** Kurva nada 5 titik (x = 0, .25, .5, .75, 1) + saturasi & suhu warna (-100..100). */
    public static class Adjust {
        public final float[] curve = {0f, 0.25f, 0.5f, 0.75f, 1f};
        public int sat = 0, temp = 0;

        public boolean isIdentity() {
            for (int i = 0; i < 5; i++) if (Math.abs(curve[i] - i / 4f) > 0.004f) return false;
            return sat == 0 && temp == 0;
        }

        public static Adjust load(Context c) {
            Adjust a = new Adjust();
            for (int i = 0; i < 5; i++) a.curve[i] = Prefs.get(c, "cv" + i, i * 250) / 1000f;
            a.sat = Prefs.get(c, "adjSat", 0);
            a.temp = Prefs.get(c, "adjTemp", 0);
            return a;
        }

        public void save(Context c) {
            for (int i = 0; i < 5; i++) Prefs.set(c, "cv" + i, Math.round(curve[i] * 1000));
            Prefs.set(c, "adjSat", sat);
            Prefs.set(c, "adjTemp", temp);
        }

        public void reset() {
            for (int i = 0; i < 5; i++) curve[i] = i / 4f;
            sat = 0;
            temp = 0;
        }

        /** Tabel kurva 256 langkah (spline monoton, tidak pernah "berbalik"). */
        public float[] table() {
            float[] t = new float[256];
            int n = 5;
            float[] x = {0f, 0.25f, 0.5f, 0.75f, 1f}, y = curve.clone();
            float[] d = new float[n - 1], m = new float[n];
            for (int i = 0; i < n - 1; i++) d[i] = (y[i + 1] - y[i]) / (x[i + 1] - x[i]);
            m[0] = d[0];
            m[n - 1] = d[n - 2];
            for (int i = 1; i < n - 1; i++) m[i] = d[i - 1] * d[i] <= 0 ? 0 : (d[i - 1] + d[i]) / 2f;
            for (int i = 0; i < n - 1; i++) {
                if (d[i] == 0) { m[i] = 0; m[i + 1] = 0; continue; }
                float a = m[i] / d[i], b = m[i + 1] / d[i], s = a * a + b * b;
                if (s > 9) { float k = 3f / (float) Math.sqrt(s); m[i] = k * a * d[i]; m[i + 1] = k * b * d[i]; }
            }
            for (int k = 0; k < 256; k++) {
                float v = k / 255f;
                int i = Math.min(n - 2, (int) (v / 0.25f));
                float hseg = x[i + 1] - x[i], tt = (v - x[i]) / hseg;
                float t2 = tt * tt, t3 = t2 * tt;
                t[k] = clamp((2 * t3 - 3 * t2 + 1) * y[i] + (t3 - 2 * t2 + tt) * hseg * m[i]
                        + (-2 * t3 + 3 * t2) * y[i + 1] + (t3 - t2) * hseg * m[i + 1]);
            }
            return t;
        }
    }

    /**
     * LUT akhir = penyesuaian( campur(asli, LUT-dasar, kekuatan) ). null kalau hasilnya sama dengan aslinya.
     */
    public static Lut build(Context c, int index, float mix, Adjust a) throws IOException {
        Lut base = load(c, index);
        boolean adj = a != null && !a.isIdentity();
        if (base == null && !adj) return null;
        int n = base != null ? base.n : SIZE;
        float[] tab = adj ? a.table() : null;
        float sat = adj ? 1f + a.sat / 100f : 1f;
        float tw = adj ? a.temp / 100f * 0.12f : 0f;
        ByteBuffer out = ByteBuffer.allocateDirect(n * n * n * 3).order(ByteOrder.nativeOrder());
        float[] o = new float[3];
        for (int g = 0; g < n; g++)
            for (int b = 0; b < n; b++)
                for (int r = 0; r < n; r++) {
                    float fr = r / (n - 1f), fg = g / (n - 1f), fb = b / (n - 1f);
                    if (base != null) {
                        int s = ((g * n + b) * n + r) * 3;
                        float lr = (base.rgb.get(s) & 255) / 255f, lg = (base.rgb.get(s + 1) & 255) / 255f,
                                lb = (base.rgb.get(s + 2) & 255) / 255f;
                        fr += (lr - fr) * mix; fg += (lg - fg) * mix; fb += (lb - fb) * mix;
                    }
                    if (adj) {
                        fr = tab[Math.round(clamp(fr) * 255)];
                        fg = tab[Math.round(clamp(fg) * 255)];
                        fb = tab[Math.round(clamp(fb) * 255)];
                        float[] s2 = sat(fr, fg, fb, sat);
                        fr = s2[0] + tw; fg = s2[1] + tw * 0.15f; fb = s2[2] - tw;
                    }
                    o[0] = fr; o[1] = fg; o[2] = fb;
                    for (int i = 0; i < 3; i++) out.put((byte) Math.round(clamp(o[i]) * 255f));
                }
        out.rewind();
        return new Lut(base != null ? base.name : "Penyesuaian", n, out);
    }

    // ---------------------------------------------------------------- .cube

    public static Lut parseCube(String name, InputStream in) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(in));
        int n = 0;
        float[] lo = {0, 0, 0}, hi = {1, 1, 1};
        float[] data = null;
        int idx = 0;
        String line;
        while ((line = br.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] p = line.split("\\s+");
            String k = p[0].toUpperCase(Locale.US);
            if (k.equals("LUT_3D_SIZE")) {
                n = Integer.parseInt(p[1]);
                if (n < 2 || n > 128) throw new IOException("ukuran LUT tidak wajar: " + n);
                data = new float[n * n * n * 3];
            } else if (k.equals("DOMAIN_MIN") && p.length >= 4) {
                for (int i = 0; i < 3; i++) lo[i] = Float.parseFloat(p[i + 1]);
            } else if (k.equals("DOMAIN_MAX") && p.length >= 4) {
                for (int i = 0; i < 3; i++) hi[i] = Float.parseFloat(p[i + 1]);
            } else if (k.equals("TITLE") || k.equals("LUT_1D_SIZE") || Character.isLetter(k.charAt(0))) {
                if (k.equals("LUT_1D_SIZE")) throw new IOException("LUT 1D tidak didukung, pakai LUT 3D");
            } else if (data != null && p.length >= 3) {
                if (idx >= data.length) break;
                for (int i = 0; i < 3; i++) {
                    float v = Float.parseFloat(p[i]);
                    data[idx++] = (v - lo[i]) / Math.max(1e-6f, hi[i] - lo[i]);
                }
            }
        }
        if (data == null || idx < data.length) throw new IOException("bukan file LUT 3D .cube yang lengkap");
        // .cube: r berubah paling cepat, lalu g, lalu b
        ByteBuffer bb = ByteBuffer.allocateDirect(n * n * n * 3).order(ByteOrder.nativeOrder());
        for (int g = 0; g < n; g++)
            for (int b = 0; b < n; b++)
                for (int r = 0; r < n; r++) {
                    int s = ((b * n + g) * n + r) * 3;
                    for (int i = 0; i < 3; i++) bb.put((byte) Math.round(clamp(data[s + i]) * 255f));
                }
        bb.rewind();
        return new Lut(name, n, bb);
    }

    // ---------------------------------------------------------------- preset

    private static Lut preset(int id) {
        int n = SIZE;
        ByteBuffer bb = ByteBuffer.allocateDirect(n * n * n * 3).order(ByteOrder.nativeOrder());
        float[] o = new float[3];
        for (int g = 0; g < n; g++)
            for (int b = 0; b < n; b++)
                for (int r = 0; r < n; r++) {
                    grade(id, r / (n - 1f), g / (n - 1f), b / (n - 1f), o);
                    for (int i = 0; i < 3; i++) bb.put((byte) Math.round(clamp(o[i]) * 255f));
                }
        bb.rewind();
        return new Lut(PRESETS[id], n, bb);
    }

    private static void grade(int id, float r, float g, float b, float[] o) {
        float l = 0.2126f * r + 0.7152f * g + 0.0722f * b;
        switch (id) {
            case 1: { // teal & oranye: bayangan kebiruan, kulit/terang keoranyean
                float sh = 1 - smooth(0.0f, 0.55f, l), hl = smooth(0.35f, 1f, l);
                r += 0.10f * hl - 0.06f * sh; g += 0.02f * hl + 0.03f * sh; b += -0.08f * hl + 0.09f * sh;
                float[] c = sat(r, g, b, 1.12f); r = c[0]; g = c[1]; b = c[2];
                r = sCurve(r, 0.18f); g = sCurve(g, 0.18f); b = sCurve(b, 0.18f);
                break;
            }
            case 2: { // film hangat
                r = r * 1.06f + 0.02f; g = g * 1.01f + 0.01f; b = b * 0.90f;
                r = lift(sCurve(r, 0.12f), 0.04f); g = lift(sCurve(g, 0.12f), 0.035f); b = lift(sCurve(b, 0.12f), 0.05f);
                break;
            }
            case 3: { // sejuk
                r *= 0.92f; g *= 0.99f; b = b * 1.06f + 0.02f;
                float[] c = sat(r, g, b, 0.92f); r = c[0]; g = c[1]; b = c[2];
                break;
            }
            case 4: { // pudar vintage
                float[] c = sat(r, g, b, 0.72f); r = c[0]; g = c[1]; b = c[2];
                r = lift(r * 0.92f, 0.10f) + 0.02f; g = lift(g * 0.90f, 0.09f); b = lift(b * 0.85f, 0.12f);
                break;
            }
            case 5: { // hitam putih
                float v = sCurve(l, 0.22f);
                r = g = b = v;
                break;
            }
            case 6: { // kontras tinggi
                r = sCurve(r, 0.35f); g = sCurve(g, 0.35f); b = sCurve(b, 0.35f);
                break;
            }
            case 7: { // hidup
                float[] c = sat(r, g, b, 1.35f); r = sCurve(c[0], 0.12f); g = sCurve(c[1], 0.12f); b = sCurve(c[2], 0.12f);
                break;
            }
            case 8: { // senja keemasan
                r = r * 1.10f + 0.03f; g = g * 1.02f + 0.015f; b = b * 0.82f;
                float[] c = sat(r, g, b, 1.1f); r = sCurve(c[0], 0.1f); g = sCurve(c[1], 0.1f); b = lift(c[2], 0.03f);
                break;
            }
        }
        o[0] = r; o[1] = g; o[2] = b;
    }

    private static float[] sat(float r, float g, float b, float s) {
        float l = 0.2126f * r + 0.7152f * g + 0.0722f * b;
        return new float[]{l + (r - l) * s, l + (g - l) * s, l + (b - l) * s};
    }

    private static float sCurve(float x, float k) {
        x = clamp(x);
        float s = x * x * (3 - 2 * x);
        return x + (s - x) * k * 2f;
    }

    private static float lift(float x, float a) { return a + clamp(x) * (1 - a); }

    private static float smooth(float e0, float e1, float x) {
        float t = clamp((x - e0) / (e1 - e0));
        return t * t * (3 - 2 * t);
    }

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
}
