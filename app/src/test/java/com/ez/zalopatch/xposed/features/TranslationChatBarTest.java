package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.TranslationEngine;

import org.junit.Test;

import static org.junit.Assert.*;

public final class TranslationChatBarTest {
    private static final TranslationEngine.Outcome FAILED = new TranslationEngine.Outcome("", "", TranslationEngine.Route.AI,
            "HTTP 401", TranslationEngine.FailureKind.AUTH, 0L, TranslationEngine.FailureKind.NONE, "");
    private static final TranslationEngine.Outcome DEGRADED = new TranslationEngine.Outcome("hi", "ja", TranslationEngine.Route.GOOGLE,
            "", TranslationEngine.FailureKind.NONE, 0L, TranslationEngine.FailureKind.QUOTA, "HTTP 402");

    private static TranslationChatBar.Model model(boolean translating, boolean working, boolean skipping, TranslationEngine.Outcome status) {
        return new TranslationChatBar.Model("t1", "ja", "en", translating, working, true, skipping, false, status);
    }

    @Test public void stateFollowsUndoRecoverTranslatingErrorWorkingAndFallback() {
        assertEquals(TranslationChatBar.State.EXCLUDED_UNDO, TranslationChatBar.stateOf(model(true, true, true, FAILED), "ja"));
        assertEquals(TranslationChatBar.State.RECOVER, TranslationChatBar.stateOf(model(false, false, true, null), ""));
        assertEquals(TranslationChatBar.State.OFFER, TranslationChatBar.stateOf(model(false, true, false, FAILED), ""));
        assertEquals(TranslationChatBar.State.ERROR, TranslationChatBar.stateOf(model(true, true, false, FAILED), ""));
        assertEquals(TranslationChatBar.State.WORKING, TranslationChatBar.stateOf(model(true, true, false, DEGRADED), ""));
        assertEquals(TranslationChatBar.State.DEGRADED, TranslationChatBar.stateOf(model(true, false, false, DEGRADED), ""));
        assertEquals(TranslationChatBar.State.ON, TranslationChatBar.stateOf(model(true, false, false, null), ""));
    }

    @Test public void darknessComesFromSurfaceLuminanceNotUiMode() {
        assertTrue(TranslationChatBar.isDarkColor(0xFF1E222A));
        assertTrue(TranslationChatBar.isDarkColor(0xFF000000));
        assertFalse(TranslationChatBar.isDarkColor(0xFFF5F7FB));
        assertFalse(TranslationChatBar.isDarkColor(0xFFFFFFFF));
    }

    @Test public void bannerMustStartAtActionBarBottomUnlessItIsThePinBanner() {
        assertTrue(TranslationChatBar.isBannerTop(150, 148, 4, false));
        assertFalse(TranslationChatBar.isBannerTop(200, 148, 4, false));
        assertTrue(TranslationChatBar.isBannerTop(200, 148, 4, true));
        assertFalse(TranslationChatBar.isBannerTop(0, 148, 4, true));
    }

    @Test public void pairLabelShowsSourceArrowTargetAndCaret() {
        assertEquals("日本語 → English ▾", TranslationChatBar.pairLabel("ja", "en"));
        assertEquals("→ Tiếng Việt ▾", TranslationChatBar.pairLabel("", "vi"));
    }

    @Test public void fallbackThemesFollowDetectedSurface() {
        assertEquals(android.R.style.Theme_DeviceDefault_Dialog_Alert, TranslationChatBar.fallbackDialogTheme(true));
        assertEquals(android.R.style.Theme_DeviceDefault_Light_Dialog_Alert, TranslationChatBar.fallbackDialogTheme(false));
        assertEquals(android.R.style.Theme_DeviceDefault, TranslationChatBar.fallbackMenuTheme(true));
        assertEquals(android.R.style.Theme_DeviceDefault_Light, TranslationChatBar.fallbackMenuTheme(false));
    }
}
