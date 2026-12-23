package com.ez.zalopatch;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class HashUtils {
    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();
    private static final int APK_HEADER_SAMPLE_BYTES = 64 * 1024;
    private static final byte[] APK_HEADER_TAG = "apk-header-v1\0".getBytes(StandardCharsets.UTF_8);

    private HashUtils() {
    }

    public static String sha256(byte[] data) {
        return hex(newSha256().digest(data));
    }

    public static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256(File file) throws IOException, InterruptedException {
        MessageDigest digest = newSha256();
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException("Artifact hashing cancelled");
                }
                digest.update(buffer, 0, read);
            }
        }
        return hex(digest.digest());
    }

    public static String apkHeaderDigest(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("APK file unavailable");
        long length = file.length();
        MessageDigest digest = newSha256();
        digest.update(APK_HEADER_TAG);
        digest.update(ByteBuffer.allocate(8).putLong(length).array());
        byte[] buffer = new byte[APK_HEADER_SAMPLE_BYTES];
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            if (length <= 3L * APK_HEADER_SAMPLE_BYTES) {
                for (int read; (read = raf.read(buffer)) != -1; ) digest.update(buffer, 0, read);
            } else {
                updateRegion(digest, raf, 0L, APK_HEADER_SAMPLE_BYTES, buffer);
                updateRegion(digest, raf, (length - APK_HEADER_SAMPLE_BYTES) / 2L, APK_HEADER_SAMPLE_BYTES, buffer);
                int tailRead = updateRegion(digest, raf, length - APK_HEADER_SAMPLE_BYTES, APK_HEADER_SAMPLE_BYTES, buffer);
                long cdOffset = findZipCentralDirectoryOffset(buffer, tailRead);
                if (cdOffset > 0L && cdOffset < length) {
                    int sigLen = (int) Math.min(APK_HEADER_SAMPLE_BYTES, cdOffset);
                    updateRegion(digest, raf, cdOffset - sigLen, sigLen, buffer);
                }
            }
        }
        return hex(digest.digest());
    }

    private static int updateRegion(MessageDigest digest, RandomAccessFile raf, long offset,
                                    int maxBytes, byte[] buffer) throws IOException {
        raf.seek(offset);
        int total = 0;
        for (int read; total < maxBytes && (read = raf.read(buffer, total, maxBytes - total)) != -1; ) total += read;
        digest.update(ByteBuffer.allocate(12).putLong(offset).putInt(total).array());
        digest.update(buffer, 0, total);
        return total;
    }

    private static long findZipCentralDirectoryOffset(byte[] tail, int length) {
        for (int pos = length - 22; pos >= 0; pos--) {
            if (tail[pos] == 0x50 && tail[pos + 1] == 0x4b && tail[pos + 2] == 0x05 && tail[pos + 3] == 0x06) {
                int commentLen = (tail[pos + 20] & 0xff) | ((tail[pos + 21] & 0xff) << 8);
                if (pos + 22 + commentLen == length) {
                    return ((long) (tail[pos + 16] & 0xff)) | (((long) (tail[pos + 17] & 0xff)) << 8)
                            | (((long) (tail[pos + 18] & 0xff)) << 16) | (((long) (tail[pos + 19] & 0xff)) << 24);
                }
            }
        }
        return -1L;
    }

    public static String sha256Framed(String... parts) {
        MessageDigest digest = newSha256();
        ByteBuffer lengthBuffer = ByteBuffer.allocate(4);
        for (String part : parts) {
            byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
            lengthBuffer.clear();
            lengthBuffer.putInt(bytes.length);
            digest.update(lengthBuffer.array());
            digest.update(bytes);
        }
        return hex(digest.digest());
    }

    public static String hex(byte[] value) {
        char[] out = new char[value.length * 2];
        for (int index = 0; index < value.length; index++) {
            int unsigned = value[index] & 0xff;
            out[index * 2] = HEX_DIGITS[unsigned >>> 4];
            out[index * 2 + 1] = HEX_DIGITS[unsigned & 0x0f];
        }
        return new String(out);
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
