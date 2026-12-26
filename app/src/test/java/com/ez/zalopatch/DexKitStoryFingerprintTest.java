package com.ez.zalopatch;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public final class DexKitStoryFingerprintTest {
    private static final List<String> SEEN = Arrays.asList("int", "java.lang.String");
    private static final List<String> SUGGESTED = Arrays.asList("int", "int", "java.lang.String");

    private static DexMethod hit(String owner, String method, List<String> parameters,
                                 String returnType, boolean isStatic) {
        return new DexMethod(owner, method, returnType, parameters, isStatic);
    }

    private static DexMethod ordinary() {
        return hit("ap.b", "r", SEEN, "void", false);
    }

    private static DexMethod suggested() {
        return hit("ap.b", "v", SUGGESTED, "void", false);
    }

    @Test public void octoberGoldenRequestsResolveIndependently() {
        List<DexMethod> evidence = Arrays.asList(ordinary(), suggested());
        DexMatch<DexMethod> seen = DexKitStoryFingerprint.evaluate(false, evidence);
        DexMatch<DexMethod> suggested = DexKitStoryFingerprint.evaluate(true, evidence);
        assertEquals("ap.b", seen.get().owner());
        assertEquals("r", seen.get().name());
        assertEquals("ap.b", suggested.get().owner());
        assertEquals("v", suggested.get().name());
    }

    @Test public void aRenameNeedsNoPinnedOwnerOrMethod() {
        DexMatch<DexMethod> found = DexKitStoryFingerprint.evaluate(false,
                Collections.singletonList(hit("rotated.Owner", "send", SEEN, "void", false)));
        assertTrue(found.resolved());
        assertEquals("rotated.Owner", found.get().owner());
    }

    @Test public void aMissingSuggestedRouteDoesNotClaimItResolved() {
        List<DexMethod> hits = Collections.singletonList(ordinary());
        assertTrue(DexKitStoryFingerprint.evaluate(false, hits).resolved());
        assertEquals("no_request", DexKitStoryFingerprint.evaluate(true, hits).status());
    }

    @Test public void exactInstanceShapeIsRequired() {
        List<DexMethod> decoys = Arrays.asList(
                hit("host.Request", "c", SEEN, "boolean", false),
                hit("host.Request", "d", SEEN, "void", true),
                hit("host.Request", "e", SUGGESTED, "void", false),
                hit("", "f", SEEN, "void", false));
        assertEquals("no_request", DexKitStoryFingerprint.evaluate(false, decoys).status());
    }

    @Test public void multipleQualifyingRequestsFailClosed() {
        DexMatch<DexMethod> ambiguous = DexKitStoryFingerprint.evaluate(false,
                Arrays.asList(ordinary(), hit("other.Request", "r", SEEN, "void", false)));
        assertEquals("ambiguous_request", ambiguous.status());
        assertFalse(ambiguous.resolved());
    }

    @Test public void emptyEvidenceStaysUnavailable() {
        assertFalse(DexKitStoryFingerprint.evaluate(false, List.of()).resolved());
    }

    public static class Request {
        public void ordinary(int source, String storyId) { }
        public void suggested(int first, int second, String storyId) { }
        public static void staticRequest(int source, String storyId) { }
        public int returning(int source, String storyId) { return 1; }
        public native void nativeRequest(int source, String storyId);
        private void privateRequest(int source, String storyId) { }
    }
    public static final class Inherited extends Request { }
    public abstract static class AbstractRequest {
        public abstract void ordinary(int source, String storyId);
    }

    @Test public void livePreflightAcceptsOnlyDeclaredPublicInstanceVoidRequests() {
        assertNotNull(DexKitStoryFingerprint.requestMethod(Request.class, "ordinary", false));
        assertNotNull(DexKitStoryFingerprint.requestMethod(Request.class, "suggested", true));
        for (String name : Arrays.asList("staticRequest", "returning", "nativeRequest",
                "privateRequest", "missing", "suggested")) {
            assertNull(name, DexKitStoryFingerprint.requestMethod(Request.class, name, false));
        }
        assertNull(DexKitStoryFingerprint.requestMethod(Inherited.class, "ordinary", false));
        assertNull(DexKitStoryFingerprint.requestMethod(AbstractRequest.class, "ordinary", false));
        assertNull(DexKitStoryFingerprint.requestMethod(null, "ordinary", false));
    }
}
