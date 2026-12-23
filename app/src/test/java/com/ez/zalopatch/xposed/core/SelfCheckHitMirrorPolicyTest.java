package com.ez.zalopatch.xposed.core;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class SelfCheckHitMirrorPolicyTest {
    private static final long INTERVAL = SelfCheckHitMirrorPolicy.INTERVAL_MS;

    @Test public void firstFlushIsImmediate() {
        assertEquals(0L, SelfCheckHitMirrorPolicy.delayMillis(5_000L, 0L, INTERVAL));
    }

    @Test public void hitInsideWindowWaitsForTheRemainder() {
        assertEquals(400L, SelfCheckHitMirrorPolicy.delayMillis(5_600L, 5_000L, INTERVAL));
    }

    @Test public void hitAtOrAfterWindowFlushesImmediately() {
        assertEquals(0L, SelfCheckHitMirrorPolicy.delayMillis(6_000L, 5_000L, INTERVAL));
        assertEquals(0L, SelfCheckHitMirrorPolicy.delayMillis(61_000L, 5_000L, INTERVAL));
    }

    @Test public void backwardsClockDoesNotStallReporting() {
        assertEquals(0L, SelfCheckHitMirrorPolicy.delayMillis(4_000L, 5_000L, INTERVAL));
    }

    @Test public void intervalStaysAtOneSecondPerFeature() {
        assertEquals(1_000L, INTERVAL);
    }

    @Test public void terminalStatusInvalidatesPendingHitMirror() throws Exception {
        java.lang.reflect.Field mirrorsField = SelfCheckRegistry.class.getDeclaredField("HIT_MIRRORS");
        mirrorsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> mirrors = (java.util.Map<String, Object>) mirrorsField.get(null);
        Class<?> hitMirrorClass = Class.forName(SelfCheckRegistry.class.getName() + "$HitMirror");
        java.lang.reflect.Constructor<?> ctor = hitMirrorClass.getDeclaredConstructor();
        ctor.setAccessible(true);
        Object mirror = ctor.newInstance();
        java.lang.reflect.Field hasPending = hitMirrorClass.getDeclaredField("hasPending");
        hasPending.setAccessible(true);
        hasPending.setBoolean(mirror, true);
        String feature = "test.selfcheck.invalidate_pending";
        mirrors.put(feature, mirror);
        try {
            java.lang.reflect.Method invalidate =
                    SelfCheckRegistry.class.getDeclaredMethod("invalidatePendingHits", String.class);
            invalidate.setAccessible(true);
            invalidate.invoke(null, feature);
            org.junit.Assert.assertFalse(hasPending.getBoolean(mirror));
        } finally {
            mirrors.remove(feature);
        }
    }
}
