package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/** Meter level suara: batang dBFS (-60..0) dengan penanda puncak dan peringatan "terlalu keras". */
public class LevelMeter extends View {
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), bar = new Paint(Paint.ANTI_ALIAS_FLAG),
            peak = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float level = 0f, peakLv = 0f;     // 0..1 (= -60..0 dBFS)
    private float db = -90f;
    private long peakMs = 0, clipMs = 0;

    public LevelMeter(Context c, AttributeSet a) {
        super(c, a);
        bg.setColor(0x99000000);
        peak.setColor(Color.WHITE);
        txt.setColor(Color.WHITE);
        txt.setTextSize(getResources().getDisplayMetrics().scaledDensity * 10f);
        txt.setTypeface(android.graphics.Typeface.MONOSPACE);
    }

    /** amp = MediaRecorder.getMaxAmplitude() (0..32767). */
    public void setAmplitude(int amp) {
        db = amp <= 0 ? -90f : (float) (20 * Math.log10(amp / 32767.0));
        float target = Math.max(0f, Math.min(1f, (db + 60f) / 60f));
        level = target > level ? target : level * 0.75f + target * 0.25f;   // naik cepat, turun pelan
        long now = SystemClock.uptimeMillis();
        if (level >= peakLv || now - peakMs > 1200) { peakLv = level; peakMs = now; }
        if (db > -1f) clipMs = now;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), rad = h / 2f;
        r.set(0, 0, w, h);
        c.drawRoundRect(r, rad, rad, bg);
        float label = txt.measureText("MIC ") + rad;
        float x0 = label, x1 = w - rad * 0.8f, bw = x1 - x0;
        c.drawText("MIC", rad * 0.7f, h / 2f + txt.getTextSize() * 0.35f, txt);
        boolean clip = SystemClock.uptimeMillis() - clipMs < 1000;
        bar.setColor(clip ? 0xFFFF4D4D : level > 0.85f ? 0xFFFFC94D : 0xFF4DDC7A);
        r.set(x0, h * 0.3f, x0 + bw * level, h * 0.7f);
        c.drawRoundRect(r, h * 0.2f, h * 0.2f, bar);
        float px = x0 + bw * peakLv;
        c.drawRect(px - 1.5f, h * 0.22f, px + 1.5f, h * 0.78f, peak);
    }
}
