package com.ez.zalopatch.xposed.core;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class SymbolPreflightResultTest {
    @Test
    public void emptyResultResolvesNothing() {
        assertEquals(0, new SymbolPreflight.Result().resolved());
    }

    @Test
    public void eachFamilyCountsIndependently() {
        for (PreflightFamily family : PreflightFamily.values()) {
            SymbolPreflight.Result result = new SymbolPreflight.Result();
            result.set(family, true);
            assertEquals(family.id, 1, result.resolved());
            assertTrue(family.id, (" " + result.breakdown() + " ").contains(" " + family.id + "=ok "));
        }
    }

    @Test
    public void completeResultResolvesEveryDeclaredFamily() {
        SymbolPreflight.Result result = new SymbolPreflight.Result();
        for (PreflightFamily family : PreflightFamily.values()) result.set(family, true);
        assertEquals(result.total(), result.resolved());
        assertFalse(result.breakdown().contains("=no"));
    }

    @Test
    public void armingClearsStaleReasonsAndDisarmingKeepsThem() {
        SymbolPreflight.Result result = new SymbolPreflight.Result();
        assertEquals("structural preflight failed", result.reason(PreflightFamily.ME));
        result.errors(PreflightFamily.ME).add("builder shape changed");
        result.set(PreflightFamily.ME, false);
        assertEquals("builder shape changed", result.reason(PreflightFamily.ME));
        result.set(PreflightFamily.ME, true);
        assertTrue(result.errors(PreflightFamily.ME).isEmpty());
    }

    @Test
    public void reasonsJoinInRequestedOrder() {
        SymbolPreflight.Result result = new SymbolPreflight.Result();
        result.errors(PreflightFamily.ZINSTANT_SCRIPT).add("script");
        result.errors(PreflightFamily.ZINSTANT_NETWORK).add("network");
        assertEquals("network; script", result.reason(
                PreflightFamily.ZINSTANT_NETWORK, PreflightFamily.ZINSTANT_SCRIPT));
    }

    @Test
    public void familyIdsAndAnchorsAreUniquelyOwned() {
        Set<String> ids = new HashSet<>();
        Set<String> anchors = new HashSet<>();
        for (PreflightFamily family : PreflightFamily.values()) {
            assertTrue(family.id, ids.add(family.id));
            for (String anchor : family.anchors()) assertTrue(anchor, anchors.add(anchor));
            assertTrue(family.id, family.binder == null || family.anchors().length > 0);
        }
        for (com.ez.zalopatch.DexKitVideoAdsFingerprint.Route route
                : com.ez.zalopatch.DexKitVideoAdsFingerprint.Route.values()) {
            assertEquals(Arrays.asList(route.anchors()),
                    Arrays.asList(PreflightFamily.of(route).anchors()));
        }
    }
}
