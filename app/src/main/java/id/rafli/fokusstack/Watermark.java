package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Watermark teks (nama + tanggal opsional), digambar untuk lebar acuan 1080 px lalu diskalakan. */
public final class Watermark {
    private Watermark() {}

    public static boolean on(Context c) { return Prefs.get(c, "wmOn", 0) == 1; }

    public static String text(Context c) {
        String s = Prefs.getS(c, "wmText");
        return s == null || s.trim().isEmpty() ? "Fokus Stack" : s.trim();
    }

    public static boolean withDate(Context c) { return Prefs.get(c, "wmDate", 1) == 1; }

    /** null kalau watermark mati. */
    public static Bitmap render(Context c) {
        if (!on(c)) return null;
        String main = text(c);
        String sub = withDate(c) ? new SimpleDateFormat("d MMM yyyy  HH:mm", new Locale("id", "ID")).format(new Date()) : null;
        Paint p1 = new Paint(Paint.ANTI_ALIAS_FLAG);
        p1.setColor(Color.WHITE);
        p1.setTextSize(38f);
        p1.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p1.setShadowLayer(4f, 0f, 1.5f, 0x99000000);
        Paint p2 = new Paint(p1);
        p2.setTextSize(25f);
        p2.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        p2.setColor(0xE6FFFFFF);
        float w = Math.max(p1.measureText(main), sub == null ? 0 : p2.measureText(sub));
        Paint.FontMetrics f1 = p1.getFontMetrics(), f2 = p2.getFontMetrics();
        float h1 = f1.descent - f1.ascent, h2 = sub == null ? 0 : f2.descent - f2.ascent + 2f;
        int pad = 8;
        Bitmap b = Bitmap.createBitmap((int) Math.ceil(w) + pad * 2, (int) Math.ceil(h1 + h2) + pad * 2,
                Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        float x = b.getWidth() - pad;
        p1.setTextAlign(Paint.Align.RIGHT);
        p2.setTextAlign(Paint.Align.RIGHT);
        cv.drawText(main, x, pad - f1.ascent, p1);
        if (sub != null) cv.drawText(sub, x, pad + h1 + 2f - f2.ascent, p2);
        return b;
    }
}
