package id.rafli.fokusstack;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ContentValues;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaRecorder;
import android.media.MediaScannerConnection;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.animation.PathInterpolator;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfFloat;
import org.opencv.core.MatOfInt;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity implements SensorEventListener {

    private static final int REQ_CAM = 10, REQ_PICK = 11, REQ_MIC = 12, REQ_LUT = 13;
    private static final float[] ZOOMS = {0.6f, 1f, 2f, 3f, 5f, 10f};
    private static final int P_ISO = 0, P_SS = 1, P_EV = 2, P_MF = 3, P_WB = 4;
    private static final int[] WB_ALL = {CameraMetadata.CONTROL_AWB_MODE_AUTO, CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT,
            CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT, CameraMetadata.CONTROL_AWB_MODE_SHADE,
            CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT, CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT};
    private static final String[] WB_ALL_L = {"Auto", "Siang", "Berawan", "Teduh", "Neon", "Lampu"};

    // ---- kamera
    private CameraManager manager;
    private String cameraId;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader yuvReader, jpegReader;
    private Surface previewSurface;
    private Size previewSize;
    private Rect activeArray;
    private int maxAfRegions = 0;
    private HandlerThread camThread, anaThread;
    private Handler camHandler, anaHandler;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean opening = false;
    private final Object reqLock = new Object();

    // ---- tampilan
    private AutoFitTextureView texture;
    private ImageView peakView;
    private OverlayView overlay;
    private HistogramView histo;
    private TextView tvStatus, tvDial, tvRange, tvCount, tvLoupe, tvFormat;
    private TextView[] chips;
    private IconView tgPeak, tgZebra, tgHisto, tgGrid, tgLevel, btnBracket, btnLoupe, btnMore;
    private RulerView ruler;
    private TextView btnAuto;
    private ImageView ivGallery;
    private View btnShutter;
    private boolean bracketMode = true;
    private RangeBarView rangeBar;
    private LinearLayout zoomRow, thumbRow;
    private ZoomWheel zoomWheel;
    private HorizontalScrollView thumbScroll;

    // ---- pengaturan kamera
    private int sensorOrientation = 90;
    private volatile float maxDiopter = 0f;
    private volatile float focusNorm = 0.5f;
    private boolean uncalibrated = false;
    private volatile float zoomRatio = 1f;
    private Range<Float> zoomRange;
    private boolean cropZoom = false;   // Android < 11: zoom digital lewat crop region
    private boolean manualSensor = false;
    private volatile boolean manualExp = false;
    private volatile int iso = 100;
    private volatile long expNs = 10_000_000L;
    private volatile int evIndex = 0;
    private Range<Integer> isoRange, evRange;
    private Range<Long> expRange;
    private int[] wbModes = {CameraMetadata.CONTROL_AWB_MODE_AUTO};
    private String[] wbLabels = {"Auto"};
    private volatile int wbIdx = 0;
    private int selected = P_MF;
    private volatile boolean peaking = true, zebra = false, histogram = true, torch = false;
    private boolean grid = false, level = false;
    private int frameCount = 15;
    private volatile boolean busy = false;

    // ---- lupa
    private boolean loupe = false, autoLoupeOn = false;
    private float pivotX = -1, pivotY = -1;
    private final Runnable autoLoupeOff = () -> { if (autoLoupeOn && loupe) setLoupe(false); autoLoupeOn = false; };

    // ---- hasil terakhir dari kamera
    private volatile String activePhys = null;
    private volatile Integer lastIso, lastAfState;
    private volatile Long lastExp;
    private volatile Float lastFocus;
    private volatile Integer lastLensState;
    private long lastStatusMs = 0, lastAnaMs = 0;

    // ---- sinkronisasi
    private volatile CountDownLatch focusLatch, imageLatch, afLatch;
    private volatile float waitTarget;
    private volatile int matchCount = 0, matchNeed = 1;
    private volatile File pendingFile;
    private volatile boolean pendingToGallery, lastSaveOk;
    private volatile boolean afMode = false;
    private volatile MeteringRectangle[] afRegions;

    // ---- sensor & orientasi
    private SensorManager sensors;
    private OrientationEventListener orientListener;
    private volatile int deviceDeg = 0;

    // ---- analisis pratinjau
    private final Bitmap[] peakBmp = new Bitmap[2];
    private int peakIdx = 0;
    private byte[] yBytes;
    private Mat stripes;

    // ---- mode FOTO / VIDEO / STACK
    private static final int MODE_PHOTO = 0, MODE_VIDEO = 1, MODE_STACK = 2;
    private int camMode = MODE_STACK;
    private volatile boolean manualFocus = false;   // false = AF kontinu di mode FOTO/VIDEO
    private boolean hasContAf = false;
    private TextView[] modeTabs;
    private View bracketCard, videoCard;
    private TextView vRes, vFps, vSpeed, vAudio, vStab, vHorizon, vOis, vColor, lColor, lCurve, lMark, lBokeh, lLive;

    // ---- bokeh AI & Live Photo
    private static final String[] BOKEH_L = {"Mati", "f/4 (lembut)", "f/2.8", "f/1.8", "f/1.2 (kuat)"};
    private static final float[] BOKEH_R = {0f, 0.025f, 0.04f, 0.06f, 0.085f};      // radius pratinjau/video
    private static final float[] BOKEH_S = {0f, 0.006f, 0.010f, 0.015f, 0.022f};   // sigma foto / sisi pendek
    private HandlerThread depthThread;
    private Handler depthHandler;
    private volatile boolean depthBusy = false, depthFailed = false;
    private long lastDepthMs = 0;
    private byte[] depthY;    private volatile float focusSx = 0.5f, focusSy = 0.5f, tapU = 0.5f, tapV = 0.5f;
    private LiveRing liveRing;
    private volatile boolean pendingLive = false;
    private volatile byte[] liveJpeg;
    private View lookCard, proPanel;
    private TextView btnPanel;
    private LevelMeter levelMeter;
    private final Runnable meterTick = new Runnable() {
        @Override public void run() {
            if (!recording || recorder == null || !recAudio) return;
            try { levelMeter.setAmplitude(recorder.getMaxAmplitude()); } catch (Exception ignored) {}
            ui.postDelayed(this, 50);
        }
    };
    private boolean recAudio = false;

    // ---- video
    private static final String[] RES_L = {"720p", "1080p", "4K"};
    private static final int[][] RES_WH = {{1280, 720}, {1920, 1080}, {3840, 2160}};
    private static final int[] FPS_V = {24, 30, 60};
    private static final String[] SPEED_L = {"Normal", "Slow-mo 4x (120 fps, 1080p)", "Slow-mo 8x (240 fps, 720p)",
            "Time-lapse 5x", "Time-lapse 10x", "Time-lapse 30x", "Time-lapse 60x"};
    private static final int[] LAPSE_V = {1, 1, 1, 5, 10, 30, 60};
    private boolean highSpeed = false;
    private int hsFps = 120, hsLow = 120;
    private ImageReader hsDummy;
    private Surface hsRecSurface;
    private Runnable hsAfterConfig;
    private boolean hsRecording = false, frontCam = false;
    private static final String[] STAB_L = {"Mati", "EIS bawaan HP", "Gyro halus", "Gyro kuat", "Gyro super"};
    private static final float[] STAB_TAU = {0, 0, 0.25f, 0.6f, 1.2f};
    private static final float[] STAB_CROP = {1, 1, 0.9f, 0.82f, 0.74f};
    private static final String[] HORIZON_L = {"Mati", "Lurus ±45°", "Kunci 360°"};
    private static final String[] OIS_L = {"Auto", "Nyala", "Mati"};
    private static final String[] AUDIO_L = {"Mikrofon", "Tanpa suara"};
    private Stabilizer stab;
    private VideoPipe pipe;
    private TextureView videoView;
    private Surface pipeIn;
    private Size videoBuf;
    private int recW, recH;
    private float baseHalfLong = 0.6f, baseHalfShort = 0.34f;
    private boolean tsRealtime = true, hasOis = false, hasVideoEis = false;
    private int maxFps = 30;
    private MediaRecorder recorder;
    private volatile boolean recording = false;
    private Uri recUri;
    private File recFile;
    private ParcelFileDescriptor recPfd;
    private long recStartMs;
    private ValueAnimator zoomAnim;
    private final Runnable recTick = new Runnable() {
        @Override public void run() {
            if (!recording) return;
            refreshStatus();
            ui.postDelayed(this, 500);
        }
    };

    private static class Exp {
        boolean manual;
        int iso;
        long exp;
        boolean lock;
    }

    // ================================================================== siklus hidup

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        I18n.apply(getWindow().getDecorView());
        OpenCVLoader.initLocal();
        manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        sensors = (SensorManager) getSystemService(Context.SENSOR_SERVICE);

        texture = findViewById(R.id.texture);
        // Kotak pratinjau harus persis seukuran kamera (rasio tetap); kalau tidak, lapisan video GPU
        // ikut melebar penuh dan gambarnya tertarik/gepeng.
        texture.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            View box = (View) v.getParent();
            android.view.ViewGroup.LayoutParams lp = box.getLayoutParams();
            int w = r - l, h = b - t;
            if (w > 0 && h > 0 && (lp.width != w || lp.height != h)) {
                lp.width = w;
                lp.height = h;
                box.post(box::requestLayout);
            }
        });
        peakView = findViewById(R.id.peakView);
        overlay = findViewById(R.id.overlay);
        histo = findViewById(R.id.histo);
        tvStatus = findViewById(R.id.tvStatus);
        tvDial = findViewById(R.id.tvDial);
        tvRange = findViewById(R.id.tvRange);
        tvCount = findViewById(R.id.tvCount);
        tvFormat = findViewById(R.id.tvFormat);
        ivGallery = findViewById(R.id.ivGallery);
        btnShutter = findViewById(R.id.btnShutter);
        btnBracket = findViewById(R.id.btnBracket);
        btnLoupe = findViewById(R.id.btnLoupe);
        btnMore = findViewById(R.id.btnMore);
        tvLoupe = findViewById(R.id.tvLoupe);
        ruler = findViewById(R.id.ruler);
        btnAuto = findViewById(R.id.btnAuto);
        rangeBar = findViewById(R.id.rangeBar);
        zoomRow = findViewById(R.id.zoomRow);
        zoomWheel = findViewById(R.id.zoomWheel);
        zoomWheel.setListener(z -> {
            zoomRatio = z;
            onZoomChanged();
            highlightZoom();
        }, () -> { zoomRow.setVisibility(View.VISIBLE); tvDial.setVisibility(View.VISIBLE); });
        thumbRow = findViewById(R.id.thumbRow);
        thumbScroll = findViewById(R.id.thumbScroll);
        chips = new TextView[]{findViewById(R.id.chipIso), findViewById(R.id.chipSs), findViewById(R.id.chipEv),
                findViewById(R.id.chipMf), findViewById(R.id.chipWb)};
        tgPeak = findViewById(R.id.btnPeak);
        tgZebra = findViewById(R.id.tgZebra);
        tgHisto = findViewById(R.id.tgHisto);
        tgGrid = findViewById(R.id.tgGrid);
        tgLevel = findViewById(R.id.tgLevel);

        frameCount = Math.max(3, Math.min(100, Prefs.get(this, Prefs.FRAMES, 15)));
        rangeBar.setRange(Prefs.getF(this, Prefs.NEAR, 0.8f), Prefs.getF(this, Prefs.FAR, 0.2f));

        texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
        });

        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                pivotX = e.getX();
                pivotY = e.getY();
                startAf(e.getX(), e.getY());
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                resetAuto();
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                pivotX = e.getX();
                pivotY = e.getY();
                autoLoupeOn = false;
                setLoupe(!loupe);
            }
        });
        texture.setOnTouchListener((v, ev) -> gd.onTouchEvent(ev));

        for (int i = 0; i < chips.length; i++) {
            final int p = i;
            chips[i].setOnClickListener(v -> selectParam(p));
        }
        ruler.setListener(new RulerView.Listener() {
            @Override public void onValue(float v) { onDial(Math.round(v * 1000)); }
            @Override public void onStart() { if (selected == P_MF) autoLoupeStart(); }
            @Override public void onStop() { if (selected == P_MF) autoLoupeStop(); }
        });
        btnAuto.setOnClickListener(v -> onAutoButton());

        rangeBar.setListener((near, far, which, done) -> {
            Prefs.setF(this, Prefs.NEAR, near);
            Prefs.setF(this, Prefs.FAR, far);
            setFocusNorm(which == 0 ? near : far, true);
            updateRangeLabel();
            if (!done) autoLoupeStart(); else autoLoupeStop();
        });
        findViewById(R.id.btnNear).setOnClickListener(v -> {
            rangeBar.setRange(focusNorm, rangeBar.getFar());
            Prefs.setF(this, Prefs.NEAR, focusNorm);
            updateRangeLabel();
        });
        findViewById(R.id.btnFar).setOnClickListener(v -> {
            rangeBar.setRange(rangeBar.getNear(), focusNorm);
            Prefs.setF(this, Prefs.FAR, focusNorm);
            updateRangeLabel();
        });
        tvCount.setOnClickListener(v -> pickFrames());
        btnBracket.setOnClickListener(v -> {
            setMode(camMode == MODE_STACK ? MODE_PHOTO : MODE_STACK);
            toast(camMode == MODE_STACK ? "Mode Focus Bracketing: shutter memotret " + frameCount + " foto lalu stack"
                    : "Mode foto biasa");
        });

        // ---- mode & video
        videoView = findViewById(R.id.videoView);
        bracketCard = findViewById(R.id.bracketCard);
        videoCard = findViewById(R.id.videoCard);
        modeTabs = new TextView[]{findViewById(R.id.modePhoto), findViewById(R.id.modeVideo), findViewById(R.id.modeStack)};
        for (int i = 0; i < modeTabs.length; i++) {
            final int m = i;
            modeTabs[i].setOnClickListener(v -> setMode(m));
        }
        vRes = findViewById(R.id.vRes);
        vFps = findViewById(R.id.vFps);
        vSpeed = findViewById(R.id.vSpeed);
        vAudio = findViewById(R.id.vAudio);
        vStab = findViewById(R.id.vStab);
        vHorizon = findViewById(R.id.vHorizon);
        vOis = findViewById(R.id.vOis);
        vColor = findViewById(R.id.vColor);
        vRes.setOnClickListener(v -> pickVideoOpt("Resolusi video", RES_L, "vRes", 1, true));
        vFps.setOnClickListener(v -> pickVideoOpt("Frame rate", new String[]{"24 fps (sinematik)", "30 fps", "60 fps (halus)"}, "vFps", 1, true));
        vSpeed.setOnClickListener(v -> pickVideoOpt("Kecepatan", SPEED_L, "vSpeed", 0, true));
        vAudio.setOnClickListener(v -> pickVideoOpt("Suara", AUDIO_L, "vAudio", 0, false));
        vStab.setOnClickListener(v -> pickVideoOpt("Stabilisasi (smooth)", STAB_L, "vStab", 2, false));
        vHorizon.setOnClickListener(v -> pickVideoOpt("Kunci cakrawala", HORIZON_L, "vHorizon", 0, false));
        vOis.setOnClickListener(v -> pickVideoOpt("OIS (stabilisasi optik lensa)", OIS_L, "vOis", 0, false));
        vColor.setOnClickListener(v -> pickColor());
        lookCard = findViewById(R.id.lookCard);
        proPanel = findViewById(R.id.proPanel);
        btnPanel = findViewById(R.id.btnPanel);
        btnPanel.setOnClickListener(v -> {
            Prefs.set(this, "panel" + camMode, panelOpen() ? 0 : 1);
            applyPanel();
        });
        lColor = findViewById(R.id.lColor);
        lCurve = findViewById(R.id.lCurve);
        lMark = findViewById(R.id.lMark);
        levelMeter = findViewById(R.id.levelMeter);
        lBokeh = findViewById(R.id.lBokeh);
        lLive = findViewById(R.id.lLive);
        lBokeh.setOnClickListener(v -> pickBokeh());
        lLive.setOnClickListener(v -> {
            if (busy || recording) return;
            Prefs.set(this, "live", Prefs.get(this, "live", 0) == 1 ? 0 : 1);
            refreshLookPills();
            if (camMode == MODE_PHOTO) applyLive();
            toast(Prefs.get(this, "live", 0) == 1
                    ? "Live Photo nyala: tiap foto menyimpan klip 1,5 dtk sebelum & sesudah jepretan."
                    : "Live Photo mati.");
        });
        lColor.setOnClickListener(v -> pickColor());
        lCurve.setOnClickListener(v -> showCurveEditor());
        lMark.setOnClickListener(v -> showWatermark());
        stab = new Stabilizer(sensors);
        videoView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { if (pipe != null) pipe.setPreview(s, w, h); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { if (pipe != null) pipe.setPreviewSize(w, h); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { if (pipe != null) pipe.setPreview(null, 0, 0); return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
        });
        videoView.setOnTouchListener((v, ev) -> gd.onTouchEvent(ev));
        tvFormat.setOnClickListener(v -> {
            int f = Prefs.format(this) == 0 ? 1 : 0;
            Prefs.set(this, Prefs.FORMAT, f);
            tvFormat.setText(f == 1 ? "PNG" : "JPEG");
        });
        ivGallery.setClipToOutline(true);
        ivGallery.setOnClickListener(v -> openLastResult());
        ivGallery.setOnLongClickListener(v -> { pickFromGallery(); return true; });

        tgPeak.setOnClickListener(v -> { peaking = !peaking; refreshToggles(); });
        tgZebra.setOnClickListener(v -> { zebra = !zebra; refreshToggles(); });
        tgHisto.setOnClickListener(v -> { histogram = !histogram; refreshToggles(); });
        tgGrid.setOnClickListener(v -> { grid = !grid; overlay.setGrid(grid); refreshToggles(); });
        tgLevel.setOnClickListener(v -> { level = !level; overlay.setLevel(level); registerLevel(); refreshToggles(); });

        btnLoupe.setOnClickListener(v -> { autoLoupeOn = false; setLoupe(!loupe); });
        btnShutter.setOnClickListener(v -> shutter());
        btnMore.setOnClickListener(this::showMore);

        orientListener = new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int o) {
                if (o == ORIENTATION_UNKNOWN) return;
                deviceDeg = ((o + 45) / 90 * 90) % 360;
            }
        };

        cameraId = defaultCamera();
        camMode = Prefs.get(this, "camMode", Prefs.get(this, "bracketMode", 1) == 1 ? MODE_STACK : MODE_PHOTO);
        manualFocus = camMode == MODE_STACK;
        tvFormat.setText(Prefs.format(this) == 1 ? "PNG" : "JPEG");
        setFrames(frameCount);
        applyMode();
        refreshVideoPills();
        refreshToggles();
    }

    @Override
    protected void onResume() {
        super.onResume();
        startThreads();
        if (orientListener.canDetectOrientation()) orientListener.enable();
        registerLevel();
        loadGalleryThumb();
        applyStabSettings();
        if (camMode == MODE_VIDEO) stab.start();
        resumed = true;
        manager.registerAvailabilityCallback(availCb, uiH);
        if (texture.isAvailable()) openCamera();
    }

    // ================================================================== shutter, mode, galeri

    private void shutter() {
        if (camMode == MODE_VIDEO) toggleRecord();
        else if (camMode == MODE_STACK) startStack();
        else takePhoto();
    }

    private void setMode(int m) {
        if (m == camMode) return;
        if (busy || recording) { toast("Tunggu sampai selesai dulu."); return; }
        boolean reopen = true;    // tiap mode punya susunan aliran kamera sendiri
        camMode = m;
        Prefs.set(this, "camMode", m);
        if (m == MODE_STACK) manualFocus = true;
        else if (hasContAf) manualFocus = false;
        applyMode();
        if (m == MODE_VIDEO && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                && Prefs.get(this, "vAudio", 0) == 0) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        }
        if (reopen) reopenCamera(); else updatePreview();
    }

    private void applyMode() {
        boolean video = camMode == MODE_VIDEO, stack = camMode == MODE_STACK;
        if (tvDial != null) { syncDial(); updateDialLabel(); }
        for (int i = 0; i < modeTabs.length; i++) {
            modeTabs[i].setTextColor(i == camMode ? Color.parseColor("#FFC94D") : Color.parseColor("#AEB3BD"));
            modeTabs[i].setBackgroundResource(i == camMode ? R.drawable.mode_sel : 0);
        }
        btnBracket.setActive(stack);
        btnShutter.setBackgroundResource(video ? (recording ? R.drawable.shutter_rec : R.drawable.shutter_video)
                : stack ? R.drawable.shutter_stack : R.drawable.shutter_photo);
        rangeBar.setAlpha(stack ? 1f : 0.45f);
        bracketCard.setVisibility(stack ? View.VISIBLE : View.GONE);
        videoCard.setVisibility(video ? View.VISIBLE : View.GONE);
        lookCard.setVisibility(stack ? View.GONE : View.VISIBLE);
        videoView.setVisibility(stack ? View.GONE : View.VISIBLE);
        if (pipe != null) pipe.setEisAllowed(video);
        applyBokeh();
        if (!video || !recording) levelMeter.setVisibility(View.GONE);
        refreshLookPills();
        tvFormat.setVisibility(video ? View.INVISIBLE : View.VISIBLE);
        applyPanel();
        if (video && loupe) setLoupe(false);
        if (video) stab.start(); else stab.stop();
        refreshStatus();
    }

    /** Panel pengaturan bisa disembunyikan seperti kamera bawaan. VIDEO: tertutup secara bawaan. */
    private boolean panelOpen() { return Prefs.get(this, "panel" + camMode, camMode == MODE_VIDEO ? 0 : 1) == 1; }

    private void applyPanel() {
        if (proPanel == null) return;
        boolean open = panelOpen();
        proPanel.setVisibility(open ? View.VISIBLE : View.GONE);
        btnPanel.setText(I18n.t(this, open ? "⌄  Sembunyikan" : "⌃  Pengaturan"));
    }

    private void reopenCamera() {
        closeCamera();
        if (camMode == MODE_STACK && pipe != null) { pipe.release(); pipe = null; pipeIn = null; }
        openCamera();
    }

    // ================================================================== pengaturan video

    private void pickVideoOpt(String title, String[] labels, String key, int def, boolean reopen) {
        if (recording) { toast("Hentikan rekaman dulu."); return; }
        int cur = Math.max(0, Math.min(labels.length - 1, Prefs.get(this, key, def)));
        new I18n.Dialog(this)
                .setTitle(title)
                .setSingleChoiceItems(labels, cur, (d, w) -> {
                    d.dismiss();
                    Prefs.set(this, key, w);
                    if (key.equals("vFps") && FPS_V[w] > maxFps && camMode == MODE_VIDEO) {
                        toast("Kamera ini membatasi video biasa ke " + maxFps + " fps. Untuk gerak super halus pakai "
                                + "Kecepatan → Slow-mo (120/240 fps).");
                    }
                    if (key.equals("vAudio") && w == 0
                            && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                    }
                    refreshVideoPills();
                    applyStabSettings();
                    if (reopen && camMode == MODE_VIDEO) reopenCamera(); else updatePreview();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void pickColor() {
        if (recording) { toast("Hentikan rekaman dulu."); return; }
        final List<String> names = Luts.names(this);
        final int extra = 3;
        String[] items = new String[names.size() + extra];
        int cur = Prefs.get(this, "vColor", 0);
        for (int i = 0; i < names.size(); i++) items[i] = (i == cur ? "● " : "    ") + names.get(i);
        boolean log = Prefs.get(this, "vLog", 0) == 1;
        items[names.size()] = "Fake Log (profil datar): " + (log ? "NYALA" : "mati");
        items[names.size() + 1] = "Kekuatan warna: " + Prefs.get(this, "vLutMix", 100) + "%";
        items[names.size() + 2] = "+ Impor LUT (.cube)…";
        new I18n.Dialog(this)
                .setTitle("Warna foto & video")
                .setItems(items, (d, w) -> {
                    if (w < names.size()) Prefs.set(this, "vColor", w);
                    else if (w == names.size()) Prefs.set(this, "vLog", log ? 0 : 1);
                    else if (w == names.size() + 1) {
                        int[] mixes = {25, 50, 75, 100};
                        int m = Prefs.get(this, "vLutMix", 100), k = 0;
                        for (int i = 0; i < mixes.length; i++) if (mixes[i] == m) k = (i + 1) % mixes.length;
                        Prefs.set(this, "vLutMix", mixes[k]);
                    } else { importLut(); return; }
                    applyColor();
                    refreshVideoPills();
                })
                .setNegativeButton("Tutup", null)
                .show();
    }

    private void importLut() {
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("*/*");
        try { startActivityForResult(it, REQ_LUT); } catch (Exception e) { toast("Tidak bisa membuka pemilih file."); }
    }

    private void applyColor() {
        if (pipe == null) return;
        final int idx = Prefs.get(this, "vColor", 0);
        final boolean log = Prefs.get(this, "vLog", 0) == 1;
        final float mix = Prefs.get(this, "vLutMix", 100) / 100f;
        final Luts.Adjust adj = Luts.Adjust.load(this);
        final VideoPipe p = pipe;
        new Thread(() -> {
            try {
                p.setColor(Luts.build(this, idx, mix, adj), log, 1f);
            } catch (Exception e) {
                toast("LUT gagal dimuat: " + e.getMessage());
                Prefs.set(this, "vColor", 0);
                runOnUiThread(this::refreshVideoPills);
            }
        }).start();
    }

    private void applyStabSettings() {
        int s = Prefs.get(this, "vStab", 2), hz = Prefs.get(this, "vHorizon", 0);
        boolean gyro = s >= 2 && stab.available();
        stab.configure(gyro, STAB_TAU[s], STAB_CROP[s], stab.available() ? hz : Stabilizer.HORIZON_OFF);
    }

    private void refreshVideoPills() {
        int res = Prefs.get(this, "vRes", 1), fps = Prefs.get(this, "vFps", 1), sp = Prefs.get(this, "vSpeed", 0);
        int st = Prefs.get(this, "vStab", 2), hz = Prefs.get(this, "vHorizon", 0), ois = Prefs.get(this, "vOis", 0);
        int au = Prefs.get(this, "vAudio", 0);
        List<String> names = Luts.names(this);
        int col = Math.min(Prefs.get(this, "vColor", 0), names.size() - 1);
        vRes.setText(pill("Resolusi", RES_L[res]));
        vFps.setText(pill("FPS", sp == 1 ? "120" : sp == 2 ? "240" : String.valueOf(FPS_V[fps])));
        String spl = SPEED_L[sp].replace("Time-lapse", "Lapse");
        if (spl.indexOf(" (") > 0) spl = spl.substring(0, spl.indexOf(" ("));
        vSpeed.setText(pill("Kecepatan", spl));
        vRes.setText(pill("Resolusi", sp == 1 ? "1080p" : sp == 2 ? "720p" : RES_L[res]));
        vAudio.setText(pill("Suara", sp == 0 ? AUDIO_L[au] : "—"));
        vStab.setText(pill("Smooth", STAB_L[st].replace("Gyro ", "")));
        vHorizon.setText(pill("Horizon", HORIZON_L[hz].replace("Lurus ", "")));
        vOis.setText(pill("OIS", OIS_L[ois]));
        String c = names.get(col).replace("LUT: ", "");
        if (c.indexOf(' ') > 0) c = c.substring(0, c.indexOf(' '));
        vColor.setText(pill("Warna", (Prefs.get(this, "vLog", 0) == 1 ? "Log+" : "") + c));
        refreshLookPills();
    }

    private void refreshLookPills() {
        if (lColor == null) return;
        List<String> names = Luts.names(this);
        int col = Math.min(Prefs.get(this, "vColor", 0), names.size() - 1);
        String c = names.get(col).replace("LUT: ", "");
        if (c.indexOf(" (") > 0) c = c.substring(0, c.indexOf(" ("));
        if (c.length() > 14) c = c.substring(0, 13) + "…";
        lColor.setText(pill("Warna", (Prefs.get(this, "vLog", 0) == 1 ? "Log + " : "") + c));
        lCurve.setText(pill("Kurva", Luts.Adjust.load(this).isIdentity() ? "Normal" : "Diubah"));
        lMark.setText(pill("Watermark", Watermark.on(this) ? "Nyala" : "Mati"));
        int bk = Math.max(0, Math.min(BOKEH_L.length - 1, Prefs.get(this, "bokeh", 0)));
        lBokeh.setText(pill("Bokeh", bk == 0 ? (Prefs.get(this, "depthView", 0) == 1 ? "Peta" : "Mati")
                : BOKEH_L[bk].replace(" (lembut)", "").replace(" (kuat)", "")));
        lLive.setText(pill("Live", Prefs.get(this, "live", 0) == 1 ? "Nyala" : "Mati"));
        lLive.setVisibility(camMode == MODE_PHOTO ? View.VISIBLE : View.GONE);
    }

    // ================================================================== kurva & watermark

    private void showCurveEditor() {
        if (recording) { toast("Hentikan rekaman dulu."); return; }
        final Luts.Adjust a = Luts.Adjust.load(this);
        final Luts.Adjust before = Luts.Adjust.load(this);
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (16 * dp), (int) (8 * dp), (int) (16 * dp), 0);
        final Runnable live = () -> { a.save(this); applyColorDebounced(); };
        final CurveView cv = new CurveView(this, a, live::run);
        box.addView(cv);
        final TextView tSat = new TextView(this), tTemp = new TextView(this);
        final SeekBar sSat = new SeekBar(this), sTemp = new SeekBar(this);
        for (Object[] o : new Object[][]{{tSat, sSat, a.sat, "Saturasi"}, {tTemp, sTemp, a.temp, "Suhu (dingin ↔ hangat)"}}) {
            TextView t = (TextView) o[0];
            SeekBar s = (SeekBar) o[1];
            t.setTextColor(Color.parseColor("#AEB3BD"));
            t.setPadding(0, (int) (12 * dp), 0, 0);
            s.setMax(200);
            s.setProgress((Integer) o[2] + 100);
            final String lbl = (String) o[3];
            t.setText(lbl + ": " + ((Integer) o[2]));
            s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar sb, int p, boolean u) {
                    if (sb == sSat) a.sat = p - 100; else a.temp = p - 100;
                    t.setText(lbl + ": " + (p - 100));
                    live.run();
                }
                @Override public void onStartTrackingTouch(SeekBar sb) {}
                @Override public void onStopTrackingTouch(SeekBar sb) {}
            });
            box.addView(t);
            box.addView(s);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        AlertDialog dlg = new I18n.Dialog(this)
                .setTitle("Kurva & penyesuaian")
                .setView(sv)
                .setPositiveButton("Selesai", (d, w) -> refreshLookPills())
                .setNeutralButton("Reset", null)
                .setNegativeButton("Batal", (d, w) -> { before.save(this); applyColor(); refreshLookPills(); })
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            a.reset();
            sSat.setProgress(100);
            sTemp.setProgress(100);
            cv.invalidate();
            live.run();
        }));
        dlg.setOnDismissListener(d -> refreshLookPills());
        dlg.show();
    }

    private final Runnable colorDebounce = this::applyColor;

    private void applyColorDebounced() {
        ui.removeCallbacks(colorDebounce);
        ui.postDelayed(colorDebounce, 60);
    }

    private void showWatermark() {
        if (recording) { toast("Hentikan rekaman dulu."); return; }
        boolean on = Watermark.on(this), date = Watermark.withDate(this);
        String[] items = {"Watermark: " + (on ? "NYALA" : "mati"), "Teks: " + Watermark.text(this),
                "Tanggal & jam: " + (date ? "tampil" : "sembunyi")};
        new I18n.Dialog(this)
                .setTitle("Watermark (foto & video)")
                .setItems(items, (d, w) -> {
                    if (w == 0) Prefs.set(this, "wmOn", on ? 0 : 1);
                    else if (w == 2) Prefs.set(this, "wmDate", date ? 0 : 1);
                    else { editWatermarkText(); return; }
                    applyMark();
                    refreshLookPills();
                    showWatermark();
                })
                .setNegativeButton("Tutup", null)
                .show();
    }

    private void editWatermarkText() {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setText(Watermark.text(this));
        et.setSelectAllOnFocus(true);
        FrameLayout fl = new FrameLayout(this);
        int p = (int) (20 * getResources().getDisplayMetrics().density);
        fl.setPadding(p, p / 2, p, 0);
        fl.addView(et);
        new I18n.Dialog(this)
                .setTitle("Teks watermark")
                .setView(fl)
                .setPositiveButton("Simpan", (d, w) -> {
                    String s = et.getText().toString().trim();
                    if (s.length() > 40) s = s.substring(0, 40);
                    Prefs.setS(this, "wmText", s);
                    if (!Watermark.on(this)) Prefs.set(this, "wmOn", 1);
                    applyMark();
                    refreshLookPills();
                    showWatermark();
                })
                .setNegativeButton("Batal", (d, w) -> showWatermark())
                .show();
    }

    private void applyMark() {
        if (pipe == null) return;
        try { pipe.setMark(Watermark.render(this)); } catch (Exception ignored) {}
    }

    private CharSequence pill(String label, String value) {
        label = I18n.t(this, label);
        value = I18n.t(this, value);
        SpannableString sp = new SpannableString(label + "\n" + value);
        int n = label.length();
        sp.setSpan(new ForegroundColorSpan(Color.parseColor("#AEB3BD")), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new RelativeSizeSpan(0.85f), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), n + 1, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sp;
    }

    /** Ukuran video potret yang didukung encoder H.264 HP ini (turun resolusi kalau perlu). */
    private int[] encoderSize(int w, int h) {
        try {
            for (MediaCodecInfo ci : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (!ci.isEncoder()) continue;
                for (String t : ci.getSupportedTypes()) {
                    if (!t.equalsIgnoreCase("video/avc")) continue;
                    MediaCodecInfo.VideoCapabilities vc = ci.getCapabilitiesForType(t).getVideoCapabilities();
                    if (vc != null && vc.isSizeSupported(h, w)) return new int[]{h, w};
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    // ================================================================== perekaman video

    private void toggleRecord() {
        if (recording) stopRecording(); else startRecording();
    }

    private void startRecording() {
        if (busy || pipe == null || session == null) return;
        int sp = Prefs.get(this, "vSpeed", 0);
        boolean audio = sp == 0 && Prefs.get(this, "vAudio", 0) == 0
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        int fps = sp == 0 ? maxFpsUsed() : 30;
        int hint = Prefs.get(this, "vHorizon", 0) == Stabilizer.HORIZON_360 && stab.isEnabled() ? 0 : deviceDeg;
        // Slow-mo 120/240: kamera menulis langsung ke encoder (semua frame), MediaRecorder meregangkan waktunya.
        boolean direct = highSpeed && (sp == 1 || sp == 2);
        if (direct) hint = frontCam ? (sensorOrientation - deviceDeg + 360) % 360 : (sensorOrientation + deviceDeg) % 360;
        String name = "Video_" + Util.stamp() + ".mp4";
        MediaRecorder mr = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
        try {
            if (audio) mr.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
            mr.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                v.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/FokusStack");
                v.put(MediaStore.Video.Media.IS_PENDING, 1);
                recUri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                if (recUri == null) throw new IOException("tidak bisa membuat file video");
                recPfd = getContentResolver().openFileDescriptor(recUri, "rw");
                mr.setOutputFile(recPfd.getFileDescriptor());
            } else {
                File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "FokusStack");
                //noinspection ResultOfMethodCallIgnored
                d.mkdirs();
                recFile = new File(d, name);
                mr.setOutputFile(recFile.getAbsolutePath());
            }
            mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            if (direct) {
                mr.setVideoSize(videoBuf.getWidth(), videoBuf.getHeight());
                mr.setCaptureRate(hsFps);
                mr.setVideoFrameRate(30);
            } else {
                mr.setVideoSize(recW, recH);
                mr.setVideoFrameRate(fps);
            }
            long px = (long) recW * recH;
            int br = px >= 8_000_000 ? 50_000_000 : px >= 2_000_000 ? 20_000_000 : 10_000_000;
            if (fps >= 60 && sp == 0) br = br * 3 / 2;
            mr.setVideoEncodingBitRate(br);
            if (audio) {
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                mr.setAudioSamplingRate(48000);
                mr.setAudioChannels(2);
                mr.setAudioEncodingBitRate(192_000);
            }
            mr.setOrientationHint(hint);
            mr.prepare();
            Surface enc = mr.getSurface();
            recorder = mr;
            if (direct) {
                // sesi baru dengan surface encoder; rekaman dimulai begitu sesi siap
                hsRecording = true;
                hsRecSurface = enc;
                hsAfterConfig = () -> {
                    try { if (recorder == mr) mr.start(); }
                    catch (Exception ex) { toast("Rekam gagal: " + ex.getMessage()); stopRecording(); }
                };
                mr.setOnErrorListener((r, w, x) -> android.util.Log.w("FokusStack", "rekam error " + w + "/" + x));
                camHandler.post(this::createSession);
            } else {
                applyMark();      // tanggal & jam watermark = saat mulai merekam
                mr.start();
                pipe.startRecording(enc, recW, recH, sp == 0 || sp <= 2 ? VideoPipe.SPEED_NORMAL
                        : VideoPipe.SPEED_LAPSE, 1f, LAPSE_V[sp]);
            }
            recording = true;
            recAudio = audio;
            if (audio) {
                levelMeter.setVisibility(View.VISIBLE);
                ui.post(meterTick);
            }
            recStartMs = SystemClock.uptimeMillis();
            applyMode();
            ui.post(recTick);
        } catch (Exception e) {
            try { mr.release(); } catch (Exception ignored) {}
            cleanupRecFile(true);
            toast("Rekam gagal: " + e.getMessage());
        }
    }

    private int maxFpsUsed() {
        if (highSpeed) return hsFps;
        if (Prefs.get(this, "vSpeed", 0) != 0) return 30;
        return Math.min(maxFps, FPS_V[Prefs.get(this, "vFps", 1)]);
    }

    private void stopRecording() {
        if (!recording) return;
        recording = false;
        ui.removeCallbacks(recTick);
        ui.removeCallbacks(meterTick);
        levelMeter.setVisibility(View.GONE);
        boolean ok = true;
        boolean wasDirect = hsRecording;
        if (wasDirect) {
            hsAfterConfig = null;
            try { synchronized (reqLock) { if (session != null) { session.stopRepeating(); session.abortCaptures(); } } }
            catch (Exception ignored) {}
        }
        try { if (pipe != null) pipe.stopRecording(); } catch (Exception ignored) {}
        try { recorder.stop(); } catch (Exception e) { ok = false; }
        try { recorder.release(); } catch (Exception ignored) {}
        recorder = null;
        if (wasDirect) {
            hsRecording = false;
            hsRecSurface = null;
            if (device != null && camMode == MODE_VIDEO) camHandler.post(this::createSession);
        }
        cleanupRecFile(!ok);
        toast(ok ? "Video tersimpan di Galeri (Movies/FokusStack)" : "Video terlalu pendek, tidak disimpan");
        applyMode();
    }

    private void cleanupRecFile(boolean failed) {
        try { if (recPfd != null) recPfd.close(); } catch (Exception ignored) {}
        recPfd = null;
        if (recUri != null) {
            if (failed) {
                try { getContentResolver().delete(recUri, null, null); } catch (Exception ignored) {}
            } else {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Video.Media.IS_PENDING, 0);
                getContentResolver().update(recUri, v, null, null);
                Prefs.setS(this, Prefs.LAST_URI, recUri.toString());
                loadGalleryThumb();
            }
            recUri = null;
        }
        if (recFile != null) {
            if (failed) {
                //noinspection ResultOfMethodCallIgnored
                recFile.delete();
            } else {
                MediaScannerConnection.scanFile(this, new String[]{recFile.getAbsolutePath()}, new String[]{"video/mp4"},
                        (p, u) -> { if (u != null) { Prefs.setS(this, Prefs.LAST_URI, u.toString()); runOnUiThread(this::loadGalleryThumb); } });
            }
            recFile = null;
        }
    }

    // ================================================================== zoom halus

    private void animateZoom(float target) {
        if (zoomAnim != null) zoomAnim.cancel();
        int curve = Prefs.get(this, "zoomCurve", 1);
        if (curve == 0 || Math.abs(target - zoomRatio) < 0.01f) {
            zoomRatio = target;
            onZoomChanged();
            return;
        }
        float from = zoomRatio;
        zoomAnim = ValueAnimator.ofFloat(0f, 1f);
        zoomAnim.setDuration(curve == 2 ? 1400 : 380);
        zoomAnim.setInterpolator(new PathInterpolator(0.45f, 0f, 0.2f, 1f));
        // interpolasi logaritmis: kecepatan zoom terasa rata (2x→4x sama "jauh"nya dengan 1x→2x)
        zoomAnim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            zoomRatio = (float) (from * Math.pow(target / from, t));
            onZoomChanged();
        });
        zoomAnim.start();
    }

    private void onZoomChanged() {
        if (pipe != null) pipe.setZoomFov(baseHalfShort / zoomRatio, baseHalfLong / zoomRatio);
        updatePreview();
        refreshStatus();
    }

    private void pickFrames() {
        if (busy) return;
        NumberPicker np = new NumberPicker(this);
        np.setMinValue(3);
        np.setMaxValue(100);
        np.setValue(frameCount);
        np.setWrapSelectorWheel(false);
        new I18n.Dialog(this)
                .setTitle("Jumlah foto per bracket")
                .setView(np)
                .setPositiveButton("OK", (d, w) -> setFrames(np.getValue()))
                .setNegativeButton("Batal", null)
                .show();
    }

    private void loadGalleryThumb() {
        final String s = Prefs.getS(this, Prefs.LAST_URI);
        if (s == null) { ivGallery.setImageDrawable(null); return; }
        new Thread(() -> {
            try {
                Bitmap b;
                if (Build.VERSION.SDK_INT >= 29) {
                    b = getContentResolver().loadThumbnail(Uri.parse(s), new Size(192, 192), null);
                } else {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 16;
                    try (java.io.InputStream in = getContentResolver().openInputStream(Uri.parse(s))) {
                        b = BitmapFactory.decodeStream(in, null, o);
                    }
                }
                runOnUiThread(() -> ivGallery.setImageBitmap(b));
            } catch (Throwable t) {
                runOnUiThread(() -> ivGallery.setImageDrawable(null));
            }
        }).start();
    }

    private void openLastResult() {
        String s = Prefs.getS(this, Prefs.LAST_URI);
        if (s == null) { pickFromGallery(); return; }
        try {
            Intent it = new Intent(Intent.ACTION_VIEW);
            String type = getContentResolver().getType(Uri.parse(s));
            it.setDataAndType(Uri.parse(s), type != null ? type : "image/*");
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(it);
        } catch (Exception e) {
            pickFromGallery();
        }
    }

    // ------------------------------------------------ buka ulang kamera otomatis (mis. setelah buka kunci)
    private volatile boolean resumed = false;
    private int openFails = 0;
    private final Handler uiH = new Handler(android.os.Looper.getMainLooper());

    /** Coba buka kamera lagi bila aplikasi sedang tampil tapi kameranya belum terbuka. */
    private void retryCamera() {
        if (!resumed || device != null || opening || busy) return;
        if (camHandler == null) startThreads();
        if (texture.isAvailable()) openCamera();
    }

    private final Runnable retryLater = this::retryCamera;

    private void scheduleRetry(long ms) {
        uiH.removeCallbacks(retryLater);
        uiH.postDelayed(retryLater, ms);
    }

    // Kamera kembali bebas (mis. layar kunci selesai, atau aplikasi lain melepasnya) → buka lagi.
    private final CameraManager.AvailabilityCallback availCb = new CameraManager.AvailabilityCallback() {
        @Override public void onCameraAvailable(String id) { if (id.equals(cameraId)) scheduleRetry(150); }
        @Override public void onCameraAccessPrioritiesChanged() { scheduleRetry(300); }
    };

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) { openFails = 0; scheduleRetry(200); }   // layar kunci baru saja ditutup
    }

    @Override
    protected void onPause() {
        resumed = false;
        uiH.removeCallbacks(retryLater);
        try { manager.unregisterAvailabilityCallback(availCb); } catch (Exception ignored) {}
        orientListener.disable();
        sensors.unregisterListener(this);
        if (recording) stopRecording();
        closeCamera();
        stab.stop();
        if (pipe != null) { pipe.release(); pipe = null; pipeIn = null; }
        // thread kamera TIDAK dihentikan di sini: kabar "kamera terbuka" yang datang terlambat harus
        // tetap diterima supaya kameranya bisa ditutup lagi (kalau tidak, kamera tertahan setelah buka kunci).
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        uiH.removeCallbacksAndMessages(null);
        stopThreads();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (texture.isAvailable()) openCamera();
            } else {
                toast("Izin kamera diperlukan.");
            }
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            int mode = Prefs.volume(this);
            if (mode == 2) return super.onKeyDown(keyCode, event);
            if (event.getRepeatCount() == 0) {
                if (camMode == MODE_VIDEO) toggleRecord();
                else if (mode == 0) startStack(); else takePhoto();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) && Prefs.volume(this) != 2) {
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private void startThreads() {
        if (camThread != null) return;   // sudah jalan
        camThread = new HandlerThread("kamera");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        anaThread = new HandlerThread("analisis");
        anaThread.start();
        anaHandler = new Handler(anaThread.getLooper());
        depthThread = new HandlerThread("kedalaman");
        depthThread.start();
        depthHandler = new Handler(depthThread.getLooper());
    }

    private void stopThreads() {
        if (depthThread != null) { depthThread.quitSafely(); depthThread = null; }
        camHandler = null; anaHandler = null; depthHandler = null;
        if (camThread != null) { camThread.quitSafely(); camThread = null; }
        if (anaThread != null) { anaThread.quitSafely(); anaThread = null; }
    }

    private String defaultCamera() {
        try {
            for (String id : manager.getCameraIdList()) {
                Integer f = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (f != null && f == CameraMetadata.LENS_FACING_BACK) return id;
            }
        } catch (Exception ignored) {}
        return "0";
    }

    // ================================================================== waterpas

    private void registerLevel() {
        sensors.unregisterListener(this);
        if (!level) return;
        Sensor s = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (s == null) s = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (s != null) sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_UI);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        overlay.setGravity(e.values[0], e.values[1], e.values[2]);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // ================================================================== buka / tutup kamera

    private void openCamera() {
        if (!resumed || device != null || opening) return;   // jangan buka kamera saat dijeda (mis. layar kunci)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            if (Build.VERSION.SDK_INT < 29) {
                requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_CAM);
            } else {
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
            }
            return;
        }
        if (camHandler == null) return;
        try {
            CameraCharacteristics c = manager.getCameraCharacteristics(cameraId);
            Integer so = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = so == null ? 90 : so;
            Float mf = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            maxDiopter = mf == null ? 0f : mf;
            int[] afModes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            boolean afOff = false;
            if (afModes != null) for (int x : afModes) if (x == CameraMetadata.CONTROL_AF_MODE_OFF) afOff = true;
            if (!afOff) maxDiopter = 0f;
            if (maxDiopter <= 0f) {
                toast("Kamera ini tidak mengizinkan fokus manual untuk aplikasi lain, jadi focus bracketing "
                        + "tidak bisa dipakai. Coba kamera lain (⋯ → Pilih kamera), atau gabungkan foto lewat "
                        + "Stack dari Galeri.");
            }
            Integer cal = c.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
            uncalibrated = cal != null && cal == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED;
            zoomRange = Build.VERSION.SDK_INT >= 30 ? c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) : null;
            cropZoom = false;
            if (zoomRange == null) {
                Float md = c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
                if (md != null && md > 1.01f) { zoomRange = new Range<>(1f, md); cropZoom = true; }
            }
            activeArray = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            Integer mr = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
            maxAfRegions = mr == null ? 0 : mr;
            int[] caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            manualSensor = false;
            if (caps != null) for (int x : caps) if (x == CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) manualSensor = true;
            isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            expRange = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            evRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
            int[] awb = c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES);
            List<Integer> modes = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (int k = 0; k < WB_ALL.length; k++) {
                boolean ok = k == 0;
                if (awb != null) for (int x : awb) if (x == WB_ALL[k]) ok = true;
                if (ok) { modes.add(WB_ALL[k]); labels.add(WB_ALL_L[k]); }
            }
            wbModes = new int[modes.size()];
            for (int k = 0; k < wbModes.length; k++) wbModes[k] = modes.get(k);
            wbLabels = labels.toArray(new String[0]);
            wbIdx = 0;
            activePhys = null;
            if (!manualSensor) manualExp = false;

            hasContAf = false;
            if (afModes != null) for (int x : afModes) if (x == CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE) hasContAf = true;
            if (!hasContAf) manualFocus = true;
            int[] oisM = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
            hasOis = false;
            if (oisM != null) for (int x : oisM) if (x == CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) hasOis = true;
            int[] vsM = c.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
            hasVideoEis = false;
            if (vsM != null) for (int x : vsM) if (x == CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) hasVideoEis = true;

            StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) throw new IllegalStateException("tidak ada konfigurasi stream");
            boolean video = camMode == MODE_VIDEO;
            previewSize = choose(map.getOutputSizes(SurfaceTexture.class), 1920);
            Size yuv = video ? choose169(map.getOutputSizes(ImageFormat.YUV_420_888), 960)
                    : choose(map.getOutputSizes(ImageFormat.YUV_420_888), 800);
            Size jpg = chooseByArea(map.getOutputSizes(ImageFormat.JPEG), maxPhotoArea());
            if (video) setupVideo(c, map);
            else if (camMode == MODE_PHOTO) {
                videoBuf = previewSize;
                highSpeed = false;
                setupPipe(c);
            }

            yuvReader = ImageReader.newInstance(yuv.getWidth(), yuv.getHeight(), ImageFormat.YUV_420_888, 2);
            yuvReader.setOnImageAvailableListener(this::onYuv, anaHandler);
            jpegReader = ImageReader.newInstance(jpg.getWidth(), jpg.getHeight(), ImageFormat.JPEG, 3);
            jpegReader.setOnImageAvailableListener(this::onJpeg, camHandler);

            if (video) texture.setAspectRatio(videoBuf.getHeight(), videoBuf.getWidth());
            else texture.setAspectRatio(previewSize.getHeight(), previewSize.getWidth());
            zoomRatio = 1f;
            setupControlsForCamera();
            opening = true;
            manager.openCamera(cameraId, stateCb, camHandler);
        } catch (Exception e) {
            opening = false;
            // saat HP terkunci sistem menolak kamera: coba lagi diam-diam, pesan hanya kalau terus gagal
            if (++openFails >= 4) toast("Gagal membuka kamera " + cameraId + ": " + e.getMessage());
            if (openFails < 8) scheduleRetry(1500);
        }
    }

    private void setupVideo(CameraCharacteristics c, StreamConfigurationMap map) {
        int res = Prefs.get(this, "vRes", 1);
        int[] enc = null;
        for (int r = res; r >= 0 && enc == null; r--) {
            videoBuf = choose169(map.getOutputSizes(SurfaceTexture.class), RES_WH[r][0]);
            enc = encoderSize(videoBuf.getWidth(), videoBuf.getHeight());
            if (enc != null && r != res) toast("Resolusi " + RES_L[res] + " tidak didukung, memakai " + RES_L[r]);
        }
        if (enc == null) enc = new int[]{videoBuf.getHeight(), videoBuf.getWidth()};

        // Slow-mo sungguhan: sesi kamera high-speed (120/240 fps)
        highSpeed = false;
        int sp = Prefs.get(this, "vSpeed", 0);
        if (sp == 1 || sp == 2) {
            int want = sp == 1 ? 120 : 240;
            Size best = null;
            try {
                for (Size s : map.getHighSpeedVideoSizes()) {
                    for (Range<Integer> r : map.getHighSpeedVideoFpsRangesFor(s)) {
                        if (r.getLower() == want && r.getUpper() == want
                                && (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight())
                                && s.getWidth() <= 1920) best = s;
                    }
                }
            } catch (Exception ignored) {}
            int[] e2 = best == null ? null : encoderSize(best.getWidth(), best.getHeight());
            if (best != null && e2 != null) {
                highSpeed = true;
                hsFps = want;
                hsLow = want;
                videoBuf = best;
                enc = e2;
            } else {
                toast("Slow-mo " + want + " fps tidak didukung kamera ini; merekam kecepatan normal.");
            }
        }
        recW = enc[0];
        recH = enc[1];

        maxFps = 30;
        Range<Integer>[] fr = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if (fr != null) for (Range<Integer> r : fr) maxFps = Math.max(maxFps, r.getUpper());
        long minDur = map.getOutputMinFrameDuration(SurfaceTexture.class, videoBuf);
        if (minDur > 0) maxFps = Math.min(maxFps, (int) Math.round(1e9 / minDur));
        setupPipe(c);
    }

    /** Pipa GPU untuk pratinjau FOTO/VIDEO (warna, kurva, watermark; stabilisasi hanya di VIDEO). */
    private void setupPipe(CameraCharacteristics c) {
        android.util.SizeF phys = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        float[] fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        if (phys != null && fl != null && fl.length > 0 && fl[0] > 0) {
            baseHalfLong = phys.getWidth() / 2f / fl[0];
        } else {
            baseHalfLong = 0.62f;   // ±64° horizontal
        }
        baseHalfShort = baseHalfLong * videoBuf.getHeight() / videoBuf.getWidth();
        Integer tsSrc = c.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
        tsRealtime = tsSrc != null && tsSrc == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
        Integer facing = c.get(CameraCharacteristics.LENS_FACING);
        boolean front = facing != null && facing == CameraMetadata.LENS_FACING_FRONT;
        frontCam = front;

        if (pipe == null) pipe = new VideoPipe(stab);
        pipeIn = pipe.cameraSurface(videoBuf.getWidth(), videoBuf.getHeight());
        pipe.setGeometry(baseHalfShort, baseHalfLong, sensorOrientation, front, tsRealtime);
        pipe.setEisAllowed(camMode == MODE_VIDEO);
        pipe.setPreviewEvery(highSpeed ? Math.max(1, hsFps / 30) : 1);
        if (videoView.isAvailable()) pipe.setPreview(videoView.getSurfaceTexture(), videoView.getWidth(), videoView.getHeight());
        applyColor();
        applyMark();
        applyBokeh();
        applyLive();
        applyStabSettings();
    }

    private static Size choose169(Size[] sizes, int maxW) {
        Size best = null;
        for (Size s : sizes) {
            if (s.getWidth() * 9 != s.getHeight() * 16 || s.getWidth() > maxW) continue;
            if (best == null || s.getWidth() > best.getWidth()) best = s;
        }
        return best != null ? best : choose(sizes, maxW);
    }

    private void closeCamera() {
        if (recording) stopRecording();
        stopLive();
        synchronized (reqLock) {
            try { if (session != null) session.close(); } catch (Exception ignored) {}
            session = null;
            try { if (device != null) device.close(); } catch (Exception ignored) {}
            device = null;
        }
        if (yuvReader != null) { yuvReader.close(); yuvReader = null; }
        if (hsDummy != null) { hsDummy.close(); hsDummy = null; }
        if (jpegReader != null) { jpegReader.close(); jpegReader = null; }
        opening = false;
    }

    private final CameraDevice.StateCallback stateCb = new CameraDevice.StateCallback() {
        @Override public void onOpened(CameraDevice d) {
            opening = false;
            if (!resumed) { d.close(); android.util.Log.i("FokusKamera", "terbuka saat dijeda, ditutup lagi"); return; }
            openFails = 0; device = d; createSession();
        }
        @Override public void onDisconnected(CameraDevice d) {
            opening = false; d.close(); device = null;
            runOnUiThread(() -> scheduleRetry(800));
        }
        @Override public void onError(CameraDevice d, int error) {
            opening = false;
            d.close();
            device = null;
            // ERROR_CAMERA_DISABLED / IN_USE biasa terjadi saat HP terkunci: diam saja, coba lagi nanti.
            if (error != ERROR_CAMERA_DISABLED && error != ERROR_CAMERA_IN_USE && error != ERROR_MAX_CAMERAS_IN_USE)
                toast("Kamera error (" + error + ")");
            runOnUiThread(() -> scheduleRetry(800));
        }
    };

    @SuppressWarnings("deprecation")
    private void createSession() {
        try {
            SurfaceTexture st = texture.getSurfaceTexture();
            if (st == null) return;
            List<Surface> outs;
            if (camMode == MODE_VIDEO && pipeIn != null && highSpeed) {
                // HAL Qualcomm memilih jalur HFR yang benar (AE jalan) hanya bila ada aliran "video encoder".
                // Aliran tiruan ini cukup dikonfigurasi, tidak pernah diisi; gambar tetap lewat pipa GPU.
                List<Surface> hs = new ArrayList<>();
                hs.add(pipeIn);
                if (hsRecSurface != null) {
                    hs.add(hsRecSurface);       // merekam: frame penuh 120/240 langsung ke encoder
                } else if (Build.VERSION.SDK_INT >= 29) {
                    if (hsDummy != null) hsDummy.close();
                    hsDummy = ImageReader.newInstance(videoBuf.getWidth(), videoBuf.getHeight(), ImageFormat.PRIVATE, 2,
                            android.hardware.HardwareBuffer.USAGE_VIDEO_ENCODE);
                    hsDummy.setOnImageAvailableListener(r -> { Image im = r.acquireLatestImage(); if (im != null) im.close(); }, camHandler);
                    hs.add(hsDummy.getSurface());
                }
                final Runnable after = hsAfterConfig;
                hsAfterConfig = null;
                device.createConstrainedHighSpeedCaptureSession(hs,
                        new CameraCaptureSession.StateCallback() {
                            @Override public void onConfigured(CameraCaptureSession s) {
                                synchronized (reqLock) { session = s; }
                                updatePreview();
                                if (after != null) ui.post(after);
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession s) {
                                toast("Mode slow-mo gagal disiapkan kamera");
                            }
                        }, camHandler);
                return;
            }
            if (camMode == MODE_VIDEO && pipeIn != null) {
                outs = Arrays.asList(pipeIn, yuvReader.getSurface());
            } else if (camMode == MODE_PHOTO && pipeIn != null) {
                outs = Arrays.asList(pipeIn, yuvReader.getSurface(), jpegReader.getSurface());
            } else {
                st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
                previewSurface = new Surface(st);
                outs = Arrays.asList(previewSurface, yuvReader.getSurface(), jpegReader.getSurface());
            }
            device.createCaptureSession(outs,
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            synchronized (reqLock) { session = s; }
                            updatePreview();
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) { toast("Konfigurasi kamera gagal"); }
                    }, camHandler);
        } catch (Exception e) {
            toast("Sesi kamera gagal: " + e.getMessage());
        }
    }

    /** Batasi resolusi foto sesuai RAM HP supaya penggabungan tidak kehabisan memori. */
    private long maxPhotoArea() {
        android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        double gb = mi.totalMem / 1e9;
        if (gb < 3.2) return 5_200_000L;    // HP RAM 2–3 GB: ±5 MP
        if (gb < 4.5) return 8_500_000L;    // RAM 4 GB: ±8 MP
        return 13_000_000L;                 // RAM 6 GB ke atas: ±12 MP
    }

    private static Size choose(Size[] sizes, int maxW) {
        Size best = null;
        for (Size s : sizes) {
            if (s.getWidth() * 3 != s.getHeight() * 4 || s.getWidth() > maxW) continue;
            if (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight()) best = s;
        }
        if (best != null) return best;
        for (Size s : sizes) {
            if (s.getWidth() > maxW) continue;
            if (best == null || (long) s.getWidth() * s.getHeight() > (long) best.getWidth() * best.getHeight()) best = s;
        }
        return best != null ? best : sizes[0];
    }

    private static Size chooseByArea(Size[] sizes, long maxArea) {
        Size best = null;
        for (Size s : sizes) {
            long a = (long) s.getWidth() * s.getHeight();
            if (s.getWidth() * 3 != s.getHeight() * 4 || a > maxArea) continue;
            if (best == null || a > (long) best.getWidth() * best.getHeight()) best = s;
        }
        if (best != null) return best;
        for (Size s : sizes) {
            long a = (long) s.getWidth() * s.getHeight();
            if (a > maxArea) continue;
            if (best == null || a > (long) best.getWidth() * best.getHeight()) best = s;
        }
        return best != null ? best : sizes[0];
    }

    // ================================================================== permintaan kamera

    private float focusDiopter() { return focusNorm * maxDiopter; }

    private Exp currentExp() {
        Exp e = new Exp();
        e.manual = manualExp;
        e.iso = iso;
        e.exp = expNs;
        e.lock = false;
        return e;
    }

    private void updatePreview() {
        if (busy) return;
        setRepeating(focusDiopter(), currentExp());
    }

    private void setRepeating(float diopter, Exp e) {
        synchronized (reqLock) {
            if (session == null || device == null) return;
            try {
                CaptureRequest.Builder b = previewRequest();
                applyCommon(b, diopter, e);
                if (session instanceof android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession) {
                    session.setRepeatingBurst(((android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession) session)
                            .createHighSpeedRequestList(b.build()), previewCb, camHandler);
                } else {
                    session.setRepeatingRequest(b.build(), previewCb, camHandler);
                }
            } catch (Exception ex) {
                android.util.Log.w("FokusStack", "permintaan pratinjau ditolak", ex);
            }
        }
    }

    /** Permintaan pratinjau: ke layar biasa, atau ke pipa GPU di mode VIDEO. */
    private CaptureRequest.Builder previewRequest() throws Exception {
        boolean video = camMode == MODE_VIDEO && pipeIn != null;
        boolean viaPipe = camMode != MODE_STACK && pipeIn != null;
        CaptureRequest.Builder b = device.createCaptureRequest(video ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(viaPipe ? pipeIn : previewSurface);
        if (!(video && highSpeed)) b.addTarget(yuvReader.getSurface());
        else if (hsVideoTarget() != null) b.addTarget(hsVideoTarget());
        return b;
    }

    /** Aliran "video" untuk sesi high-speed: encoder MediaRecorder saat merekam, penampung tiruan saat tidak. */
    private Surface hsVideoTarget() {
        if (hsRecSurface != null) return hsRecSurface;
        return hsDummy != null ? hsDummy.getSurface() : null;
    }

    private void applyCommon(CaptureRequest.Builder b, float diopter, Exp e) {
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
        if (camMode == MODE_VIDEO && highSpeed) {
            // sesi high-speed: hanya setelan dasar yang diizinkan
            b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, new Range<>(hsLow, hsFps));
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON);
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evIndex);
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
            if (zoomRange != null && !cropZoom && Build.VERSION.SDK_INT >= 30) b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio);
            b.set(CaptureRequest.FLASH_MODE, torch ? CameraMetadata.FLASH_MODE_TORCH : CameraMetadata.FLASH_MODE_OFF);
            return;
        }
        boolean video = camMode == MODE_VIDEO;
        int fps = video ? maxFpsUsed() : 30;
        if (video) {
            fps = Math.min(fps, maxFps);
            b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, new Range<>(fps, fps));
            int st = Prefs.get(this, "vStab", 2);
            if (hasVideoEis) b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, st == 1
                    ? CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON : CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
        }
        int ois = Prefs.get(this, "vOis", 0);
        if (hasOis && ois != 0) b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, ois == 1
                ? CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON : CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF);
        if (afMode) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO);
            MeteringRectangle[] r = afRegions;
            if (r != null && maxAfRegions > 0) b.set(CaptureRequest.CONTROL_AF_REGIONS, r);
        } else if (!manualFocus && hasContAf && camMode != MODE_STACK) {
            b.set(CaptureRequest.CONTROL_AF_MODE, video ? CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    : CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        } else if (maxDiopter > 0) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, diopter);
        }
        if (zoomRange != null) {
            if (cropZoom) {
                if (activeArray != null) {
                    int w = Math.round(activeArray.width() / zoomRatio), h = Math.round(activeArray.height() / zoomRatio);
                    int l = activeArray.left + (activeArray.width() - w) / 2, t = activeArray.top + (activeArray.height() - h) / 2;
                    b.set(CaptureRequest.SCALER_CROP_REGION, new Rect(l, t, l + w, t + h));
                }
            } else if (Build.VERSION.SDK_INT >= 30) {
                b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio);
            }
        }
        if (e.manual) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF);
            b.set(CaptureRequest.SENSOR_SENSITIVITY, e.iso);
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, e.exp);
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(e.exp, 1_000_000_000L / fps));
        } else {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON);
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evIndex);
            b.set(CaptureRequest.CONTROL_AE_LOCK, e.lock);
        }
        b.set(CaptureRequest.CONTROL_AWB_MODE, wbModes[Math.min(wbIdx, wbModes.length - 1)]);
        b.set(CaptureRequest.CONTROL_AWB_LOCK, e.lock);
        b.set(CaptureRequest.FLASH_MODE, torch ? CameraMetadata.FLASH_MODE_TORCH : CameraMetadata.FLASH_MODE_OFF);
    }

    private final CameraCaptureSession.CaptureCallback previewCb = new CameraCaptureSession.CaptureCallback() {
        @Override
        public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult res) {
            lastIso = res.get(CaptureResult.SENSOR_SENSITIVITY);
            lastExp = res.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            lastFocus = res.get(CaptureResult.LENS_FOCUS_DISTANCE);
            lastLensState = res.get(CaptureResult.LENS_STATE);
            lastAfState = res.get(CaptureResult.CONTROL_AF_STATE);
            String phys = Build.VERSION.SDK_INT >= 29 ? res.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID) : null;
            if (phys != null && !phys.equals(activePhys)) {
                activePhys = phys;
                onPhysChanged(phys);
            }
            CountDownLatch fl = focusLatch;
            Float lf = lastFocus;
            if (fl != null && lf != null) {
                float tol = Math.max(0.02f, Math.abs(waitTarget) * 0.03f);
                Integer ls = lastLensState;
                boolean still = ls == null || ls == CameraMetadata.LENS_STATE_STATIONARY;
                if (Math.abs(lf - waitTarget) <= tol && still) {
                    if (++matchCount >= matchNeed) fl.countDown();
                } else {
                    matchCount = 0;
                }
            }
            CountDownLatch al = afLatch;
            Integer as = lastAfState;
            if (al != null && as != null && (as == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED
                    || as == CameraMetadata.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED)) {
                al.countDown();
            }
            long now = SystemClock.uptimeMillis();
            if (now - lastStatusMs > 300 && !busy) {
                lastStatusMs = now;
                runOnUiThread(MainActivity.this::refreshStatus);
            }
        }
    };

    private void onPhysChanged(String phys) {
        final float mf = CameraInfo.minFocus(manager, phys);
        runOnUiThread(() -> {
            if (busy) return;
            if (mf > 0 && Math.abs(mf - maxDiopter) > 1e-3) {
                maxDiopter = mf;
                updateDialLabel();
                updateRangeLabel();
                updatePreview();
            }
            refreshStatus();
        });
    }

    // ================================================================== fokus otomatis sekali (ketuk)

    private MeteringRectangle[] regionFor(float vx, float vy) {
        if (activeArray == null || vx < 0 || texture.getWidth() == 0) return null;
        float u = vx / texture.getWidth(), v = vy / texture.getHeight();
        float sx, sy;
        if (sensorOrientation == 90) { sx = v; sy = 1 - u; }
        else if (sensorOrientation == 270) { sx = 1 - v; sy = u; }
        else if (sensorOrientation == 180) { sx = 1 - u; sy = 1 - v; }
        else { sx = u; sy = v; }
        // Android 11+: area fokus mengikuti bidang pandang yang sudah di-zoom.
        // Android lama (zoom lewat crop): petakan ke area crop.
        Rect vis = activeArray;
        if (cropZoom && zoomRatio > 1f) {
            int cw = Math.round(activeArray.width() / zoomRatio), ch = Math.round(activeArray.height() / zoomRatio);
            int cl = activeArray.left + (activeArray.width() - cw) / 2, ct = activeArray.top + (activeArray.height() - ch) / 2;
            vis = new Rect(cl, ct, cl + cw, ct + ch);
        }
        int w = vis.width(), h = vis.height();
        int half = (int) (Math.min(w, h) * 0.06f);
        int cx = vis.left + (int) (sx * w), cy = vis.top + (int) (sy * h);
        int l = Math.max(activeArray.left, cx - half), t = Math.max(activeArray.top, cy - half);
        int r = Math.min(activeArray.right - 1, cx + half), btm = Math.min(activeArray.bottom - 1, cy + half);
        if (r <= l || btm <= t) return null;
        return new MeteringRectangle[]{new MeteringRectangle(l, t, r - l, btm - t, MeteringRectangle.METERING_WEIGHT_MAX - 1)};
    }

    private void startAf(float vx, float vy) {
        if (vx >= 0 && texture.getWidth() > 0) {
            // titik subjek untuk bokeh: koordinat layar tegak & koordinat buffer sensor
            float u = vx / texture.getWidth(), v = vy / texture.getHeight();
            tapU = Math.max(0f, Math.min(1f, u));
            tapV = Math.max(0f, Math.min(1f, v));
            if (sensorOrientation == 90) { focusSx = v; focusSy = 1 - u; }
            else if (sensorOrientation == 270) { focusSx = 1 - v; focusSy = u; }
            else if (sensorOrientation == 180) { focusSx = 1 - u; focusSy = 1 - v; }
            else { focusSx = u; focusSy = v; }
        }
        if (busy || maxDiopter <= 0) return;
        if (camMode == MODE_VIDEO && highSpeed) { toast("Ketuk-fokus tidak tersedia saat slow-mo (AF otomatis)."); return; }
        busy = true;
        if (vx >= 0) overlay.showReticle(vx, vy, Color.WHITE);
        final MeteringRectangle[] reg = regionFor(vx, vy);
        new Thread(() -> {
            boolean ok = false;
            try {
                afRegions = reg;
                afMode = true;
                Exp e = currentExp();
                CountDownLatch l = new CountDownLatch(1);
                synchronized (reqLock) {
                    if (session == null || device == null) throw new IllegalStateException("kamera belum siap");
                    CaptureRequest.Builder b = previewRequest();
                    applyCommon(b, focusDiopter(), e);
                    session.setRepeatingRequest(b.build(), previewCb, camHandler);
                    b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START);
                    afLatch = l;
                    session.capture(b.build(), previewCb, camHandler);
                }
                l.await(3, TimeUnit.SECONDS);
                Thread.sleep(80);
                Integer as = lastAfState;
                ok = as != null && as == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED;
                Float f = lastFocus;
                if (f != null && maxDiopter > 0) focusNorm = Math.max(0f, Math.min(1f, f / maxDiopter));
                synchronized (reqLock) {
                    if (session != null && device != null) {
                        CaptureRequest.Builder b = previewRequest();
                        applyCommon(b, focusDiopter(), e);
                        b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL);
                        session.capture(b.build(), null, camHandler);
                    }
                }
            } catch (Exception ex) {
                toast("Fokus otomatis gagal: " + ex.getMessage());
            } finally {
                afLatch = null;
                afMode = false;
                afRegions = null;
                manualFocus = true;   // fokus terkunci di titik yang diketuk
                busy = false;
                updatePreview();
                final boolean good = ok;
                runOnUiThread(() -> {
                    if (vx >= 0) overlay.showReticle(vx, vy, good ? Color.parseColor("#3DFF6A") : Color.parseColor("#FF5A5A"));
                    ui.postDelayed(overlay::hideReticle, 1200);
                    rangeBar.setCurrent(focusNorm);
                    if (selected == P_MF) syncDial();
                    updateDialLabel();
                    refreshChips();
                });
            }
        }).start();
    }

    // ================================================================== kontrol ISO/SS/EV/MF/WB

    private double expLo() { return Math.max(expRange.getLower(), 125_000L); }       // 1/8000 s
    private double expHi() { return Math.min(expRange.getUpper(), 1_000_000_000L); } // 1 s

    private void selectParam(int p) {
        if ((p == P_ISO || p == P_SS) && !manualSensor) { toast("Kamera ini tidak mendukung ISO/shutter manual."); return; }
        if (p == P_MF && maxDiopter <= 0) { toast("Lensa ini fokusnya tetap."); return; }
        selected = p;
        for (int i = 0; i < chips.length; i++) {
            chips[i].setBackgroundResource(i == p ? R.drawable.chip_sel : R.drawable.chip_bg);
        }
        btnAuto.setText(p == P_MF ? "AF" : p == P_EV ? "0" : "AUTO");
        syncDial();
        updateDialLabel();
    }

    /** Posisi dial mengikuti nilai saat ini. */
    private void syncDial() {
        int p = 0;
        switch (selected) {
            case P_ISO:
                if (isoRange != null) {
                    int cur = manualExp ? iso : (lastIso != null ? lastIso : iso);
                    double lo = isoRange.getLower(), hi = isoRange.getUpper();
                    p = (int) Math.round(1000 * Math.log(Math.max(lo, cur) / lo) / Math.log(hi / lo));
                }
                break;
            case P_SS:
                if (expRange != null) {
                    long cur = manualExp ? expNs : (lastExp != null ? lastExp : expNs);
                    double lo = expLo(), hi = expHi();
                    p = (int) Math.round(1000 * Math.log(Math.max(lo, Math.min(hi, cur)) / lo) / Math.log(hi / lo));
                }
                break;
            case P_EV:
                if (evRange != null && evRange.getUpper() > evRange.getLower()) {
                    p = (evIndex - evRange.getLower()) * 1000 / (evRange.getUpper() - evRange.getLower());
                }
                break;
            case P_MF:
                p = Math.round(focusNorm * 1000);
                break;
            case P_WB:
                p = wbModes.length > 1 ? wbIdx * 1000 / (wbModes.length - 1) : 0;
                break;
        }
        ruler.setValue(Math.max(0, Math.min(1000, p)) / 1000f);
    }

    private void freezeExposureIfNeeded() {
        if (manualExp) return;
        if (lastIso != null && isoRange != null) iso = isoRange.clamp(lastIso);
        if (lastExp != null && expRange != null) expNs = (long) Math.max(expLo(), Math.min(expHi(), lastExp));
        manualExp = true;
    }

    private void onDial(int p) {
        switch (selected) {
            case P_ISO: {
                if (isoRange == null) return;
                freezeExposureIfNeeded();
                double lo = isoRange.getLower(), hi = isoRange.getUpper();
                iso = (int) Math.round(lo * Math.pow(hi / lo, p / 1000.0));
                break;
            }
            case P_SS: {
                if (expRange == null) return;
                freezeExposureIfNeeded();
                double lo = expLo(), hi = expHi();
                expNs = Math.round(lo * Math.pow(hi / lo, p / 1000.0));
                break;
            }
            case P_EV:
                if (evRange == null) return;
                evIndex = evRange.getLower() + Math.round(p * (evRange.getUpper() - evRange.getLower()) / 1000f);
                if (manualExp) toast("EV hanya berlaku saat ISO & SS Auto.");
                break;
            case P_MF:
                setFocusNorm(p / 1000f, false);
                return;
            case P_WB:
                wbIdx = Math.round(p * (wbModes.length - 1) / 1000f);
                break;
        }
        updateDialLabel();
        refreshChips();
        updatePreview();
    }

    private void setFocusNorm(float v, boolean moveDial) {
        manualFocus = true;
        focusNorm = Math.max(0f, Math.min(1f, v));
        rangeBar.setCurrent(focusNorm);
        if (moveDial && selected == P_MF) ruler.setValue(focusNorm);
        updateDialLabel();
        refreshChips();
        updatePreview();
    }

    private void onAutoButton() {
        switch (selected) {
            case P_ISO:
            case P_SS:
                manualExp = false;
                break;
            case P_EV:
                evIndex = 0;
                break;
            case P_MF:
                if (camMode != MODE_STACK && hasContAf) {
                    manualFocus = false;
                    toast("Fokus otomatis kontinu (AF-C)");
                    updateDialLabel();
                    refreshChips();
                    updatePreview();
                    return;
                }
                startAf(pivotX, pivotY);
                return;
            case P_WB:
                wbIdx = 0;
                break;
        }
        syncDial();
        updateDialLabel();
        refreshChips();
        updatePreview();
    }

    private void resetAuto() {
        manualExp = false;
        evIndex = 0;
        wbIdx = 0;
        syncDial();
        updateDialLabel();
        refreshChips();
        updatePreview();
        toast("Eksposur & white balance kembali Auto");
    }

    private String evStr() {
        return (evIndex > 0 ? "+" : "") + evIndex;
    }

    private void updateDialLabel() {
        switch (selected) {
            case P_ISO:
                tvDial.setText("ISO " + (manualExp ? iso : "Auto (" + (lastIso == null ? "-" : lastIso) + ")"));
                break;
            case P_SS:
                tvDial.setText("Shutter " + (manualExp ? Util.shutter(expNs) : "Auto (" + Util.shutter(lastExp) + ")"));
                break;
            case P_EV:
                tvDial.setText("EV " + evStr() + (manualExp ? "  (nonaktif: eksposur manual)" : ""));
                break;
            case P_MF:
                if (maxDiopter <= 0) { tvDial.setText(I18n.t(this, "MF: lensa fokus tetap")); break; }
                if (afContinuous()) { tvDial.setText(I18n.t(this, "AF kontinu · geser dial untuk fokus manual")); break; }
                tvDial.setText(String.format(Locale.US, "MF %.2f · %s%s", focusNorm,
                        Util.distance(focusDiopter()), uncalibrated ? " (perkiraan)" : ""));
                break;
            case P_WB:
                tvDial.setText("White balance: " + wbLabels[Math.min(wbIdx, wbLabels.length - 1)]);
                break;
        }
    }

    private void refreshChips() {
        chips[P_ISO].setText(chipText("ISO", manualExp ? String.valueOf(iso) : (lastIso == null ? "-" : String.valueOf(lastIso)), !manualExp));
        chips[P_SS].setText(chipText("SS", manualExp ? Util.shutter(expNs) : Util.shutter(lastExp), !manualExp));
        chips[P_EV].setText(chipText("EV", manualExp ? "–" : evStr(), false));
        chips[P_MF].setText(afContinuous() ? chipText("AF", "Kontinu", true)
                : chipText("MF", String.format(Locale.US, "%.2f", focusNorm), false));
        chips[P_WB].setText(chipText("WB", wbIdx == 0 ? "Auto" : wbLabels[Math.min(wbIdx, wbLabels.length - 1)], false));
    }

    /** Label tebal di atas, nilai kecil abu-abu di bawah (seperti Reeflex). "A" = auto. */
    private CharSequence chipText(String label, String value, boolean auto) {
        value = I18n.t(this, value);
        String v = auto ? "A " + value : value;
        SpannableString sp = new SpannableString(label + "\n" + v);
        int n = label.length();
        sp.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new RelativeSizeSpan(1.05f), 0, n, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new RelativeSizeSpan(0.78f), n + 1, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new ForegroundColorSpan(Color.parseColor("#AEB3BD")), n + 1, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sp;
    }

    private void refreshToggles() {
        IconView[] t = {tgPeak, tgZebra, tgHisto, tgGrid, tgLevel};
        boolean[] on = {peaking, zebra, histogram, grid, level};
        for (int i = 0; i < t.length; i++) t[i].setActive(on[i]);
        peakView.setVisibility(peaking || zebra ? View.VISIBLE : View.INVISIBLE);
        histo.setVisibility(histogram ? View.VISIBLE : View.GONE);
    }

    private void setFrames(int n) {
        frameCount = Math.max(3, Math.min(100, n));
        Prefs.set(this, Prefs.FRAMES, frameCount);
        tvCount.setText(frameCount + " foto");
        updateRangeLabel();
    }

    private void updateRangeLabel() {
        float near = rangeBar.getNear(), far = rangeBar.getFar();
        tvRange.setText(String.format(Locale.US, "D %.2f (%s)  →  J %.2f (%s)",
                near, Util.distance(near * maxDiopter), far, Util.distance(far * maxDiopter)));
        float a = Util.mm(near * maxDiopter), b = Util.mm(far * maxDiopter);
        String s;
        if (maxDiopter <= 0) s = "";
        else if (Math.abs(near - far) < 1e-3) s = "Titik D dan J masih sama.";
        else if (a < 0 || b < 0) s = "Salah satu titik di tak hingga (cocok untuk lanskap).";
        else {
            float depth = Math.abs(b - a);
            float step = depth / (frameCount - 1);
            s = String.format(Locale.US, "Kedalaman ≈ %s · langkah ≈ %s per foto%s",
                    fmtMm(depth), fmtMm(step), uncalibrated ? " (perkiraan)" : "");
        }
        tvRange.setText(tvRange.getText() + (s.isEmpty() ? "" : "\n" + s));
    }

    private static String fmtMm(float mm) {
        if (mm >= 100) return String.format(Locale.US, "%.1f cm", mm / 10f);
        if (mm >= 10) return String.format(Locale.US, "%.0f mm", mm);
        return String.format(Locale.US, "%.2f mm", mm);
    }

    private boolean afContinuous() {
        return !manualFocus && hasContAf && camMode != MODE_STACK;
    }

    private void refreshStatus() {
        String phys = activePhys != null ? " · lensa " + activePhys : "";
        if (recording) {
            long s = (SystemClock.uptimeMillis() - recStartMs) / 1000;
            tvStatus.setTextColor(Color.parseColor("#FF453A"));
            tvStatus.setText(String.format(Locale.US, "● REC %02d:%02d · %dx%d · %.1fx", s / 60, s % 60, recW, recH, zoomRatio));
        } else {
            tvStatus.setTextColor(Color.parseColor("#FFC94D"));
            String m = camMode == MODE_VIDEO ? "VIDEO" : camMode == MODE_PHOTO ? "FOTO" : "STACK";
            tvStatus.setText(String.format(Locale.US, "%s %.1fx · kamera %s%s · %s", m, zoomRatio, cameraId, phys,
                    manualExp ? "M" : "A"));
        }
        refreshChips();
        if (selected == P_ISO || selected == P_SS) updateDialLabel();
    }

    private void setupControlsForCamera() {
        zoomRow.removeAllViews();
        if (zoomRange != null) {
            for (float z : ZOOMS) {
                if (!zoomRange.contains(z)) continue;
                TextView b = new TextView(this);
                float dn = getResources().getDisplayMetrics().density;
                b.setText(z < 1 ? String.format(Locale.US, ".%d", Math.round(z * 10)) : String.valueOf((int) z));
                b.setTag(z);
                b.setGravity(android.view.Gravity.CENTER);
                b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams zl = new LinearLayout.LayoutParams((int) (34 * dn), (int) (34 * dn));
                zl.setMarginStart((int) (2 * dn));
                zl.setMarginEnd((int) (2 * dn));
                b.setLayoutParams(zl);
                b.setOnTouchListener(zoomDragListener);
                b.setOnClickListener(v -> {
                    if (busy) return;
                    float target = (Float) v.getTag();
                    animateZoom(target);
                    for (int k = 0; k < zoomRow.getChildCount(); k++) {
                        View zv = zoomRow.getChildAt(k);
                        boolean on = zv == v;
                        float zz = (Float) zv.getTag();
                        String base = zz < 1 ? String.format(Locale.US, ".%d", Math.round(zz * 10)) : String.valueOf((int) zz);
                        ((TextView) zv).setText(on ? base + "x" : base);
                        ((TextView) zv).setTextColor(on ? Color.BLACK : Color.WHITE);
                        zv.setBackgroundResource(on ? R.drawable.zoom_on : 0);
                    }
                });
                zoomRow.addView(b);
            }
            highlightZoom();
        }
        if (evRange != null) evIndex = Math.max(evRange.getLower(), Math.min(evRange.getUpper(), evIndex));
        if (selected == P_MF && maxDiopter <= 0) selected = P_EV;
        selectParam(selected);
        rangeBar.setEnabled(maxDiopter > 0);
        rangeBar.setCurrent(focusNorm);
        updateRangeLabel();
        refreshChips();
    }

    /** Geser jari di tombol zoom → roda zoom muncul dan zoom berubah mulus mengikuti jari. */
    private final View.OnTouchListener zoomDragListener = new View.OnTouchListener() {
        float downX;
        boolean dragging;

        @Override public boolean onTouch(View v, MotionEvent e) {
            if (zoomRange == null || busy) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    dragging = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.abs(e.getRawX() - downX) > 12 * getResources().getDisplayMetrics().density) {
                        dragging = true;
                        if (zoomAnim != null) zoomAnim.cancel();
                        zoomWheel.setRange(zoomRange.getLower(), Math.min(zoomRange.getUpper(), 30f));
                        zoomWheel.setZoom(zoomRatio);
                        zoomWheel.begin(downX);
                        zoomRow.setVisibility(View.INVISIBLE);
                        tvDial.setVisibility(View.INVISIBLE);
                        v.setPressed(false);
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (dragging) { zoomWheel.drag(e.getRawX()); return true; }
                    return false;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) { dragging = false; zoomWheel.end(); return true; }
                    return false;
            }
            return false;
        }
    };

    private void highlightZoom() {
        for (int i = 0; i < zoomRow.getChildCount(); i++) {
            View v = zoomRow.getChildAt(i);
            boolean on = v.getTag() instanceof Float && Math.abs((Float) v.getTag() - zoomRatio) < 0.01f;
            TextView tv = (TextView) v;
            float z = (Float) v.getTag();
            String base = z < 1 ? String.format(Locale.US, ".%d", Math.round(z * 10)) : String.valueOf((int) z);
            tv.setText(on ? base + "x" : base);
            tv.setTextColor(on ? Color.BLACK : Color.WHITE);
            tv.setBackgroundResource(on ? R.drawable.zoom_on : 0);
        }
    }

    private void setControlsEnabled(boolean en) {
        int[] ids = {R.id.btnNear, R.id.btnFar, R.id.tvCount, R.id.btnShutter, R.id.btnMore, R.id.btnAuto,
                R.id.btnBracket, R.id.tvFormat, R.id.ivGallery};
        for (int id : ids) {
            findViewById(id).setEnabled(en);
            findViewById(id).setAlpha(en ? 1f : 0.4f);
        }
        ruler.setEnabled(en);
        zoomRow.setVisibility(en ? View.VISIBLE : View.INVISIBLE);
        rangeBar.setEnabled(en && maxDiopter > 0);
        for (TextView c : chips) c.setEnabled(en);
        for (int i = 0; i < zoomRow.getChildCount(); i++) zoomRow.getChildAt(i).setEnabled(en);
    }

    // ================================================================== lupa

    private void setLoupe(boolean on) {
        loupe = on;
        float k = on ? 4f : 1f;
        float px = pivotX >= 0 ? pivotX : texture.getWidth() / 2f;
        float py = pivotY >= 0 ? pivotY : texture.getHeight() / 2f;
        for (View v : new View[]{texture, peakView, videoView}) {
            v.setPivotX(px);
            v.setPivotY(py);
            v.setScaleX(k);
            v.setScaleY(k);
        }
        tvLoupe.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void autoLoupeStart() {
        ui.removeCallbacks(autoLoupeOff);
        if (!Prefs.autoLoupe(this) || loupe) return;
        autoLoupeOn = true;
        setLoupe(true);
    }

    private void autoLoupeStop() {
        if (autoLoupeOn) {
            ui.removeCallbacks(autoLoupeOff);
            ui.postDelayed(autoLoupeOff, 1200);
        }
    }

    // ================================================================== analisis pratinjau: peaking, zebra, histogram

    private void onYuv(ImageReader r) {
        Image img = r.acquireLatestImage();
        if (img == null) return;
        try {
            long now = SystemClock.uptimeMillis();
            feedDepth(img, now);
            boolean pk = peaking, zb = zebra, hs = histogram;
            if (!(pk || zb || hs) || now - lastAnaMs < 90) return;
            lastAnaMs = now;
            int w = img.getWidth(), h = img.getHeight();
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            int rs = p.getRowStride();
            if (yBytes == null || yBytes.length != rs * h) yBytes = new byte[rs * h];
            buf.rewind();
            buf.get(yBytes, 0, Math.min(buf.remaining(), yBytes.length));
            Mat full = new Mat(h, rs, CvType.CV_8UC1);
            full.put(0, 0, yBytes);
            Mat y = full.submat(0, h, 0, w);

            if (hs) {
                Mat hist = new Mat();
                Imgproc.calcHist(Collections.singletonList(y), new MatOfInt(0), new Mat(), hist,
                        new MatOfInt(64), new MatOfFloat(0f, 256f));
                float[] bins = new float[64];
                hist.get(0, 0, bins);
                hist.release();
                runOnUiThread(() -> histo.setBins(bins));
            }

            if (pk || zb) {
                Mat rgba = new Mat(h, w, CvType.CV_8UC4, new Scalar(0, 0, 0, 0));
                if (pk) {
                    Mat blur = new Mat(), hf = new Mat();
                    Imgproc.GaussianBlur(y, blur, new org.opencv.core.Size(0, 0), 1.6);
                    Core.absdiff(y, blur, hf);
                    Core.MinMaxLocResult mm = Core.minMaxLoc(hf);
                    int sens = Prefs.peakSens(this);
                    double rel = sens == 0 ? 0.55 : sens == 2 ? 0.25 : 0.4;
                    double abs = sens == 0 ? 28 : sens == 2 ? 12 : 18;
                    Mat mask = new Mat();
                    Imgproc.threshold(hf, mask, Math.max(abs, mm.maxVal * rel), 255, Imgproc.THRESH_BINARY);
                    Imgproc.dilate(mask, mask, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new org.opencv.core.Size(3, 3)));
                    rgba.setTo(new Scalar(40, 255, 70, 255), mask);
                    blur.release(); hf.release(); mask.release();
                }
                if (zb) {
                    if (stripes == null || stripes.rows() != h || stripes.cols() != w) {
                        if (stripes != null) stripes.release();
                        stripes = new Mat(h, w, CvType.CV_8UC1);
                        byte[] sb = new byte[w * h];
                        for (int yy = 0; yy < h; yy++)
                            for (int xx = 0; xx < w; xx++)
                                sb[yy * w + xx] = (byte) (((xx + yy) / 5) % 2 == 0 ? 255 : 0);
                        stripes.put(0, 0, sb);
                    }
                    Mat over = new Mat(), under = new Mat();
                    Imgproc.threshold(y, over, 249, 255, Imgproc.THRESH_BINARY);
                    Imgproc.threshold(y, under, 6, 255, Imgproc.THRESH_BINARY_INV);
                    Core.bitwise_and(over, stripes, over);
                    Core.bitwise_and(under, stripes, under);
                    rgba.setTo(new Scalar(255, 50, 50, 255), over);
                    rgba.setTo(new Scalar(50, 120, 255, 255), under);
                    over.release(); under.release();
                }
                Mat rot = new Mat();
                if (sensorOrientation == 90) Core.rotate(rgba, rot, Core.ROTATE_90_CLOCKWISE);
                else if (sensorOrientation == 270) Core.rotate(rgba, rot, Core.ROTATE_90_COUNTERCLOCKWISE);
                else if (sensorOrientation == 180) Core.rotate(rgba, rot, Core.ROTATE_180);
                else rgba.copyTo(rot);
                rgba.release();
                Bitmap bmp = peakBitmap(rot.cols(), rot.rows());
                Utils.matToBitmap(rot, bmp);
                rot.release();
                runOnUiThread(() -> peakView.setImageBitmap(bmp));
            }
            full.release();
            y.release();
        } catch (Throwable ignored) {
        } finally {
            img.close();
        }
    }

    /** Kirim frame (kanal Y) ke AI kedalaman ±6x per detik saat bokeh / peta kedalaman aktif. */
    private void feedDepth(Image img, long now) {
        if (camMode == MODE_STACK || pipe == null || depthBusy || depthFailed || depthHandler == null) return;
        int b = Prefs.get(this, "bokeh", 0);
        boolean dv = Prefs.get(this, "depthView", 0) == 1;
        if ((b == 0 && !dv) || now - lastDepthMs < 150) return;
        lastDepthMs = now;
        final int w = img.getWidth(), h = img.getHeight();
        Image.Plane p = img.getPlanes()[0];
        ByteBuffer buf = p.getBuffer();
        final int rs = p.getRowStride();
        if (depthY == null || depthY.length != rs * h) depthY = new byte[rs * h];
        buf.rewind();
        buf.get(depthY, 0, Math.min(buf.remaining(), depthY.length));
        final byte[] yb = depthY;
        depthBusy = true;
        final VideoPipe pp = pipe;
        depthHandler.post(() -> {
            try {
                DepthEngine eng = DepthEngine.get(this);
                Mat full = new Mat(h, rs, CvType.CV_8UC1);
                full.put(0, 0, yb);
                Mat y = full.submat(0, h, 0, w);
                Mat small = new Mat();
                Imgproc.resize(y, small, new org.opencv.core.Size(384, Math.max(64, 384 * h / w)), 0, 0, Imgproc.INTER_AREA);
                full.release();
                Mat d = eng.infer(small);
                float focus = DepthEngine.sample(d, focusSx, focusSy);
                Mat d8 = new Mat();
                d.convertTo(d8, CvType.CV_8U, 255.0);
                byte[] out = new byte[d8.cols() * d8.rows()];
                d8.get(0, 0, out);
                pp.setDepth(out, d8.cols(), d8.rows(), focus);
                d.release();
                d8.release();
                small.release();
            } catch (Throwable t) {
                depthFailed = true;
                android.util.Log.w("FokusStack", "AI kedalaman gagal", t);
                toast("Bokeh AI tidak bisa dijalankan: " + t.getMessage());
            } finally {
                depthBusy = false;
            }
        });
    }

    private void pickBokeh() {
        if (recording) { toast("Hentikan rekaman dulu."); return; }
        int cur = Prefs.get(this, "bokeh", 0);
        boolean dv = Prefs.get(this, "depthView", 0) == 1;
        String[] items = new String[BOKEH_L.length + 2];
        for (int i = 0; i < BOKEH_L.length; i++) items[i] = (i == cur ? "● " : "    ") + BOKEH_L[i];
        items[BOKEH_L.length] = "Lihat peta kedalaman: " + (dv ? "NYALA" : "mati");
        boolean hq = Prefs.get(this, "bokehHQ", 1) == 1;
        items[BOKEH_L.length + 1] = "Kualitas foto: " + (hq ? "Tinggi (Depth Anything 3)" : "Cepat (MiDaS)");
        new I18n.Dialog(this)
                .setTitle("Bokeh AI (latar kabur)")
                .setItems(items, (d, w) -> {
                    if (w < BOKEH_L.length) Prefs.set(this, "bokeh", w);
                    else if (w == BOKEH_L.length) Prefs.set(this, "depthView", dv ? 0 : 1);
                    else Prefs.set(this, "bokehHQ", Prefs.get(this, "bokehHQ", 1) == 1 ? 0 : 1);
                    depthFailed = false;
                    ensureModels(() -> {
                        depthFailed = false;
                        applyBokeh();
                        refreshLookPills();
                        if (w > 0 && w < BOKEH_L.length && Prefs.get(this, "bokeh", 0) > 0)
                            toast("Ketuk subjek di layar untuk memilih yang tajam.");
                    });
                })
                .setNegativeButton("Tutup", null)
                .show();
    }

    /** Unduh model AI yang dibutuhkan Bokeh (sekali saja), lalu jalankan {@code then}. */
    private void ensureModels(Runnable then) {
        final List<ModelStore.Model> need = new ArrayList<>();
        if (Prefs.get(this, "bokeh", 0) > 0) {
            if (!ModelStore.ready(this, ModelStore.MIDAS)) need.add(ModelStore.MIDAS);
            if (Prefs.get(this, "bokehHQ", 1) == 1 && !ModelStore.ready(this, ModelStore.DA3)) need.add(ModelStore.DA3);
        }
        if (need.isEmpty()) { then.run(); return; }
        int mb = 0;
        StringBuilder names = new StringBuilder();
        for (ModelStore.Model m : need) { mb += m.mb(); names.append("\n• ").append(m.label).append(" — ").append(m.mb()).append(" MB"); }
        new I18n.Dialog(this)
                .setTitle("Unduh model AI?")
                .setMessage(I18n.t(this, "Bokeh AI butuh model kedalaman yang diunduh sekali saja:") + names
                        + "\n\n" + I18n.t(this, "Total") + " " + mb + " MB. " + I18n.t(this, "Sebaiknya pakai Wi-Fi."))
                .setCancelable(false)
                .setPositiveButton("Unduh", (d, w) -> downloadModels(need, then))
                .setNegativeButton("Nanti", (d, w) -> {
                    // tanpa model cepat bokeh tidak bisa jalan; tanpa model HQ foto memakai model cepat
                    if (!ModelStore.ready(this, ModelStore.MIDAS)) Prefs.set(this, "bokeh", 0);
                    then.run();
                })
                .show();
    }

    private void downloadModels(List<ModelStore.Model> need, Runnable then) {
        final TextView msg = new TextView(this);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        msg.setPadding(pad, pad / 2, pad, 0);
        msg.setTextSize(15);
        final android.app.AlertDialog dlg = new I18n.Dialog(this)
                .setTitle("Mengunduh model AI…")
                .setView(msg)
                .setCancelable(false)
                .show();
        new Thread(() -> {
            String err = null;
            for (int i = 0; i < need.size() && err == null; i++) {
                final ModelStore.Model m = need.get(i);
                final String head = (i + 1) + "/" + need.size() + "  " + I18n.t(this, m.label) + "\n";
                try {
                    ModelStore.download(this, m, pct -> runOnUiThread(() -> msg.setText(head + pct + "%  (" + m.mb() + " MB)")));
                } catch (Throwable t) {
                    android.util.Log.w("FokusStack", "unduh model gagal", t);
                    err = t.getMessage();
                }
            }
            final String e = err;
            runOnUiThread(() -> {
                try { dlg.dismiss(); } catch (Exception ignored) {}
                if (e == null) toast("Model AI siap dipakai.");
                else {
                    toast(I18n.t(this, "Unduhan gagal: ") + e);
                    if (!ModelStore.ready(this, ModelStore.MIDAS)) Prefs.set(this, "bokeh", 0);
                }
                then.run();
            });
        }, "unduh-model").start();
    }

    private void applyBokeh() {
        if (pipe == null) return;
        int b = Prefs.get(this, "bokeh", 0);
        // pratinjau & video butuh model cepat; tanpa model, bokeh tidak dinyalakan
        boolean on = camMode != MODE_STACK && !(camMode == MODE_VIDEO && highSpeed) && ModelStore.ready(this, ModelStore.MIDAS);
        if (on && b > 0 && camMode == MODE_PHOTO && Prefs.get(this, "bokehHQ", 1) == 1 && depthHandler != null
                && ModelStore.ready(this, ModelStore.DA3)) {
            // siapkan model kualitas tinggi lebih awal supaya jepretan pertama tidak lama
            depthHandler.post(() -> { try { DepthEngineHQ.get(this); } catch (Throwable ignored) {} });
        }
        pipe.setBokeh(on ? BOKEH_R[Math.max(0, Math.min(BOKEH_R.length - 1, b))] : 0f,
                on && Prefs.get(this, "depthView", 0) == 1);
    }

    /** Live Photo hanya di mode FOTO: encoder kecil menerima salinan pratinjau. */
    private void applyLive() {
        boolean want = camMode == MODE_PHOTO && pipe != null && Prefs.get(this, "live", 0) == 1 && videoBuf != null;
        if (!want) { stopLive(); return; }
        if (liveRing != null) return;
        try {
            int lw = 720, lh = Math.round(720f * videoBuf.getWidth() / videoBuf.getHeight() / 16f) * 16;
            liveRing = new LiveRing(lw, lh);
            android.util.Log.i("FokusStack", "live ring " + lw + "x" + lh);
            pipe.setLive(liveRing.surface(), lw, lh);
        } catch (Exception e) {
            liveRing = null;
            toast("Live Photo tidak didukung: " + e.getMessage());
        }
    }

    private void stopLive() {
        if (liveRing == null) return;
        try { if (pipe != null) pipe.setLive(null, 0, 0); } catch (Exception ignored) {}
        liveRing.release();
        liveRing = null;
    }

    private Bitmap peakBitmap(int w, int h) {
        peakIdx = 1 - peakIdx;
        Bitmap b = peakBmp[peakIdx];
        if (b == null || b.getWidth() != w || b.getHeight() != h) {
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            peakBmp[peakIdx] = b;
        }
        return b;
    }

    // ================================================================== memotret

    /** Putaran foto agar tegak sesuai posisi HP saat memotret (tegak atau miring). */
    private int jpegRotation() {
        return (sensorOrientation + deviceDeg) % 360;
    }

    private void onJpeg(ImageReader r) {
        Image img = r.acquireNextImage();
        if (img == null) return;
        boolean ok = false;
        try {
            ByteBuffer b = img.getPlanes()[0].getBuffer();
            byte[] bytes = new byte[b.remaining()];
            b.get(bytes);
            if (pendingToGallery) {
                if (camMode == MODE_PHOTO) bytes = applyPhotoLook(bytes);
                if (pendingLive) {
                    liveJpeg = bytes;      // disimpan oleh takePhoto() setelah klip Live siap
                } else {
                    Uri u = Util.saveJpeg(this, bytes, "Foto_" + Util.stamp() + ".jpg");
                    Prefs.setS(this, Prefs.LAST_URI, u.toString());
                    runOnUiThread(this::loadGalleryThumb);
                }
                ok = true;
            } else if (pendingFile != null) {
                try (FileOutputStream fos = new FileOutputStream(pendingFile)) { fos.write(bytes); }
                ok = true;
            }
        } catch (Exception ignored) {
        } finally {
            img.close();
            lastSaveOk = ok;
            CountDownLatch l = imageLatch;
            if (l != null) l.countDown();
        }
    }

    /** Warna, kurva & watermark yang sama dengan pratinjau. Gagal → simpan foto asli. */
    private byte[] applyPhotoLook(byte[] jpeg) {
        try {
            int idx = Prefs.get(this, "vColor", 0);
            boolean log = Prefs.get(this, "vLog", 0) == 1;
            Luts.Lut lut = Luts.build(this, idx, Prefs.get(this, "vLutMix", 100) / 100f, Luts.Adjust.load(this));
            android.graphics.Bitmap mark = Watermark.render(this);
            int bk = Prefs.get(this, "bokeh", 0);
            PhotoLook.Bokeh bokeh = null;
            boolean hqReady = ModelStore.ready(this, ModelStore.DA3), fastReady = ModelStore.ready(this, ModelStore.MIDAS);
            if (bk > 0 && bk < BOKEH_S.length && (hqReady || fastReady)) {
                boolean upright = deviceDeg == 0;     // titik ketuk hanya cocok saat HP tegak
                boolean hq = Prefs.get(this, "bokehHQ", 1) == 1 && hqReady || !fastReady;
                PhotoLook.Bokeh.Depther dep;
                if (hq) {
                    DepthEngineHQ e = null;
                    try { e = DepthEngineHQ.get(this); } catch (Throwable t) { android.util.Log.w("FokusStack", "model HQ gagal", t); toast("Model kualitas tinggi gagal dimuat, pakai model cepat."); }
                    if (e != null) { final DepthEngineHQ eh = e; dep = eh::infer; } else { hq = false; DepthEngine m = DepthEngine.get(this); dep = m::infer; }
                }
                else { DepthEngine e = DepthEngine.get(this); dep = e::infer; }
                bokeh = new PhotoLook.Bokeh(dep, hq, BOKEH_S[bk], upright ? tapU : 0.5f, upright ? tapV : 0.5f);
            }
            if (lut == null && !log && mark == null && bokeh == null) return jpeg;
            runOnUiThread(() -> overlay.setCountdown("…"));
            long t0 = SystemClock.uptimeMillis();
            byte[] out = PhotoLook.apply(jpeg, lut, log, mark, bokeh, getCacheDir());
            android.util.Log.i("FokusStack", "warna foto " + (SystemClock.uptimeMillis() - t0) + " ms");
            return out;
        } catch (Throwable t) {
            android.util.Log.w("FokusStack", "warna foto gagal", t);
            toast("Filter gagal diterapkan, foto asli disimpan.");
            return jpeg;
        } finally {
            runOnUiThread(() -> overlay.setCountdown(null));
        }
    }

    private boolean captureStill(float diopter, Exp e, int jpegOrientation) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        synchronized (reqLock) {
            if (session == null || device == null) return false;
            CaptureRequest.Builder sb = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            sb.addTarget(jpegReader.getSurface());
            applyCommon(sb, diopter, e);
            sb.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            sb.set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation);
            sb.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY);
            sb.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY);
            imageLatch = latch;
            session.capture(sb.build(), null, camHandler);
        }
        boolean done = latch.await(8, TimeUnit.SECONDS);
        imageLatch = null;
        return done && lastSaveOk;
    }

    /** Hitung mundur timer (dijalankan di thread pekerja). */
    private void countdown() throws InterruptedException {
        int t = Prefs.TIMER_V[Math.max(0, Math.min(Prefs.TIMER_V.length - 1, Prefs.timerIdx(this)))];
        for (int s = t; s > 0; s--) {
            final String txt = String.valueOf(s);
            runOnUiThread(() -> overlay.setCountdown(txt));
            Thread.sleep(1000);
        }
        runOnUiThread(() -> overlay.setCountdown(null));
    }

    /** Tunggu 1,5 dtk sesudah jepretan, tulis klip, gabungkan jadi Motion Photo. Gagal → simpan foto biasa. */
    private boolean saveLivePhoto(LiveRing ring, byte[] jpeg, long shotUs) {
        try {
            runOnUiThread(() -> overlay.setCountdown("LIVE"));
            long until = SystemClock.uptimeMillis() + 3500;
            while (ring.newestPts() < shotUs + 1_500_000L && SystemClock.uptimeMillis() < until) Thread.sleep(50);
            File clip = new File(getCacheDir(), "live_" + System.nanoTime() + ".mp4");
            long ts = ring.writeClip(shotUs, 1_500_000L, 1_500_000L, clip);
            ring.hold(-1);
            byte[] out = jpeg;
            String name = "Foto_" + Util.stamp() + ".jpg";
            if (ts >= 0 && clip.length() > 0) {
                out = MotionPhoto.build(jpeg, Util.readFile(clip), ts);
                name = "MVIMG_" + Util.stamp() + ".jpg";
            } else {
                toast("Klip Live belum siap, disimpan sebagai foto biasa.");
            }
            //noinspection ResultOfMethodCallIgnored
            clip.delete();
            Uri u = Util.saveJpeg(this, out, name);
            Prefs.setS(this, Prefs.LAST_URI, u.toString());
            runOnUiThread(this::loadGalleryThumb);
            return true;
        } catch (Exception ex) {
            android.util.Log.w("FokusStack", "live photo gagal", ex);
            ring.hold(-1);
            return false;
        } finally {
            runOnUiThread(() -> overlay.setCountdown(null));
        }
    }

    private void takePhoto() {
        if (busy) return;
        busy = true;
        if (loupe) setLoupe(false);
        final float d = focusDiopter();
        final Exp e = currentExp();
        final int rot = jpegRotation();
        new Thread(() -> {
            try {
                countdown();
                pendingToGallery = true;
                final LiveRing ring = camMode == MODE_PHOTO ? liveRing : null;
                pendingLive = ring != null;
                liveJpeg = null;
                long shotUs = ring != null ? ring.newestPts() : 0;   // jam yang sama dengan klip
                if (ring != null) ring.hold(shotUs - 1_500_000L);
                boolean ok = captureStill(d, e, rot);
                if (ok && ring != null && liveJpeg != null) ok = saveLivePhoto(ring, liveJpeg, shotUs);
                toast(ok ? (ring != null ? "Live Photo tersimpan di Galeri (Pictures/FokusStack)"
                        : "Foto tersimpan di Galeri (Pictures/FokusStack)") : "Foto gagal disimpan");
            } catch (Exception ex) {
                toast("Foto gagal: " + ex.getMessage());
            } finally {
                pendingToGallery = false;
                pendingLive = false;
                liveJpeg = null;
                busy = false;
                runOnUiThread(() -> overlay.setCountdown(null));
            }
        }).start();
    }

    private void startStack() {
        if (busy) return;
        if (maxDiopter <= 0) { toast("Lensa ini fokusnya tetap, tidak bisa focus stacking."); return; }
        if (Math.abs(rangeBar.getNear() - rangeBar.getFar()) < 1e-3) { toast("Titik D dan J masih sama."); return; }
        busy = true;
        setControlsEnabled(false);
        ui.removeCallbacks(autoLoupeOff);
        autoLoupeOn = false;
        if (loupe) setLoupe(false);
        thumbRow.removeAllViews();
        thumbScroll.setVisibility(View.VISIBLE);
        new Thread(this::runStack).start();
    }

    private void runStack() {
        final int n = frameCount;
        final float a = rangeBar.getNear() * maxDiopter, z = rangeBar.getFar() * maxDiopter;
        final int rot = jpegRotation();
        final int speed = Prefs.speed(this);
        final long timeout = speed == 0 ? 450 : speed == 2 ? 2500 : 1500;
        final long settle = speed == 0 ? 0 : speed == 2 ? 250 : 60;
        Exp e = new Exp();
        e.lock = true;
        if (manualExp) {
            e.manual = true; e.iso = iso; e.exp = expNs;
        } else if (manualSensor && lastIso != null && lastExp != null) {
            // Kunci eksposur dari pratinjau supaya semua foto sama terangnya.
            e.manual = true; e.iso = lastIso; e.exp = lastExp;
        }
        File dir = new File(getCacheDir(), "stack_" + System.currentTimeMillis());
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        ArrayList<String> files = new ArrayList<>();
        String err = null;
        try {
            countdown();
            setRepeating(a, e);
            Thread.sleep(300);
            for (int i = 0; i < n; i++) {
                float d = a + (z - a) * i / (float) (n - 1);
                final int k = i;
                runOnUiThread(() -> tvStatus.setText("Memotret " + (k + 1) + "/" + n + " · jangan sentuh HP"));
                waitTarget = d;
                matchCount = 0;
                matchNeed = speed == 2 ? 3 : 1;
                CountDownLatch fl = new CountDownLatch(1);
                focusLatch = fl;
                setRepeating(d, e);
                fl.await(timeout, TimeUnit.MILLISECONDS);
                focusLatch = null;
                if (settle > 0) Thread.sleep(settle);
                File f = new File(dir, String.format(Locale.US, "f%03d.jpg", i));
                pendingToGallery = false;
                pendingFile = f;
                if (!captureStill(d, e, 0)) throw new IOException("foto ke-" + (i + 1) + " gagal diambil");
                files.add(f.getAbsolutePath());
                addThumb(f, rot);
            }
        } catch (Exception ex) {
            err = ex.getMessage();
        } finally {
            pendingFile = null;
            focusLatch = null;
            busy = false;
            runOnUiThread(() -> {
                setControlsEnabled(true);
                thumbScroll.setVisibility(View.GONE);
                overlay.setCountdown(null);
            });
            updatePreview();
        }
        if (err == null) {
            Intent it = new Intent(this, StackActivity.class);
            it.putStringArrayListExtra("files", files);
            it.putExtra("rotation", rot);
            it.putExtra("dir", dir.getAbsolutePath());
            startActivity(it);
        } else {
            Util.deleteDir(dir.getAbsolutePath());
            toast("Stacking gagal: " + err);
        }
    }

    private void addThumb(File f, int rot) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 32;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (b == null) return;
            if (rot != 0) {
                Matrix rm = new Matrix();
                rm.postRotate(rot);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), rm, true);
            }
            final Bitmap bm = b;
            runOnUiThread(() -> {
                ImageView iv = new ImageView(this);
                float dn = getResources().getDisplayMetrics().density;
                int hPx = (int) (56 * dn);
                int wPx = hPx * bm.getWidth() / Math.max(1, bm.getHeight());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(wPx, hPx);
                lp.setMarginEnd((int) (3 * dn));
                iv.setLayoutParams(lp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageBitmap(bm);
                thumbRow.addView(iv);
                thumbScroll.post(() -> thumbScroll.fullScroll(View.FOCUS_RIGHT));
            });
        } catch (Throwable ignored) {}
    }

    // ================================================================== menu ⋯

    private void showMore(View anchorView) {
        PopupMenu pm = new PopupMenu(this, anchorView);
        pm.getMenu().add(0, 1, 0, "Stack dari Galeri…");
        pm.getMenu().add(0, 2, 1, "Pengaturan");
        pm.getMenu().add(0, 3, 2, torch ? "Matikan senter" : "Nyalakan senter");
        pm.getMenu().add(0, 4, 3, "Pilih kamera");
        pm.getMenu().add(0, 5, 4, "Info lensa & hardware");
        pm.getMenu().add(0, 7, 6, "Bahasa: " + (I18n.english(this) ? "English" : "Indonesia"));
        I18n.apply(this, pm.getMenu());
        pm.getMenu().add(0, 6, 5, "Kurva zoom: " + new String[]{"Langsung", "Halus", "Sinematik (lambat)"}[Prefs.get(this, "zoomCurve", 1)]);
        pm.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 6: Prefs.set(this, "zoomCurve", (Prefs.get(this, "zoomCurve", 1) + 1) % 3); return true;
                case 1: pickFromGallery(); return true;
                case 2: showSettings(); return true;
                case 3: torch = !torch; updatePreview(); return true;
                case 4: chooseCamera(); return true;
                case 5: showInfo(); return true;
                case 7: pickLanguage(); return true;
            }
            return false;
        });
        pm.show();
    }

    private void showSettings() {
        final String[][] opts = {Prefs.SPEED_L, Prefs.METHOD_L, Prefs.ALIGN_L, Prefs.ANCHOR_L, Prefs.TIMER_L, Prefs.VOLUME_L,
                Prefs.FORMAT_L, Prefs.YESNO_L, Prefs.YESNO_L, Prefs.PEAK_L};
        final String[] keys = {Prefs.SPEED, Prefs.METHOD, Prefs.ALIGN, Prefs.ANCHOR, Prefs.TIMER, Prefs.VOLUME, Prefs.FORMAT,
                Prefs.SAVE_BRACKET, Prefs.AUTO_LOUPE, Prefs.PEAK_SENS};
        final String[] names = {"Kecepatan bracketing", "Metode penggabungan", "Penyelarasan", "Anchor", "Timer", "Tombol volume",
                "Format hasil", "Simpan juga foto mentah", "Lupa otomatis saat geser fokus", "Sensitivitas peaking"};
        final int[] defs = {1, 0, 1, 0, 0, 0, 0, 0, 1, 1};
        String[] items = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            int v = Math.max(0, Math.min(opts[i].length - 1, Prefs.get(this, keys[i], defs[i])));
            items[i] = names[i] + ": " + opts[i][v];
        }
        new I18n.Dialog(this)
                .setTitle("Pengaturan bracketing & stacking")
                .setItems(items, (d, which) -> {
                    int cur = Math.max(0, Math.min(opts[which].length - 1, Prefs.get(this, keys[which], defs[which])));
                    new I18n.Dialog(this)
                            .setTitle(names[which])
                            .setSingleChoiceItems(opts[which], cur, (d2, v) -> {
                                Prefs.set(this, keys[which], v);
                                d2.dismiss();
                                showSettings();
                            })
                            .setNegativeButton("Batal", (d2, v) -> showSettings())
                            .show();
                })
                .setPositiveButton("Selesai", null)
                .show();
    }

    private void pickFromGallery() {
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("image/*");
        it.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(it, REQ_PICK);
            toast("Pilih 2 foto atau lebih (urutan mengikuti nama file).");
        } catch (Exception ex) {
            toast("Galeri tidak bisa dibuka: " + ex.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_LUT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri u = data.getData();
            new Thread(() -> {
                try {
                    String n = Util.displayName(this, u);
                    if (n == null || !n.toLowerCase(Locale.US).endsWith(".cube")) n = "lut_" + Util.stamp() + ".cube";
                    File tmp = new File(getCacheDir(), "impor.cube");
                    Util.copyUri(this, u, tmp);
                    try (java.io.InputStream in = new java.io.FileInputStream(tmp)) { Luts.parseCube(n, in); }  // cek valid
                    File dst = new File(Luts.dir(this), n.replaceAll("[^A-Za-z0-9._ -]", "_"));
                    if (!tmp.renameTo(dst)) { Util.copyUri(this, Uri.fromFile(tmp), dst); }
                    Prefs.set(this, "vColor", Luts.names(this).indexOf("LUT: " + dst.getName().replaceAll("(?i)\\.cube$", "")));
                    toast("LUT ditambahkan: " + dst.getName());
                    runOnUiThread(() -> { applyColor(); refreshVideoPills(); });
                } catch (Exception ex) {
                    toast("Bukan file LUT 3D .cube yang valid: " + ex.getMessage());
                }
            }).start();
            return;
        }
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null) return;
        final List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            ClipData cd = data.getClipData();
            for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.size() < 2) { toast("Pilih minimal 2 foto."); return; }
        toast("Menyalin " + uris.size() + " foto…");
        new Thread(() -> {
            try {
                List<String[]> named = new ArrayList<>();
                for (Uri u : uris) named.add(new String[]{Util.displayName(this, u), u.toString()});
                Collections.sort(named, (x, y) -> x[0].compareToIgnoreCase(y[0]));
                File dir = new File(getCacheDir(), "galeri_" + System.currentTimeMillis());
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                ArrayList<String> files = new ArrayList<>();
                for (int i = 0; i < named.size(); i++) {
                    File f = new File(dir, String.format(Locale.US, "g%03d.jpg", i));
                    Util.copyUri(this, Uri.parse(named.get(i)[1]), f);
                    files.add(f.getAbsolutePath());
                }
                Intent it = new Intent(this, StackActivity.class);
                it.putStringArrayListExtra("files", files);
                it.putExtra("rotation", 0);
                it.putExtra("gallery", true);
                it.putExtra("dir", dir.getAbsolutePath());
                runOnUiThread(() -> startActivity(it));
            } catch (Exception ex) {
                toast("Gagal menyalin foto: " + ex.getMessage());
            }
        }).start();
    }

    private void chooseCamera() {
        if (busy || recording) return;
        final List<String> ids = CameraInfo.backIds(manager);
        if (ids.isEmpty()) { toast("Tidak ada kamera belakang lain."); return; }
        String[] labels = new String[ids.size()];
        for (int i = 0; i < ids.size(); i++) labels[i] = CameraInfo.label(manager, ids.get(i));
        new I18n.Dialog(this)
                .setTitle("Pilih kamera")
                .setItems(labels, (dlg, which) -> {
                    String prev = cameraId;
                    closeCamera();
                    cameraId = ids.get(which);
                    openCamera();
                    if (device == null && !opening) { cameraId = prev; openCamera(); }
                })
                .show();
    }

    private void pickLanguage() {
        new I18n.Dialog(this)
                .setTitle("Bahasa / Language")
                .setSingleChoiceItems(new CharSequence[]{"Indonesia", "English"}, I18n.english(this) ? 1 : 0, (d, w) -> {
                    d.dismiss();
                    if ((w == 1) != I18n.english(this)) { I18n.set(this, w == 1); recreate(); }
                })
                .show();
    }

    private void showInfo() {
        final String text = I18n.t(this, CameraInfo.dump(manager, cameraId, activePhys));
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextIsSelectable(true);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new I18n.Dialog(this)
                .setTitle("Info lensa & hardware")
                .setView(sv)
                .setPositiveButton("Salin", (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("Info lensa", text));
                    toast("Disalin. Tempel di chat Claude.");
                })
                .setNegativeButton("Tutup", null)
                .show();
    }

    private void toast(String s) {
        final String m = I18n.t(this, s);
        runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show());
    }
}
