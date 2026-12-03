package com.ez.zalopatch;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class ByteStreams {
    private ByteStreams() {
    }

    public static byte[] readBounded(InputStream stream, int maxBytes, String tooLargeMessage)
            throws IOException {
        try (InputStream input = stream;
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8 * 1024];
            int total = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > maxBytes) {
                    throw new IllegalArgumentException(tooLargeMessage);
                }
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    public static String readBoundedUtf8(InputStream stream, int maxBytes, String tooLargeMessage)
            throws IOException {
        return new String(readBounded(stream, maxBytes, tooLargeMessage), StandardCharsets.UTF_8);
    }

    public static String readUtf8(InputStream stream) throws IOException {
        try (InputStream input = stream;
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
