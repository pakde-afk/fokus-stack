package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/** Dial bergaris seperti Reeflex: geser ke kiri/kanan untuk mengubah nilai 0–1. */
public class RulerView extends View {

    public interface Listener {
        void onValue(float v);
        void onStart();
        void onStop();
    }

    private float value = 0.5f;
    private float lastX;
    private boolean dragging = false;
    private Listener listener;
    private final Paint minor = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint major = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;

    public RulerView(Context c) { this(c, null); }

    public RulerView(Context c, AttributeSet a) {
        super(c, a);
        dp = getResources().getDisplayMetrics().density;
        minor.setColor(Color.argb(140, 255, 255, 255));
        minor.setStrokeWidth(1 * dp);
        major.setColor(Color.WHITE);
        major.setStrokeWidth(1.5f * dp);
        mark.setColor(Color.parseColor("#FFC94D"));
        mark.setStrokeWidth(2.5f * dp);
        mark.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setListener(Listener l) { listener = l; }
    public float getValue() { return value; }

    public void setValue(float v) {
        value = Math.max(0f, Math.min(1f, v));
        invalidate();
    }

    /** Lebar layar penuh = perubahan 0.25, supaya fokus bisa diatur teliti. */
    private float pxPerUnit() { return getWidth() * 4f; }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (40 * dp));
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float cx = w / 2f, ppu = pxPerUnit();
        float step = 0.01f;
        int first = (int) Math.floor((value - cx / ppu) / step) - 1;
        int last = (int) Math.ceil((value + cx / ppu) / step) + 1;
        for (int i = Math.max(0, first); i <= Math.min(100, last); i++) {
            float x = cx + (i * step - value) * ppu;
            boolean big = i % 10 == 0;
            float len = big ? h * 0.55f : i % 5 == 0 ? h * 0.38f : h * 0.25f;
            float top = (h - len) / 2f;
            Paint p = big ? major : minor;
            float dist = Math.abs(x - cx) / cx;
            p.setAlpha((int) (255 * Math.max(0.15f, 1f - dist * 0.85f)));
            c.drawLine(x, top, x, top + len, p);
        }
        c.drawLine(cx, h * 0.12f, cx, h * 0.88f, mark);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = e.getX();
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                if (listener != null) listener.onStart();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return true;
                float dx = e.getX() - lastX;
                lastX = e.getX();
                float nv = Math.max(0f, Math.min(1f, value - dx / pxPerUnit()));
                if (nv != value) {
                    value = nv;
                    invalidate();
                    if (listener != null) listener.onValue(value);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (listener != null) listener.onStop();
                return true;
        }
        return true;
    }
}
