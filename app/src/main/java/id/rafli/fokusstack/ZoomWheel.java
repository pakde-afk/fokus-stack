package id.rafli.fokusstack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/** Roda zoom: penggaris logaritmis yang digeser ke kiri/kanan; muncul saat tombol zoom digeser. */
public class ZoomWheel extends View {
    public interface Listener { void onZoom(float z); }

    private Listener listener;
    private float min = 1f, max = 10f, zoom = 1f;
    private float startX, startZoom;
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG), major = new Paint(Paint.ANTI_ALIAS_FLAG),
            mark = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG),
            big = new Paint(Paint.ANTI_ALIAS_FLAG), bg = new Paint(Paint.ANTI_ALIAS_FLAG),
            edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final float dp;
    private Runnable onHidden;
    private final Runnable hide = () -> animate().alpha(0f).setDuration(250).withEndAction(() -> {
        setVisibility(GONE);
        setAlpha(1f);
        if (this.onHidden != null) this.onHidden.run();
    }).start();

    public ZoomWheel(Context c, AttributeSet a) {
        super(c, a);
        dp = c.getResources().getDisplayMetrics().density;
        tick.setColor(0x99FFFFFF);
        tick.setStrokeWidth(1.2f * dp);
        major.setColor(0xFFFFFFFF);
        major.setStrokeWidth(2f * dp);
        mark.setColor(0xFFFFC94D);
        mark.setStrokeWidth(3f * dp);
        txt.setColor(0xCCFFFFFF);
        txt.setTextSize(10 * c.getResources().getDisplayMetrics().scaledDensity);
        txt.setTextAlign(Paint.Align.CENTER);
        big.setColor(0xFFFFC94D);
        big.setTextSize(15 * c.getResources().getDisplayMetrics().scaledDensity);
        big.setTextAlign(Paint.Align.CENTER);
        big.setFakeBoldText(true);
        bg.setColor(0x99101216);
        edge.setColor(0x40FFFFFF);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(dp);
    }

    public void setListener(Listener l, Runnable hidden) { listener = l; onHidden = hidden; }

    public void setRange(float lo, float hi) { min = lo; max = Math.max(lo + 0.01f, hi); }

    public void setZoom(float z) { zoom = z; invalidate(); }

    /** Mulai menggeser dari posisi jari (rawX) — dipanggil dari tombol zoom. */
    public void begin(float rawX) {
        removeCallbacks(hide);
        animate().cancel();
        setAlpha(1f);
        setVisibility(VISIBLE);
        startX = rawX;
        startZoom = zoom;
    }

    public void drag(float rawX) {
        float pxPerStop = getWidth() * 0.32f;     // satu "stop" (2x lipat) = 32% lebar
        float stops = -(rawX - startX) / Math.max(1f, pxPerStop);
        float z = (float) (startZoom * Math.pow(2, stops));
        z = Math.max(min, Math.min(max, z));
        if (Math.abs(z - zoom) > 1e-4f) {
            zoom = z;
            invalidate();
            if (listener != null) listener.onZoom(z);
        }
    }

    public void end() {
        removeCallbacks(hide);
        postDelayed(hide, 1600);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: begin(e.getRawX()); return true;
            case MotionEvent.ACTION_MOVE: drag(e.getRawX()); return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: end(); return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        r.set(dp, dp, w - dp, h - dp);
        bg.setShader(null);
        c.drawRoundRect(r, h / 2, h / 2, bg);
        c.drawRoundRect(r, h / 2, h / 2, edge);
        float cx = w / 2f, pxPerStop = w * 0.32f;
        double l0 = Math.log(zoom) / Math.log(2);
        // garis setiap 0.1x (rapat di zoom kecil), garis besar di 1,2,3,5,10...
        for (int i = 5; i <= 1000; i++) {
            float z = i / 10f;
            if (z < min - 1e-3 || z > max + 1e-3) continue;
            if (z > 3 && i % 5 != 0) continue;
            if (z > 10 && i % 10 != 0) continue;
            float x = cx + (float) ((Math.log(z) / Math.log(2) - l0) * pxPerStop);
            if (x < h * 0.6f || x > w - h * 0.6f) continue;
            boolean isMajor = i == 5 || i == 10 || i == 20 || i == 30 || i == 50 || i == 100 || i == 200 || i == 300;
            float len = isMajor ? h * 0.34f : h * 0.18f;
            c.drawLine(x, h * 0.62f - len / 2, x, h * 0.62f + len / 2, isMajor ? major : tick);
            if (isMajor) c.drawText(z < 1 ? String.format(Locale.US, ".%d", Math.round(z * 10)) : String.valueOf((int) z),
                    x, h * 0.95f, txt);
        }
        c.drawLine(cx, h * 0.38f, cx, h * 0.86f, mark);
        c.drawText(String.format(Locale.US, "%.1fx", zoom), cx, h * 0.32f, big);
        // tepi memudar
        Paint fade = new Paint();
        fade.setShader(new LinearGradient(0, 0, w, 0, new int[]{0xCC101216, 0x00101216, 0x00101216, 0xCC101216},
                new float[]{0f, 0.18f, 0.82f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, h / 2, h / 2, fade);
    }
}
