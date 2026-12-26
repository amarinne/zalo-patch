package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** JVM tests for the DexKit pilot cache binding, codec, and invalidation rules. */
public final class DexKitCacheTest {
    private static final String DIGEST =
            "5736dd272918b73d689d11ff62e9399d80effaad85b30f2180b24ab8809a09ed";
    private static final String HEADER =
            "1111111111111111111111111111111111111111111111111111111111111111";
    private static final long VERSION = 260802903L;
    private static final int MODULE = 203;

    @Test
    public void matchingEntryBinds() {
        DexKitCache.Entry entry = positive();
        assertTrue(binds(entry));
        assertTrue(DexKitCache.fullyResolved(entry));
    }

    @Test
    public void negativeEntryBindsButNeverResolves() {
        DexKitCache.Entry entry = new DexKitCache.Entry(VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE,
                "", "", true, "no_match", 0, 0, 41L, 9L, 0, null);
        assertTrue(binds(entry));
        assertFalse(DexKitCache.fullyResolved(entry));
    }

    @Test
    public void anyBindingChangeInvalidatesPositiveAndNegative() {
        DexKitCache.Entry positive = positive();
        DexKitCache.Entry negative = new DexKitCache.Entry(VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE,
                "", "", true, "ambiguous_match", 2, 2, 41L, 9L, 0, null);
        assertFalse(DexKitCache.bindsTo(negative, VERSION + 1, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsTo(positive, VERSION + 1, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsTo(positive, VERSION, otherDigest(), HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsTo(positive, VERSION, DIGEST, otherDigest(), 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsHeader(positive, VERSION, otherDigest(), 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsTo(positive, VERSION, DIGEST, HEADER, 8L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsTo(positive, VERSION, DIGEST, HEADER, 7L, 68157441L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsTo(positive, VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION + 1, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsTo(positive, VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT + 1, MODULE));
        assertFalse(DexKitCache.bindsTo(positive, VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE + 1));
        assertFalse(DexKitCache.bindsTo(positive, VERSION, "", HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsTo(positive, VERSION, DIGEST, "", 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitCache.bindsTo(null, VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
    }

    @Test
    public void oldBuildCannotSupplyPositiveOrNegativeResults() throws Exception {
        DexKitCache.Entry negative = new DexKitCache.Entry(VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE,
                "", "", true, "no_match", 0, 0, 41L, 9L, 0, null);
        for (DexKitCache.Entry entry : new DexKitCache.Entry[]{positive(), negative}) {
            org.json.JSONObject json = new org.json.JSONObject(DexKitCache.serialize(entry));
            json.put("module_build", otherDigest());
            org.junit.Assert.assertThrows(org.json.JSONException.class,
                    () -> DexKitCache.parse(json.toString()));
            json.remove("module_build");
            org.junit.Assert.assertThrows(org.json.JSONException.class,
                    () -> DexKitCache.parse(json.toString()));
        }
    }

    @Test
    public void codecRoundTripsByteIdentically() throws Exception {
        DexKitCache.Entry entry = positive();
        String first = DexKitCache.serialize(entry);
        DexKitCache.Entry parsed = DexKitCache.parse(first);
        String second = DexKitCache.serialize(parsed);
        assertEquals(first, second);
        assertEquals(entry.adBind(), parsed.adBind());
        assertEquals(entry.feedBind(), parsed.feedBind());
        assertEquals(entry.codeDigest(), parsed.codeDigest());
        assertEquals(entry.headerDigest(), parsed.headerDigest());
        assertEquals(entry.lastUpdateTime(), parsed.lastUpdateTime());
        assertEquals(entry.apkSize(), parsed.apkSize());
        assertEquals(entry.scanDurationMs(), parsed.scanDurationMs());
        assertEquals(entry.extended(), parsed.extended());
        assertEquals("A8",
                parsed.extended().get("symbols.webview.redirect_transform_method"));
    }

    @Test
    public void completeFamilyVocabularyFitsThePersistentCache() throws Exception {
        java.util.Map<String, String> anchors = new java.util.LinkedHashMap<>();
        for (DexKitAnchors.Anchor anchor : DexKitAnchors.all()) {
            String descriptor = anchor.kind() == DexKitAnchors.Kind.CLASS
                    || anchor.kind() == DexKitAnchors.Kind.CLASS_LIST
                    ? "com.zing.zalo.fixture.RenamedOwner" : "renamedMember";
            anchors.put(anchor.path(), descriptor);
        }
        java.util.Map<String, DexKitFamilyState.State> families = new java.util.LinkedHashMap<>();
        for (String family : DexKitFamilyRetry.FAMILIES) {
            families.put(family, new DexKitFamilyState.State("resolved", 1));
        }
        DexKitCache.Entry original = DexKitFamilyRetry.withStates(
                DexKitCache.replaceExtended(positive(), anchors), families);
        String json = DexKitCache.serialize(original);
        assertTrue("fixture must cross the former pilot-only limit", json.length() > 8 * 1024);
        DexKitCache.Entry parsed = DexKitCache.parse(json);
        assertEquals(anchors, parsed.extended());
        assertEquals(families.keySet(), parsed.families().keySet());
        assertEquals(json, DexKitCache.serialize(parsed));
    }

    @Test
    public void codecRejectsUnknownKeysOversizeAndBadBindings() {
        try {
            DexKitCache.parse("{\"version_code\":1}");
            assertTrue("missing binding must fail", false);
        } catch (Exception expected) {
            assertTrue(expected instanceof org.json.JSONException);
        }
        try {
            DexKitCache.parse(DexKitCache.serialize(positive()).replace(
                    "\"ad_bind\"", "\"evil_key\",\"ad_bind\""));
            assertTrue("unknown key must fail", false);
        } catch (Exception expected) {
            assertTrue(expected instanceof org.json.JSONException);
        }
        try {
            DexKitCache.parse("x".repeat(DexKitCache.MAX_ENTRY_BYTES + 1));
            assertTrue("oversize must fail", false);
        } catch (Exception expected) {
            assertTrue(expected instanceof org.json.JSONException);
        }
    }

    @Test
    public void negativeEntryMustNotCarryPilotDescriptors() {
        DexKitCache.Entry broken = new DexKitCache.Entry(VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE,
                "c", "", true, "no_match", 1, 0, 41L, 9L, 0, null);
        try {
            DexKitCache.parse(DexKitCache.serialize(broken));
            assertTrue("negative entry with pilot descriptors must fail", false);
        } catch (Exception expected) {
            assertTrue(expected instanceof org.json.JSONException);
        }
    }

    private DexKitCache.Entry positive() {
        java.util.LinkedHashMap<String, String> extended = new java.util.LinkedHashMap<>();
        extended.put("symbols.webview.redirect_transform_method", "A8");
        extended.put("symbols.webview.companion_class",
                "com.zing.zalo.ui.zviews.vt");
        return new DexKitCache.Entry(VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE,
                "c", "c", false, "", 1, 1, 812L, 1726051200000L, 0, extended);
    }

    @Test
    public void replaceExtendedDropsRejectedKeysAndKeepsBinding() {
        DexKitCache.Entry entry = positive();
        assertTrue(entry.extended().containsKey("symbols.webview.companion_class"));
        java.util.LinkedHashMap<String, String> filtered = new java.util.LinkedHashMap<>();
        filtered.put("symbols.webview.redirect_transform_method", "A8");
        DexKitCache.Entry replaced = DexKitCache.replaceExtended(entry, filtered);
        assertEquals(1, replaced.extended().size());
        assertTrue(replaced.extended().containsKey("symbols.webview.redirect_transform_method"));
        assertFalse("rejected key must not survive",
                replaced.extended().containsKey("symbols.webview.companion_class"));
        assertTrue(binds(replaced));
        assertEquals(entry.adBind(), replaced.adBind());
    }

    @Test
    public void restampRebaselinesAModuleUpgradeAndKeepsTheResult() {
        // A scan reuses the previous entry as its base, so an upgraded module would keep
        // reporting the old module version and the installed-module check would reject
        // every save. Restamping must move only the module identity.
        DexKitCache.Entry entry = positive();
        DexKitCache.Entry stamped = DexKitCache.restamp(entry, MODULE + 1,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT);
        assertEquals(MODULE + 1, stamped.moduleVersion());
        assertEquals(entry.versionCode(), stamped.versionCode());
        assertEquals(entry.codeDigest(), stamped.codeDigest());
        assertEquals(entry.apkSize(), stamped.apkSize());
        assertEquals(entry.adBind(), stamped.adBind());
        assertEquals(entry.matchAd(), stamped.matchAd());
        assertTrue(stamped.extended().containsKey("symbols.webview.companion_class"));
        assertNull(DexKitCache.restamp(null, MODULE, 27, 7));
    }

    @Test
    public void replaceExtendedDropsEmptyValues() {
        DexKitCache.Entry entry = positive();
        java.util.LinkedHashMap<String, String> filtered = new java.util.LinkedHashMap<>();
        filtered.put("symbols.webview.redirect_transform_method", "");
        filtered.put("symbols.webview.companion_class", null);
        DexKitCache.Entry replaced = DexKitCache.replaceExtended(entry, filtered);
        assertTrue(replaced.extended().isEmpty());
    }

    @Test
    public void negativeEntryCarriesIndependentFamilyAnchors() throws Exception {
        java.util.LinkedHashMap<String, String> extended = new java.util.LinkedHashMap<>();
        extended.put("symbols.passcode.prefs_int_reader_class", "l60.p0");
        extended.put("symbols.passcode.prefs_int_reader_method", "H");
        DexKitCache.Entry negative = new DexKitCache.Entry(VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE,
                "", "", true, "ad:no_match feed:no_match", 0, 0, 812L, 1726051200000L, 0,
                extended);
        assertFalse(DexKitCache.fullyResolved(negative));
        assertTrue(negative.extended().containsKey("symbols.passcode.prefs_int_reader_class"));
        DexKitCache.Entry parsed = DexKitCache.parse(DexKitCache.serialize(negative));
        assertTrue(parsed.negative());
        assertEquals("l60.p0", parsed.extended().get("symbols.passcode.prefs_int_reader_class"));
        assertEquals("H", parsed.extended().get("symbols.passcode.prefs_int_reader_method"));
    }

    private boolean binds(DexKitCache.Entry entry) {
        return DexKitCache.bindsTo(entry, VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE);
    }

    @Test
    public void codecCarriesPartialAttempts() throws Exception {
        DexKitCache.Entry entry = new DexKitCache.Entry(VERSION, DIGEST, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE,
                "c", "", false, "ad only; feed ambiguous_margin", 1, 2, 41L, 9L, 2, null);
        DexKitCache.Entry parsed = DexKitCache.parse(DexKitCache.serialize(entry));
        assertEquals(2, parsed.partialAttempts());
        try {
            DexKitCache.parse(DexKitCache.serialize(entry).replace(
                    "\"partial_attempts\":2", "\"partial_attempts\":-1"));
            assertTrue("negative counter must fail", false);
        } catch (Exception expected) {
            assertTrue(expected instanceof org.json.JSONException);
        }
    }

    @Test
    public void hostGateAcceptsCurrentArtifactOnly() {
        assertTrue(DexKitStore.hostMatches(positive(), VERSION, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitStore.hostMatches(positive(), VERSION, otherDigest(), 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitStore.hostMatches(positive(), VERSION + 1, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitStore.hostMatches(positive(), VERSION, HEADER, 8L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitStore.hostMatches(positive(), VERSION, HEADER, 7L, 68157441L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitStore.hostMatches(positive(), VERSION, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION + 1, DexKitCache.RESOLVER_FORMAT, MODULE));
        assertFalse(DexKitStore.hostMatches(null, VERSION, HEADER, 7L, 68157440L,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, MODULE));
    }

    private String otherDigest() {
        return "a55d59581d4e4d038a28bc17a3d12237f519566ecfb7140eb445a6fa045eef34";
    }
}
