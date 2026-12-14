package id.rafli.fokusstack;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pilihan bahasa: Indonesia (asli) atau English. Teks aplikasi ditulis dalam bahasa Indonesia; saat
 * English dipilih, frasa yang dikenal diganti lewat kamus (frasa terpanjang lebih dulu).
 */
public final class I18n {
    private I18n() {}

    private static Boolean en;
    private static Pattern pat;
    private static final Map<String, String> MAP = new HashMap<>();

    private static final String[][] DICT = {
            // mode & tombol utama
            {"FOTO", "PHOTO"}, {"Mulai stack", "Start stack"}, {"Simpan foto mentah", "Keep raw photos"},
            {"Simpan", "Save"}, {"Buang", "Discard"}, {"Batal", "Cancel"}, {"Selesai", "Done"}, {"Tutup", "Close"},
            {"Salin", "Copy"}, {"Reset", "Reset"}, {"Coba lagi", "Try again"}, {"Pilih anchor", "Pick anchor"},
            {"Menyiapkan…", "Preparing…"}, {"Menyiapkan", "Preparing"}, {"LUPA 4x", "LOUPE 4x"}, {"Peta kedalaman", "Depth map"},
            {"Hasil", "Result"}, {"Diubah", "Edited"}, {"foto", "photos"},
            // pil
            {"Resolusi", "Resolution"}, {"Kecepatan", "Speed"}, {"Suara", "Audio"}, {"Warna", "Color"},
            {"Kurva", "Curve"}, {"Nyala", "On"}, {"Mati", "Off"}, {"Peta", "Map"},
            {"Mikrofon", "Microphone"}, {"Tanpa suara", "Muted"},
            {"Lurus ±45°", "Level ±45°"}, {"Kunci 360°", "Lock 360°"}, {"EIS bawaan HP", "Phone EIS"},
            {"Gyro halus", "Gyro smooth"}, {"Gyro kuat", "Gyro strong"}, {"Gyro super", "Gyro super"},
            {"Siang", "Daylight"}, {"Berawan", "Cloudy"}, {"Teduh", "Shade"}, {"Neon", "Fluorescent"}, {"Lampu", "Tungsten"},
            {"Halus", "Smooth"}, {"Langsung", "Instant"}, {"Sinematik (lambat)", "Cinematic (slow)"}, {"Sinematik", "Cinematic"},
            {"Kontinu", "Cont."}, {"Sembunyikan", "Hide"}, {"Unduh model AI?", "Download AI model?"},
            {"Bokeh AI butuh model kedalaman yang diunduh sekali saja:", "AI bokeh needs a depth model, downloaded only once:"},
            {"Sebaiknya pakai Wi-Fi.", "Wi-Fi recommended."}, {"Mengunduh model AI…", "Downloading AI model…"},
            {"Model AI siap dipakai.", "AI model ready."}, {"Unduhan gagal: ", "Download failed: "},
            {"model cepat (MiDaS)", "fast model (MiDaS)"}, {"model kualitas tinggi (Depth Anything 3)", "high-quality model (Depth Anything 3)"},
            {"Unduh", "Download"}, {"Nanti", "Later"}, {"Metode penggabungan", "Merge method"},
            {"Piramida (anti-bayangan, disarankan)", "Pyramid (anti-halo, recommended)"},
            {"Peta kedalaman (cara lama)", "Depth map (old method)"}, {"Menggabungkan", "Merging"},
            {"Menyelaraskan", "Aligning"}, {"Mengukur ketajaman", "Measuring sharpness"}, {"Menyelesaikan…", "Finishing…"}, {"Kualitas foto", "Photo quality"}, {"Tinggi", "High"}, {"Cepat", "Fast"},
            {"Model kualitas tinggi gagal dimuat, pakai model cepat.", "High-quality model failed to load, using the fast model."},
            // info hardware
            {"Perangkat", "Device"}, {"inti", "cores"}, {"Aktif: kamera", "Active: camera"}, {"Kamera", "Camera"},
            {"terdaftar", "listed"}, {"tersembunyi", "hidden"}, {"Arah", "Facing"}, {"belakang", "back"},
            {"depan", "front"}, {"eksternal", "external"}, {"Fokus min", "Min focus"}, {"dioptri", "diopters"},
            {"kalibrasi", "calibration"}, {"perkiraan", "approximate"}, {"ya", "yes"}, {"tidak", "no"},
            {"Multi-lensa", "Multi-lens"}, {"JPEG maks", "Max JPEG"}, {"FPS biasa maks", "Max normal FPS"},
            {"tidak ada", "none"}, {"EIS bawaan", "Built-in EIS"}, {"piksel", "pixel"}, {"Jam sensor", "Sensor clock"},
            {"realtime (cocok gyro)", "realtime (gyro-synced)"}, {"tidak pasti", "uncertain"}, {"fokus tetap", "fixed focus"},
            {"tetap", "fixed"}, {"Lensa fisik di dalamnya", "Physical lenses inside"}, {"lensa fisik", "physical lens"},
            {"fisik", "physical"}, {"tidak bisa dibaca", "unreadable"}, {"gagal dibaca", "could not be read"}, {"f/4 (lembut)", "f/4 (soft)"}, {"f/1.2 (kuat)", "f/1.2 (strong)"},
            {"AF kontinu · geser dial untuk fokus manual", "Continuous AF · turn the dial for manual focus"},
            {"MF: lensa fokus tetap", "MF: fixed-focus lens"},
            // menu & dialog
            {"Stack dari Galeri…", "Stack from Gallery…"}, {"Pengaturan", "Settings"},
            {"Matikan senter", "Torch off"}, {"Nyalakan senter", "Torch on"}, {"Pilih kamera", "Choose camera"},
            {"Info lensa", "Lens info"}, {"Info lensa & hardware", "Lens & hardware info"}, {"Kurva zoom", "Zoom curve"},
            {"Bahasa", "Language"}, {"Warna foto & video", "Photo & video color"}, {"Kurva & penyesuaian", "Curve & adjustments"},
            {"Watermark (foto & video)", "Watermark (photo & video)"}, {"Teks watermark", "Watermark text"},
            {"Tanggal & jam", "Date & time"}, {"Teks", "Text"}, {"Jumlah foto per bracket", "Photos per bracket"},
            {"Pengaturan bracketing & stacking", "Bracketing & stacking settings"}, {"Bokeh AI (latar kabur)", "AI bokeh (blurred background)"},
            {"Lihat peta kedalaman", "Show depth map"}, {"Kekuatan warna", "Color strength"}, {"Saturasi", "Saturation"},
            {"Suhu (dingin ↔ hangat)", "Temperature (cool ↔ warm)"}, {"Hitam", "Blacks"}, {"Bayangan", "Shadows"},
            {"Tengah", "Midtones"}, {"Terang", "Highlights"}, {"Putih", "Whites"},
            {"Kecepatan bracketing", "Bracketing speed"}, {"Sensitivitas peaking", "Peaking sensitivity"},
            {"Lupa otomatis saat geser fokus", "Auto loupe while focusing"}, {"Simpan juga foto mentah", "Also keep raw photos"},
            {"Format hasil", "Output format"}, {"Penyelarasan", "Alignment"}, {"Tombol volume", "Volume buttons"},
            {"Resolusi video", "Video resolution"}, {"Frame rate", "Frame rate"}, {"Stabilisasi (smooth)", "Stabilization (smooth)"},
            {"Kunci cakrawala", "Horizon lock"}, {"Buang foto-foto ini?", "Discard these photos?"},
            {"Buang hasil tanpa menyimpan?", "Discard result without saving?"},
            {"Hentikan proses dan buang foto-foto ini?", "Stop and discard these photos?"},
            {"Mode foto biasa", "Normal photo mode"}, {"Tersimpan di Galeri (Pictures/FokusStack)", "Saved to Gallery (Pictures/FokusStack)"},
            // pesan
            {"Foto tersimpan di Galeri (Pictures/FokusStack)", "Photo saved to Gallery (Pictures/FokusStack)"},
            {"Live Photo tersimpan di Galeri (Pictures/FokusStack)", "Live Photo saved to Gallery (Pictures/FokusStack)"},
            {"Video tersimpan di Galeri (Movies/FokusStack)", "Video saved to Gallery (Movies/FokusStack)"},
            {"Video terlalu pendek, tidak disimpan", "Video too short, not saved"}, {"Foto gagal disimpan", "Photo could not be saved"},
            {"Hentikan rekaman dulu.", "Stop recording first."}, {"Tunggu sampai selesai dulu.", "Wait until it finishes."},
            {"Ketuk subjek di layar untuk memilih yang tajam.", "Tap the subject on screen to keep it sharp."},
            {"Live Photo nyala: tiap foto menyimpan klip 1,5 dtk sebelum & sesudah jepretan.",
                    "Live Photo on: each photo keeps a clip 1.5 s before & after the shot."},
            {"Live Photo mati.", "Live Photo off."}, {"Klip Live belum siap, disimpan sebagai foto biasa.", "Live clip not ready, saved as a normal photo."},
            {"Eksposur & white balance kembali Auto", "Exposure & white balance back to Auto"},
            {"Fokus otomatis kontinu (AF-C)", "Continuous autofocus (AF-C)"}, {"EV hanya berlaku saat ISO & SS Auto.", "EV only works when ISO & SS are Auto."},
            {"Kamera ini tidak mendukung ISO/shutter manual.", "This camera has no manual ISO/shutter."},
            {"Lensa ini fokusnya tetap, tidak bisa focus stacking.", "This lens has fixed focus, no focus stacking."},
            {"Lensa ini fokusnya tetap.", "This lens has fixed focus."}, {"Titik D dan J masih sama.", "Near and far points are the same."},
            {"Tidak ada kamera belakang lain.", "No other rear camera."}, {"Izin kamera diperlukan.", "Camera permission is required."},
            {"Pilih minimal 2 foto.", "Pick at least 2 photos."}, {"Perlu minimal 2 foto untuk digabung.", "Need at least 2 photos to merge."},
            {"Disalin. Tempel di chat Claude.", "Copied."}, {"Menyimpan ke Galeri…", "Saving to Gallery…"},
            {"Filter gagal diterapkan, foto asli disimpan.", "Filter failed, original photo saved."},
            {"Ketuk-fokus tidak tersedia saat slow-mo (AF otomatis).", "Tap-to-focus is not available in slow-mo (auto AF)."},
            {"Bahasa: Indonesia", "Language: English"},
            {"Gagal", "Failed"}, {"gagal", "failed"}, {"Memotret", "Shooting"}, {"Menyimpan foto mentah", "Saving raw photos"},
            {"Kedalaman", "Depth"}, {"langkah", "step"}, {"per foto", "per photo"},
    };

