package com.ez.zalopatch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** JVM tests for the inbox category fingerprint. */
public final class DexKitInboxFingerprintTest {
    private static final String CONVERSATION = DexKitInboxFingerprint.CONVERSATION_CLASS;

    @Test
    public void categoryFieldResolvesThroughNumberLinkage() {
        List<DexKitInboxFingerprint.MethodHit> users = Arrays.asList(
                new DexKitInboxFingerprint.MethodHit("o00.a", "isOa",
                        Arrays.asList(CONVERSATION + "#f")));
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.evaluate(users, Arrays.asList("e", "f", "g"));
        assertTrue(resolution.resolved());
        assertEquals("f", resolution.field);
    }

    @Test
    public void nonIntConversationFieldsIgnored() {
        List<DexKitInboxFingerprint.MethodHit> users = Arrays.asList(
                new DexKitInboxFingerprint.MethodHit("o00.a", "isOa",
                        Arrays.asList(CONVERSATION + "#c", CONVERSATION + "#f")));
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.evaluate(users, Arrays.asList("e", "f", "g"));
        assertTrue(resolution.resolved());
        assertEquals("f", resolution.field);
    }

    @Test
    public void ambiguousCategoryStaysUnavailable() {
        List<DexKitInboxFingerprint.MethodHit> users = Arrays.asList(
                new DexKitInboxFingerprint.MethodHit("o00.a", "isOa",
                        Arrays.asList(CONVERSATION + "#e", CONVERSATION + "#g")));
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.evaluate(users, Arrays.asList("e", "f", "g"));
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_category_field", resolution.status);
    }

    @Test
    public void knownLetterDoesNotBreakTies() {
        // Ambiguity must fail closed: a historical obfuscated letter must not select a
        // role that a later release could have moved (Decision 18).
        List<DexKitInboxFingerprint.MethodHit> users = Arrays.asList(
                new DexKitInboxFingerprint.MethodHit("o00.a", "isOa",
                        Arrays.asList(CONVERSATION + "#e", CONVERSATION + "#f")));
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.evaluate(users, Arrays.asList("e", "f", "g"));
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_category_field", resolution.status);
    }

    @Test
    public void missingProfileLetterStaysUnavailable() {
        List<DexKitInboxFingerprint.MethodHit> users = Arrays.asList(
                new DexKitInboxFingerprint.MethodHit("o00.a", "isOa",
                        Arrays.asList(CONVERSATION + "#e", CONVERSATION + "#h")));
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.evaluate(users, Arrays.asList("e", "g", "h"));
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_category_field", resolution.status);
    }

    @Test
    public void missingCategoryStaysUnavailable() {
        List<DexKitInboxFingerprint.MethodHit> users = Arrays.asList(
                new DexKitInboxFingerprint.MethodHit("o00.a", "other",
                        Arrays.asList(CONVERSATION + "#c")));
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.evaluate(users, Arrays.asList("e", "g", "h"));
        assertFalse(resolution.resolved());
        assertEquals("no_category_field", resolution.status);
        assertFalse(DexKitInboxFingerprint.evaluate(null, Arrays.asList("e")).resolved());
    }

    @Test
    public void fieldMatchesResolveUniqueField() {
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        counts.put("f", 3);
        counts.put("h", 0);
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.resolveFieldMatches(counts, Arrays.asList("f", "h"));
        assertTrue(resolution.resolved());
        assertEquals("f", resolution.field);
    }

    @Test
    public void fieldMatchesStayUnavailableOnMultipleMatches() {
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        counts.put("f", 10);
        counts.put("h", 1);
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.resolveFieldMatches(counts, Arrays.asList("f", "h"));
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_category_field", resolution.status);
    }

    @Test
    public void fieldMatchesStayUnavailableWithoutEvidence() {
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        counts.put("g", 1);
        counts.put("h", 1);
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.resolveFieldMatches(counts, Arrays.asList("f", "g", "h"));
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_category_field", resolution.status);
    }

    private static DexKitInboxFingerprint.RowMethodHit accessor(String name, String returnType,
                                                               List<String> usedFields) {
        return new DexKitInboxFingerprint.RowMethodHit(name, returnType, usedFields);
    }

    @Test
    public void uidFieldResolvesThroughRowAccessor() {
        List<DexKitInboxFingerprint.RowMethodHit> hits = Arrays.asList(
                accessor("e", "java.lang.String", Arrays.asList(CONVERSATION + "#b")),
                accessor("e", "java.lang.String", Arrays.asList(CONVERSATION + "#b")),
                accessor("h", "boolean", Arrays.asList(CONVERSATION + "#b")));
        DexKitInboxFingerprint.RowResolution resolution =
                DexKitInboxFingerprint.resolveUidField(hits, Arrays.asList("b", "c", "d"));
        assertTrue(resolution.resolved());
        assertEquals("e", resolution.uidMethod);
        assertEquals("b", resolution.uidField);
    }

    @Test
    public void uidFieldIgnoresSentinelAccessors() {
        // Box-row siblings return fixed literals and read no Conversation field.
        List<DexKitInboxFingerprint.RowMethodHit> hits = Arrays.asList(
                accessor("e", "java.lang.String", new ArrayList<String>()),
                accessor("e", "java.lang.String", Arrays.asList(CONVERSATION + "#c")),
                accessor("e", "java.lang.String", new ArrayList<String>()));
        DexKitInboxFingerprint.RowResolution resolution =
                DexKitInboxFingerprint.resolveUidField(hits, Arrays.asList("b", "c"));
        assertTrue(resolution.resolved());
        assertEquals("c", resolution.uidField);
    }

