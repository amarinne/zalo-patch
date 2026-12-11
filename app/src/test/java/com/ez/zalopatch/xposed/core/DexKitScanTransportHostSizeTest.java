package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitCache;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Map;

import static org.junit.Assert.*;

public final class DexKitScanTransportHostSizeTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void lspatchWrapperApkSizeTakesPrecedenceOverExtractedOriginSize() throws Exception {
        File wrapperApk = temporary.newFile("base.apk");
        File originApk = temporary.newFile("origin.apk");
        writeBytes(wrapperApk, 2048);
        writeBytes(originApk, 1024);

        long resolved = DexKitScanTransport.resolveHostApkSize(
                wrapperApk.getAbsolutePath(), originApk.getAbsolutePath());
        assertEquals(2048L, resolved);

        String digest = "a".repeat(64);
        DexKitCache.Entry entry = new DexKitCache.Entry(
                261102901L, digest, 123456L, resolved, 32, 9, 412,
                "c", "c", false, "", 1, 1, 50L, 999L, 0, Map.of(), Map.of());
        assertTrue(DexKitCache.bindsTo(entry, 261102901L, digest, 123456L, 2048L, 32, 9, 412));
        assertFalse(DexKitCache.bindsTo(entry, 261102901L, digest, 123456L, 1024L, 32, 9, 412));
    }

    @Test public void fallsBackToDexApkSizeWhenPmSourceDirUnavailable() throws Exception {
        File originApk = temporary.newFile("origin.apk");
        writeBytes(originApk, 1024);

        assertEquals(1024L, DexKitScanTransport.resolveHostApkSize(
                new File(temporary.getRoot(), "missing.apk").getAbsolutePath(),
                originApk.getAbsolutePath()));
        assertEquals(-1L, DexKitScanTransport.resolveHostApkSize(null, ""));
    }

    private static void writeBytes(File file, int count) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(new byte[count]);
        }
    }
}
