package com.ez.zalopatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ZpRowStyleTest {
    @Test
    public void disabledRowsDimWhileInfoAndMutedRowsStayFull() {
        // PreferenceUi.info rows are not selectable but stay enabled.
        assertEquals(1f, ZpRowStyle.contentAlpha(true, false), 0f);
        assertEquals(ZpRowStyle.DISABLED_ALPHA, ZpRowStyle.contentAlpha(false, false), 0f);
        // Muted rows already use the secondary color; dimming again would double the effect.
        assertEquals(1f, ZpRowStyle.contentAlpha(false, true), 0f);
        assertEquals(1f, ZpRowStyle.contentAlpha(true, true), 0f);
    }

    @Test
    public void rowNeverShowsDotBesideIcon() {
        assertTrue(ZpRowStyle.showsDot(true, false));
        assertFalse(ZpRowStyle.showsDot(true, true));
        assertFalse(ZpRowStyle.showsDot(false, true));
        assertFalse(ZpRowStyle.showsDot(false, false));
    }
}
