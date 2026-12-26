package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitFamilyRetry;
import com.ez.zalopatch.DexKitStoryAdFingerprint;
import com.ez.zalopatch.DexKitZinstantFingerprint;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.Assert.*;

public final class StoryAdDiscoveryWiringTest {
    @Test
    public void coldDiscoveryRunsTheSemanticQueryInItsOwnRetryFamily() {
        List<DexKitBridgeRunner.StringSpec> specs = DexKitFamilyResolver.stringSpecs("story_ads");
        assertEquals(1, specs.size());
        assertEquals(DexKitStoryAdFingerprint.QUERY_BIND, specs.get(0).id);
        assertEquals("void", specs.get(0).returnType);
        assertEquals(DexKitStoryAdFingerprint.MARKERS, specs.get(0).values);
        assertTrue(specs.get(0).exact);
        assertTrue(DexKitFamilyRetry.pending(null).contains("story_ads"));
        assertTrue(DexKitZinstantFingerprint.QUERY_REVISION > 19);
    }

    @Test
    public void missingStoryAdRoutePreventsCompleteExactShortCircuit() throws Exception {
        SymbolPreflight.Result checked = new SymbolPreflight.Result();
        for (PreflightFamily family : PreflightFamily.values()) checked.set(family, true);
        checked.set(PreflightFamily.STORY_ADS, false);
        String profile = com.ez.zalopatch.DexKitOverlay.buildProfile(1L,
                "a".repeat(64), "b".repeat(64), new org.json.JSONObject(), "static-verified").toString();
        Method select = com.ez.zalopatch.SymbolSchema.class.getDeclaredMethod(
                "select", String.class, String.class, long.class);
        select.setAccessible(true);
        com.ez.zalopatch.SymbolProfile exact =
                (com.ez.zalopatch.SymbolProfile) select.invoke(null, profile, "fixture", 1L);
        assertTrue(exact.valid());
        assertFalse(DexKitFamilyResolver.completeExactCoverage(exact, checked));
        checked.set(PreflightFamily.STORY_ADS, true);
        assertTrue(DexKitFamilyResolver.completeExactCoverage(exact, checked));
    }
}