    public static boolean english(Context c) {
        if (en == null) {
            int p = Prefs.get(c, "lang", -1);
            if (p < 0) {
                String l = Locale.getDefault().getLanguage();
                p = l.equals("in") || l.equals("id") ? 0 : 1;
            }
            en = p == 1;
        }
        return en;
    }

    public static void set(Context c, boolean english) {
        Prefs.set(c, "lang", english ? 1 : 0);
        en = english;
    }

    private static synchronized Pattern pattern() {
        if (pat == null) {
            List<String> keys = new ArrayList<>();
            for (String[] e : DICT) { MAP.put(e[0], e[1]); keys.add(e[0]); }
            Collections.sort(keys, (a, b) -> b.length() - a.length());
            StringBuilder sb = new StringBuilder("(?<![\\p{L}])(");
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) sb.append('|');
                sb.append(Pattern.quote(keys.get(i)));
            }
            sb.append(")(?![\\p{L}])");
            pat = Pattern.compile(sb.toString());
        }
        return pat;
    }

    /** Terjemahkan (hanya saat English dipilih). */
    public static String t(Context c, String s) {
        if (s == null || !english(c) || s.isEmpty()) return s;
        Matcher m = pattern().matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(MAP.get(m.group(1))));
        m.appendTail(out);
        return out.toString();
    }

    public static CharSequence t(Context c, CharSequence s) {
        if (s == null || !english(c)) return s;
        if (s instanceof String) return t(c, (String) s);
        String plain = s.toString(), tr = t(c, plain);
        return tr.equals(plain) ? s : tr;
    }

    public static CharSequence[] t(Context c, CharSequence[] a) {
        if (a == null || !english(c)) return a;
        CharSequence[] r = new CharSequence[a.length];
        for (int i = 0; i < a.length; i++) r[i] = t(c, a[i]);
        return r;
    }

    /** Terjemahkan semua teks tetap di layout (sekali setelah setContentView). */
    public static void apply(View v) {
        Context c = v.getContext();
        if (!english(c)) return;
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            CharSequence s = tv.getText();
            if (s != null && s.length() > 0 && !(s instanceof android.text.Spanned)) tv.setText(t(c, s.toString()));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) apply(g.getChildAt(i));
        }
    }

    public static void apply(Context c, Menu m) {
        if (!english(c)) return;
        for (int i = 0; i < m.size(); i++) {
            MenuItem it = m.getItem(i);
            it.setTitle(t(c, it.getTitle()));
        }
    }

    /** AlertDialog.Builder yang otomatis menerjemahkan judul, isi, pilihan dan tombol. */
    public static class Dialog extends AlertDialog.Builder {
        private final Context c;
        public Dialog(Context c) { super(c); this.c = c; }
        @Override public AlertDialog.Builder setTitle(CharSequence s) { return super.setTitle(t(c, s)); }
        @Override public AlertDialog.Builder setMessage(CharSequence s) { return super.setMessage(t(c, s)); }
        @Override public AlertDialog.Builder setItems(CharSequence[] a, DialogInterface.OnClickListener l) { return super.setItems(t(c, a), l); }
        @Override public AlertDialog.Builder setSingleChoiceItems(CharSequence[] a, int i, DialogInterface.OnClickListener l) { return super.setSingleChoiceItems(t(c, a), i, l); }
        @Override public AlertDialog.Builder setPositiveButton(CharSequence s, DialogInterface.OnClickListener l) { return super.setPositiveButton(t(c, s), l); }
        @Override public AlertDialog.Builder setNegativeButton(CharSequence s, DialogInterface.OnClickListener l) { return super.setNegativeButton(t(c, s), l); }
        @Override public AlertDialog.Builder setNeutralButton(CharSequence s, DialogInterface.OnClickListener l) { return super.setNeutralButton(t(c, s), l); }
    }
}
