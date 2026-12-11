package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/** Histogram luma live: bayangan (kiri), tengah, sorotan (kanan). */
public class HistogramView extends View {
    private float[] bins;
    private final Paint bg = new Paint();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sep = new Paint();
    private final Path path = new Path();

    public HistogramView(Context c) { this(c, null); }

    public HistogramView(Context c, AttributeSet a) {
        super(c, a);
        bg.setColor(Color.argb(140, 0, 0, 0));
        fill.setColor(Color.argb(220, 235, 235, 235));
        sep.setColor(Color.argb(90, 255, 255, 255));
    }

    public void setBins(float[] b) {
        bins = b;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawRect(0, 0, w, h, bg);
        c.drawLine(w / 3f, 0, w / 3f, h, sep);
        c.drawLine(2 * w / 3f, 0, 2 * w / 3f, h, sep);
        if (bins == null || bins.length < 2) return;
        float max = 1e-6f;
        for (int i = 1; i < bins.length - 1; i++) max = Math.max(max, bins[i]);
        path.reset();
        path.moveTo(0, h);
        for (int i = 0; i < bins.length; i++) {
            float x = i * (w - 1f) / (bins.length - 1);
            float y = h - Math.min(1f, bins[i] / max) * (h - 2);
            path.lineTo(x, y);
        }
        path.lineTo(w, h);
        path.close();
        c.drawPath(path, fill);
    }
}
