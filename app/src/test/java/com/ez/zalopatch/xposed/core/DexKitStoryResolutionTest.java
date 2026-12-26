package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexMethod;
import com.ez.zalopatch.DexKitStoryFingerprint;
import com.ez.zalopatch.DexKitFamilyRetry;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

public final class DexKitStoryResolutionTest {
    private static DexMethod request(boolean suggested) {
        return new DexMethod("ap.b", suggested ? "v" : "r", "void",
                DexKitStoryFingerprint.parameterNames(suggested), false);
    }

    private static Map<String, DexKitBridgeRunner.QueryResult> results(
            DexKitBridgeRunner.QueryResult seen, DexKitBridgeRunner.QueryResult suggested) {
        Map<String, DexKitBridgeRunner.QueryResult> results = new LinkedHashMap<>();
        results.put(DexKitStoryFingerprint.QUERY_SEEN, seen);
        results.put(DexKitStoryFingerprint.QUERY_SUGGESTED, suggested);
        return results;
    }

    private static DexKitBridgeRunner.QueryResult query(boolean suggested) {
        DexKitBridgeRunner.QueryResult query = new DexKitBridgeRunner.QueryResult(1, "");
        query.hits.add(request(suggested));
        return query;
    }

    @Test public void coldDiscoverySchedulesBothQualifiedStoryRequests() {
        assertTrue(DexKitFamilyRetry.pending(null).contains("stories"));
        for (boolean suggested : new boolean[]{false, true}) {
            DexKitBridgeRunner.MethodSpec spec = DexKitFamilyResolver.storySpec(suggested);
            assertEquals(suggested ? DexKitStoryFingerprint.QUERY_SUGGESTED
                    : DexKitStoryFingerprint.QUERY_SEEN, spec.id);
            assertEquals("void", spec.returnType);
            assertEquals(DexKitStoryFingerprint.parameterNames(suggested), spec.paramTypes);
            assertEquals(Integer.valueOf(suggested ? 1356 : 1343), spec.usingNumber);
            // The "storyId" literal moved to the caller on 261102901, so the command number and
            // the serializer's stable library calls are the query evidence.
            assertTrue(spec.exactStrings.isEmpty());
            assertEquals(2, spec.invokeDescriptors.size());
        }
    }

    @Test public void bothRequestsResolveIndependently() {
        Map<String, String> diagnostics = new LinkedHashMap<>();
        Map<String, String> found = DexKitMessagingResolvers.resolveStoryRequests(
                results(query(false), query(true)), diagnostics);
        assertEquals(4, found.size());
        assertEquals("ap.b", found.get(DexKitStoryFingerprint.ANCHOR_SEEN_CLASS));
        assertEquals("r", found.get(DexKitStoryFingerprint.ANCHOR_SEEN_METHOD));
        assertEquals("v", found.get(DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD));
        assertEquals("resolved", diagnostics.get(DexKitStoryFingerprint.ANCHOR_SEEN_METHOD));
    }

    @Test public void suggestedQueryFailureKeepsOrdinaryRouteAndReportsTheError() {
        Map<String, String> diagnostics = new LinkedHashMap<>();
        Map<String, String> found = DexKitMessagingResolvers.resolveStoryRequests(results(query(false),
                new DexKitBridgeRunner.QueryResult(0, "query failed")), diagnostics);
        assertEquals(2, found.size());
        assertEquals("r", found.get(DexKitStoryFingerprint.ANCHOR_SEEN_METHOD));
        assertFalse(found.containsKey(DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS));
        assertEquals("query_error", diagnostics.get(DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD));
    }

    @Test public void duplicateQualifyingRequestsLeaveOnlyTheOtherRoute() {
        DexKitBridgeRunner.QueryResult ambiguous = new DexKitBridgeRunner.QueryResult(2, "");
        ambiguous.hits.add(request(false));
        ambiguous.hits.add(request(false));
        Map<String, String> diagnostics = new LinkedHashMap<>();
        Map<String, String> found = DexKitMessagingResolvers.resolveStoryRequests(
                results(ambiguous, query(true)), diagnostics);
        assertEquals(2, found.size());
        assertFalse(found.containsKey(DexKitStoryFingerprint.ANCHOR_SEEN_CLASS));
        assertEquals("ambiguous_request", diagnostics.get(DexKitStoryFingerprint.ANCHOR_SEEN_METHOD));
    }

    @Test public void truncatedQueryCannotEstablishUniqueness() {
        DexKitBridgeRunner.QueryResult truncated = new DexKitBridgeRunner.QueryResult(2, "");
        truncated.hits.add(request(false));
        Map<String, String> diagnostics = new LinkedHashMap<>();
        assertTrue(DexKitMessagingResolvers.resolveStoryRequests(results(truncated, null), diagnostics).isEmpty());
        assertEquals("query_error", diagnostics.get(DexKitStoryFingerprint.ANCHOR_SEEN_METHOD));
    }
}
