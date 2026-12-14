package id.rafli.fokusstack;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Pipa video di GPU (OpenGL ES 2): kamera → tekstur → (stabilisasi, Fake Log, LUT) → layar + perekam.
 * Semua kerja GL berjalan di satu thread sendiri.
 */
public class VideoPipe implements SurfaceTexture.OnFrameAvailableListener {
    private static final String TAG = "VideoPipe";

    public static final int SPEED_NORMAL = 0, SPEED_SLOW = 1, SPEED_LAPSE = 2;

    private final HandlerThread thread;
    private final Handler h;
    private final Stabilizer stab;

    private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
    private EGLContext ctx = EGL14.EGL_NO_CONTEXT;
    private EGLConfig cfg;
    private EGLSurface pbuf = EGL14.EGL_NO_SURFACE, winPrev = EGL14.EGL_NO_SURFACE, winRec = EGL14.EGL_NO_SURFACE;
    private int prevW, prevH, recW, recH;

    private int prog, camTex, lutTex;
    private int aPos, uTex, uWarp, uHalf, uCrop, uRot, uMirror, uLutOn, uLutN, uLutMix, uLog, sCam, sLut;
    private SurfaceTexture camST;
    private Surface camSurface;
    private final float[] texM = new float[16];
    private boolean texRotated = false, loggedM = false;
    private volatile int previewEvery = 1;
    private int markTex, markW = 0, markH = 0, progMark, aPosM, uRectM, sMark;
    private int depthTex, sDepth, uBokeh, uFocus, uAspect, uDepthView;
    private EGLSurface winLive = EGL14.EGL_NO_SURFACE;
    private int liveW, liveH;
    private volatile float bokeh = 0f, focusTarget = 0.6f;
    private float focusCur = 0.6f;
    private volatile boolean depthView = false;
    private boolean depthReady = false;
    private long camFrames = 0;
    private FloatBuffer quad;

    // geometri
    private volatile float halfX = 0.4f, halfY = 0.7f;
    private volatile int rot90 = 1;
    private volatile boolean mirror = false, eisAllowed = true;
    private volatile boolean tsRealtime = true;
    private final long bootMinusMono = SystemClock.elapsedRealtimeNanos() - System.nanoTime();

    // warna
    private volatile boolean logOn = false;
    private volatile float lutMix = 1f;
    private int lutN = 0;

    // perekaman
    private volatile int speed = SPEED_NORMAL;
    private volatile float slowFactor = 2f;
    private volatile int lapseEvery = 10;
    private long recFirstTs = -1, recStartMono = 0, recCount = 0, frameNo = 0;
    private volatile long lastFrameMs = 0;

    public VideoPipe(Stabilizer stab) {
        this.stab = stab;
        thread = new HandlerThread("gl-video");
        thread.start();
        h = new Handler(thread.getLooper());
        runSync(this::initGl);
    }

    // ---------------------------------------------------------------- API

    /** Surface tempat kamera mengirim gambar (ukuran buffer lanskap, mis. 1920x1080). */
    public Surface cameraSurface(int bufW, int bufH) {
        runSync(() -> camST.setDefaultBufferSize(bufW, bufH));
        return camSurface;
    }

    public void setGeometry(float hx, float hy, int sensorOrientation, boolean front, boolean timestampRealtime) {
        halfX = hx;
        halfY = hy;
        rot90 = ((sensorOrientation % 360) + 360) % 360 / 90;
        mirror = front;
        eisAllowed = !front;
        tsRealtime = timestampRealtime;
    }

    public void setZoomFov(float hx, float hy) { halfX = hx; halfY = hy; }

    /** Bokeh sinematik: radius maks (satuan setengah lebar layar, 0 = mati), tampilkan peta kedalaman. */
    public void setBokeh(float radius, boolean showDepth) {
        bokeh = radius;
        depthView = showDepth;
        if (radius <= 0 && !showDepth) h.post(() -> depthReady = false);
    }

