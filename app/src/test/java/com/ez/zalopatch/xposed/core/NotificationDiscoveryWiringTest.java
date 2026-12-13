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
    @SuppressWarnings("unchecked")
    public void coldDiscoveryRunsNotificationInputHolderQueryInItsOwnFamily() throws Exception {
        Method specsMethod = DexKitFamilyResolver.class.getDeclaredMethod("familySpecs");
        specsMethod.setAccessible(true);
        List<DexKitBridgeRunner.MethodSpec> specs =
                (List<DexKitBridgeRunner.MethodSpec>) specsMethod.invoke(null);
        int found = 0;
        for (DexKitBridgeRunner.MethodSpec spec : specs) {
            if (!DexKitNotificationFingerprint.QUERY_INPUT_HOLDER.equals(spec.id)) continue;
            found++;
            assertEquals("java.lang.String", spec.returnType);
            assertEquals("toString", spec.methodName);
            assertEquals(DexKitNotificationFingerprint.MARKERS, spec.exactStrings);
            assertEquals("notifications", DexKitFamilyResolver.queryFamily(spec.id));
        }
        assertEquals(1, found);
        assertTrue(DexKitFamilyRetry.pending(null).contains("notifications"));
        assertEquals("notifications", DexKitFamilyRetry.familyOf(
                DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS));
        assertTrue(DexKitZinstantFingerprint.QUERY_REVISION >= 33);
    }

    @Test
    public void missingNotificationsRoutePreventsCompleteExactShortCircuit() throws Exception {
        SymbolPreflight.Result checked = new SymbolPreflight.Result();
        for (java.lang.reflect.Field field : SymbolPreflight.Result.class.getDeclaredFields()) {
            if (field.getType() == boolean.class) field.setBoolean(checked, true);
        }
        for (com.ez.zalopatch.DexKitVideoAdsFingerprint.Route route
                : com.ez.zalopatch.DexKitVideoAdsFingerprint.Route.values()) {
            checked.videoAds.put(route, true);
        }
        checked.notifications = false;
        String profile = com.ez.zalopatch.DexKitOverlay.buildProfile(1L,
                "a".repeat(64), "b".repeat(64), new org.json.JSONObject(), "static-verified")
                .toString();
        Method select = SymbolSchema.class.getDeclaredMethod(
                "select", String.class, String.class, long.class);
        select.setAccessible(true);
        SymbolProfile exact = (SymbolProfile) select.invoke(null, profile, "fixture", 1L);
        assertTrue(exact.valid);
        assertFalse(DexKitFamilyResolver.completeExactCoverage(exact, checked));
        checked.notifications = true;
        assertTrue(DexKitFamilyResolver.completeExactCoverage(exact, checked));
    }
}
