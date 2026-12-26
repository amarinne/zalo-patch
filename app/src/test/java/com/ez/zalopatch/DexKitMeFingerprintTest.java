package com.ez.zalopatch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** JVM tests for the Me TabMe-builder fingerprint. */
public final class DexKitMeFingerprintTest {
    @Test
    public void uniqueBuilderResolves() {
        List<DexMethod> hits = Arrays.asList(
                hit("onCreate", "void", 1),
                hit("z6", "java.util.ArrayList", 1),
                hit("setTitle", "void", 1));
        DexMatch<String> resolution = DexKitMeFingerprint.evaluate(hits);
        assertTrue(resolution.resolved());
        assertEquals("z6", resolution.get());
    }

    @Test
    public void listReturnAlsoQualifies() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(hit("z6", "java.util.List", 1));
        DexMatch<String> resolution = DexKitMeFingerprint.evaluate(hits);
        assertTrue(resolution.resolved());
        assertEquals("z6", resolution.get());
    }

    @Test
    public void sameNameOverloadsAreOneCandidate() {
        List<DexMethod> hits = Arrays.asList(
                hit("z6", "java.util.ArrayList", 1),
                new DexMethod(
                        DexKitMeFingerprint.OWNER_TAB_ME, "z6", "void", Collections.nCopies(0, "int"), false));
        DexMatch<String> resolution = DexKitMeFingerprint.evaluate(hits);
        assertTrue(resolution.resolved());
    }

    @Test
    public void ambiguousBuildersStayUnavailable() {
        List<DexMethod> hits = Arrays.asList(
                hit("z6", "java.util.ArrayList", 1),
                hit("y6", "java.util.List", 1));
        DexMatch<String> resolution = DexKitMeFingerprint.evaluate(hits);
        assertFalse(resolution.resolved());
        assertEquals("ambiguous", resolution.status());
    }

    @Test
    public void noBuilderStaysUnavailable() {
        List<DexMethod> hits = Arrays.asList(
                hit("onCreate", "void", 1));
        DexMatch<String> resolution = DexKitMeFingerprint.evaluate(hits);
        assertFalse(resolution.resolved());
        assertEquals("no_candidates", resolution.status());
        assertFalse(DexKitMeFingerprint.evaluate(List.of()).resolved());
    }

    @Test
    public void foreignOwnerIgnored() {
        List<DexMethod> hits = Arrays.asList(
                hit("z6", "java.util.ArrayList", 1),
                new DexMethod(
                        "com.other.View", "z6", "java.util.ArrayList", Collections.nCopies(1, "int"), false));
        DexMatch<String> resolution = DexKitMeFingerprint.evaluate(hits);
        assertTrue(resolution.resolved());
        assertEquals("z6", resolution.get());
    }

    @Test
    public void fullZinstantPredicateResolvesUniqueZeroArgBoolean() {
        List<DexMethod> hits = Arrays.asList(
                hit("k7", "boolean", 0),
                hit("i7", "void", 1),
                new DexMethod("com.other.View", "x", "boolean", Collections.nCopies(0, "int"), false));
        DexMatch<String> ok =
                DexKitMeFingerprint.evaluateFullZinstantPredicate(hits);
        assertTrue(ok.resolved());
        assertEquals("k7", ok.get());

        DexMatch<String> ambiguous =
                DexKitMeFingerprint.evaluateFullZinstantPredicate(Arrays.asList(
                        hit("k7", "boolean", 0),
                        hit("m7", "boolean", 0)));
        assertFalse(ambiguous.resolved());
        assertEquals("ambiguous", ambiguous.status());

        assertFalse(DexKitMeFingerprint.evaluateFullZinstantPredicate(List.of()).resolved());
    }

    private DexMethod hit(String name, String returns, int params) {
        return new DexMethod(
                DexKitMeFingerprint.OWNER_TAB_ME, name, returns, Collections.nCopies(params, "int"), false);
    }
}
