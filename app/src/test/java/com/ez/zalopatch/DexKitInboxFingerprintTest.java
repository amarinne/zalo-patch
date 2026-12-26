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
    public void fieldMatchesResolveUniqueField() {
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        counts.put("f", 3);
        counts.put("h", 0);
        DexMatch<String> resolution =
                DexKitInboxFingerprint.resolveFieldMatches(counts);
        assertTrue(resolution.resolved());
        assertEquals("f", resolution.get());
    }

    @Test
    public void fieldMatchesStayUnavailableOnMultipleMatches() {
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        counts.put("f", 10);
        counts.put("h", 1);
        DexMatch<String> resolution =
                DexKitInboxFingerprint.resolveFieldMatches(counts);
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_category_field", resolution.status());
    }

    @Test
    public void fieldMatchesStayUnavailableWithoutEvidence() {
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        counts.put("g", 1);
        counts.put("h", 1);
        DexMatch<String> resolution =
                DexKitInboxFingerprint.resolveFieldMatches(counts);
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_category_field", resolution.status());
    }

    private static DexMethod accessor(String name, String returnType,
                                                               List<String> usedFields) {
        return new DexMethod("row", name, returnType, List.of(), false).withUsedFields(usedFields);
    }

    @Test
    public void uidFieldResolvesThroughRowAccessor() {
        List<DexMethod> hits = Arrays.asList(
                accessor("e", "java.lang.String", Arrays.asList(CONVERSATION + "#b")),
                accessor("e", "java.lang.String", Arrays.asList(CONVERSATION + "#b")),
                accessor("h", "boolean", Arrays.asList(CONVERSATION + "#b")));
        DexMatch<String> resolution =
                DexKitInboxFingerprint.resolveUidField(hits, Arrays.asList("b", "c", "d"));
        assertTrue(resolution.resolved());
        assertEquals("b", resolution.get());
    }

    @Test
    public void uidFieldIgnoresSentinelAccessors() {
        // Box-row siblings return fixed literals and read no Conversation field.
        List<DexMethod> hits = Arrays.asList(
                accessor("e", "java.lang.String", new ArrayList<String>()),
                accessor("e", "java.lang.String", Arrays.asList(CONVERSATION + "#c")),
                accessor("e", "java.lang.String", new ArrayList<String>()));
        DexMatch<String> resolution =
                DexKitInboxFingerprint.resolveUidField(hits, Arrays.asList("b", "c"));
        assertTrue(resolution.resolved());
        assertEquals("c", resolution.get());
    }

    @Test
    public void uidFieldStaysUnavailableOnDisagreeingAccessors() {
        List<DexMethod> hits = Arrays.asList(
                accessor("e", "java.lang.String", Arrays.asList(CONVERSATION + "#b")),
                accessor("e2", "java.lang.String", Arrays.asList(CONVERSATION + "#c")));
        DexMatch<String> resolution =
                DexKitInboxFingerprint.resolveUidField(hits, Arrays.asList("b", "c"));
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_uid_field", resolution.status());
    }

    @Test
    public void uidFieldStaysUnavailableWithoutConversationUse() {
        List<DexMethod> hits = Arrays.asList(
                accessor("e", "java.lang.String", Arrays.asList("h20.d#g")),
                accessor("m", "boolean", Arrays.asList(CONVERSATION + "#b")));
        DexMatch<String> resolution =
                DexKitInboxFingerprint.resolveUidField(hits, Arrays.asList("b", "c"));
        assertFalse(resolution.resolved());
        assertEquals("no_uid_field", resolution.status());
    }

    @Test
    public void mediaBoxRowResolvesTheSentinelAccessorOwner() {
        // 261102901: hmf#e returns -8, hmf holds one Conversation field and a
        // (Conversation) constructor. h52 shares the row skeleton but its sentinel is
        // -20251126, so the query literal already excludes it; the shape is the second,
        // independent proof.
        List<DexKitInboxFingerprint.BoxRow> candidates = Arrays.asList(
                new DexKitInboxFingerprint.BoxRow("hmf", "e", 1, true));
        DexMatch<DexKitInboxFingerprint.BoxRow> resolution =
                DexKitInboxFingerprint.resolveBoxRow(candidates, "media_box");
        assertTrue(resolution.resolved());
        assertEquals("hmf", resolution.get().owner());
        assertEquals("e", resolution.get().method());
    }

    @Test
    public void mediaBoxRowRequiresTheRowShape() {
        List<DexKitInboxFingerprint.BoxRow> wrongShape = Arrays.asList(
                new DexKitInboxFingerprint.BoxRow("e3q", "e", 1, false),
                new DexKitInboxFingerprint.BoxRow("other", "e", 0, true));
        DexMatch<DexKitInboxFingerprint.BoxRow> none =
                DexKitInboxFingerprint.resolveBoxRow(wrongShape, "media_box");
        assertFalse(none.resolved());
        assertEquals("no_row_shape", none.status());
    }

    @Test
    public void mediaBoxRowStaysUnavailableWhenSeveralRowsQualify() {
        List<DexKitInboxFingerprint.BoxRow> candidates = Arrays.asList(
                new DexKitInboxFingerprint.BoxRow("hmf", "e", 1, true),
                new DexKitInboxFingerprint.BoxRow("twin", "e", 1, true));
        DexMatch<DexKitInboxFingerprint.BoxRow> resolution =
                DexKitInboxFingerprint.resolveBoxRow(candidates, "media_box");
        assertFalse(resolution.resolved());
        assertEquals("ambiguous_media_box_row", resolution.status());
    }

    @Test
    public void bizBoxRowResolvesUniqueSentinelOwnerAndRejectsAmbiguity() {
        DexMatch<DexKitInboxFingerprint.BoxRow> ok = DexKitInboxFingerprint.resolveBoxRow(
                Arrays.asList(new DexKitInboxFingerprint.BoxRow("e62", "e", 1, true)), "biz_box");
        assertTrue(ok.resolved());
        assertEquals("e62", ok.get().owner());
        assertEquals("e", ok.get().method());

        DexMatch<DexKitInboxFingerprint.BoxRow> wrong = DexKitInboxFingerprint.resolveBoxRow(
                Arrays.asList(new DexKitInboxFingerprint.BoxRow("e62", "e", 1, false)), "biz_box");
        assertFalse(wrong.resolved());
        assertEquals("no_row_shape", wrong.status());

        DexMatch<DexKitInboxFingerprint.BoxRow> ambiguous = DexKitInboxFingerprint.resolveBoxRow(
                Arrays.asList(
                        new DexKitInboxFingerprint.BoxRow("e62", "e", 1, true),
                        new DexKitInboxFingerprint.BoxRow("h52", "e", 1, true)), "biz_box");
        assertFalse(ambiguous.resolved());
        assertEquals("ambiguous_biz_box_row", ambiguous.status());
    }

    @Test
    public void dpnFieldResolvesBySubtractingUidField() {
        List<DexMethod> hits = Arrays.asList(
                new DexMethod("bfq", "toString", "java.lang.String", List.of(), false)
                        .withUsedFields(Arrays.asList(CONVERSATION + "#b", CONVERSATION + "#c")));
        DexMatch<String> ok =
                DexKitInboxFingerprint.resolveDpnField(hits, "b", Arrays.asList("b", "c", "d"));
        assertTrue(ok.resolved());
        assertEquals("c", ok.get());

        DexMatch<String> ambiguous = DexKitInboxFingerprint.resolveDpnField(
                Arrays.asList(new DexMethod("bfq", "toString", "java.lang.String", List.of(), false)
                        .withUsedFields(Arrays.asList(CONVERSATION + "#b", CONVERSATION + "#c", CONVERSATION + "#d"))),
                "b", Arrays.asList("b", "c", "d"));
        assertFalse(ambiguous.resolved());
        assertEquals("ambiguous_dpn_field", ambiguous.status());
    }
}
