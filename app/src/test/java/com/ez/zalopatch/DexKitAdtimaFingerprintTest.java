package com.ez.zalopatch;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Pure-JVM guards for Adtima query intersection, method shape, and uniqueness. */
public final class DexKitAdtimaFingerprintTest {
    private static DexMethod method(String owner, String name) {
        return new DexMethod(owner, name, "boolean", List.of(), true);
    }

    private static DexMatch<DexMethod> window(List<DexMethod> marker, List<DexMethod> evidence) {
        return DexKitAdtimaFingerprint.resolveOfflineWindow(marker, evidence);
    }

    @Test
    public void offlineWindowRequiresMarkerAndEvidenceOnOneStaticNoArgBoolean() {
        DexMethod valid = method("x.a", "b");
        assertEquals("x.a#b", window(List.of(valid), List.of(valid)).get().identity());

        DexMethod instance = new DexMethod("x.e", "f", "boolean", List.of(), false);
        DexMethod withParameter = new DexMethod("x.g", "h", "boolean", List.of("int"), true);
        assertEquals("no_offline_window", window(List.of(valid), List.of(method("x.c", "d"))).status());
        assertEquals("no_offline_window", window(List.of(instance), List.of(instance)).status());
        assertEquals("no_offline_window", window(List.of(withParameter), List.of(withParameter)).status());
        assertEquals("no_offline_window", window(List.of(), List.of()).status());
    }

    @Test
    public void offlineWindowRequiresUniqueQueryResults() {
        DexMethod one = method("x.a", "b");
        DexMethod two = method("x.c", "d");
        assertEquals("ambiguous_offline_window", window(List.of(one, two), List.of(one, two)).status());
        assertEquals("ambiguous_offline_window", window(List.of(one, one), List.of(one)).status());
        assertEquals("ambiguous_offline_window", window(List.of(one), List.of(one, one)).status());
        assertTrue(window(List.of(one, two), List.of(one)).resolved());
    }

    @Test
    public void trackingGateRequiresDistinctStaticNoArgBooleanCaller() {
        DexMethod window = method("x.a", "b");
        DexMethod tracking = method("x.a", "c");
        assertTrue(DexKitAdtimaFingerprint.resolveTrackingGate(window, List.of(tracking)).resolved());
        assertEquals("no_tracking_gate", DexKitAdtimaFingerprint.resolveTrackingGate(window, List.of(window,
                new DexMethod("x.d", "e", "boolean", List.of("int"), true),
                new DexMethod("x.f", "g", "boolean", List.of(), false))).status());
        assertEquals("ambiguous_tracking_gate", DexKitAdtimaFingerprint.resolveTrackingGate(window,
                List.of(tracking, method("x.h", "i"))).status());
        assertEquals("Lx/a;->b()Z", DexKitAdtimaFingerprint.descriptor(window));
    }

    @Test
    public void familyDescriptorsAreAllOrNothing() {
        DexMatch<DexMethod> window = DexMatch.of(method("x.a", "b"));
        Map<String, String> found = DexKitAdtimaFingerprint.descriptors(window, DexMatch.of(method("x.a", "c")));
        assertEquals(4, found.size());
        assertEquals("x.a", found.get(DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS));
        assertEquals("b", found.get(DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD));
        assertEquals("x.a", found.get(DexKitAdtimaFingerprint.TRACKING_GATE_CLASS));
        assertEquals("c", found.get(DexKitAdtimaFingerprint.TRACKING_GATE_METHOD));
        assertTrue(DexKitAdtimaFingerprint.descriptors(window, DexMatch.none("no_tracking_gate")).isEmpty());
        assertTrue(DexKitAdtimaFingerprint.descriptors(DexMatch.none("no_offline_window"), window).isEmpty());
    }
}
