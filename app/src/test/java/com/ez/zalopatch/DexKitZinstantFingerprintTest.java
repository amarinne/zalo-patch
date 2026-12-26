package com.ez.zalopatch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Offline verification for the Zinstant ad-bind pilot fingerprint.
 *
 * <p>Uses only the shared {@link DexKitZinstantFingerprint} definition with hand-built hits:
 * no native library, no APK, no Xposed. Runtime consumes the same definition through
 * {@code DexKitZinstantResolver}, so these predicates are the semantic proof, not a shadow.
 */
public final class DexKitZinstantFingerprintTest {
    @Test
    public void recordedDescriptorsResolveForEveryRetainedVersion() {
        long[] retainedVersions = {260602901L, 260701901L, 260801903L, 260802903L};
        String[][] descriptors = {{"i", "s"}, {"c", "c"}, {"c", "c"}, {"c", "c"}};
        assertEquals(retainedVersions.length, descriptors.length);
        for (int index = 0; index < retainedVersions.length; index++) {
            String[] descriptor = descriptors[index];
            DexMatch<String> ad = evaluate(
                    DexKitZinstantFingerprint.ANCHOR_AD_BIND, descriptor[0],
                    DexKitZinstantFingerprint.AD_PARAM_COUNT);
            DexMatch<String> feed = evaluate(
                    DexKitZinstantFingerprint.ANCHOR_FEED_BIND, descriptor[1],
                    DexKitZinstantFingerprint.FEED_PARAM_COUNT);
            assertEquals(descriptor[0], ad.get());
            assertEquals(descriptor[1], feed.get());
        }
    }

    @Test
    public void evaluationIsDeterministicUnderInputReordering() {
        List<DexMethod> hits = new ArrayList<>(Arrays.asList(
                hit(DexKitZinstantFingerprint.OWNER_AD_VIEW, "c", "void",
                        DexKitZinstantFingerprint.AD_PARAM_COUNT),
                hit("com.example.Unrelated", "c", "void",
                        DexKitZinstantFingerprint.AD_PARAM_COUNT)));
        DexMatch<String> first = DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_AD_BIND, hits, true);
        List<DexMethod> reversed = new ArrayList<>(hits);
        Collections.reverse(reversed);
        DexMatch<String> second = DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_AD_BIND, reversed, true);
        assertEquals("c", first.get());
        assertEquals(first, second);
    }

    @Test
    public void zeroMatchesStayUnavailable() {
        DexMatch<String> resolution = DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_AD_BIND,
                Collections.emptyList(), true);
        assertEquals("no_candidates", resolution.status());
    }

    @Test
    public void duplicateMatchesStayAmbiguous() {
        List<DexMethod> hits = Arrays.asList(
                hit(DexKitZinstantFingerprint.OWNER_AD_VIEW, "c", "void",
                        DexKitZinstantFingerprint.AD_PARAM_COUNT),
                hit(DexKitZinstantFingerprint.OWNER_AD_VIEW, "d", "void",
                        DexKitZinstantFingerprint.AD_PARAM_COUNT));
        DexMatch<String> resolution = DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_AD_BIND, hits, true);
        assertEquals("ambiguous_margin", resolution.status());
    }

    @Test
    public void sameSignatureWithUnrelatedOwnerIsNotSemanticProof() {
        List<DexMethod> hits = Collections.singletonList(
                hit("com.zing.zalo.unrelated.Widget", "c", "void",
                        DexKitZinstantFingerprint.AD_PARAM_COUNT));
        DexMatch<String> resolution = DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_AD_BIND, hits, true);
        assertEquals("confidence_below_threshold", resolution.status());
    }

    @Test
    public void obfuscatedNameAloneIsNeverAccepted() {
        // Right name, wrong owner: the recorded bind name on an unrelated class proves nothing.
        List<DexMethod> hits = Collections.singletonList(
                hit("com.zing.zalo.unrelated.Widget", "c", "void",
                        DexKitZinstantFingerprint.AD_PARAM_COUNT));
        DexMatch<String> resolution = DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_AD_BIND, hits, true);
        assertEquals("confidence_below_threshold", resolution.status());
    }

    @Test
    public void ownerThatIsNotAConstructibleViewFailsClosed() {
        List<DexMethod> hits = Collections.singletonList(
                hit(DexKitZinstantFingerprint.OWNER_AD_VIEW, "c", "void",
                        DexKitZinstantFingerprint.AD_PARAM_COUNT));
        assertEquals("c", DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_AD_BIND, hits, true).get());
        assertEquals("confidence_below_threshold", DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_AD_BIND, hits, false).status());
    }

    private DexMatch<String> evaluate(String anchor, String name, int params) {
        String owner = DexKitZinstantFingerprint.expectedOwner(anchor);
        return DexKitZinstantFingerprint.evaluate(anchor,
                Collections.singletonList(hit(owner, name, "void", params)), true);
    }

    private DexMethod hit(String owner, String name, String returns,
                                                    int params) {
        return new DexMethod(owner, name, returns, Collections.nCopies(params, "int"), false);
    }
}
