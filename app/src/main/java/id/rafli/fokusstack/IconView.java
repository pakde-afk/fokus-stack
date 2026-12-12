package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * Ikon sederhana yang digambar sendiri (tanpa file gambar).
 * Jenis diambil dari android:tag: loupe, eye, layers, more, grid, zebra, histo, level.
 */
public class IconView extends View {
    private String kind;
    private boolean active = false;
    private boolean round = true;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fl = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public IconView(Context c) { this(c, null); }

    public IconView(Context c, AttributeSet a) {
        super(c, a);
        float dp = getResources().getDisplayMetrics().density;
        kind = getTag() == null ? "" : getTag().toString();
        bg.setColor(Color.argb(110, 0, 0, 0));
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeWidth(1.8f * dp);
        st.setStrokeCap(Paint.Cap.ROUND);
        st.setStrokeJoin(Paint.Join.ROUND);
        fl.setStyle(Paint.Style.FILL);
        setClickable(true);
    }

    public void setKind(String k) { kind = k; invalidate(); }
    public void setRoundBackground(boolean r) { round = r; invalidate(); }

    public void setActive(boolean a) {
        active = a;
        invalidate();
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        if (getTag() != null) kind = getTag().toString();
    }

    @Override
    public void setPressed(boolean p) {
        super.setPressed(p);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f;
        if (round) {
            bg.setColor(isPressed() ? Color.argb(170, 80, 80, 80) : Color.argb(110, 0, 0, 0));
            c.drawCircle(cx, cy, s / 2f, bg);
        }
        int col = !isEnabled() ? Color.argb(90, 255, 255, 255)
                : active ? Color.parseColor("#FFC94D") : Color.WHITE;
        st.setColor(col);
        fl.setColor(col);
        float u = s * 0.18f; // satuan ukuran ikon
        switch (kind) {
            case "loupe":
                c.drawCircle(cx - u * 0.35f, cy - u * 0.35f, u * 1.05f, st);
                c.drawLine(cx + u * 0.4f, cy + u * 0.4f, cx + u * 1.3f, cy + u * 1.3f, st);
                break;
            case "eye": {
                path.reset();
                path.moveTo(cx - u * 1.6f, cy);
                path.quadTo(cx, cy - u * 1.7f, cx + u * 1.6f, cy);
                path.quadTo(cx, cy + u * 1.7f, cx - u * 1.6f, cy);
                c.drawPath(path, st);
                c.drawCircle(cx, cy, u * 0.5f, fl);
                break;
            }
            case "layers":
                for (int i = 0; i < 3; i++) {
                    float y = cy - u * 0.7f + i * u * 0.7f;
                    path.reset();
                    path.moveTo(cx - u * 1.4f, y);
                    path.lineTo(cx, y - u * 0.6f);
                    path.lineTo(cx + u * 1.4f, y);
                    path.lineTo(cx, y + u * 0.6f);
                    path.close();
                    c.drawPath(path, i == 0 ? fl : st);
                }
                break;
            case "more":
                for (int i = -1; i <= 1; i++) c.drawCircle(cx + i * u * 0.9f, cy, u * 0.28f, fl);
                break;
            case "grid": {
                float r = u * 1.3f;
                c.drawRect(cx - r, cy - r, cx + r, cy + r, st);
                c.drawLine(cx - r / 3f, cy - r, cx - r / 3f, cy + r, st);
                c.drawLine(cx + r / 3f, cy - r, cx + r / 3f, cy + r, st);
                c.drawLine(cx - r, cy - r / 3f, cx + r, cy - r / 3f, st);
                c.drawLine(cx - r, cy + r / 3f, cx + r, cy + r / 3f, st);
                break;
            }
            case "zebra": {
                float r = u * 1.3f;
                c.drawRect(cx - r, cy - r, cx + r, cy + r, st);
                c.save();
                c.clipRect(cx - r, cy - r, cx + r, cy + r);
                for (int i = -3; i <= 3; i++) {
                    float o = i * r * 0.6f;
                    c.drawLine(cx - r + o, cy + r, cx + r + o, cy - r, st);
                }
                c.restore();
                break;
            }
            case "histo": {
                float base = cy + u * 1.2f;
                float[] hs = {0.6f, 1.4f, 2.2f, 1.6f, 0.9f};
                float bw = u * 0.42f;
                for (int i = 0; i < hs.length; i++) {
                    float x = cx - u * 1.3f + i * u * 0.62f;
                    c.drawRect(new RectF(x, base - hs[i] * u, x + bw, base), fl);
                }
                break;
            }
            case "level":
                c.drawLine(cx - u * 1.6f, cy, cx - u * 0.6f, cy, st);
                c.drawLine(cx + u * 0.6f, cy, cx + u * 1.6f, cy, st);
                c.drawCircle(cx, cy, u * 0.45f, st);
                break;
        }
    }
}
