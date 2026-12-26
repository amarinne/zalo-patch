package com.ez.zalopatch;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class DexKitUpdatePopupsFingerprintTest {
    public static final class FakeGates {
        public static boolean review(String source) {
            return true;
        }

        public static void push(JSONObject payload) {
        }

        public static boolean badge() {
            return true;
        }

        public boolean instanceReview(String source) {
            return true;
        }
    }

    @Test
    public void resolvesUniqueStaticGatesAcrossAllThreeAnchors() {
        DexMatch<DexMethod> review =
                DexKitUpdatePopupsFingerprint.resolveReviewGate(Collections.singletonList(
                        new DexMethod(
                                "f8d", "c", "boolean",
                                Collections.singletonList("java.lang.String"), true)));
        assertTrue(review.resolved());
        assertEquals("f8d", review.get().owner());
        assertEquals("c", review.get().name());

        DexMatch<DexMethod> push =
                DexKitUpdatePopupsFingerprint.resolveUpdatePush(Collections.singletonList(
                        new DexMethod(
                                "zyn", "c", "void",
                                Collections.singletonList("org.json.JSONObject"), true)));
        assertTrue(push.resolved());
        assertEquals("zyn", push.get().owner());
        assertEquals("c", push.get().name());

        DexMatch<DexMethod> badge =
                DexKitUpdatePopupsFingerprint.resolveUpdateBadge(Collections.singletonList(
                        new DexMethod(
                                "azn", "b", "boolean", Collections.emptyList(), true)));
        assertTrue(badge.resolved());
        assertEquals("azn", badge.get().owner());
        assertEquals("b", badge.get().name());
    }

    @Test
    public void rejectsAmbiguousOrNonStaticHits() {
        DexMatch<DexMethod> ambiguous =
                DexKitUpdatePopupsFingerprint.resolveReviewGate(Arrays.asList(
                        new DexMethod(
                                "a", "c", "boolean",
                                Collections.singletonList("java.lang.String"), true),
                        new DexMethod(
                                "b", "c", "boolean",
                                Collections.singletonList("java.lang.String"), true)));
        assertFalse(ambiguous.resolved());
        assertEquals("ambiguous_review_gate", ambiguous.status());

        DexMatch<DexMethod> nonStatic =
                DexKitUpdatePopupsFingerprint.resolveUpdateBadge(Collections.singletonList(
                        new DexMethod(
                                "azn", "b", "boolean", Collections.emptyList(), false)));
        assertFalse(nonStatic.resolved());
        assertEquals("no_update_badge", nonStatic.status());
    }

    @Test
    public void reflectionHelpersValidateExactStaticSignatures() {
        assertNotNull(DexKitUpdatePopupsFingerprint.reviewMethod(FakeGates.class, "review"));
        assertNotNull(DexKitUpdatePopupsFingerprint.updatePushMethod(FakeGates.class, "push"));
        assertNotNull(DexKitUpdatePopupsFingerprint.updateBadgeMethod(FakeGates.class, "badge"));
        assertNull(DexKitUpdatePopupsFingerprint.reviewMethod(FakeGates.class, "instanceReview"));
        assertNull(DexKitUpdatePopupsFingerprint.reviewMethod(FakeGates.class, "badge"));
    }

    @Test
    public void overlayDropsNeighborInheritedUpdatePopupsUnlessDiscoveredOrExact() throws Exception {
        JSONObject neighbor = new JSONObject().put("update_popups", new JSONObject()
                .put("inapp_review_class", "old")
                .put("inapp_review_check_method", "c"));
        JSONObject withoutDiscovery = DexKitOverlay.compose(null, neighbor, Collections.emptyMap(), "", "");
        assertNull(withoutDiscovery.optJSONObject("update_popups"));

        Map<String, String> discovered = new LinkedHashMap<>();
        discovered.put(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_CLASS, "f8d");
        discovered.put(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_METHOD, "c");
        JSONObject withDiscovery = DexKitOverlay.compose(null, neighbor, discovered, "", "");
        assertEquals("f8d", withDiscovery.getJSONObject("update_popups").getString("inapp_review_class"));
    }
}
