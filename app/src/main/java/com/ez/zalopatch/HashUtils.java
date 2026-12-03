package com.ez.zalopatch;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class HashUtils {
    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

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
