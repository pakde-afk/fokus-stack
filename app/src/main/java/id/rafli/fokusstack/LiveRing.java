package id.rafli.fokusstack;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Live Photo: encoder H.264 kecil yang berjalan terus dan menyimpan ±3 detik terakhir di memori.
 * Saat memotret, potongan sebelum + sesudah jepretan ditulis jadi MP4.
 */
public final class LiveRing {
    private static final String TAG = "LiveRing";
    private static final long KEEP_US = 3_500_000L;

    private static final class Pkt {
        final byte[] data;
        final long pts;
        final boolean key;
        Pkt(byte[] d, long p, boolean k) { data = d; pts = p; key = k; }
    }

    private final MediaCodec codec;
    private final Surface input;
    private final HandlerThread thread = new HandlerThread("live-ring");
    private final ArrayDeque<Pkt> ring = new ArrayDeque<>();
    private MediaFormat outFormat;
    private volatile boolean running = true;
    private long newestPts = 0;
    private long holdFrom = -1;

    /** Jangan buang bagian klip sejak waktu ini (dipanggil saat shutter ditekan). -1 = lepas. */
    public void hold(long fromUs) { synchronized (ring) { holdFrom = fromUs; } }

    public LiveRing(int w, int h) throws Exception {
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 5_000_000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
        f.setFloat(MediaFormat.KEY_I_FRAME_INTERVAL, 0.5f);
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        input = codec.createInputSurface();
        codec.start();
        thread.start();
        new Handler(thread.getLooper()).post(this::drain);
    }

    public Surface surface() { return input; }

    private void drain() {
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        while (running) {
            int idx;
            try { idx = codec.dequeueOutputBuffer(bi, 20_000); } catch (Exception e) { break; }
            if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                synchronized (ring) { outFormat = codec.getOutputFormat(); }
            } else if (idx >= 0) {
                if ((bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bi.size > 0) {
                    ByteBuffer b = codec.getOutputBuffer(idx);
                    byte[] d = new byte[bi.size];
                    b.position(bi.offset);
                    b.get(d);
                    boolean key = (bi.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                    synchronized (ring) {
                        ring.addLast(new Pkt(d, bi.presentationTimeUs, key));
                        newestPts = bi.presentationTimeUs;
                        while (!ring.isEmpty() && newestPts - ring.peekFirst().pts > KEEP_US
                                && (holdFrom < 0 || ring.peekFirst().pts < holdFrom - 1_000_000L)) ring.removeFirst();
                    }
                }
                codec.releaseOutputBuffer(idx, false);
            }
        }
    }

    /** Waktu frame terbaru (µs, jam monotonic yang sama dengan System.nanoTime()/1000). */
    public long newestPts() { synchronized (ring) { return newestPts; } }

    /**
     * Tulis potongan [shot - before, shot + after] ke file MP4 (mulai dari keyframe).
     * @return stempel waktu foto relatif terhadap awal klip (µs), atau -1 kalau gagal.
     */
    public long writeClip(long shotUs, long beforeUs, long afterUs, File out) {
        List<Pkt> sel = new ArrayList<>();
        MediaFormat fmt;
        synchronized (ring) {
            fmt = outFormat;
            Pkt start = null;
            for (Pkt p : ring) if (p.key && p.pts <= shotUs - beforeUs) start = p;
            boolean on = false;
            for (Pkt p : ring) {
                if (!on && (p == start || (start == null && p.key))) on = true;
                if (on && p.pts <= shotUs + afterUs) sel.add(p);
            }
        }
        if (fmt == null || sel.size() < 10) return -1;
        MediaMuxer mux = null;
        try {
            mux = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int tr = mux.addTrack(fmt);
            mux.start();
            long base = sel.get(0).pts;
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            for (Pkt p : sel) {
                bi.set(0, p.data.length, p.pts - base, p.key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                mux.writeSampleData(tr, ByteBuffer.wrap(p.data), bi);
            }
            mux.stop();
            return Math.max(0, shotUs - base);
        } catch (Exception e) {
            Log.w(TAG, "klip gagal", e);
            return -1;
        } finally {
            if (mux != null) try { mux.release(); } catch (Exception ignored) {}
        }
    }

    public String stats() {
        synchronized (ring) {
            int keys = 0;
            for (Pkt p : ring) if (p.key) keys++;
            return "pkts=" + ring.size() + " keys=" + keys + " fmt=" + (outFormat != null)
                    + (ring.isEmpty() ? "" : " first=" + ring.peekFirst().pts);
        }
    }

    public void release() {
        running = false;
        thread.quitSafely();
        try { thread.join(300); } catch (InterruptedException ignored) {}
        try { codec.stop(); } catch (Exception ignored) {}
        try { codec.release(); } catch (Exception ignored) {}
        input.release();
    }
}
