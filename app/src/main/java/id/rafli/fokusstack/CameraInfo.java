package id.rafli.fokusstack;

import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.util.Range;
import android.util.Size;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Mengecek lensa apa saja yang dibuka HP untuk aplikasi ini. */
public final class CameraInfo {
    private CameraInfo() {}

    public static List<String> allIds(CameraManager m) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        try { ids.addAll(Arrays.asList(m.getCameraIdList())); } catch (Throwable ignored) {}
        for (int i = 0; i < 16; i++) {
            String s = String.valueOf(i);
            if (ids.contains(s)) continue;
            try { m.getCameraCharacteristics(s); ids.add(s); } catch (Throwable ignored) {}
        }
        return new ArrayList<>(ids);
    }

    public static List<String> backIds(CameraManager m) {
        List<String> out = new ArrayList<>();
        for (String id : allIds(m)) {
            try {
                Integer f = m.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (f != null && f == CameraMetadata.LENS_FACING_BACK) out.add(id);
            } catch (Throwable ignored) {}
        }
        return out;
    }

    public static boolean isListed(CameraManager m, String id) {
        try { return Arrays.asList(m.getCameraIdList()).contains(id); } catch (Throwable t) { return false; }
    }

    public static float minFocus(CameraManager m, String id) {
        try {
            Float f = m.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            return f == null ? 0f : f;
        } catch (Throwable t) { return 0f; }
    }

    public static String focal(CameraCharacteristics c) {
        float[] f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        if (f == null || f.length == 0) return "?";
        return String.format(Locale.US, "%.1f mm", f[0]);
    }

    public static String label(CameraManager m, String id) {
        try {
            CameraCharacteristics c = m.getCameraCharacteristics(id);
            float mf = minFocus(m, id);
            String s = "Kamera " + id + " · " + focal(c) + " · fokus min " + (mf > 0 ? Util.distance(mf) : "tetap");
            if (!isListed(m, id)) s += " · tersembunyi";
            return s;
        } catch (Throwable t) {
            return "Kamera " + id;
        }
    }

    private static String level(Integer l) {
        if (l == null) return "?";
        switch (l) {
            case CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED: return "LIMITED";
            case CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL: return "FULL";
            case CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY: return "LEGACY";
            case CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3: return "LEVEL_3";
            case CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL: return "EXTERNAL";
            default: return String.valueOf(l);
        }
    }

    private static String calib(Integer c) {
        if (c == null) return "?";
        switch (c) {
            case CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_UNCALIBRATED: return "tidak terkalibrasi";
            case CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE: return "perkiraan";
            case CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED: return "terkalibrasi";
            default: return String.valueOf(c);
        }
    }

    private static boolean has(int[] caps, int v) {
        if (caps == null) return false;
        for (int c : caps) if (c == v) return true;
        return false;
    }

    public static String dump(CameraManager m, String activeId, String activePhys) {
        StringBuilder sb = new StringBuilder();
        sb.append("Perangkat: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
          .append(" · Android ").append(Build.VERSION.RELEASE).append('\n');
        sb.append("Aktif: kamera ").append(activeId)
          .append(activePhys != null ? " · lensa fisik " + activePhys : "").append("\n\n");
        for (String id : allIds(m)) {
            try {
                CameraCharacteristics c = m.getCameraCharacteristics(id);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                String arah = facing == null ? "?" : facing == CameraMetadata.LENS_FACING_BACK ? "belakang"
                        : facing == CameraMetadata.LENS_FACING_FRONT ? "depan" : "eksternal";
                sb.append("== Kamera ").append(id).append(isListed(m, id) ? " (terdaftar)" : " (tersembunyi)").append(" ==\n");
                sb.append("Arah: ").append(arah).append(" · Level: ")
                  .append(level(c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL))).append('\n');
                sb.append("Focal: ").append(focal(c));
                float[] ap = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
                if (ap != null && ap.length > 0) sb.append(String.format(Locale.US, " · f/%.1f", ap[0]));
                sb.append('\n');
                Float mf = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
                sb.append("Fokus min: ").append(mf == null || mf == 0 ? "fokus tetap"
                        : String.format(Locale.US, "%.2f dioptri (≈%s)", mf, Util.distance(mf)))
                  .append(" · kalibrasi ").append(calib(c.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION)))
                  .append('\n');
                Range<Float> zr = Build.VERSION.SDK_INT >= 30 ? c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) : null;
                if (zr != null) sb.append(String.format(Locale.US, "Zoom: %.2fx – %.1fx\n", zr.getLower(), zr.getUpper()));
                int[] caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
                sb.append("Manual sensor: ").append(has(caps, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) ? "ya" : "tidak")
                  .append(" · RAW: ").append(has(caps, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW) ? "ya" : "tidak")
                  .append(" · Multi-lensa: ").append(has(caps, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) ? "ya" : "tidak")
                  .append('\n');
                StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (map != null) {
                    Size[] js = map.getOutputSizes(ImageFormat.JPEG);
                    if (js != null && js.length > 0) {
                        Size big = js[0];
                        for (Size s : js) if ((long) s.getWidth() * s.getHeight() > (long) big.getWidth() * big.getHeight()) big = s;
                        sb.append("JPEG maks: ").append(big.getWidth()).append('x').append(big.getHeight()).append('\n');
                    }
                }
                Set<String> phys = Build.VERSION.SDK_INT >= 28 ? c.getPhysicalCameraIds() : null;
                if (phys != null && !phys.isEmpty()) {
                    sb.append("Lensa fisik di dalamnya: ").append(phys).append('\n');
                    for (String p : phys) {
                        try {
                            CameraCharacteristics pc = m.getCameraCharacteristics(p);
                            Float pmf = pc.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
                            sb.append("   - fisik ").append(p).append(": ").append(focal(pc)).append(", fokus min ")
                              .append(pmf == null || pmf == 0 ? "tetap" : Util.distance(pmf)).append('\n');
                        } catch (Throwable t) {
                            sb.append("   - fisik ").append(p).append(": tidak bisa dibaca\n");
                        }
                    }
                }
                sb.append('\n');
            } catch (Throwable t) {
                sb.append("== Kamera ").append(id).append(" == gagal dibaca: ").append(t.getMessage()).append("\n\n");
            }
        }
        return sb.toString();
    }
}
