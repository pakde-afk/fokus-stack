package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Skala fokus 0–1 dengan dua penanda: D (titik dekat) dan J (titik jauh),
 * plus garis kuning posisi fokus saat ini. Kiri = 0 (tak hingga), kanan = 1 (paling dekat).
 */
public class RangeBarView extends View {

    public interface Listener {
        /** which: 0 = dekat, 1 = jauh. done = jari sudah diangkat. */
        void onRange(float near, float far, int which, boolean done);
    }

    private float near = 0.8f, far = 0.2f, current = 0.5f;
    private int active = -1;
    private Listener listener;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cur = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;

    public RangeBarView(Context c) { this(c, null); }

    public RangeBarView(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        track.setColor(Color.parseColor("#3A3F4A"));
        track.setStrokeWidth(4 * dp);
        track.setStrokeCap(Paint.Cap.ROUND);
        fill.setColor(Color.parseColor("#7B2FF7"));
        fill.setStrokeWidth(6 * dp);
        fill.setStrokeCap(Paint.Cap.ROUND);
        handle.setColor(Color.WHITE);
        text.setColor(Color.BLACK);
        text.setTextSize(11 * dp);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        cur.setColor(Color.parseColor("#FFC94D"));
        cur.setStrokeWidth(3 * dp);
        tick.setColor(Color.parseColor("#8A8F99"));
        tick.setTextSize(10 * dp);
        tick.setTextAlign(Paint.Align.CENTER);
    }

    public void setListener(Listener l) { listener = l; }
    public float getNear() { return near; }
    public float getFar() { return far; }

    public void setRange(float n, float f) {
        near = clamp(n);
        far = clamp(f);
        invalidate();
    }

    public void setCurrent(float c) {
        current = clamp(c);
        invalidate();
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    private float pad() { return 16 * dp; }
    private float xOf(float v) { return pad() + v * (getWidth() - 2 * pad()); }
    private float vOf(float x) { return clamp((x - pad()) / (getWidth() - 2 * pad())); }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (52 * dp));
    }

    @Override
    protected void onDraw(Canvas c) {
        float y = 20 * dp;
        c.drawLine(xOf(0), y, xOf(1), y, track);
        c.drawLine(xOf(Math.min(near, far)), y, xOf(Math.max(near, far)), y, fill);
        for (int i = 0; i <= 10; i++) {
            float x = xOf(i / 10f);
            c.drawLine(x, y + 9 * dp, x, y + (i % 5 == 0 ? 15 : 12) * dp, tick);
            if (i % 5 == 0) c.drawText(String.format(java.util.Locale.US, "%.1f", i / 10f), x, y + 27 * dp, tick);
        }
        float xc = xOf(current);
        c.drawLine(xc, y - 12 * dp, xc, y + 8 * dp, cur);
        drawHandle(c, xOf(far), y, "J", active == 1);
        drawHandle(c, xOf(near), y, "D", active == 0);
    }

    private void drawHandle(Canvas c, float x, float y, String s, boolean on) {
        handle.setColor(on ? Color.parseColor("#FFC94D") : Color.WHITE);
        c.drawCircle(x, y, 10 * dp, handle);
        c.drawText(s, x, y + 4 * dp, text);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        float v = vOf(e.getX());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                active = Math.abs(v - near) <= Math.abs(v - far) ? 0 : 1;
                getParent().requestDisallowInterceptTouchEvent(true);
                // fall through
            case MotionEvent.ACTION_MOVE:
                if (active == 0) near = v; else if (active == 1) far = v;
                invalidate();
                if (listener != null && active >= 0) listener.onRange(near, far, active, false);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (listener != null && active >= 0) listener.onRange(near, far, active, true);
                active = -1;
                invalidate();
                return true;
        }
        return true;
    }
}
