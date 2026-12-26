package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.DexKitPasscodeFingerprint;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class DexKitReaderPreflightTest {
    public static int read(int value, String key, boolean flag) { return value; }
    public int instance(int value, String key, boolean flag) { return value; }

    private boolean arms(String method) {
        Map<String, String> anchors = Map.of(
                DexKitPasscodeFingerprint.ANCHOR_READER_CLASS, getClass().getName(),
                DexKitPasscodeFingerprint.ANCHOR_READER_METHOD, method);
        SymbolProfile profile = SymbolSchema.dexkitOverlayForHooks(DexKitOverlay.buildProfile(
                99, "a".repeat(64), "b".repeat(64),
                DexKitOverlay.compose(null, null, anchors, "", ""), "static-verified"), 99);
        ClassLoader loader = getClass().getClassLoader();
        return DexKitOverlayPreflight.armedFamilies(SymbolPreflight.inspect(profile, loader), profile,
                loader, anchors, null).contains(PreflightFamily.PASSCODE_GRACE);
    }

    @Test
    public void warmTraceIdentifiesBuildAndZeroNativeWork() {
        String line = DexKitTrace.summary(99, "cache", "adopted", 0, 7);
        assertTrue(line.startsWith("dexkit_trace host=99 build=" + com.ez.zalopatch.BuildConfig.DEXKIT_BUILD));
        assertTrue(line.endsWith("source=cache status=adopted nativeAttempts=0 elapsedMs=7"));
    }

    @Test
    public void readerOnlyRequiresLiveStaticMethod() {
        assertTrue(arms("read"));
        assertFalse(arms("instance"));
        assertFalse(arms("missing"));
    }
}
