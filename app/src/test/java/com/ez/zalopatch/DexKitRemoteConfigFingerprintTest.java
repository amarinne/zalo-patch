package com.ez.zalopatch;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** JVM tests for exact key isolation and the shared remote-config reader fingerprint. */
public final class DexKitRemoteConfigFingerprintTest {
    @Test
    public void oneSharedExactReaderResolves() {
        DexMethod reader = reader("cfg.Reader", "read");
        DexMatch<DexMethod> resolution =
                DexKitRemoteConfigFingerprint.evaluate(
                        Collections.singletonList(caller(reader)),
                        Collections.singletonList(caller(reader)));
        assertEquals("resolved", resolution.status());
        assertEquals("cfg.Reader#read", resolution.get().identity());
    }

    @Test
    public void repeatedCallsToTheSameReaderRemainUnique() {
        DexMethod reader = reader("cfg.Reader", "read");
        DexMatch<DexMethod> resolution =
                DexKitRemoteConfigFingerprint.evaluate(
                        Arrays.asList(caller(reader), caller(reader)),
                        Arrays.asList(caller(reader), caller(reader)));
        assertEquals("resolved", resolution.status());
    }

    @Test
    public void separateReadersDoNotResolveByUnion() {
        DexMatch<DexMethod> resolution =
                DexKitRemoteConfigFingerprint.evaluate(
                        Collections.singletonList(caller(reader("story.Reader", "read"))),
                        Collections.singletonList(caller(reader("community.Reader", "read"))));
        assertEquals("no_shared_reader", resolution.status());
        assertFalse(resolution.resolved());
    }

    @Test
    public void multipleSharedReadersAreAmbiguous() {
        DexMethod first = reader("cfg.First", "read");
        DexMethod second = reader("cfg.Second", "read");
        List<DexMethod> both =
                Collections.singletonList(caller(first, second));
        DexMatch<DexMethod> resolution =
                DexKitRemoteConfigFingerprint.evaluate(both, both);
        assertEquals("ambiguous_shared_readers", resolution.status());
        assertFalse(resolution.resolved());
    }

    @Test
    public void readerMustBeSharedByEveryExactKeyCaller() {
        DexMethod first = reader("cfg.First", "read");
        DexMethod second = reader("cfg.Second", "read");
        DexMatch<DexMethod> resolution =
                DexKitRemoteConfigFingerprint.evaluate(
                        Arrays.asList(caller(first), caller(second)),
                        Collections.singletonList(caller(first)));
        assertEquals("no_shared_reader", resolution.status());
        assertFalse(resolution.resolved());
    }

    @Test
    public void aCallerWithoutReaderEvidenceCannotEstablishUniqueness() {
        DexMethod reader = reader("cfg.Reader", "read");
        assertEquals("no_shared_reader", DexKitRemoteConfigFingerprint.evaluate(
                Arrays.asList(caller(reader), caller()),
                Collections.singletonList(caller(reader))).status());
    }

    @Test
    public void readerShapeMustBeStaticIntStringInt() {
        DexMethod wrongReturn = new DexMethod(
                "cfg.Reader", "wrongReturn", "long",
                Arrays.asList("java.lang.String", "int"), true);
        DexMethod wrongParameters = new DexMethod(
                "cfg.Reader", "wrongParameters", "int",
                Arrays.asList("int", "java.lang.String"), true);
        DexMethod instance = new DexMethod(
                "cfg.Reader", "instance", "int",
                Arrays.asList("java.lang.String", "int"), false);
        DexMatch<DexMethod> resolution =
                DexKitRemoteConfigFingerprint.evaluate(
                        Collections.singletonList(caller(wrongReturn, wrongParameters, instance)),
                        Collections.singletonList(caller(wrongReturn, wrongParameters, instance)));
        assertEquals("no_shared_reader", resolution.status());
    }

    @Test
    public void runtimeGuardAllowsOnlyTheTwoExactKeys() {
        assertTrue(DexKitRemoteConfigFingerprint.isSponsoredPlacementKey(
                DexKitRemoteConfigFingerprint.STORY_KEY));
        assertTrue(DexKitRemoteConfigFingerprint.isSponsoredPlacementKey(
                DexKitRemoteConfigFingerprint.COMMUNITY_KEY));
        assertFalse(DexKitRemoteConfigFingerprint.isSponsoredPlacementKey(
                "community.community_ads.group_size"));
        assertFalse(DexKitRemoteConfigFingerprint.isSponsoredPlacementKey(
                "prefix." + DexKitRemoteConfigFingerprint.STORY_KEY));
        assertFalse(DexKitRemoteConfigFingerprint.isSponsoredPlacementKey(
                "COMMUNITY.community_ads.enable"));
        assertFalse(DexKitRemoteConfigFingerprint.isSponsoredPlacementKey(null));
    }

    @Test
    public void readerAnchorsUseTheExistingClassAndMethodVocabulary() {
        assertEquals(DexKitAnchors.Kind.CLASS,
                DexKitAnchors.find(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS).kind());
        assertEquals(DexKitAnchors.Kind.METHOD,
                DexKitAnchors.find(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD).kind());
        assertTrue(DexKitAnchors.validDescriptor(
                DexKitAnchors.find(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS),
                "cfg.Reader"));
        assertTrue(DexKitAnchors.validDescriptor(
                DexKitAnchors.find(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD),
                "read"));
    }

    private static DexMethod caller(
            DexMethod... callees) {
        return new DexMethod("cfg.KeySite", "load", "int", List.of(), false)
                .withInvoked(Arrays.asList(callees));
    }

    private static DexMethod reader(String owner, String method) {
        return new DexMethod(owner, method, "int",
                Arrays.asList("java.lang.String", "int"), true);
    }
}
