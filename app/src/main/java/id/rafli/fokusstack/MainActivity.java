package id.rafli.fokusstack;

import android.Manifest;
import android.app.Activity;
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

    private static final int REQ_CAM = 10, REQ_PICK = 11;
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
        OpenCVLoader.initLocal();
        manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        sensors = (SensorManager) getSystemService(Context.SENSOR_SERVICE);

        texture = findViewById(R.id.texture);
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
            bracketMode = !bracketMode;
            Prefs.set(this, "bracketMode", bracketMode ? 1 : 0);
            applyBracketMode();
            toast(bracketMode ? "Mode Focus Bracketing: shutter memotret " + frameCount + " foto lalu stack"
                    : "Mode foto tunggal");
        });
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

        bracketMode = Prefs.get(this, "bracketMode", 1) == 1;
        tvFormat.setText(Prefs.format(this) == 1 ? "PNG" : "JPEG");
        setFrames(frameCount);
        applyBracketMode();
        refreshToggles();
        cameraId = defaultCamera();
    }

    @Override
    protected void onResume() {
        super.onResume();
        startThreads();
        if (orientListener.canDetectOrientation()) orientListener.enable();
        registerLevel();
        loadGalleryThumb();
        if (texture.isAvailable()) openCamera();
    }

    // ================================================================== shutter, mode, galeri

    private void shutter() {
        if (bracketMode) startStack(); else takePhoto();
    }

    private void applyBracketMode() {
        btnBracket.setActive(bracketMode);
        btnShutter.setBackgroundResource(bracketMode ? R.drawable.shutter_stack : R.drawable.shutter_photo);
        rangeBar.setAlpha(bracketMode ? 1f : 0.45f);
    }

    private void pickFrames() {
        if (busy) return;
        NumberPicker np = new NumberPicker(this);
        np.setMinValue(3);
        np.setMaxValue(100);
        np.setValue(frameCount);
        np.setWrapSelectorWheel(false);
        new AlertDialog.Builder(this)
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
            it.setDataAndType(Uri.parse(s), "image/*");
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(it);
        } catch (Exception e) {
            pickFromGallery();
        }
    }

    @Override
    protected void onPause() {
        orientListener.disable();
        sensors.unregisterListener(this);
        closeCamera();
        stopThreads();
        super.onPause();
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
                if (mode == 0) startStack(); else takePhoto();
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
        camThread = new HandlerThread("kamera");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        anaThread = new HandlerThread("analisis");
        anaThread.start();
        anaHandler = new Handler(anaThread.getLooper());
    }

    private void stopThreads() {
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
        if (device != null || opening) return;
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

            StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) throw new IllegalStateException("tidak ada konfigurasi stream");
            previewSize = choose(map.getOutputSizes(SurfaceTexture.class), 1920);
            Size yuv = choose(map.getOutputSizes(ImageFormat.YUV_420_888), 800);
            Size jpg = chooseByArea(map.getOutputSizes(ImageFormat.JPEG), maxPhotoArea());

            yuvReader = ImageReader.newInstance(yuv.getWidth(), yuv.getHeight(), ImageFormat.YUV_420_888, 2);
            yuvReader.setOnImageAvailableListener(this::onYuv, anaHandler);
            jpegReader = ImageReader.newInstance(jpg.getWidth(), jpg.getHeight(), ImageFormat.JPEG, 3);
            jpegReader.setOnImageAvailableListener(this::onJpeg, camHandler);

            texture.setAspectRatio(previewSize.getHeight(), previewSize.getWidth());
            zoomRatio = 1f;
            setupControlsForCamera();
            opening = true;
            manager.openCamera(cameraId, stateCb, camHandler);
        } catch (Exception e) {
            opening = false;
            toast("Gagal membuka kamera " + cameraId + ": " + e.getMessage());
        }
    }

    private void closeCamera() {
        synchronized (reqLock) {
            try { if (session != null) session.close(); } catch (Exception ignored) {}
            session = null;
            try { if (device != null) device.close(); } catch (Exception ignored) {}
            device = null;
        }
        if (yuvReader != null) { yuvReader.close(); yuvReader = null; }
        if (jpegReader != null) { jpegReader.close(); jpegReader = null; }
        opening = false;
    }

    private final CameraDevice.StateCallback stateCb = new CameraDevice.StateCallback() {
        @Override public void onOpened(CameraDevice d) { opening = false; device = d; createSession(); }
        @Override public void onDisconnected(CameraDevice d) { opening = false; d.close(); device = null; }
        @Override public void onError(CameraDevice d, int error) {
            opening = false;
            d.close();
            device = null;
            toast("Kamera error (" + error + ")");
        }
    };

    @SuppressWarnings("deprecation")
    private void createSession() {
        try {
            SurfaceTexture st = texture.getSurfaceTexture();
            if (st == null) return;
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            previewSurface = new Surface(st);
            device.createCaptureSession(Arrays.asList(previewSurface, yuvReader.getSurface(), jpegReader.getSurface()),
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
                CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                b.addTarget(previewSurface);
                b.addTarget(yuvReader.getSurface());
                applyCommon(b, diopter, e);
                session.setRepeatingRequest(b.build(), previewCb, camHandler);
            } catch (Exception ignored) {}
        }
    }

    private void applyCommon(CaptureRequest.Builder b, float diopter, Exp e) {
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
        if (afMode) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO);
            MeteringRectangle[] r = afRegions;
            if (r != null && maxAfRegions > 0) b.set(CaptureRequest.CONTROL_AF_REGIONS, r);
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
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, Math.max(e.exp, 33_333_333L));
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
        if (busy || maxDiopter <= 0) return;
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
                    CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                    b.addTarget(previewSurface);
                    b.addTarget(yuvReader.getSurface());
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
                        CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        b.addTarget(previewSurface);
                        b.addTarget(yuvReader.getSurface());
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
                if (maxDiopter <= 0) { tvDial.setText("MF: lensa fokus tetap"); break; }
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
        chips[P_MF].setText(chipText("MF", String.format(Locale.US, "%.2f", focusNorm), false));
        chips[P_WB].setText(chipText("WB", wbIdx == 0 ? "Auto" : wbLabels[Math.min(wbIdx, wbLabels.length - 1)], false));
    }

    /** Label tebal di atas, nilai kecil abu-abu di bawah (seperti Reeflex). "A" = auto. */
    private CharSequence chipText(String label, String value, boolean auto) {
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

    private void refreshStatus() {
        String phys = activePhys != null ? " · lensa " + activePhys : "";
        tvStatus.setText(String.format(Locale.US, "MANUAL %.1fx · kamera %s%s · %s", zoomRatio, cameraId, phys,
                manualExp ? "M" : "A"));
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
                b.setOnClickListener(v -> {
                    if (busy) return;
                    zoomRatio = (Float) v.getTag();
                    highlightZoom();
                    updatePreview();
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
        for (View v : new View[]{texture, peakView}) {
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
                Uri u = Util.saveJpeg(this, bytes, "Foto_" + Util.stamp() + ".jpg");
                Prefs.setS(this, Prefs.LAST_URI, u.toString());
                runOnUiThread(this::loadGalleryThumb);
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
                boolean ok = captureStill(d, e, rot);
                toast(ok ? "Foto tersimpan di Galeri (Pictures/FokusStack)" : "Foto gagal disimpan");
            } catch (Exception ex) {
                toast("Foto gagal: " + ex.getMessage());
            } finally {
                pendingToGallery = false;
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
        pm.getMenu().add(0, 5, 4, "Info lensa");
        pm.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: pickFromGallery(); return true;
                case 2: showSettings(); return true;
                case 3: torch = !torch; updatePreview(); return true;
                case 4: chooseCamera(); return true;
                case 5: showInfo(); return true;
            }
            return false;
        });
        pm.show();
    }

    private void showSettings() {
        final String[][] opts = {Prefs.SPEED_L, Prefs.ALIGN_L, Prefs.ANCHOR_L, Prefs.TIMER_L, Prefs.VOLUME_L,
                Prefs.FORMAT_L, Prefs.YESNO_L, Prefs.YESNO_L, Prefs.PEAK_L};
        final String[] keys = {Prefs.SPEED, Prefs.ALIGN, Prefs.ANCHOR, Prefs.TIMER, Prefs.VOLUME, Prefs.FORMAT,
                Prefs.SAVE_BRACKET, Prefs.AUTO_LOUPE, Prefs.PEAK_SENS};
        final String[] names = {"Kecepatan bracketing", "Penyelarasan", "Anchor", "Timer", "Tombol volume",
                "Format hasil", "Simpan juga foto mentah", "Lupa otomatis saat geser fokus", "Sensitivitas peaking"};
        final int[] defs = {1, 1, 0, 0, 0, 0, 0, 1, 1};
        String[] items = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            int v = Math.max(0, Math.min(opts[i].length - 1, Prefs.get(this, keys[i], defs[i])));
            items[i] = names[i] + ": " + opts[i][v];
        }
        new AlertDialog.Builder(this)
                .setTitle("Pengaturan bracketing & stacking")
                .setItems(items, (d, which) -> {
                    int cur = Math.max(0, Math.min(opts[which].length - 1, Prefs.get(this, keys[which], defs[which])));
                    new AlertDialog.Builder(this)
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
        if (busy) return;
        final List<String> ids = CameraInfo.backIds(manager);
        if (ids.isEmpty()) { toast("Tidak ada kamera belakang lain."); return; }
        String[] labels = new String[ids.size()];
        for (int i = 0; i < ids.size(); i++) labels[i] = CameraInfo.label(manager, ids.get(i));
        new AlertDialog.Builder(this)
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

    private void showInfo() {
        final String text = CameraInfo.dump(manager, cameraId, activePhys);
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextIsSelectable(true);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("Info lensa")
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
        runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show());
    }
}
