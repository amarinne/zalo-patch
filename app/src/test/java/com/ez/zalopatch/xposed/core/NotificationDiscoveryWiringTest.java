package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitFamilyRetry;
import com.ez.zalopatch.DexKitNotificationFingerprint;
import com.ez.zalopatch.DexKitZinstantFingerprint;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.junit.Test;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class NotificationDiscoveryWiringTest {
    @Test
    public void coldDiscoveryRunsNotificationInputHolderQueryInItsOwnFamily() {
        List<DexKitBridgeRunner.StringSpec> specs = DexKitFamilyResolver.stringSpecs("notifications");
        assertEquals(1, specs.size());
        assertEquals(DexKitNotificationFingerprint.QUERY_INPUT_HOLDER, specs.get(0).id);
        assertEquals("java.lang.String", specs.get(0).returnType);
        assertEquals("toString", specs.get(0).methodName);
        assertEquals(DexKitNotificationFingerprint.MARKERS, specs.get(0).values);
        assertTrue(specs.get(0).exact);
        assertTrue(DexKitFamilyRetry.pending(null).contains("notifications"));
        assertEquals("notifications", DexKitFamilyRetry.familyOf(
                DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS));
        assertTrue(DexKitZinstantFingerprint.QUERY_REVISION >= 33);
    }

    @Test
    public void missingNotificationsRoutePreventsCompleteExactShortCircuit() throws Exception {
        SymbolPreflight.Result checked = new SymbolPreflight.Result();
        for (PreflightFamily family : PreflightFamily.values()) checked.set(family, true);
        checked.set(PreflightFamily.NOTIFICATIONS, false);
        String profile = com.ez.zalopatch.DexKitOverlay.buildProfile(1L,
                "a".repeat(64), "b".repeat(64), new org.json.JSONObject(), "static-verified")
                .toString();
        Method select = SymbolSchema.class.getDeclaredMethod(
                "select", String.class, String.class, long.class);
        select.setAccessible(true);
        SymbolProfile exact = (SymbolProfile) select.invoke(null, profile, "fixture", 1L);
        assertTrue(exact.valid());
        assertFalse(DexKitFamilyResolver.completeExactCoverage(exact, checked));
        checked.set(PreflightFamily.NOTIFICATIONS, true);
        assertTrue(DexKitFamilyResolver.completeExactCoverage(exact, checked));
    }
}
