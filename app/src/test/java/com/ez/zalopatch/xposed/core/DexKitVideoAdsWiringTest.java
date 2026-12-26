package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitVideoAdsFingerprint;
import com.ez.zalopatch.DexKitFamilyRetry;
import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public final class DexKitVideoAdsWiringTest {
    @Test public void coldDiscoveryQueriesEveryIndependentRoute() {
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            assertTrue(DexKitFamilyRetry.pending(null).contains(route.family()));
            if (DexKitVideoAdsFingerprint.strings(route).isEmpty()) {
                DexKitBridgeRunner.MethodSpec spec = DexKitFamilyResolver.videoAdsSpec(route);
                assertEquals(route.query(), spec.id);
                assertEquals(route.returnType, spec.returnType);
                assertEquals(Integer.valueOf(route.parameters.size()), spec.paramCount);
                assertEquals(route.semanticMethod, spec.methodName);
                assertFalse(route.semanticMethod.isEmpty());
            } else {
                DexKitBridgeRunner.StringSpec spec = DexKitFamilyResolver.stringSpecs(route.family()).get(0);
                assertEquals(route.query(), spec.id);
                assertEquals(route.returnType, spec.returnType);
                assertEquals(DexKitVideoAdsFingerprint.strings(route), spec.values);
                assertTrue(spec.exact);
            }
        }
    }

    @Test public void partialExactProfileLeavesNewRoutesEligibleForDiscovery() throws Exception {
        String digest = "0000000000000000000000000000000000000000000000000000000000000000";
        SymbolProfile exact = SymbolSchema.dexkitOverlayForHooks(
                DexKitOverlay.buildProfile(1, digest, digest, new JSONObject(), "static-verified"), 1);
        assertNotNull(exact);
        SymbolPreflight.Result checked = new SymbolPreflight.Result();
        for (PreflightFamily family : PreflightFamily.values()) {
            checked.set(family, family.videoRoute == null);
        }
        assertFalse(DexKitFamilyResolver.completeExactCoverage(exact, checked));
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            checked.set(PreflightFamily.of(route), true);
        }
        assertTrue(DexKitFamilyResolver.completeExactCoverage(exact, checked));
        checked.set(PreflightFamily.VIDEO_ADS_NATIVE, false);
        assertFalse(DexKitFamilyResolver.completeExactCoverage(exact, checked));
    }
}
