package id.rafli.fokusstack;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Model AI tidak ikut di dalam APK (APK ratusan MB ditolak pemasang aplikasi di sebagian HP, mis. HyperOS).
 * Model diunduh sekali saat fitur Bokeh pertama kali dipakai, dicek SHA-256-nya, lalu disimpan di
 * penyimpanan internal aplikasi.
 */
public final class ModelStore {

    public static final class Model {
        public final String file, url, sha256, label;
        public final long size;

        Model(String file, String url, String sha256, long size, String label) {
            this.file = file; this.url = url; this.sha256 = sha256; this.size = size; this.label = label;
        }

        public int mb() { return (int) Math.round(size / 1048576.0); }
    }

    /** MiDaS v2.1 small (MIT) — bokeh pratinjau, video, dan foto mode cepat. */
    public static final Model MIDAS = new Model("midas_small.onnx",
            "https://github.com/isl-org/MiDaS/releases/download/v2_1/model-small.onnx",
            "2d8c6cb8f415229daf1eb041024208e2608c9f98e17c81cc7c6ecb449c56fd58", 66764249L,
            "model cepat (MiDaS)");

    /** Depth Anything 3 Base (Apache-2.0) — bokeh foto kualitas tinggi. */
    public static final Model DA3 = new Model("da3_base_fp32.onnx",
            "https://huggingface.co/Heliosoph/da3-base-onnx/resolve/main/model.onnx",
            "24e79a00effaa413b45c6ad2004b1161ed26b7018931a0e5f9c406b24b920402", 412925807L,
            "model kualitas tinggi (Depth Anything 3)");

    public interface Progress { void update(int pct); }

    private ModelStore() {}

    public static File file(Context c, Model m) { return new File(c.getFilesDir(), m.file); }

    /** Sudah ada dan ukurannya pas (isi sudah dicek SHA-256 saat diunduh). */
    public static boolean ready(Context c, Model m) {
        File f = file(c, m);
        return f.isFile() && f.length() == m.size;
    }

    /** Mengunduh model (memblokir; jangan dari thread UI). Melempar Exception bila gagal/rusak. */
    public static void download(Context c, Model m, Progress p) throws Exception {
        if (ready(c, m)) return;
        File tmp = new File(c.getFilesDir(), m.file + ".part");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        String url = m.url;
        HttpURLConnection con = null;
        for (int hop = 0; hop < 6; hop++) {     // ikuti pengalihan (GitHub/Hugging Face → CDN)
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(20000);
            con.setReadTimeout(30000);
            con.setRequestProperty("User-Agent", "FokusStack");
            int code = con.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = con.getHeaderField("Location");
                con.disconnect();
                if (loc == null) throw new IllegalStateException("pengalihan tanpa alamat");
                url = new URL(new URL(url), loc).toString();
                continue;
            }
            if (code != 200) { con.disconnect(); throw new IllegalStateException("server menjawab " + code); }
            break;
        }
        try (InputStream in = con.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            long got = 0;
            int last = -1, r;
            while ((r = in.read(buf)) > 0) {
                out.write(buf, 0, r);
                md.update(buf, 0, r);
                got += r;
                int pct = (int) (got * 100 / m.size);
                if (pct != last && p != null) { last = pct; p.update(Math.min(100, pct)); }
            }
        } finally {
            con.disconnect();
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b));
        if (tmp.length() != m.size || !hex.toString().equals(m.sha256)) {
            tmp.delete();
            throw new IllegalStateException("file model rusak (unduhan tidak lengkap), coba lagi");
        }
        File f = file(c, m);
        f.delete();
        if (!tmp.renameTo(f)) throw new IllegalStateException("model tidak bisa disimpan");
    }
}
