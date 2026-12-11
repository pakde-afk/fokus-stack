package id.rafli.fokusstack;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class Util {
    private Util() {}

    public static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    /** Simpan JPEG ke Galeri, folder Pictures/FokusStack. */
    public static Uri saveJpeg(Context c, byte[] bytes, String name) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/FokusStack");
        v.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = c.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("Galeri menolak file baru");
        try (OutputStream os = c.getContentResolver().openOutputStream(uri)) {
            if (os == null) throw new IOException("Tidak bisa menulis ke Galeri");
            os.write(bytes);
        }
        v.clear();
        v.put(MediaStore.Images.Media.IS_PENDING, 0);
        c.getContentResolver().update(uri, v, null, null);
        return uri;
    }

    public static void deleteDir(String path) {
        if (path == null) return;
        File d = new File(path);
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
            f.delete();
        //noinspection ResultOfMethodCallIgnored
        d.delete();
    }

    public static String distance(float diopter) {
        if (diopter <= 0.001f) return "∞";
        float cm = 100f / diopter;
        if (cm >= 100f) return String.format(Locale.US, "%.1f m", cm / 100f);
        return String.format(Locale.US, "%.1f cm", cm);
    }

    public static String shutter(Long ns) {
        if (ns == null || ns <= 0) return "-";
        double s = ns / 1e9;
        if (s >= 0.5) return String.format(Locale.US, "%.1fs", s);
        return "1/" + Math.round(1.0 / s);
    }
}
