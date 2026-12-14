package id.rafli.fokusstack;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Menyusun "Motion Photo" (format MicroVideo terbuka dari Google Camera): JPEG biasa + metadata XMP +
 * klip MP4 ditempel di ujung file. Galeri yang mendukung (mis. Google Photos) memutarnya sebagai foto hidup;
 * aplikasi lain tetap melihat JPEG biasa.
 */
public final class MotionPhoto {
    private MotionPhoto() {}

    public static byte[] build(byte[] jpeg, byte[] mp4, long photoTsUs) {
        String xmp = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\" x:xmptk=\"Fokus Stack\">"
                + "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
                + "<rdf:Description rdf:about=\"\" xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\""
                + " GCamera:MicroVideo=\"1\" GCamera:MicroVideoVersion=\"1\""
                + " GCamera:MicroVideoOffset=\"" + mp4.length + "\""
                + " GCamera:MicroVideoPresentationTimestampUs=\"" + photoTsUs + "\"/>"
                + "</rdf:RDF></x:xmpmeta>";
        byte[] ns = "http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.ISO_8859_1);
        byte[] body = xmp.getBytes(StandardCharsets.UTF_8);
        int segLen = 2 + ns.length + body.length;

        // sisipkan setelah segmen APPn yang sudah ada (EXIF tetap yang pertama)
        int pos = 2;
        while (pos + 4 < jpeg.length && (jpeg[pos] & 255) == 0xFF) {
            int m = jpeg[pos + 1] & 255;
            if (m < 0xE0 || m > 0xEF) break;
            int len = ((jpeg[pos + 2] & 255) << 8) | (jpeg[pos + 3] & 255);
            pos += 2 + len;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + segLen + mp4.length + 8);
        out.write(jpeg, 0, pos);
        out.write(0xFF);
        out.write(0xE1);
        out.write((segLen >> 8) & 255);
        out.write(segLen & 255);
        out.write(ns, 0, ns.length);
        out.write(body, 0, body.length);
        out.write(jpeg, pos, jpeg.length - pos);
        out.write(mp4, 0, mp4.length);
        return out.toByteArray();
    }
}
