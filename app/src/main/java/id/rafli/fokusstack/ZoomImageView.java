package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/** ImageView yang bisa dicubit untuk zoom, digeser, dan ketuk dua kali untuk zoom 3x. */
public class ZoomImageView extends ImageView {
    private final Matrix m = new Matrix();
    private final float[] vals = new float[9];
    private float base = 1f;
    private ScaleGestureDetector sgd;
    private GestureDetector gd;

    public ZoomImageView(Context c) { super(c); init(c); }
    public ZoomImageView(Context c, AttributeSet a) { super(c, a); init(c); }
    public ZoomImageView(Context c, AttributeSet a, int s) { super(c, a, s); init(c); }

    private void init(Context c) {
        setScaleType(ScaleType.MATRIX);
        sgd = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoomBy(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                m.postTranslate(-dx, -dy);
                fix();
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (scale() > base * 1.05f) reset();
                else zoomBy(3f, e.getX(), e.getY());
                return true;
            }
        });
    }

    private float scale() {
        m.getValues(vals);
        return vals[Matrix.MSCALE_X];
    }

    private void zoomBy(float f, float px, float py) {
        float cur = scale();
        float target = Math.max(base, Math.min(base * 12f, cur * f));
        float k = target / cur;
        m.postScale(k, k, px, py);
        fix();
    }

    private void fix() {
        Drawable d = getDrawable();
        if (d == null) return;
        RectF r = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        m.mapRect(r);
        float w = getWidth(), h = getHeight();
        float dx = 0, dy = 0;
        if (r.width() <= w) dx = (w - r.width()) / 2f - r.left;
        else if (r.left > 0) dx = -r.left;
        else if (r.right < w) dx = w - r.right;
        if (r.height() <= h) dy = (h - r.height()) / 2f - r.top;
        else if (r.top > 0) dy = -r.top;
        else if (r.bottom < h) dy = h - r.bottom;
        m.postTranslate(dx, dy);
        setImageMatrix(m);
    }

    public void reset() {
        Drawable d = getDrawable();
        int w = getWidth(), h = getHeight();
        if (d == null || w == 0 || h == 0 || d.getIntrinsicWidth() <= 0) return;
        float dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        base = Math.min(w / dw, h / dh);
        m.setScale(base, base);
        m.postTranslate((w - dw * base) / 2f, (h - dh * base) / 2f);
        setImageMatrix(m);
    }

    /** Ganti gambar; kalau ukurannya sama, posisi zoom dipertahankan. */
    @Override
    public void setImageBitmap(Bitmap bm) {
        Drawable old = getDrawable();
        boolean same = old != null && bm != null
                && old.getIntrinsicWidth() == bm.getWidth() && old.getIntrinsicHeight() == bm.getHeight();
        super.setImageBitmap(bm);
        if (!same) post(this::reset);
        else setImageMatrix(m);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        reset();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        sgd.onTouchEvent(e);
        gd.onTouchEvent(e);
        return true;
    }
}
