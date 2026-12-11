package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

/** Lapisan di atas pratinjau: garis grid, waterpas (tiltmeter), kotak fokus, dan hitung mundur timer. */
public class OverlayView extends View {
    private boolean grid = false, level = false;
    private float ax, ay, az;
    private float retX = -1, retY = -1;
    private int retColor = Color.WHITE;
    private String countdown = null;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lvl = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ret = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;

    public OverlayView(Context c) { this(c, null); }

    public OverlayView(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        line.setColor(Color.argb(110, 255, 255, 255));
        line.setStrokeWidth(1 * dp);
        lvl.setStrokeWidth(2 * dp);
        lvl.setStyle(Paint.Style.STROKE);
        ret.setStyle(Paint.Style.STROKE);
        ret.setStrokeWidth(2 * dp);
        big.setColor(Color.WHITE);
        big.setTextSize(96 * dp);
        big.setTextAlign(Paint.Align.CENTER);
        big.setFakeBoldText(true);
        big.setShadowLayer(8 * dp, 0, 0, Color.BLACK);
        small.setColor(Color.WHITE);
        small.setTextSize(11 * dp);
        small.setTextAlign(Paint.Align.CENTER);
        small.setShadowLayer(3 * dp, 0, 0, Color.BLACK);
    }

    /**
     * Jangan meminta ukuran sendiri: ikuti ukuran pratinjau. Tanpa ini, lapisan ini
     * meminta tinggi penuh layar dan semua tombol terdorong keluar layar.
     */
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(widthSpec) : 0;
        int h = MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(heightSpec) : 0;
        setMeasuredDimension(w, h);
    }

    public void setGrid(boolean g) { grid = g; invalidate(); }
    public void setLevel(boolean l) { level = l; invalidate(); }

    /** Nilai gravitasi dari sensor (m/s²). */
    public void setGravity(float x, float y, float z) {
        ax = x; ay = y; az = z;
        if (level) invalidate();
    }

    public void showReticle(float x, float y, int color) { retX = x; retY = y; retColor = color; invalidate(); }
    public void hideReticle() { retX = -1; invalidate(); }
    public void setCountdown(String s) { countdown = s; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (grid) {
            for (int i = 1; i <= 2; i++) {
                c.drawLine(w * i / 3f, 0, w * i / 3f, h, line);
                c.drawLine(0, h * i / 3f, w, h * i / 3f, line);
            }
        }
        if (level) drawLevel(c, w, h);
        if (retX >= 0) {
            ret.setColor(retColor);
            float s = 36 * dp;
            c.drawRect(retX - s, retY - s, retX + s, retY + s, ret);
        }
        if (countdown != null) {
            c.drawText(countdown, w / 2f, h / 2f + 32 * dp, big);
        }
    }

    private void drawLevel(Canvas c, int w, int h) {
        float cx = w / 2f, cy = h / 2f;
        float g = (float) Math.sqrt(ax * ax + ay * ay + az * az);
        if (g < 1) return;
        boolean flat = Math.abs(az) > g * 0.8f;
        if (flat) {
            // HP menghadap ke bawah/atas (memotret dari atas): tampilkan gelembung.
            float pitch = (float) Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, ay / g))));
            float roll = (float) Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, ax / g))));
            boolean ok = Math.abs(pitch) < 1f && Math.abs(roll) < 1f;
            lvl.setColor(ok ? Color.parseColor("#3DFF6A") : Color.WHITE);
            float r = 40 * dp;
            c.drawCircle(cx, cy, r, lvl);
            c.drawLine(cx - 8 * dp, cy, cx + 8 * dp, cy, lvl);
            c.drawLine(cx, cy - 8 * dp, cx, cy + 8 * dp, lvl);
            float k = r / 10f; // 10 derajat = tepi lingkaran
            float bx = cx - Math.max(-10, Math.min(10, roll)) * k;
            float by = cy + Math.max(-10, Math.min(10, pitch)) * k;
            Paint f = new Paint(lvl);
            f.setStyle(Paint.Style.FILL);
            c.drawCircle(bx, by, 7 * dp, f);
            c.drawText(String.format(Locale.US, "%.1f° / %.1f°", roll, pitch), cx, cy + r + 16 * dp, small);
        } else {
            // HP tegak/miring: garis horizon.
            float roll = (float) Math.toDegrees(Math.atan2(ax, ay));
            // pilih kelipatan 90° terdekat sebagai acuan
            float ref = Math.round(roll / 90f) * 90f;
            float dev = roll - ref;
            boolean ok = Math.abs(dev) < 1f;
            lvl.setColor(ok ? Color.parseColor("#3DFF6A") : Color.WHITE);
            float len = w * 0.22f;
            c.save();
            c.rotate(dev, cx, cy);
            c.drawLine(cx - len, cy, cx - 12 * dp, cy, lvl);
            c.drawLine(cx + 12 * dp, cy, cx + len, cy, lvl);
            c.restore();
            c.drawText(String.format(Locale.US, "%.1f°", Math.abs(dev) < 0.05f ? 0f : dev), cx, cy - 10 * dp, small);
        }
    }
}
