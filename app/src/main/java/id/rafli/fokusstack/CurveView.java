package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

/** Editor kurva nada: 5 titik (bayangan → sorotan), digeser naik-turun dengan jari. */
public class CurveView extends View {
    public interface Listener { void onCurve(); }

    private final Luts.Adjust adj;
    private final Listener listener;
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG), diag = new Paint(Paint.ANTI_ALIAS_FLAG),
            line = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG),
            ring = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int drag = -1;
    private final float dp;
    private static final String[] LBL = {"Hitam", "Bayangan", "Tengah", "Terang", "Putih"};

    public CurveView(Context c, Luts.Adjust a, Listener l) {
        super(c);
        adj = a;
        listener = l;
        dp = c.getResources().getDisplayMetrics().density;
        grid.setColor(0x33FFFFFF);
        grid.setStrokeWidth(dp);
        diag.setColor(0x55FFFFFF);
        diag.setStrokeWidth(dp);
        diag.setPathEffect(new android.graphics.DashPathEffect(new float[]{6 * dp, 6 * dp}, 0));
        line.setColor(0xFFFFC94D);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.5f * dp);
        dot.setColor(0xFFFFC94D);
        ring.setColor(0xFF15171C);
        txt.setColor(0xFFAEB3BD);
        txt.setTextSize(10 * c.getResources().getDisplayMetrics().scaledDensity);
        txt.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void onMeasure(int wm, int hm) {
        int w = MeasureSpec.getSize(wm);
        setMeasuredDimension(w, (int) (w * 0.85f));
    }

    private float pad() { return 18 * dp; }
    private float bottomPad() { return 30 * dp; }
    private float px(float x) { return pad() + x * (getWidth() - 2 * pad()); }
    private float py(float y) { return pad() + (1 - y) * (getHeight() - pad() - bottomPad()); }

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(0xFF1E2128);
        for (int i = 0; i <= 4; i++) {
            float t = i / 4f;
            c.drawLine(px(t), py(0), px(t), py(1), grid);
            c.drawLine(px(0), py(t), px(1), py(t), grid);
        }
        c.drawLine(px(0), py(0), px(1), py(1), diag);
        float[] tab = adj.table();
        path.reset();
        for (int k = 0; k < 256; k++) {
            float x = px(k / 255f), y = py(tab[k]);
            if (k == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        c.drawPath(path, line);
        for (int i = 0; i < 5; i++) {
            float x = px(i / 4f), y = py(adj.curve[i]);
            c.drawCircle(x, y, (drag == i ? 11 : 8) * dp, dot);
            c.drawCircle(x, y, (drag == i ? 5 : 3.5f) * dp, ring);
            c.drawText(LBL[i], Math.max(px(0) + 20 * dp, Math.min(px(1) - 20 * dp, x)), getHeight() - 9 * dp, txt);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float best = Float.MAX_VALUE;
                drag = -1;
                for (int i = 0; i < 5; i++) {
                    float d = Math.abs(px(i / 4f) - x);
                    if (d < best) { best = d; drag = i; }
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                // fallthrough: langsung pindahkan titik ke jari
            }
            case MotionEvent.ACTION_MOVE:
                if (drag >= 0) {
                    float v = 1 - (y - pad()) / (getHeight() - pad() - bottomPad());
                    adj.curve[drag] = Math.max(0f, Math.min(1f, v));
                    invalidate();
                    listener.onCurve();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                drag = -1;
                invalidate();
                listener.onCurve();
                return true;
        }
        return super.onTouchEvent(e);
    }
}