    /** Peta kedalaman baru (8-bit, w x h, orientasi buffer kamera) + kedalaman subjek yang difokus. */
    public void setDepth(byte[] d, int w, int hgt, float focus) {
        focusTarget = focus;
        h.post(() -> {
            if (dpy == EGL14.EGL_NO_DISPLAY) return;
            EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTex);
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, w, hgt, 0,
                    GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, ByteBuffer.wrap(d));
            if (!depthReady) focusCur = focus;
            depthReady = true;
        });
    }

    /** Mode FOTO: tanpa stabilisasi gyro (pratinjau harus sama dengan hasil jepretan). */
    public void setEisAllowed(boolean on) { eisAllowed = on && !mirror; }

    /** Watermark di pojok kanan bawah (null = tanpa watermark). Ukuran bitmap untuk lebar acuan 1080. */
    public void setMark(android.graphics.Bitmap b) {
        runSync(() -> {
            if (b == null) { markW = 0; return; }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, markTex);
            android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
            markW = b.getWidth();
            markH = b.getHeight();
        });
    }

    /** Saat 120/240 fps cukup tampilkan sebagian frame di layar (rekaman tetap semua frame). */
    public void setPreviewEvery(int n) { previewEvery = Math.max(1, n); }

    public void setPreview(SurfaceTexture st, int w, int hgt) {
        runSync(() -> {
            releaseWin(true);
            if (st == null) return;
            winPrev = EGL14.eglCreateWindowSurface(dpy, cfg, new Surface(st), new int[]{EGL14.EGL_NONE}, 0);
            prevW = w;
            prevH = hgt;
        });
    }

    public void setPreviewSize(int w, int hgt) { h.post(() -> { prevW = w; prevH = hgt; }); }

    public void setColor(Luts.Lut lut, boolean fakeLog, float mix) {
        logOn = fakeLog;
        lutMix = mix;
        runSync(() -> {
            if (lut == null) { lutN = 0; return; }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex);
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, lut.n * lut.n, lut.n, 0,
                    GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, lut.rgb);
            lutN = lut.n;
        });
    }

    public void startRecording(Surface enc, int w, int hgt, int speedMode, float slow, int lapse) {
        speed = speedMode;
        slowFactor = slow;
        lapseEvery = Math.max(1, lapse);
        runSync(() -> {
            releaseWin(false);
            winRec = EGL14.eglCreateWindowSurface(dpy, cfg, enc, new int[]{EGL14.EGL_NONE}, 0);
            recW = w;
            recH = hgt;
            recFirstTs = -1;
            recCount = 0;
            frameNo = 0;
        });
    }

    public void stopRecording() { runSync(() -> releaseWin(false)); }

    /** Live Photo: aliran kedua ke encoder kecil (null = berhenti). */
    public void setLive(Surface s, int w, int hgt) {
        runSync(() -> {
            if (winLive != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);
                EGL14.eglDestroySurface(dpy, winLive);
                winLive = EGL14.EGL_NO_SURFACE;
            }
            if (s == null) return;
            winLive = EGL14.eglCreateWindowSurface(dpy, cfg, s, new int[]{EGL14.EGL_NONE}, 0);
            liveW = w;
            liveH = hgt;
        });
    }

    /** Waktu frame terakhir (untuk deteksi macet). */
    public long lastFrameMs() { return lastFrameMs; }

    public void release() {
        runSync(() -> {
            releaseWin(true);
            releaseWin(false);
            if (winLive != EGL14.EGL_NO_SURFACE) { EGL14.eglDestroySurface(dpy, winLive); winLive = EGL14.EGL_NO_SURFACE; }
            if (camSurface != null) camSurface.release();
            if (camST != null) camST.release();
            if (dpy != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (pbuf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, pbuf);
                EGL14.eglDestroyContext(dpy, ctx);
                EGL14.eglTerminate(dpy);
            }
            dpy = EGL14.EGL_NO_DISPLAY;
        });
        thread.quitSafely();
    }

    // ---------------------------------------------------------------- GL

    private void runSync(Runnable r) {
        if (Thread.currentThread() == thread) { r.run(); return; }
        CountDownLatch l = new CountDownLatch(1);
        final RuntimeException[] err = {null};
        h.post(() -> {
            try { r.run(); } catch (RuntimeException e) { err[0] = e; } finally { l.countDown(); }
        });
        try { l.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        if (err[0] != null) throw err[0];
    }

    private void initGl() {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) throw new RuntimeException("EGL gagal dimulai");
        int[] attr = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE};
        EGLConfig[] cs = new EGLConfig[1];
        int[] n = new int[1];
        if (!EGL14.eglChooseConfig(dpy, attr, 0, cs, 0, 1, n, 0) || n[0] == 0) throw new RuntimeException("EGL config tidak ada");
        cfg = cs[0];
        ctx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        pbuf = EGL14.eglCreatePbufferSurface(dpy, cfg, new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);

        prog = program(VS, FS);
        aPos = GLES20.glGetAttribLocation(prog, "aPos");
        uTex = GLES20.glGetUniformLocation(prog, "uTex");
        uWarp = GLES20.glGetUniformLocation(prog, "uWarp");
        uHalf = GLES20.glGetUniformLocation(prog, "uHalf");
        uCrop = GLES20.glGetUniformLocation(prog, "uCrop");
        uRot = GLES20.glGetUniformLocation(prog, "uRot");
        uMirror = GLES20.glGetUniformLocation(prog, "uMirror");
        uLutOn = GLES20.glGetUniformLocation(prog, "uLutOn");
        uLutN = GLES20.glGetUniformLocation(prog, "uLutN");
        uLutMix = GLES20.glGetUniformLocation(prog, "uLutMix");
        uLog = GLES20.glGetUniformLocation(prog, "uLog");
        sCam = GLES20.glGetUniformLocation(prog, "sCam");
        sLut = GLES20.glGetUniformLocation(prog, "sLut");
        sDepth = GLES20.glGetUniformLocation(prog, "sDepth");
        uBokeh = GLES20.glGetUniformLocation(prog, "uBokeh");
        uFocus = GLES20.glGetUniformLocation(prog, "uFocus");
        uAspect = GLES20.glGetUniformLocation(prog, "uAspect");
        uDepthView = GLES20.glGetUniformLocation(prog, "uDepthView");

        progMark = program(VS_MARK, FS_MARK);
        aPosM = GLES20.glGetAttribLocation(progMark, "aPos");
        uRectM = GLES20.glGetUniformLocation(progMark, "uRect");
        sMark = GLES20.glGetUniformLocation(progMark, "sMark");

        int[] t = new int[4];
        GLES20.glGenTextures(4, t, 0);
        camTex = t[0];
        lutTex = t[1];
        markTex = t[2];
        depthTex = t[3];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTex);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, markTex);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camTex);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);

        camST = new SurfaceTexture(camTex);
        camST.setOnFrameAvailableListener(this, h);
        camSurface = new Surface(camST);
    }

    private void releaseWin(boolean preview) {
        EGLSurface s = preview ? winPrev : winRec;
        if (s == EGL14.EGL_NO_SURFACE) return;
        EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);
        EGL14.eglDestroySurface(dpy, s);
        if (preview) winPrev = EGL14.EGL_NO_SURFACE; else winRec = EGL14.EGL_NO_SURFACE;
    }

    @Override
    public void onFrameAvailable(SurfaceTexture st) {
        if (dpy == EGL14.EGL_NO_DISPLAY) return;
        try {
            EGL14.eglMakeCurrent(dpy, pbuf, pbuf, ctx);
            camST.updateTexImage();
            camST.getTransformMatrix(texM);
            // Banyak HP sudah memasukkan rotasi sensor ke matriks ini (sumbu x/y tertukar).
            // Kalau begitu jangan diputar lagi; kalau belum, putar sesuai orientasi sensor.
            texRotated = Math.abs(texM[0]) < 0.5f && Math.abs(texM[1]) > 0.5f;
            if (!loggedM) {
                loggedM = true;
                Log.i(TAG, "texM=" + java.util.Arrays.toString(texM) + " rotated=" + texRotated + " rot90=" + rot90);
            }
            long ts = camST.getTimestamp();
            long tsBoot = tsRealtime ? ts : ts + bootMinusMono;
            long tsMono = tsRealtime ? ts - bootMinusMono : ts;
            lastFrameMs = SystemClock.uptimeMillis();

            float hx = halfX, hy = halfY;
            boolean useEis = eisAllowed && stab != null && stab.isEnabled();
            float[] warp = useEis ? stab.warp(tsBoot, hx, hy) : new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
            float crop = useEis ? stab.getCrop() : 1f;
            focusCur += (focusTarget - focusCur) * 0.12f;    // pindah fokus mulus (rack focus)

            if (winPrev != EGL14.EGL_NO_SURFACE && (camFrames++ % previewEvery) == 0) {
                EGL14.eglMakeCurrent(dpy, winPrev, winPrev, ctx);
                draw(prevW, prevH, warp, hx, hy, crop);
                EGL14.eglSwapBuffers(dpy, winPrev);
            }
            if (winRec != EGL14.EGL_NO_SURFACE) {
                long pts = -1;
                if (recFirstTs < 0) { recFirstTs = tsMono; recStartMono = System.nanoTime(); }
                if (speed == SPEED_NORMAL) pts = tsMono;
                else if (speed == SPEED_SLOW) pts = recStartMono + (long) ((tsMono - recFirstTs) * slowFactor);
                else if (frameNo % lapseEvery == 0) pts = recStartMono + recCount * 33_333_333L;
                frameNo++;
                if (pts >= 0) {
                    EGL14.eglMakeCurrent(dpy, winRec, winRec, ctx);
                    draw(recW, recH, warp, hx, hy, crop);
                    EGLExt.eglPresentationTimeANDROID(dpy, winRec, pts);
                    EGL14.eglSwapBuffers(dpy, winRec);
                    recCount++;
                }
            }
            if (winLive != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(dpy, winLive, winLive, ctx);
                draw(liveW, liveH, warp, hx, hy, crop);
                EGLExt.eglPresentationTimeANDROID(dpy, winLive, tsMono);
                EGL14.eglSwapBuffers(dpy, winLive);
            }
        } catch (Throwable t) {
            Log.w(TAG, "frame gagal", t);
        }
    }

    private void draw(int w, int hgt, float[] warp, float hx, float hy, float crop) {
        GLES20.glViewport(0, 0, w, hgt);
        GLES20.glUseProgram(prog);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camTex);
        GLES20.glUniform1i(sCam, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex);
        GLES20.glUniform1i(sLut, 1);
        GLES20.glUniformMatrix4fv(uTex, 1, false, texM, 0);
        GLES20.glUniformMatrix3fv(uWarp, 1, false, warp, 0);
        GLES20.glUniform2f(uHalf, hx, hy);
        GLES20.glUniform1f(uCrop, crop);
        GLES20.glUniform1i(uRot, texRotated ? 0 : rot90);
        GLES20.glUniform1f(uMirror, mirror ? 1f : 0f);
        GLES20.glUniform1f(uLutOn, lutN > 0 ? 1f : 0f);
        GLES20.glUniform1f(uLutN, Math.max(2, lutN));
        GLES20.glUniform1f(uLutMix, lutMix);
        GLES20.glUniform1f(uLog, logOn ? 1f : 0f);
        boolean bk = bokeh > 0f && depthReady;
        GLES20.glActiveTexture(GLES20.GL_TEXTURE3);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTex);
        GLES20.glUniform1i(sDepth, 3);
        GLES20.glUniform1f(uBokeh, bk ? bokeh : 0f);
        GLES20.glUniform1f(uFocus, focusCur);
        GLES20.glUniform1f(uAspect, (float) w / Math.max(1, hgt));
        GLES20.glUniform1f(uDepthView, depthView && depthReady ? 1f : 0f);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        if (markW > 0) drawMark(w, hgt);
    }

    private void drawMark(int w, int hgt) {
        float shortSide = Math.min(w, hgt);
        float pw = markW * shortSide / 1080f, ph = markH * shortSide / 1080f, m = shortSide * 0.035f;
        float x1 = w - m, x0 = x1 - pw, y0 = m, y1 = y0 + ph;     // piksel, y dari bawah
        GLES20.glUseProgram(progMark);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);   // bitmap Android = premultiplied
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, markTex);
        GLES20.glUniform1i(sMark, 2);
        GLES20.glUniform4f(uRectM, x0 / w * 2f - 1f, y0 / hgt * 2f - 1f, x1 / w * 2f - 1f, y1 / hgt * 2f - 1f);
        GLES20.glEnableVertexAttribArray(aPosM);
        GLES20.glVertexAttribPointer(aPosM, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private static final String VS_MARK =
            "attribute vec2 aPos;\n" +
            "uniform vec4 uRect;\n" +
            "varying vec2 vUv;\n" +
            "void main() {\n" +
            "  vec2 t = aPos * 0.5 + 0.5;\n" +
            "  vUv = vec2(t.x, 1.0 - t.y);\n" +
            "  gl_Position = vec4(mix(uRect.xy, uRect.zw, t), 0.0, 1.0);\n" +
            "}\n";

    private static final String FS_MARK =
            "precision mediump float;\n" +
            "varying vec2 vUv;\n" +
            "uniform sampler2D sMark;\n" +
            "void main() { gl_FragColor = texture2D(sMark, vUv); }\n";

    private static int program(String vs, String fs) {
        int v = shader(GLES20.GL_VERTEX_SHADER, vs), f = shader(GLES20.GL_FRAGMENT_SHADER, fs);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("link shader gagal: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("shader gagal: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    private static final String VS =
            "attribute vec2 aPos;\n" +
            "varying vec2 vPos;\n" +
            "void main() { vPos = aPos; gl_Position = vec4(aPos, 0.0, 1.0); }\n";

    // vPos: koordinat layar potret (-1..1), x ke kanan, y ke atas.
    private static final String FS =
            "#extension GL_OES_EGL_image_external : require\n" +
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n" +
            "varying vec2 vPos;\n" +
            "uniform samplerExternalOES sCam;\n" +
            "uniform sampler2D sLut;\n" +
            "uniform sampler2D sDepth;\n" +
            "uniform float uBokeh, uFocus, uAspect, uDepthView;\n" +
            "uniform mat4 uTex;\n" +
            "uniform mat3 uWarp;\n" +
            "uniform vec2 uHalf;\n" +
            "uniform float uCrop, uMirror, uLutOn, uLutN, uLutMix, uLog;\n" +
            "uniform int uRot;\n" +
            // potret (v ke atas) -> koordinat buffer sensor
            "vec2 toBuf(vec2 p) {\n" +
            "  if (uRot == 1) return vec2(1.0 - p.y, p.x);\n" +
            "  if (uRot == 2) return vec2(1.0 - p.x, 1.0 - p.y);\n" +
            "  if (uRot == 3) return vec2(p.y, 1.0 - p.x);\n" +
            "  return p;\n" +
            "}\n" +
            // kurva log datar buatan sendiri (menyimpan detail terang & gelap untuk grading)
            "vec3 flatLog(vec3 c) {\n" +
            "  vec3 x = clamp(c, 0.0, 1.0);\n" +
            "  vec3 lin = pow(x, vec3(2.2));\n" +
            "  vec3 y = log2(1.0 + 60.0 * lin) / log2(61.0);\n" +
            "  return 0.08 + 0.84 * y;\n" +
            "}\n" +
            // layar (vPos) -> koordinat tekstur kamera (lewat stabilisasi, rotasi, matriks SurfaceTexture)
            "vec2 texAt(vec2 vp) {\n" +
            "  vec3 ray = vec3(vp.x * uHalf.x * uCrop, vp.y * uHalf.y * uCrop, 1.0);\n" +
            "  vec3 r = uWarp * ray;\n" +
            "  vec2 p = r.xy / (max(r.z, 0.2) * uHalf);\n" +
            "  vec2 uv = clamp(p * 0.5 + 0.5, 0.0, 1.0);\n" +
            "  if (uMirror > 0.5) uv.x = 1.0 - uv.x;\n" +
            "  return (uTex * vec4(toBuf(uv), 0.0, 1.0)).xy;\n" +
            "}\n" +
            // besar lingkaran kabur dari peta kedalaman (0..1), belakang subjek penuh, depan 70%
            "float cocAt(vec2 t) {\n" +
            "  float dd = uFocus - texture2D(sDepth, vec2(t.x, 1.0 - t.y)).r;\n" +
            "  float c = smoothstep(0.04, 0.38, abs(dd));\n" +
            "  return dd > 0.0 ? c : c * 0.7;\n" +
            "}\n" +
            "vec3 lut(vec3 c) {\n" +
            "  float n = uLutN;\n" +
            "  vec3 s = clamp(c, 0.0, 1.0) * (n - 1.0);\n" +
            "  float b0 = floor(s.b);\n" +
            "  float b1 = min(b0 + 1.0, n - 1.0);\n" +
            "  float f = s.b - b0;\n" +
            "  float u = (s.r + 0.5) / (n * n);\n" +
            "  float v = (s.g + 0.5) / n;\n" +
            "  vec3 c0 = texture2D(sLut, vec2(u + b0 / n, v)).rgb;\n" +
            "  vec3 c1 = texture2D(sLut, vec2(u + b1 / n, v)).rgb;\n" +
            "  return mix(c0, c1, f);\n" +
            "}\n" +
            "void main() {\n" +
            "  vec2 t = texAt(vPos);\n" +
            "  vec3 c = texture2D(sCam, t).rgb;\n" +
            "  if (uBokeh > 0.0) {\n" +
            "    float c0 = cocAt(t);\n" +
            "    if (c0 > 0.02) {\n" +
            "      vec3 acc = c; float ws = 1.0;\n" +
            "      for (int i = 0; i < 28; i++) {\n" +
            "        float fi = float(i);\n" +
            "        float rr = sqrt((fi + 0.5) / 28.0);\n" +
            "        float a = fi * 2.39996;\n" +
            "        vec2 off = vec2(cos(a), sin(a)) * rr * uBokeh * c0 * vec2(1.0, uAspect);\n" +
            "        vec2 ts = texAt(vPos + off);\n" +
            "        float cs = cocAt(ts);\n" +
            "        float w = cs + 0.08 >= rr * c0 ? 1.0 : 0.12;\n" +   // subjek tajam tidak "bocor" ke latar
            "        vec3 s = texture2D(sCam, ts).rgb;\n" +
            "        w *= 1.0 + 3.0 * max(0.0, dot(s, vec3(0.3, 0.59, 0.11)) - 0.75);\n" +   // bulatan cahaya
            "        acc += s * w; ws += w;\n" +
            "      }\n" +
            "      c = acc / ws;\n" +
            "    }\n" +
            "  }\n" +
            "  if (uDepthView > 0.5) c = mix(vec3(texture2D(sDepth, vec2(t.x, 1.0 - t.y)).r), c, 0.25);\n" +
            "  if (uLog > 0.5) c = flatLog(c);\n" +
            "  if (uLutOn > 0.5) c = mix(c, lut(c), uLutMix);\n" +
            "  gl_FragColor = vec4(c, 1.0);\n" +
            "}\n";
}
