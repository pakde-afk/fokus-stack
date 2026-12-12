package id.rafli.fokusstack;

import android.content.Context;
import android.util.AttributeSet;
import android.view.TextureView;

/** TextureView yang tingginya mengikuti rasio pratinjau kamera. */
public class AutoFitTextureView extends TextureView {
    private int ratioW = 3, ratioH = 4;

    public AutoFitTextureView(Context c) { super(c); }
    public AutoFitTextureView(Context c, AttributeSet a) { super(c, a); }
    public AutoFitTextureView(Context c, AttributeSet a, int s) { super(c, a, s); }

    public void setAspectRatio(int w, int h) {
        if (w <= 0 || h <= 0) return;
        ratioW = w;
        ratioH = h;
        post(this::requestLayout);
    }

    /** Pratinjau sebesar mungkin tanpa melebihi ruang yang tersedia (rasio tetap). */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        int wantH = width * ratioH / ratioW;
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED || height == 0 || wantH <= height) {
            setMeasuredDimension(width, wantH);
        } else {
            setMeasuredDimension(height * ratioW / ratioH, height);
        }
    }
}