    @Test
    public void uidFieldStaysUnavailableOnDisagreeingAccessors() {
        List<DexKitInboxFingerprint.RowMethodHit> hits = Arrays.asList(
                accessor("e", "java.lang.String", Arrays.asList(CONVERSATION + "#b")),
                accessor("e2", "java.lang.String", Arrays.asList(CONVERSATION + "#c")));
        DexKitInboxFingerprint.RowResolution resolution =
                DexKitInboxFingerprint.resolveUidField(hits, Arrays.asList("b", "c"));
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_uid_field", resolution.status);
    }

    @Test
    public void uidFieldStaysUnavailableWithoutConversationUse() {
        List<DexKitInboxFingerprint.RowMethodHit> hits = Arrays.asList(
                accessor("e", "java.lang.String", Arrays.asList("h20.d#g")),
                accessor("m", "boolean", Arrays.asList(CONVERSATION + "#b")));
        DexKitInboxFingerprint.RowResolution resolution =
                DexKitInboxFingerprint.resolveUidField(hits, Arrays.asList("b", "c"));
        assertFalse(resolution.resolved());
        assertEquals("no_uid_field", resolution.status);
        assertFalse(DexKitInboxFingerprint.resolveUidField(null, Arrays.asList("b")).resolved());
    }

    @Test
    public void mediaBoxRowResolvesTheSentinelAccessorOwner() {
        // 261102901: hmf#e returns -8, hmf holds one Conversation field and a
        // (Conversation) constructor. h52 shares the row skeleton but its sentinel is
        // -20251126, so the query literal already excludes it; the shape is the second,
        // independent proof.
        List<DexKitInboxFingerprint.MediaBoxCandidate> candidates = Arrays.asList(
                new DexKitInboxFingerprint.MediaBoxCandidate("hmf", "e", 1, true));
        DexKitInboxFingerprint.MediaBoxResolution resolution =
                DexKitInboxFingerprint.resolveMediaBoxUid(candidates);
        assertTrue(resolution.resolved());
        assertEquals("hmf", resolution.itemClass);
        assertEquals("e", resolution.uidMethod);
    }

    @Test
    public void mediaBoxRowRequiresTheRowShape() {
        List<DexKitInboxFingerprint.MediaBoxCandidate> wrongShape = Arrays.asList(
                new DexKitInboxFingerprint.MediaBoxCandidate("e3q", "e", 1, false),
                new DexKitInboxFingerprint.MediaBoxCandidate("other", "e", 0, true));
        DexKitInboxFingerprint.MediaBoxResolution none =
                DexKitInboxFingerprint.resolveMediaBoxUid(wrongShape);
        assertFalse(none.resolved());
        assertEquals("no_row_shape", none.status);
        assertFalse(DexKitInboxFingerprint.resolveMediaBoxUid(null).resolved());
    }

    @Test
    public void mediaBoxRowStaysUnavailableWhenSeveralRowsQualify() {
        List<DexKitInboxFingerprint.MediaBoxCandidate> candidates = Arrays.asList(
                new DexKitInboxFingerprint.MediaBoxCandidate("hmf", "e", 1, true),
                new DexKitInboxFingerprint.MediaBoxCandidate("twin", "e", 1, true));
        DexKitInboxFingerprint.MediaBoxResolution resolution =
                DexKitInboxFingerprint.resolveMediaBoxUid(candidates);
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_media_box_row", resolution.status);
    }

    @Test
    public void bizBoxRowResolvesUniqueSentinelOwnerAndRejectsAmbiguity() {
        DexKitInboxFingerprint.MediaBoxResolution ok = DexKitInboxFingerprint.resolveBizBoxUid(
                Arrays.asList(new DexKitInboxFingerprint.MediaBoxCandidate("e62", "e", 1, true)));
        assertTrue(ok.resolved());
        assertEquals("e62", ok.itemClass);
        assertEquals("e", ok.uidMethod);

        DexKitInboxFingerprint.MediaBoxResolution wrong = DexKitInboxFingerprint.resolveBizBoxUid(
                Arrays.asList(new DexKitInboxFingerprint.MediaBoxCandidate("e62", "e", 1, false)));
        assertFalse(wrong.resolved());
        assertEquals("no_row_shape", wrong.status);

        DexKitInboxFingerprint.MediaBoxResolution ambiguous = DexKitInboxFingerprint.resolveBizBoxUid(
                Arrays.asList(
                        new DexKitInboxFingerprint.MediaBoxCandidate("e62", "e", 1, true),
                        new DexKitInboxFingerprint.MediaBoxCandidate("h52", "e", 1, true)));
        assertFalse(ambiguous.resolved());
        assertEquals("ambiguous_biz_box_row", ambiguous.status);
    }

    @Test
    public void dpnFieldResolvesBySubtractingUidField() {
        List<DexKitInboxFingerprint.MethodHit> hits = Arrays.asList(
                new DexKitInboxFingerprint.MethodHit("bfq", "toString",
                        Arrays.asList(CONVERSATION + "#b", CONVERSATION + "#c")));
        DexKitInboxFingerprint.Resolution ok =
                DexKitInboxFingerprint.resolveDpnField(hits, "b", Arrays.asList("b", "c", "d"));
        assertTrue(ok.resolved());
        assertEquals("c", ok.field);

        DexKitInboxFingerprint.Resolution ambiguous = DexKitInboxFingerprint.resolveDpnField(
                Arrays.asList(new DexKitInboxFingerprint.MethodHit("bfq", "toString",
                        Arrays.asList(CONVERSATION + "#b", CONVERSATION + "#c", CONVERSATION + "#d"))),
                "b", Arrays.asList("b", "c", "d"));
        assertFalse(ambiguous.resolved());
        assertEquals("ambiguous_dpn_field", ambiguous.status);
    }
}
