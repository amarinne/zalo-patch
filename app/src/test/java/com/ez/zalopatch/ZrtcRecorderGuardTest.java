package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ZrtcRecorderGuardTest {

    @Test
    public void safeStatesAllowCapture() {
        assertNull(ZrtcRecorderGuard.errorForState(1, null));
        assertNull(ZrtcRecorderGuard.errorForState(2, null));
    }

    @Test
    public void unsafeStatesFailClosedWithSpecificReasons() {
        assertTrue(ZrtcRecorderGuard.errorForState(0, null).contains("not loaded"));
        assertTrue(ZrtcRecorderGuard.errorForState(-1, null).contains("guard"));
        assertTrue(ZrtcRecorderGuard.errorForState(-2, "UnsatisfiedLinkError")
                .contains("UnsatisfiedLinkError"));
        assertTrue(ZrtcRecorderGuard.errorForState(-3, null).contains("symbols"));
        assertTrue(ZrtcRecorderGuard.errorForState(-4, null).contains("layout"));
    }
}
