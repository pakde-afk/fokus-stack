package id.rafli.fokusstack;

import android.content.Context;
import android.content.SharedPreferences;

/** Pengaturan aplikasi (mirip menu "Focus Bracketing & Stacking" di Reeflex). */
public final class Prefs {
    private Prefs() {}

    public static final String SPEED = "speed";          // 0 cepat, 1 seimbang, 2 lambat
    public static final String ALIGN = "align";          // 0 cepat, 1 seimbang, 2 presisi
    public static final String METHOD = "stackMethod";   // 0 piramida (anti-halo), 1 peta kedalaman
    public static final String[] METHOD_L = {"Piramida (anti-bayangan, disarankan)", "Peta kedalaman (cara lama)"};
    public static final String ANCHOR = "anchor";        // 0 pilih sendiri, 1 otomatis
    public static final String TIMER = "timer";          // detik: 0, 2, 5, 10
    public static final String VOLUME = "volume";        // 0 STACK, 1 FOTO, 2 mati
    public static final String FORMAT = "format";        // 0 JPEG, 1 PNG
    public static final String SAVE_BRACKET = "saveBracket"; // 0 tidak, 1 ya
    public static final String AUTO_LOUPE = "autoLoupe";     // 0 tidak, 1 ya
    public static final String PEAK_SENS = "peakSens";       // 0 rendah, 1 sedang, 2 tinggi
    public static final String FRAMES = "frames";
    public static final String NEAR = "near";
    public static final String FAR = "far";
    public static final String LAST_URI = "lastUri";

    public static final String[] SPEED_L = {"Cepat", "Seimbang", "Lambat (paling teliti)"};
    public static final String[] ALIGN_L = {"Cepat", "Seimbang (disarankan)", "Presisi (lebih lama)"};
    public static final String[] ANCHOR_L = {"Pilih sendiri sebelum stack", "Otomatis (foto paling tajam di tengah)"};
    public static final String[] TIMER_L = {"Mati", "2 detik", "5 detik", "10 detik"};
    public static final int[] TIMER_V = {0, 2, 5, 10};
    public static final String[] VOLUME_L = {"Memulai STACK", "Mengambil FOTO", "Mati (atur volume)"};
    public static final String[] FORMAT_L = {"JPEG (kualitas 95)", "PNG (lossless, file besar)"};
    public static final String[] YESNO_L = {"Tidak", "Ya"};
    public static final String[] PEAK_L = {"Rendah", "Sedang", "Tinggi"};

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("fokusstack", Context.MODE_PRIVATE);
    }

    public static int get(Context c, String key, int def) { return sp(c).getInt(key, def); }
    public static void set(Context c, String key, int v) { sp(c).edit().putInt(key, v).apply(); }
    public static float getF(Context c, String key, float def) { return sp(c).getFloat(key, def); }
    public static void setF(Context c, String key, float v) { sp(c).edit().putFloat(key, v).apply(); }

    public static String getS(Context c, String key) { return sp(c).getString(key, null); }
    public static void setS(Context c, String key, String v) { sp(c).edit().putString(key, v).apply(); }

    public static int speed(Context c) { return get(c, SPEED, 1); }
    public static int align(Context c) { return get(c, ALIGN, 1); }
    public static int method(Context c) { return get(c, METHOD, 0); }
    public static int anchor(Context c) { return get(c, ANCHOR, 0); }
    public static int timerIdx(Context c) { return get(c, TIMER, 0); }
    public static int volume(Context c) { return get(c, VOLUME, 0); }
    public static int format(Context c) { return get(c, FORMAT, 0); }
    public static boolean saveBracket(Context c) { return get(c, SAVE_BRACKET, 0) == 1; }
    public static boolean autoLoupe(Context c) { return get(c, AUTO_LOUPE, 1) == 1; }
    public static int peakSens(Context c) { return get(c, PEAK_SENS, 1); }
}
