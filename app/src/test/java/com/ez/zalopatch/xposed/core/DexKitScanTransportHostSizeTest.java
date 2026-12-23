package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.BuildConfig;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitZinstantFingerprint;
import com.ez.zalopatch.HashUtils;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;

import static org.junit.Assert.*;

public final class DexKitScanTransportHostSizeTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void lspatchWrapperApkSizeTakesPrecedenceOverExtractedOriginSize() throws Exception {
        File wrapperApk = temporary.newFile("base.apk");
        File originApk = temporary.newFile("origin.apk");
        writeBytes(wrapperApk, 2048, (byte) 1);
        writeBytes(originApk, 1024, (byte) 2);

        long resolved = DexKitScanTransport.resolveHostApkSize(
                wrapperApk.getAbsolutePath(), originApk.getAbsolutePath());
        assertEquals(2048L, resolved);
        String header = DexKitScanTransport.resolveHostHeaderDigest(
                wrapperApk.getAbsolutePath(), originApk.getAbsolutePath(), 123456L, resolved);
        assertEquals(HashUtils.apkHeaderDigest(wrapperApk), header);

        String digest = "a".repeat(64);
        DexKitCache.Entry entry = new DexKitCache.Entry(
                261102901L, digest, header, 123456L, resolved, 32, 9, 412,
                "c", "c", false, "", 1, 1, 50L, 999L, 0, Map.of(), Map.of());
        assertTrue(DexKitCache.bindsTo(entry, 261102901L, digest, header, 123456L, 2048L, 32, 9, 412));
        assertFalse(DexKitCache.bindsTo(entry, 261102901L, digest, header, 123456L, 1024L, 32, 9, 412));
    }

    @Test public void fallsBackToDexApkSizeWhenPmSourceDirUnavailable() throws Exception {
        File originApk = temporary.newFile("origin.apk");
        writeBytes(originApk, 1024, (byte) 3);

        assertEquals(1024L, DexKitScanTransport.resolveHostApkSize(
                new File(temporary.getRoot(), "missing.apk").getAbsolutePath(),
                originApk.getAbsolutePath()));
        assertEquals(-1L, DexKitScanTransport.resolveHostApkSize(null, ""));
    }

    @Test public void sameSizeSameTimestampReplacementInvalidatesCacheBinding() throws Exception {
        File apkA = temporary.newFile("same-a.apk");
        File apkB = temporary.newFile("same-b.apk");
        int totalSize = 512 * 1024;
        int cdOffset = 300 * 1024;
        writeSyntheticApk(apkA, totalSize, cdOffset, (byte) 0x11);
        writeSyntheticApk(apkB, totalSize, cdOffset, (byte) 0x22);

        String headerA = HashUtils.apkHeaderDigest(apkA);
        String headerB = HashUtils.apkHeaderDigest(apkB);
        assertTrue(DexKitCache.isSha256(headerA));
        assertNotEquals("APK signing block change with identical size must alter header digest",
                headerA, headerB);

        DexKitCache.Entry entry = new DexKitCache.Entry(
                261202903L, "a".repeat(64), headerA, 999999L, totalSize,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT,
                BuildConfig.VERSION_CODE, "c", "c", false, "", 1, 1, 10L, 1L, 0, Map.of(), Map.of());
        DexKitScanTransport.HostIdentity hostA = new DexKitScanTransport.HostIdentity(
                261202903L, 999999L, apkA.getAbsolutePath(), totalSize, headerA,
                getClass().getClassLoader());
        DexKitScanTransport.HostIdentity hostB = new DexKitScanTransport.HostIdentity(
                261202903L, 999999L, apkB.getAbsolutePath(), totalSize, headerB,
                getClass().getClassLoader());
        assertTrue(DexKitScanTransport.cacheBinds(entry, hostA));
        assertFalse(DexKitScanTransport.cacheBinds(entry, hostB));
    }

    private static void writeBytes(File file, int count, byte fill) throws Exception {
        byte[] data = new byte[count];
        java.util.Arrays.fill(data, fill);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
    }

    /** Writes a 512 KiB file with a valid ZIP EOCD pointing at cdOffset and a distinct sig byte right before cdOffset. */
    private static void writeSyntheticApk(File file, int size, int cdOffset, byte sigByte) throws Exception {
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            raf.setLength(size);
            raf.seek(cdOffset - 32);
            raf.write(sigByte);
            ByteBuffer eocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
            eocd.putInt(0x06054b50);
            eocd.putShort((short) 0);
            eocd.putShort((short) 0);
            eocd.putShort((short) 1);
            eocd.putShort((short) 1);
            eocd.putInt(size - cdOffset - 22);
            eocd.putInt(cdOffset);
            eocd.putShort((short) 0);
            raf.seek(size - 22);
            raf.write(eocd.array());
        }
    }
}
