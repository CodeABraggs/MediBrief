package com.medibrief.storage;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Works out a file's real type from its first bytes ("magic numbers").
 *
 * Why: the Content-Type sent by the client can be anything, so we don't trust it.
 * Only images, PDFs and audio are accepted; everything else is rejected.
 */
public final class FileTypeDetector {

    /** A detected file type: its MIME type and the extension we save it with. */
    public record FileType(String mimeType, String extension) {
    }

    public static final FileType JPEG = new FileType("image/jpeg", "jpg");
    public static final FileType PNG = new FileType("image/png", "png");
    public static final FileType WEBP = new FileType("image/webp", "webp");
    public static final FileType PDF = new FileType("application/pdf", "pdf");
    public static final FileType WAV = new FileType("audio/wav", "wav");
    public static final FileType M4A = new FileType("audio/mp4", "m4a");
    public static final FileType MP3 = new FileType("audio/mpeg", "mp3");
    public static final FileType AAC = new FileType("audio/aac", "aac");
    public static final FileType OGG = new FileType("audio/ogg", "ogg");
    public static final FileType WEBM = new FileType("audio/webm", "webm");

    private FileTypeDetector() {
    }

    /** Returns the type if it is an image or PDF, otherwise null. */
    public static FileType detectReport(byte[] b) {
        if (startsWith(b, 0, 0xFF, 0xD8, 0xFF)) {
            return JPEG;
        }
        if (startsWith(b, 0, 0x89, 'P', 'N', 'G')) {
            return PNG;
        }
        if (ascii(b, 0, "RIFF") && ascii(b, 8, "WEBP")) {
            return WEBP;
        }
        if (ascii(b, 0, "%PDF")) {
            return PDF;
        }
        return null;
    }

    /** Returns the type if it is a supported audio file, otherwise null. */
    public static FileType detectAudio(byte[] b) {
        if (ascii(b, 0, "RIFF") && ascii(b, 8, "WAVE")) {
            return WAV;
        }
        if (ascii(b, 4, "ftyp")) { // MP4 container: .m4a recordings from Android
            return M4A;
        }
        if (ascii(b, 0, "ID3") || startsWith(b, 0, 0xFF, 0xFB) || startsWith(b, 0, 0xFF, 0xF3)) {
            return MP3;
        }
        if (startsWith(b, 0, 0xFF, 0xF1) || startsWith(b, 0, 0xFF, 0xF9)) { // raw AAC (ADTS)
            return AAC;
        }
        if (ascii(b, 0, "OggS")) {
            return OGG;
        }
        if (startsWith(b, 0, 0x1A, 0x45, 0xDF, 0xA3)) {
            return WEBM;
        }
        return null;
    }

    private static boolean ascii(byte[] b, int offset, String text) {
        byte[] expected = text.getBytes(StandardCharsets.US_ASCII);
        return b.length >= offset + expected.length
                && Arrays.equals(b, offset, offset + expected.length, expected, 0, expected.length);
    }

    private static boolean startsWith(byte[] b, int offset, int... expected) {
        if (b.length < offset + expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if ((b[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }
}
