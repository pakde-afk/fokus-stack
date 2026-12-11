package id.rafli.fokusstack;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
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

import java.util.ArrayList;

public class StackActivity extends Activity {

    private ImageView iv;
    private TextView tvProgress;
    private ProgressBar pb;
    private Button btnToggle, btnSave, btnDiscard;

    private final FocusStacker stacker = new FocusStacker();
    private Mat result;
    private Bitmap resultBmp, heatBmp;
    private boolean showHeat = false;
    private boolean working = true;
    private String dir;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_stack);
        OpenCVLoader.initLocal();

        iv = findViewById(R.id.ivResult);
        tvProgress = findViewById(R.id.tvProgress);
        pb = findViewById(R.id.pb);
        btnToggle = findViewById(R.id.btnToggle);
        btnSave = findViewById(R.id.btnSave);
        btnDiscard = findViewById(R.id.btnDiscard);

        btnToggle.setEnabled(false);
        btnSave.setEnabled(false);

        final ArrayList<String> files = getIntent().getStringArrayListExtra("files");
        final int rotation = getIntent().getIntExtra("rotation", 90);
        dir = getIntent().getStringExtra("dir");

        btnToggle.setOnClickListener(v -> {
            showHeat = !showHeat;
            iv.setImageBitmap(showHeat ? heatBmp : resultBmp);
            btnToggle.setText(showHeat ? "Hasil" : "Peta fokus");
        });
        btnSave.setOnClickListener(v -> save());
        btnDiscard.setOnClickListener(v -> discard());

        if (files == null || files.isEmpty()) {
            tvProgress.setText("Tidak ada foto untuk digabung.");
            working = false;
            return;
        }

        new Thread(() -> {
            try {
                Mat r = stacker.run(files, rotation, new FocusStacker.Listener() {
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
                resultBmp = toBitmap(r, 2400);
                heatBmp = toBitmap(stacker.getHeatmap(), 1200);
                runOnUiThread(() -> {
                    working = false;
                    iv.setImageBitmap(resultBmp);
                    pb.setProgress(100);
                    tvProgress.setText("Selesai: " + files.size() + " foto digabung ("
                            + result.cols() + "×" + result.rows() + ")");
                    btnToggle.setEnabled(true);
                    btnSave.setEnabled(true);
                });
            } catch (Throwable t) {
                if (stacker.cancelled) return;
                runOnUiThread(() -> {
                    working = false;
                    tvProgress.setText("Gagal menggabungkan: " + t.getMessage());
                });
            }
        }).start();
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

    private void save() {
        if (result == null) return;
        btnSave.setEnabled(false);
        btnDiscard.setEnabled(false);
        tvProgress.setText("Menyimpan ke Galeri…");
        new Thread(() -> {
            try {
                MatOfByte buf = new MatOfByte();
                Imgcodecs.imencode(".jpg", result, buf, new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, 95));
                Util.saveJpeg(this, buf.toArray(), "FokusStack_" + Util.stamp() + ".jpg");
                buf.release();
                runOnUiThread(() -> {
                    Toast.makeText(this, "Tersimpan di Galeri (Pictures/FokusStack)", Toast.LENGTH_LONG).show();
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

    private void discard() {
        stacker.cancelled = true;
        cleanupAndFinish();
    }

    private void cleanupAndFinish() {
        Util.deleteDir(dir);
        if (result != null) { result.release(); result = null; }
        finish();
    }

    @Override
    public void onBackPressed() {
        String msg = working ? "Hentikan proses dan buang foto ini?" : "Buang hasil tanpa menyimpan?";
        new AlertDialog.Builder(this)
                .setMessage(msg)
                .setPositiveButton("Buang", (d, w) -> discard())
                .setNegativeButton("Batal", null)
                .show();
    }
}
