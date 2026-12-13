package com.ez.zalopatch.xposed.features;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class UpdatePopupPolicyTest {
    @Test
    public void blocksOnlyPlayInAppUpdateAndReviewActions() {
        assertTrue(UpdatePopupPolicy.isBlockedPlayServiceAction(
                "com.google.android.play.core.install.BIND_UPDATE_SERVICE"));
        assertTrue(UpdatePopupPolicy.isBlockedPlayServiceAction(
                "com.google.android.finsky.BIND_IN_APP_REVIEW_SERVICE"));
        assertFalse(UpdatePopupPolicy.isBlockedPlayServiceAction(
                "com.google.android.gms.measurement.START"));
        assertFalse(UpdatePopupPolicy.isBlockedPlayServiceAction(""));
        assertFalse(UpdatePopupPolicy.isBlockedPlayServiceAction(null));
    }

    @Test
    public void labelsAndServiceFallbacksMatchReturnTypes() {
        assertEquals("Play in-app update service",
                UpdatePopupPolicy.labelForAction(UpdatePopupPolicy.ACTION_PLAY_UPDATE_SERVICE));
        assertEquals("Play in-app review service",
                UpdatePopupPolicy.labelForAction(UpdatePopupPolicy.ACTION_PLAY_REVIEW_SERVICE));
        assertEquals("", UpdatePopupPolicy.labelForAction("other"));
        assertEquals(Boolean.FALSE, UpdatePopupPolicy.serviceFallbackFor(boolean.class));
        assertEquals(Boolean.FALSE, UpdatePopupPolicy.serviceFallbackFor(Boolean.class));
        assertEquals(0, UpdatePopupPolicy.serviceFallbackFor(int.class));
        assertNull(UpdatePopupPolicy.serviceFallbackFor(void.class));
        assertNull(UpdatePopupPolicy.serviceFallbackFor(Object.class));
    }
}
