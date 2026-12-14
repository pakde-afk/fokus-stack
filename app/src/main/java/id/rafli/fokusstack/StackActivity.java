package id.rafli.fokusstack;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfInt;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.util.ArrayList;

/**
 * Alur setelah memotret (mengikuti Reeflex): pilih anchor → stack → periksa (zoom) → simpan.
 */
public class StackActivity extends Activity {

    private ZoomImageView iv;
    private TextView tvTitle, tvProgress;
    private ProgressBar pb;
    private Button btnToggle, btnSave, btnDiscard, btnStart, btnRaw;
    private HorizontalScrollView anchorScroll;
    private LinearLayout anchorRow;

    private FocusStacker stacker;
    private ArrayList<String> files;
    private int rotation;
    private boolean fromGallery;
    private String dir;

    private Mat result;
    private Bitmap resultBmp, heatBmp;
    private Bitmap[] thumbs;
    private int anchor = 0, suggested = 0;
    private boolean showHeat = false;
    private volatile boolean working = false;
    private volatile int previewToken = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_stack);
        I18n.apply(getWindow().getDecorView());
        OpenCVLoader.initLocal();

        iv = findViewById(R.id.ivResult);
        tvTitle = findViewById(R.id.tvTitle);
        tvProgress = findViewById(R.id.tvProgress);
        pb = findViewById(R.id.pb);
        btnToggle = findViewById(R.id.btnToggle);
        btnSave = findViewById(R.id.btnSave);
        btnDiscard = findViewById(R.id.btnDiscard);
        btnStart = findViewById(R.id.btnStart);
        btnRaw = findViewById(R.id.btnRaw);
        anchorScroll = findViewById(R.id.anchorScroll);
        anchorRow = findViewById(R.id.anchorRow);

        files = getIntent().getStringArrayListExtra("files");
        rotation = getIntent().getIntExtra("rotation", 90);
        fromGallery = getIntent().getBooleanExtra("gallery", false);
        dir = getIntent().getStringExtra("dir");
        stacker = new FocusStacker(rotation, fromGallery);

        btnToggle.setOnClickListener(v -> {
            showHeat = !showHeat;
            iv.setImageBitmap(showHeat ? heatBmp : resultBmp);
            btnToggle.setText(showHeat ? "Hasil" : "Peta kedalaman");
        });
        btnSave.setOnClickListener(v -> save());
        btnDiscard.setOnClickListener(v -> confirmDiscard());
        btnStart.setOnClickListener(v -> startStack());
        btnRaw.setOnClickListener(v -> saveRaw());

        if (files == null || files.size() < 2) {
            tvProgress.setText(I18n.t(this, "Perlu minimal 2 foto untuk digabung."));
            return;
        }
        prepareAnchor();
    }

    // ------------------------------------------------------------------ tahap 1: anchor

    private void prepareAnchor() {
        working = true;
        tvTitle.setText(I18n.t(this, "Pilih anchor"));
        tvProgress.setText("Menyiapkan " + files.size() + " foto…");
        final boolean manual = Prefs.anchor(this) == 0;
        new Thread(() -> {
            try {
                int n = files.size();
                thumbs = new Bitmap[n];
                double bestScore = -1;
                for (int i = 0; i < n; i++) {
                    Mat small = stacker.loadSmallGray(files.get(i), Imgcodecs.IMREAD_REDUCED_COLOR_8);
                    Mat gray = new Mat();
                    Imgproc.cvtColor(small, gray, Imgproc.COLOR_BGR2GRAY);
                    double s = FocusStacker.centerSharpness(gray);
                    gray.release();
                    if (s > bestScore) { bestScore = s; suggested = i; }
                    thumbs[i] = toBitmap(small, 400);
                    small.release();
                    final int k = i;
                    runOnUiThread(() -> pb.setProgress((k + 1) * 100 / n));
                }
                anchor = suggested;
                working = false;
                runOnUiThread(() -> {
                    if (manual) showAnchorPicker();
                    else startStack();
                });
            } catch (Throwable t) {
                working = false;
                runOnUiThread(() -> showError("Gagal membaca foto: " + t.getMessage()));
            }
        }).start();
    }

    private void showAnchorPicker() {
        anchorScroll.setVisibility(View.VISIBLE);
        btnStart.setVisibility(View.VISIBLE);
        anchorRow.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < thumbs.length; i++) {
            ImageView t = new ImageView(this);
            Bitmap b = thumbs[i];
            int h = (int) (72 * d);
            int w = b == null ? h : h * b.getWidth() / Math.max(1, b.getHeight());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
            lp.setMarginEnd((int) (4 * d));
            t.setLayoutParams(lp);
            t.setScaleType(ImageView.ScaleType.CENTER_CROP);
            t.setPadding((int) (3 * d), (int) (3 * d), (int) (3 * d), (int) (3 * d));
            t.setImageBitmap(b);
            final int k = i;
            t.setOnClickListener(v -> selectAnchor(k));
            anchorRow.addView(t);
        }
        selectAnchor(anchor);
        final int pos = anchor;
        anchorScroll.post(() -> {
            View v = anchorRow.getChildAt(pos);
            if (v != null) anchorScroll.smoothScrollTo(Math.max(0, v.getLeft() - anchorScroll.getWidth() / 2), 0);
        });
    }

    private void selectAnchor(int k) {
        anchor = k;
        for (int i = 0; i < anchorRow.getChildCount(); i++) {
            anchorRow.getChildAt(i).setBackgroundColor(i == k ? Color.parseColor("#FFC94D") : Color.TRANSPARENT);
        }
        tvProgress.setText("Anchor: foto " + (k + 1) + " dari " + files.size()
                + (k == suggested ? " (disarankan)" : " · saran: foto " + (suggested + 1))
                + "\nPilih foto tempat objek utama paling tajam. Cubit untuk zoom.");
        iv.setImageBitmap(thumbs[k]);
        // Muat versi lebih besar supaya bisa diperiksa dengan zoom.
        final int token = ++previewToken;
        new Thread(() -> {
            try {
                Mat m = stacker.loadSmallGray(files.get(k), Imgcodecs.IMREAD_REDUCED_COLOR_2);
                Bitmap b = toBitmap(m, 2400);
                m.release();
                runOnUiThread(() -> { if (token == previewToken && anchor == k && !working) iv.setImageBitmap(b); });
            } catch (Throwable ignored) {}
        }).start();
    }

    // ------------------------------------------------------------------ tahap 2: stack

    private void startStack() {
        if (working) return;
        working = true;
        tvTitle.setText(I18n.t(this, "Focus Stacking"));
        anchorScroll.setVisibility(View.GONE);
        btnStart.setVisibility(View.GONE);
        btnRaw.setVisibility(View.GONE);
        pb.setProgress(0);
        final int align = Prefs.align(this);
        final int a = anchor;
        new Thread(() -> {
            try {
                Mat r = stacker.run(files, a, align, Prefs.method(this), new FocusStacker.Listener() {
                    @Override
                    public void progress(String msg, int pct) {
                        runOnUiThread(() -> { tvProgress.setText(msg); pb.setProgress(pct); });
                    }

                    @Override
                    public void heatmap(Mat bgr) {
                        final Bitmap b = toBitmap(bgr, 1200);
                        runOnUiThread(() -> iv.setImageBitmap(b));
                    }
                });
                result = r;
                resultBmp = toBitmap(r, 4096);
                heatBmp = toBitmap(stacker.getHeatmap(), 1600);
                runOnUiThread(() -> {
                    working = false;
                    iv.setImageBitmap(resultBmp);
                    pb.setProgress(100);
                    tvProgress.setText("Selesai: " + files.size() + " foto digabung (" + result.cols() + "×"
                            + result.rows() + ", anchor foto " + (a + 1) + "). Cubit untuk zoom.");
                    btnToggle.setVisibility(View.VISIBLE);
                    btnSave.setVisibility(View.VISIBLE);
                });
            } catch (Throwable t) {
                working = false;
                if (stacker.cancelled) return;
                runOnUiThread(() -> showError("Gagal menggabungkan: " + t.getMessage()));
            }
        }).start();
    }

    private void showError(String msg) {
        tvProgress.setText(msg + (fromGallery ? "" : "\nFoto mentahnya masih bisa disimpan ke Galeri untuk di-stack nanti."));
        if (!fromGallery) btnRaw.setVisibility(View.VISIBLE);
        if (thumbs != null) {
            btnStart.setText(I18n.t(this, "Coba lagi"));
            btnStart.setVisibility(View.VISIBLE);
        }
    }

    private static Bitmap toBitmap(Mat bgr, int maxDim) {
        Mat src = bgr;
        Mat small = null;
        int big = Math.max(bgr.cols(), bgr.rows());
        if (big > maxDim) {
            double s = (double) maxDim / big;
            small = new Mat();
            Imgproc.resize(bgr, small, new Size(), s, s, Imgproc.INTER_AREA);
            src = small;
        }
        Mat rgba = new Mat();
        Imgproc.cvtColor(src, rgba, Imgproc.COLOR_BGR2RGBA);
        Bitmap b = Bitmap.createBitmap(rgba.cols(), rgba.rows(), Bitmap.Config.ARGB_8888);
        Utils.matToBitmap(rgba, b);
        rgba.release();
        if (small != null) small.release();
        return b;
    }

    // ------------------------------------------------------------------ simpan

    private void save() {
        if (result == null) return;
        btnSave.setEnabled(false);
        btnDiscard.setEnabled(false);
        final boolean png = Prefs.format(this) == 1;
        final boolean bracket = Prefs.saveBracket(this) && !fromGallery;
        tvProgress.setText(I18n.t(this, "Menyimpan ke Galeri…"));
        new Thread(() -> {
            try {
                String st = Util.stamp();
                MatOfByte buf = new MatOfByte();
                if (png) {
                    Imgcodecs.imencode(".png", result, buf, new MatOfInt(Imgcodecs.IMWRITE_PNG_COMPRESSION, 3));
                    android.net.Uri u = Util.saveImage(this, buf.toArray(), "FokusStack_" + st + ".png", "image/png", null);
                    Prefs.setS(this, Prefs.LAST_URI, u.toString());
                } else {
                    Imgcodecs.imencode(".jpg", result, buf, new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 95));
                    android.net.Uri u = Util.saveImage(this, buf.toArray(), "FokusStack_" + st + ".jpg", "image/jpeg", null);
                    Prefs.setS(this, Prefs.LAST_URI, u.toString());
                }
                buf.release();
                if (bracket) exportFrames(st);
                runOnUiThread(() -> {
                    Toast.makeText(this, I18n.t(this, "Tersimpan di Galeri (Pictures/FokusStack)"), Toast.LENGTH_LONG).show();
                    cleanupAndFinish();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    tvProgress.setText("Gagal menyimpan: " + t.getMessage());
                    btnSave.setEnabled(true);
                    btnDiscard.setEnabled(true);
                });
            }
        }).start();
    }

    private void exportFrames(String st) throws Exception {
        for (int i = 0; i < files.size(); i++) {
            final int k = i;
            runOnUiThread(() -> tvProgress.setText("Menyimpan foto mentah " + (k + 1) + "/" + files.size() + "…"));
            Util.exportFrame(this, new File(files.get(i)), rotation,
                    String.format(java.util.Locale.US, "Bracket_%s_%02d.jpg", st, i + 1), "Bracket_" + st);
        }
    }

    private void saveRaw() {
        btnRaw.setEnabled(false);
        new Thread(() -> {
            try {
                String st = Util.stamp();
                exportFrames(st);
                runOnUiThread(() -> {
                    tvProgress.setText("Foto mentah tersimpan di Pictures/FokusStack/Bracket_" + st
                            + ". Nanti bisa di-stack lewat menu ⋯ → Stack dari Galeri.");
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    tvProgress.setText("Gagal menyimpan foto mentah: " + t.getMessage());
                    btnRaw.setEnabled(true);
                });
            }
        }).start();
    }

    private void confirmDiscard() {
        String msg = working ? "Hentikan proses dan buang foto-foto ini?"
                : result != null ? "Buang hasil tanpa menyimpan?" : "Buang foto-foto ini?";
        new I18n.Dialog(this)
                .setMessage(msg)
                .setPositiveButton("Buang", (d, w) -> {
                    stacker.cancelled = true;
                    cleanupAndFinish();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void cleanupAndFinish() {
        Util.deleteDir(dir);
        if (result != null) { result.release(); result = null; }
        finish();
    }

    @Override
    public void onBackPressed() {
        confirmDiscard();
    }
}
