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
import android.graphics.Matrix;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {

    private static final int REQ_CAM = 10;
    private static final float[] ZOOMS = {0.6f, 1f, 2f, 3f, 5f, 10f};

    // Kamera
    private CameraManager manager;
    private String cameraId;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader yuvReader, jpegReader;
    private Surface previewSurface;
    private Size previewSize;
    private HandlerThread camThread, anaThread;
    private Handler camHandler, anaHandler;
    private volatile boolean opening = false;
    private final Object reqLock = new Object();

    // Tampilan
    private AutoFitTextureView texture;
    private ImageView peakView;
    private TextView tvLoupe;
    private HorizontalScrollView thumbScroll;
    private LinearLayout thumbRow;
    private boolean loupe = false;
    private TextView tvStatus, tvFocus, tvRange, tvCount, tvEv, tvIso, tvShutter;
    private SeekBar sbFocus, sbEv, sbIso, sbShutter;
    private LinearLayout zoomRow, autoGroup, manualGroup;
    private Button btnExpMode, btnTorch, btnPeak;

    // Pengaturan
    private int sensorOrientation = 90;
    private float logicalMinFocus = 0f;
    private volatile float maxDiopter = 0f;
    private volatile float focusDiopter = 0f;
    private int focusProgress = 300;
    private boolean uncalibrated = false;
    private volatile float zoomRatio = 1f;
    private Range<Float> zoomRange;
    private boolean manualSensor = false;
    private volatile boolean manualExposure = false;
    private volatile int iso = 100;
    private volatile long expNs = 10_000_000L;
    private volatile int evIndex = 0;
    private Range<Integer> isoRange, evRange;
    private Range<Long> expRange;
    private volatile boolean peaking = true, torch = false;
    private Float nearD = null, farD = null;
    private int frameCount = 15;
    private volatile boolean busy = false;

    // Hasil terakhir dari kamera
    private volatile String activePhys = null;
    private volatile Integer lastIso;
    private volatile Long lastExp;
    private volatile Float lastFocus;
    private volatile Integer lastLensState;
    private long lastStatusMs = 0, lastPeakMs = 0;

    // Sinkronisasi saat memotret beruntun
    private volatile CountDownLatch focusLatch;
    private volatile float waitTarget;
    private volatile CountDownLatch imageLatch;
    private volatile File pendingFile;
    private volatile boolean pendingToGallery;
    private volatile boolean lastSaveOk;

    private final Bitmap[] peakBmp = new Bitmap[2];
    private int peakIdx = 0;
    private byte[] yBytes;

    private static class Exp {
        boolean manual;
        int iso;
        long exp;
        boolean lock;
    }

    // ------------------------------------------------------------------ siklus hidup

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        OpenCVLoader.initLocal();
        manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);

        texture = findViewById(R.id.texture);
        peakView = findViewById(R.id.peakView);
        tvStatus = findViewById(R.id.tvStatus);
        tvFocus = findViewById(R.id.tvFocus);
        tvRange = findViewById(R.id.tvRange);
        tvCount = findViewById(R.id.tvCount);
        tvEv = findViewById(R.id.tvEv);
        tvIso = findViewById(R.id.tvIso);
        tvShutter = findViewById(R.id.tvShutter);
        sbFocus = findViewById(R.id.sbFocus);
        sbEv = findViewById(R.id.sbEv);
        sbIso = findViewById(R.id.sbIso);
        sbShutter = findViewById(R.id.sbShutter);
        zoomRow = findViewById(R.id.zoomRow);
        autoGroup = findViewById(R.id.autoGroup);
        manualGroup = findViewById(R.id.manualGroup);
        btnExpMode = findViewById(R.id.btnExpMode);
        btnTorch = findViewById(R.id.btnTorch);
        btnPeak = findViewById(R.id.btnPeak);
        tvLoupe = findViewById(R.id.tvLoupe);
        thumbScroll = findViewById(R.id.thumbScroll);
        thumbRow = findViewById(R.id.thumbRow);

        texture.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_UP) toggleLoupe(ev.getX(), ev.getY());
            return true;
        });

        texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
        });

        sbFocus.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user) return;
                focusProgress = p;
                focusDiopter = maxDiopter * p / 1000f;
                updateFocusLabel();
                updatePreview();
            }
        });
        sbEv.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user || evRange == null) return;
                evIndex = evRange.getLower() + p;
                tvEv.setText("EV " + (evIndex > 0 ? "+" : "") + evIndex);
                updatePreview();
            }
        });
        sbIso.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user || isoRange == null) return;
                double lo = isoRange.getLower(), hi = isoRange.getUpper();
                iso = (int) Math.round(lo * Math.pow(hi / lo, p / 1000.0));
                tvIso.setText("ISO " + iso);
                updatePreview();
            }
        });
        sbShutter.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (!user || expRange == null) return;
                double lo = expLo(), hi = expHi();
                expNs = Math.round(lo * Math.pow(hi / lo, p / 1000.0));
                tvShutter.setText("Shutter " + Util.shutter(expNs));
                updatePreview();
            }
        });

        findViewById(R.id.btnNear).setOnClickListener(v -> { nearD = focusDiopter; updateRangeLabel(); });
        findViewById(R.id.btnFar).setOnClickListener(v -> { farD = focusDiopter; updateRangeLabel(); });
        findViewById(R.id.btnMinus).setOnClickListener(v -> { frameCount = Math.max(3, frameCount - 1); tvCount.setText(String.valueOf(frameCount)); });
        findViewById(R.id.btnPlus).setOnClickListener(v -> { frameCount = Math.min(40, frameCount + 1); tvCount.setText(String.valueOf(frameCount)); });
        btnExpMode.setOnClickListener(v -> toggleExposure());
        btnTorch.setOnClickListener(v -> {
            torch = !torch;
            btnTorch.setText(torch ? "Senter: Nyala" : "Senter: Mati");
            updatePreview();
        });
        btnPeak.setOnClickListener(v -> {
            peaking = !peaking;
            btnPeak.setText(peaking ? "Peaking: ON" : "Peaking: OFF");
            peakView.setVisibility(peaking ? View.VISIBLE : View.INVISIBLE);
        });
        findViewById(R.id.btnCam).setOnClickListener(v -> chooseCamera());
        findViewById(R.id.btnInfo).setOnClickListener(v -> showInfo());
        findViewById(R.id.btnStack).setOnClickListener(v -> startStack());
        findViewById(R.id.btnPhoto).setOnClickListener(v -> takePhoto());

        tvCount.setText(String.valueOf(frameCount));
        cameraId = defaultCamera();
    }

    @Override
    protected void onResume() {
        super.onResume();
        startThreads();
        if (texture.isAvailable()) openCamera();
    }

    @Override
    protected void onPause() {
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

    // ------------------------------------------------------------------ buka / tutup kamera

    private void openCamera() {
        if (device != null || opening) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
            return;
        }
        if (camHandler == null) return;
        try {
            CameraCharacteristics c = manager.getCameraCharacteristics(cameraId);
            Integer so = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = so == null ? 90 : so;
            Float mf = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            logicalMinFocus = mf == null ? 0f : mf;
            maxDiopter = logicalMinFocus;
            Integer cal = c.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
            uncalibrated = cal != null && cal == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED;
            zoomRange = c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
            int[] caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            manualSensor = false;
            if (caps != null) for (int x : caps) if (x == CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) manualSensor = true;
            isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            expRange = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            evRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
            activePhys = null;

            StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) throw new IllegalStateException("tidak ada konfigurasi stream");
            previewSize = choose(map.getOutputSizes(SurfaceTexture.class), 1920);
            Size yuv = choose(map.getOutputSizes(ImageFormat.YUV_420_888), 800);
            Size jpg = chooseByArea(map.getOutputSizes(ImageFormat.JPEG), 13_000_000L);

            yuvReader = ImageReader.newInstance(yuv.getWidth(), yuv.getHeight(), ImageFormat.YUV_420_888, 2);
            yuvReader.setOnImageAvailableListener(this::onYuv, anaHandler);
            jpegReader = ImageReader.newInstance(jpg.getWidth(), jpg.getHeight(), ImageFormat.JPEG, 3);
            jpegReader.setOnImageAvailableListener(this::onJpeg, camHandler);

            // Layar tegak: lebar:tinggi = sisi pendek:sisi panjang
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
        @Override public void onOpened(CameraDevice d) {
            opening = false;
            device = d;
            createSession();
        }
        @Override public void onDisconnected(CameraDevice d) {
            opening = false;
            d.close();
            device = null;
        }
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
                        @Override public void onConfigureFailed(CameraCaptureSession s) {
                            toast("Konfigurasi kamera gagal");
                        }
                    }, camHandler);
        } catch (Exception e) {
            toast("Sesi kamera gagal: " + e.getMessage());
        }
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

    // ------------------------------------------------------------------ permintaan kamera

    private Exp currentExp() {
        Exp e = new Exp();
        e.manual = manualExposure;
        e.iso = iso;
        e.exp = expNs;
        e.lock = false;
        return e;
    }

    private void updatePreview() {
        if (busy) return;
        setRepeating(focusDiopter, currentExp());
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
        if (maxDiopter > 0) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, diopter);
        }
        if (zoomRange != null) b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio);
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
        b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO);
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
            String phys = res.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
            if (phys != null && !phys.equals(activePhys)) {
                activePhys = phys;
                onPhysChanged(phys);
            }
            CountDownLatch l = focusLatch;
            Float lf = lastFocus;
            if (l != null && lf != null) {
                float tol = Math.max(0.02f, Math.abs(waitTarget) * 0.03f);
                Integer ls = lastLensState;
                boolean still = ls == null || ls == CameraMetadata.LENS_STATE_STATIONARY;
                if (Math.abs(lf - waitTarget) <= tol && still) l.countDown();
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
                focusDiopter = maxDiopter * focusProgress / 1000f;
                updateFocusLabel();
                updatePreview();
            }
            refreshStatus();
        });
    }

    // ------------------------------------------------------------------ focus peaking

    private void onYuv(ImageReader r) {
        Image img = r.acquireLatestImage();
        if (img == null) return;
        try {
            long now = SystemClock.uptimeMillis();
            if (!peaking || now - lastPeakMs < 90) return;
            lastPeakMs = now;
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
            Mat gx = new Mat(), gy = new Mat(), mag = new Mat();
            Imgproc.Sobel(y, gx, CvType.CV_16S, 1, 0);
            Imgproc.Sobel(y, gy, CvType.CV_16S, 0, 1);
            Core.convertScaleAbs(gx, gx);
            Core.convertScaleAbs(gy, gy);
            Core.addWeighted(gx, 0.5, gy, 0.5, 0, mag);
            Core.MinMaxLocResult mm = Core.minMaxLoc(mag);
            double thr = Math.max(40, mm.maxVal * 0.45);
            Mat mask = new Mat();
            Imgproc.threshold(mag, mask, thr, 255, Imgproc.THRESH_BINARY);
            Imgproc.dilate(mask, mask, Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new org.opencv.core.Size(3, 3)));

            Mat rot = new Mat();
            if (sensorOrientation == 90) Core.rotate(mask, rot, Core.ROTATE_90_CLOCKWISE);
            else if (sensorOrientation == 270) Core.rotate(mask, rot, Core.ROTATE_90_COUNTERCLOCKWISE);
            else if (sensorOrientation == 180) Core.rotate(mask, rot, Core.ROTATE_180);
            else mask.copyTo(rot);

            Mat rgba = new Mat(rot.size(), CvType.CV_8UC4, new Scalar(0, 0, 0, 0));
            rgba.setTo(new Scalar(40, 255, 70, 255), rot);
            Bitmap bmp = peakBitmap(rgba.cols(), rgba.rows());
            Utils.matToBitmap(rgba, bmp);
            runOnUiThread(() -> { if (peaking) peakView.setImageBitmap(bmp); });

            full.release(); y.release(); gx.release(); gy.release(); mag.release();
            mask.release(); rot.release(); rgba.release();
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

    // ------------------------------------------------------------------ memotret

    private void onJpeg(ImageReader r) {
        Image img = r.acquireNextImage();
        if (img == null) return;
        boolean ok = false;
        try {
            ByteBuffer b = img.getPlanes()[0].getBuffer();
            byte[] bytes = new byte[b.remaining()];
            b.get(bytes);
            if (pendingToGallery) {
                Util.saveJpeg(this, bytes, "Foto_" + Util.stamp() + ".jpg");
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

    private void takePhoto() {
        if (busy) return;
        busy = true;
        final float d = focusDiopter;
        final Exp e = currentExp();
        new Thread(() -> {
            try {
                pendingToGallery = true;
                boolean ok = captureStill(d, e, sensorOrientation);
                toast(ok ? "Foto tersimpan di Galeri (Pictures/FokusStack)" : "Foto gagal disimpan");
            } catch (Exception ex) {
                toast("Foto gagal: " + ex.getMessage());
            } finally {
                pendingToGallery = false;
                busy = false;
            }
        }).start();
    }

    private void startStack() {
        if (busy) return;
        if (maxDiopter <= 0) { toast("Lensa ini fokusnya tetap, tidak bisa focus stacking."); return; }
        if (nearD == null || farD == null) { toast("Tentukan titik DEKAT dan titik JAUH dulu."); return; }
        if (Math.abs(nearD - farD) < 1e-4) { toast("Titik DEKAT dan JAUH masih sama."); return; }
        busy = true;
        setControlsEnabled(false);
        if (loupe) toggleLoupe(0, 0);
        thumbRow.removeAllViews();
        thumbScroll.setVisibility(View.VISIBLE);
        new Thread(this::runStack).start();
    }

    private void runStack() {
        final int n = frameCount;
        final float a = nearD, z = farD;
        Exp e = new Exp();
        e.lock = true;
        if (manualExposure) {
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
            setRepeating(a, e);
            Thread.sleep(300);
            for (int i = 0; i < n; i++) {
                float d = a + (z - a) * i / (float) (n - 1);
                final int k = i;
                runOnUiThread(() -> tvStatus.setText("Memotret " + (k + 1) + "/" + n + " · jangan sentuh HP"));
                waitTarget = d;
                CountDownLatch fl = new CountDownLatch(1);
                focusLatch = fl;
                setRepeating(d, e);
                fl.await(1500, TimeUnit.MILLISECONDS);
                focusLatch = null;
                Thread.sleep(60);
                File f = new File(dir, String.format(Locale.US, "f%02d.jpg", i));
                pendingToGallery = false;
                pendingFile = f;
                if (!captureStill(d, e, 0)) throw new IOException("foto ke-" + (i + 1) + " gagal diambil");
                files.add(f.getAbsolutePath());
                addThumb(f, i + 1, n);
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
            });
            updatePreview();
        }
        if (err == null) {
            Intent it = new Intent(this, StackActivity.class);
            it.putStringArrayListExtra("files", files);
            it.putExtra("rotation", sensorOrientation);
            it.putExtra("dir", dir.getAbsolutePath());
            startActivity(it);
        } else {
            Util.deleteDir(dir.getAbsolutePath());
            toast("Stacking gagal: " + err);
        }
    }

    // ------------------------------------------------------------------ kontrol

    private void setupControlsForCamera() {
        zoomRow.removeAllViews();
        if (zoomRange != null) {
            List<Float> zs = new ArrayList<>();
            for (float z : ZOOMS) if (zoomRange.contains(z)) zs.add(z);
            for (float z : zs) {
                Button b = new Button(this, null, 0, R.style.Btn);
                String label = (z < 1 ? String.format(Locale.US, "%.1f", z) : String.valueOf((int) z)) + "x";
                b.setText(label);
                b.setTag(z);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                b.setLayoutParams(lp);
                b.setOnClickListener(v -> {
                    if (busy) return;
                    zoomRatio = (Float) v.getTag();
                    nearD = null; farD = null;
                    updateRangeLabel();
                    highlightZoom();
                    updatePreview();
                });
                zoomRow.addView(b);
            }
            highlightZoom();
        }
        sbFocus.setEnabled(maxDiopter > 0);
        sbFocus.setProgress(focusProgress);
        focusDiopter = maxDiopter * focusProgress / 1000f;
        updateFocusLabel();
        nearD = null; farD = null;
        updateRangeLabel();

        if (evRange != null) {
            sbEv.setMax(evRange.getUpper() - evRange.getLower());
            evIndex = Math.max(evRange.getLower(), Math.min(evRange.getUpper(), evIndex));
            sbEv.setProgress(evIndex - evRange.getLower());
            tvEv.setText("EV " + (evIndex > 0 ? "+" : "") + evIndex);
        }
        if (!manualSensor && manualExposure) {
            manualExposure = false;
            applyExposureUi();
        }
    }

    private void highlightZoom() {
        for (int i = 0; i < zoomRow.getChildCount(); i++) {
            View v = zoomRow.getChildAt(i);
            boolean on = v.getTag() instanceof Float && Math.abs((Float) v.getTag() - zoomRatio) < 0.01f;
            ((Button) v).setTextColor(on ? Color.parseColor("#FFC94D") : Color.WHITE);
        }
    }

    private void setControlsEnabled(boolean en) {
        int[] ids = {R.id.btnNear, R.id.btnFar, R.id.btnMinus, R.id.btnPlus, R.id.btnExpMode, R.id.btnCam,
                R.id.btnPhoto, R.id.btnStack, R.id.btnInfo};
        for (int id : ids) findViewById(id).setEnabled(en);
        sbFocus.setEnabled(en && maxDiopter > 0);
        sbEv.setEnabled(en);
        sbIso.setEnabled(en);
        sbShutter.setEnabled(en);
        for (int i = 0; i < zoomRow.getChildCount(); i++) zoomRow.getChildAt(i).setEnabled(en);
    }

    private double expLo() { return Math.max(expRange.getLower(), 125_000L); }          // 1/8000 s
    private double expHi() { return Math.min(expRange.getUpper(), 1_000_000_000L); }    // 1 s

    private void toggleExposure() {
        if (!manualExposure && !manualSensor) { toast("Kamera ini tidak mendukung eksposur manual."); return; }
        manualExposure = !manualExposure;
        if (manualExposure) {
            if (lastIso != null && isoRange != null) iso = isoRange.clamp(lastIso);
            if (lastExp != null && expRange != null) expNs = (long) Math.max(expLo(), Math.min(expHi(), lastExp));
            if (isoRange != null) {
                double lo = isoRange.getLower(), hi = isoRange.getUpper();
                sbIso.setProgress((int) Math.round(1000 * Math.log(iso / lo) / Math.log(hi / lo)));
            }
            if (expRange != null) {
                double lo = expLo(), hi = expHi();
                sbShutter.setProgress((int) Math.round(1000 * Math.log(expNs / lo) / Math.log(hi / lo)));
            }
            tvIso.setText("ISO " + iso);
            tvShutter.setText("Shutter " + Util.shutter(expNs));
        }
        applyExposureUi();
        updatePreview();
    }

    private void applyExposureUi() {
        btnExpMode.setText(manualExposure ? "Eksposur: Manual" : "Eksposur: Auto");
        autoGroup.setVisibility(manualExposure ? View.GONE : View.VISIBLE);
        manualGroup.setVisibility(manualExposure ? View.VISIBLE : View.GONE);
    }

    private void updateFocusLabel() {
        if (maxDiopter <= 0) {
            tvFocus.setText("Fokus: lensa ini fokusnya tetap");
            return;
        }
        tvFocus.setText(String.format(Locale.US, "Fokus: %s%s   ·   MF %.2f",
                Util.distance(focusDiopter), uncalibrated ? " (perkiraan)" : "", mf(focusDiopter)));
    }

    private void updateRangeLabel() {
        tvRange.setText("Dekat: " + (nearD == null ? "-" : Util.distance(nearD) + String.format(Locale.US, " (MF %.2f)", mf(nearD)))
                + "   |   Jauh: " + (farD == null ? "-" : Util.distance(farD) + String.format(Locale.US, " (MF %.2f)", mf(farD))));
    }

    /** Posisi fokus 0.00 (tak hingga) sampai 1.00 (paling dekat), seperti skala MF di Reeflex. */
    private float mf(float diopter) {
        return maxDiopter > 0 ? diopter / maxDiopter : 0f;
    }

    private void toggleLoupe(float x, float y) {
        loupe = !loupe;
        float k = loupe ? 4f : 1f;
        for (View v : new View[]{texture, peakView}) {
            v.setPivotX(x);
            v.setPivotY(y);
            v.setScaleX(k);
            v.setScaleY(k);
        }
        tvLoupe.setVisibility(loupe ? View.VISIBLE : View.GONE);
    }

    private void addThumb(File f, int pos, int total) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 32;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (b == null) return;
            if (sensorOrientation != 0) {
                Matrix rm = new Matrix();
                rm.postRotate(sensorOrientation);
                b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), rm, true);
            }
            final Bitmap bm = b;
            runOnUiThread(() -> {
                ImageView iv = new ImageView(this);
                int hPx = (int) (56 * getResources().getDisplayMetrics().density);
                int wPx = hPx * bm.getWidth() / Math.max(1, bm.getHeight());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(wPx, hPx);
                lp.setMarginEnd((int) (3 * getResources().getDisplayMetrics().density));
                iv.setLayoutParams(lp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageBitmap(bm);
                thumbRow.addView(iv);
                thumbScroll.post(() -> thumbScroll.fullScroll(View.FOCUS_RIGHT));
            });
        } catch (Throwable ignored) {}
    }

    private void refreshStatus() {
        String phys = activePhys != null ? " · lensa " + activePhys : "";
        tvStatus.setText(String.format(Locale.US, "MANUAL %.1fx · kamera %s%s · ISO %s · %s",
                zoomRatio, cameraId, phys, lastIso == null ? "-" : String.valueOf(lastIso), Util.shutter(lastExp)));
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

    private abstract static class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar s) {}
        @Override public void onStopTrackingTouch(SeekBar s) {}
    }
}
