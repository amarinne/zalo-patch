package com.ez.zalopatch;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class MeItemClassifierTest {
    private static MeItemClassifier.Rules defaultRules() {
        return new MeItemClassifier.Rules(
                101,
                202,
                Arrays.asList(MeItemClassifier.DEFAULT_ZSTYLE_MARKERS),
                Arrays.asList(MeItemClassifier.DEFAULT_QR_WALLET_MARKERS),
                Arrays.asList(MeItemClassifier.DEFAULT_ZCLOUD_MARKERS),
                Arrays.asList(MeItemClassifier.DEFAULT_ZBUSINESS_MARKERS));
    }

    @Test
    public void classifyItemPrefersIdAndIgnoresUnknownSentinel() {
        MeItemClassifier.Rules rules = defaultRules();
        assertEquals(MeItemClassifier.HIDE_QR_WALLET,
                MeItemClassifier.classifyById(rules, 101, true, true));
        assertEquals(MeItemClassifier.HIDE_ZCLOUD,
                MeItemClassifier.classifyById(rules, 202, true, true));
        assertEquals(MeItemClassifier.HIDE_NONE,
                MeItemClassifier.classifyById(rules, 101, false, true));
        assertEquals(MeItemClassifier.HIDE_NONE,
                MeItemClassifier.classifyById(rules, MeItemClassifier.ID_UNKNOWN, true, true));
        assertEquals(MeItemClassifier.HIDE_QR_WALLET,
                MeItemClassifier.classifyItem(rules, 101, "Neutral", "", true, true, true, true));
        assertEquals(MeItemClassifier.HIDE_ZCLOUD,
                MeItemClassifier.classifyItem(rules, 202, "Neutral", "", true, true, true, true));
        assertEquals(MeItemClassifier.HIDE_NONE,
                MeItemClassifier.classifyItem(rules, 101, "Neutral", "", false, true, true, true));

        MeItemClassifier.Rules unknownIds = new MeItemClassifier.Rules(
                MeItemClassifier.ID_UNKNOWN, MeItemClassifier.ID_UNKNOWN,
                Arrays.asList(MeItemClassifier.DEFAULT_ZSTYLE_MARKERS),
                Arrays.asList(MeItemClassifier.DEFAULT_QR_WALLET_MARKERS),
                Arrays.asList(MeItemClassifier.DEFAULT_ZCLOUD_MARKERS),
                Arrays.asList(MeItemClassifier.DEFAULT_ZBUSINESS_MARKERS));
        assertEquals(MeItemClassifier.HIDE_NONE,
                MeItemClassifier.classifyItem(unknownIds, MeItemClassifier.ID_UNKNOWN,
                        "Account", "Security", true, true, true, true));
    }

    @Test
    public void classifyItemAndVisibleTextMatchMarkersRespectingToggles() {
        MeItemClassifier.Rules rules = defaultRules();
        assertEquals(MeItemClassifier.HIDE_QR_WALLET,
                MeItemClassifier.classifyByMarkers(rules, "Ví Mã QR", "", true, false, false, false));
        assertEquals(MeItemClassifier.HIDE_QR_WALLET,
                MeItemClassifier.classifyItem(rules, MeItemClassifier.ID_UNKNOWN,
                        "Ví Mã QR", "", true, false, false, false));
        assertEquals(MeItemClassifier.HIDE_ZCLOUD,
                MeItemClassifier.classifyItem(rules, MeItemClassifier.ID_UNKNOWN,
                        "Backup", "Zalo Cloud storage", false, true, false, false));
        assertEquals(MeItemClassifier.HIDE_ZSTYLE,
                MeItemClassifier.classifyItem(rules, MeItemClassifier.ID_UNKNOWN,
                        "Customize", "Background and Music Library", false, false, true, false));
        assertEquals(MeItemClassifier.HIDE_ZBUSINESS,
                MeItemClassifier.classifyVisibleText(rules, "Tài khoản kinh doanh",
                        false, false, false, true));
        assertEquals(MeItemClassifier.HIDE_NONE,
                MeItemClassifier.classifyVisibleText(rules, "Tài khoản kinh doanh",
                        true, true, true, false));
    }

    @Test
    public void knownNonZstyleMarkerAndReasonDetail() {
        MeItemClassifier.Rules rules = defaultRules();
        assertTrue(MeItemClassifier.containsZStyleMarker(rules, "Try ZSTYLE now"));
        assertFalse(MeItemClassifier.containsZStyleMarker(rules, "My Documents"));
        assertEquals("", MeItemClassifier.knownNonZstyleMarker(rules, "zStyle Music Library"));
        assertEquals("documents", MeItemClassifier.knownNonZstyleMarker(rules, "Cloud của tôi"));
        assertEquals("zcloud", MeItemClassifier.knownNonZstyleMarker(rules, "zCloud storage"));
        assertEquals("qr_wallet", MeItemClassifier.knownNonZstyleMarker(rules, "QR Wallet"));
        assertEquals("zbusiness", MeItemClassifier.knownNonZstyleMarker(rules, "Zalo Business"));
        assertEquals("qr=1", MeItemClassifier.reasonDetail(MeItemClassifier.HIDE_QR_WALLET));
        assertEquals("zcloud=1", MeItemClassifier.reasonDetail(MeItemClassifier.HIDE_ZCLOUD));
        assertEquals("zstyle=1", MeItemClassifier.reasonDetail(MeItemClassifier.HIDE_ZSTYLE));
        assertEquals("zbusiness=1", MeItemClassifier.reasonDetail(MeItemClassifier.HIDE_ZBUSINESS));
        assertEquals("", MeItemClassifier.reasonDetail(MeItemClassifier.HIDE_NONE));
    }
}
