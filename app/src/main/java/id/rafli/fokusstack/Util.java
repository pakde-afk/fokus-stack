package id.rafli.fokusstack;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class Util {
    private Util() {}

    public static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    /** Simpan gambar ke Galeri, di Pictures/FokusStack (atau subfolder di dalamnya). */
    public static Uri saveImage(Context c, byte[] bytes, String name, String mime, String sub) throws IOException {
        if (android.os.Build.VERSION.SDK_INT < 29) return saveImageLegacy(c, bytes, name, mime, sub);
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Images.Media.MIME_TYPE, mime);
        String rel = Environment.DIRECTORY_PICTURES + "/FokusStack" + (sub == null ? "" : "/" + sub);
        v.put(MediaStore.Images.Media.RELATIVE_PATH, rel);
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

    /** Android 8–9: tulis langsung ke folder Pictures lalu daftarkan ke Galeri. */
    @SuppressWarnings("deprecation")
    private static Uri saveImageLegacy(Context c, byte[] bytes, String name, String mime, String sub) throws IOException {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "FokusStack" + (sub == null ? "" : "/" + sub));
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Folder Galeri tidak bisa dibuat (izin penyimpanan?)");
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(bytes); }
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DATA, f.getAbsolutePath());
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Images.Media.MIME_TYPE, mime);
        Uri uri = c.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("Galeri menolak file baru");
        return uri;
    }

    public static Uri saveJpeg(Context c, byte[] bytes, String name) throws IOException {
        return saveImage(c, bytes, name, "image/jpeg", null);
    }

    public static byte[] readFile(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        try (FileInputStream in = new FileInputStream(f)) {
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r < 0) break;
                off += r;
            }
        }
        return b;
    }

    /** Salin foto bracket ke Galeri dengan tag orientasi EXIF yang benar. */
    public static void exportFrame(Context c, File src, int rotation, String name, String sub) throws IOException {
        File tmp = new File(c.getCacheDir(), "exp_" + System.nanoTime() + ".jpg");
        try {
            try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[1 << 16];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
            int tag = ExifInterface.ORIENTATION_NORMAL;
            if (rotation == 90) tag = ExifInterface.ORIENTATION_ROTATE_90;
            else if (rotation == 180) tag = ExifInterface.ORIENTATION_ROTATE_180;
            else if (rotation == 270) tag = ExifInterface.ORIENTATION_ROTATE_270;
            try {
                ExifInterface ex = new ExifInterface(tmp.getAbsolutePath());
                ex.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(tag));
                ex.saveAttributes();
            } catch (Throwable ignored) {}
            saveImage(c, readFile(tmp), name, "image/jpeg", sub);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    /** Salin gambar dari Galeri (Uri) ke file lokal. */
    public static void copyUri(Context c, Uri uri, File dst) throws IOException {
        try (InputStream in = c.getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(dst)) {
            if (in == null) throw new IOException("Gambar tidak bisa dibuka");
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
    }

    public static String displayName(Context c, Uri uri) {
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                String s = cur.getString(0);
                if (s != null) return s;
            }
        } catch (Throwable ignored) {}
        return uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment();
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

    /** Jarak dalam milimeter (tak hingga = -1). */
    public static float mm(float diopter) {
        return diopter <= 0.001f ? -1f : 1000f / diopter;
    }

    public static String shutter(Long ns) {
        if (ns == null || ns <= 0) return "-";
        double s = ns / 1e9;
        if (s >= 0.5) return String.format(Locale.US, "%.1fs", s);
        return "1/" + Math.round(1.0 / s);
    }
}
