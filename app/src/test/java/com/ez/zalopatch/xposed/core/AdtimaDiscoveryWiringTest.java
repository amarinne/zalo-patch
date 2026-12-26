package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitAdtimaFingerprint;
import com.ez.zalopatch.DexKitFamilyRetry;
import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import org.json.JSONObject;
import org.junit.Test;
import java.lang.reflect.Method;
import java.util.List;
import static org.junit.Assert.*;

/** The first scan must execute every predicate needed to qualify the offline gate. */
public final class AdtimaDiscoveryWiringTest {
    @Test
    public void coldScanAnchorsTheOfflineWindowInItsOwnRetryFamily() {
        List<DexKitBridgeRunner.StringSpec> specs = DexKitFamilyResolver.stringSpecs("adtima");
        assertEquals(1, specs.size());
        assertEquals(DexKitAdtimaFingerprint.QUERY_OFFLINE_WINDOW, specs.get(0).id);
        assertEquals(List.of("n"), specs.get(0).values);
        assertTrue(specs.get(0).exact);
        assertEquals("boolean", specs.get(0).returnType);
        assertEquals(Integer.valueOf(0), specs.get(0).paramCount);
        assertTrue(DexKitFamilyRetry.pending(null).contains("adtima"));
    }

    @Test
    public void partialExactProfileCannotSkipAdtimaDiscovery() throws Exception {
        SymbolPreflight.Result checked = new SymbolPreflight.Result();
        for (PreflightFamily family : PreflightFamily.values()) checked.set(family, true);
        Method select = SymbolSchema.class.getDeclaredMethod(
                "select", String.class, String.class, long.class);
        select.setAccessible(true);
        SymbolProfile exact = (SymbolProfile) select.invoke(null,
                DexKitOverlay.buildProfile(1L, "a".repeat(64), "b".repeat(64),
                        new JSONObject(), "static-verified").toString(), "fixture", 1L);
        assertTrue(exact.valid());
        checked.set(PreflightFamily.ADTIMA, false);
        assertFalse(DexKitFamilyResolver.completeExactCoverage(exact, checked));
        checked.set(PreflightFamily.ADTIMA, true);
        assertTrue(DexKitFamilyResolver.completeExactCoverage(exact, checked));
    }
}
