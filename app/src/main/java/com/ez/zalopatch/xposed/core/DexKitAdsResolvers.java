package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitAdtimaFingerprint;
import com.ez.zalopatch.DexKitStoryAdFingerprint;
import com.ez.zalopatch.DexKitVideoAdsFingerprint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class DexKitAdsResolvers {
    private DexKitAdsResolvers() {
    }

    /** All exact event markers share one method; reflection must agree with its full signature. */
    static Map<String, String> resolveStoryAds(ClassLoader loader,
            Map<String, DexKitBridgeRunner.QueryResult> results, Map<String, String> status) {
        Map<String, String> found = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult query = results.get(DexKitStoryAdFingerprint.QUERY_BIND);
        String anchor = DexKitStoryAdFingerprint.ANCHOR_BIND;
        if (query == null || !query.error.isEmpty() || query.matchCount != query.hits.size()) {
            status.put(anchor, "query_error");
            return found;
        }
        if (query.matchCount != 1) {
            status.put(anchor, query.matchCount == 0 ? "no_match" : "ambiguous");
            return found;
        }
        List<DexKitStoryAdFingerprint.Hit> hits = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : query.hits) {
            boolean live = false;
            try {
                Class<?> owner = Class.forName(raw.className, false, loader);
                java.lang.reflect.Method method = DexKitStoryAdFingerprint.binding(owner, raw.methodName);
                if (android.view.View.class.isAssignableFrom(owner) && method != null) {
                    List<String> parameters = new ArrayList<>();
                    for (Class<?> type : method.getParameterTypes()) parameters.add(type.getName());
                    live = parameters.equals(raw.paramTypeNames)
                            && raw.paramCount == parameters.size();
                }
            } catch (Throwable ignored) { }
            hits.add(new DexKitStoryAdFingerprint.Hit(raw.className, raw.methodName,
                    raw.returnTypeName, raw.paramTypeNames, raw.isStatic, live));
        }
        DexKitStoryAdFingerprint.Hit selected = DexKitStoryAdFingerprint.select(
                query.matchCount, hits, query.error);
        if (selected == null) {
            status.put(anchor, "preflight_rejected");
            return found;
        }
        found.put(DexKitStoryAdFingerprint.ANCHOR_CLASS, selected.owner);
        found.put(anchor, selected.name);
        status.put(anchor, "resolved");
        return found;
    }

    static Map<String, String> resolveVideoAds(DexKitScanTransport.HostIdentity host,
            DexKitVideoAdsFingerprint.Route route,
            Map<String, DexKitBridgeRunner.QueryResult> results, Map<String, String> status) {
        DexKitBridgeRunner.QueryResult query = results.get(route.query());
        boolean complete = query != null && query.error.isEmpty()
                && query.matchCount == query.hits.size();
        List<DexKitVideoAdsFingerprint.Candidate> candidates = new ArrayList<>();
        if (complete) for (DexKitBridgeRunner.RawHit hit : query.hits) {
            if (!route.dedicatedOwner(hit.className)) continue;
            try {
                List<String> implementations = java.util.Collections.emptyList();
                if (route.implementations()) {
                    DexKitBridgeRunner.ClassQueryResult subclasses = DexKitBridgeRunner.findSubclassesWithField(
                            host.sourceDir, java.util.Collections.singletonList(
                                    new DexKitBridgeRunner.SubclassSpec(route.query(), hit.className, "")))
                            .get(route.query());
                    if (subclasses == null || !subclasses.error.isEmpty()
                            || subclasses.matchCount != subclasses.classNames.size()
                            || subclasses.classNames.isEmpty() || subclasses.classNames.size() > 8) {
                        complete = false;
                        break;
                    }
                    implementations = subclasses.classNames;
                }
                candidates.add(VideoAdsTargets.candidate(host.loader, hit.className, hit.methodName,
                        implementations));
            } catch (Throwable throwable) {
                // An uninspectable dedicated candidate makes uniqueness unavailable.
                complete = false;
                break;
            }
        }
        DexKitVideoAdsFingerprint.Resolution resolution =
                DexKitVideoAdsFingerprint.evaluate(route, candidates, complete);
        status.put(route.anchor("resolution"), resolution.status);
        return new LinkedHashMap<>(resolution.descriptors);
    }

    /** Resolve Adtima's two Boolean gates as one coherent artifact-bound family. */
    static Map<String, String> resolveAdtima(String apkPath,
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, String> anchorStatus) {
        DexKitBridgeRunner.QueryResult offlineQuery = results == null ? null
                : results.get(DexKitAdtimaFingerprint.QUERY_OFFLINE_WINDOW);
        DexKitBridgeRunner.QueryResult adtimaQuery = results == null ? null
                : results.get(DexKitAdtimaFingerprint.QUERY_ADTIMA_CALL);
        DexKitBridgeRunner.QueryResult currentTimeQuery = results == null ? null
                : results.get(DexKitAdtimaFingerprint.QUERY_CURRENT_TIME);
        DexKitBridgeRunner.QueryResult longValueQuery = results == null ? null
                : results.get(DexKitAdtimaFingerprint.QUERY_LONG_VALUE);
        if (completeAdtimaQuery(offlineQuery)
                && adtimaQuery == null && currentTimeQuery == null && longValueQuery == null) {
            java.util.Set<String> candidateOwners = new java.util.LinkedHashSet<>();
            for (DexKitBridgeRunner.RawHit hit : offlineQuery.hits) {
                if (hit != null && hit.isStatic && "boolean".equals(hit.returnTypeName)
                        && hit.paramCount == 0 && !hit.className.isEmpty()) {
                    candidateOwners.add(hit.className);
                }
            }
            DexKitBridgeRunner.QueryResult combined = candidateOwners.isEmpty()
                    ? new DexKitBridgeRunner.QueryResult(0, "")
                    : DexKitBridgeRunner.scanMethodsInClasses(apkPath, candidateOwners,
                            java.util.Collections.singletonList(new DexKitBridgeRunner.MethodSpec(
                                    DexKitAdtimaFingerprint.QUERY_ADTIMA_CALL, null, "boolean", 0)
                                    .staticOnly()
                                    .invokeOwner(DexKitAdtimaFingerprint.ADTIMA_OWNER)
                                    .invoke(DexKitAdtimaFingerprint.CURRENT_TIME_DESCRIPTOR,
                                            DexKitAdtimaFingerprint.LONG_VALUE_DESCRIPTOR)))
                            .get(DexKitAdtimaFingerprint.QUERY_ADTIMA_CALL);
            adtimaQuery = combined;
            currentTimeQuery = combined;
            longValueQuery = combined;
        }
        boolean offlineComplete = completeAdtimaQuery(offlineQuery)
                && completeAdtimaQuery(adtimaQuery)
                && completeAdtimaQuery(currentTimeQuery)
                && completeAdtimaQuery(longValueQuery);
        DexKitAdtimaFingerprint.AnchorResolution offline =
                DexKitAdtimaFingerprint.resolveOfflineWindow(
                        adtimaHits(offlineQuery), adtimaHits(adtimaQuery),
                        adtimaHits(currentTimeQuery), adtimaHits(longValueQuery), offlineComplete);
        if (anchorStatus != null) {
            anchorStatus.put(DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS, offline.status);
            anchorStatus.put(DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD, offline.status);
        }
        if (!offline.resolved()) {
            if (anchorStatus != null) {
                anchorStatus.put(DexKitAdtimaFingerprint.TRACKING_GATE_CLASS,
                        "no_offline_window");
                anchorStatus.put(DexKitAdtimaFingerprint.TRACKING_GATE_METHOD,
                        "no_offline_window");
            }
            return new LinkedHashMap<>();
        }

        DexKitBridgeRunner.QueryResult trackingQuery;
        try {
            DexKitBridgeRunner.MethodSpec trackingSpec = new DexKitBridgeRunner.MethodSpec(
                    DexKitAdtimaFingerprint.QUERY_TRACKING_GATE, null, "boolean", 0)
                    .staticOnly().invoke(offline.method.descriptor());
            trackingQuery = DexKitBridgeRunner.scanMethods(apkPath,
                    java.util.Collections.singletonList(trackingSpec))
                    .get(DexKitAdtimaFingerprint.QUERY_TRACKING_GATE);
        } catch (Throwable throwable) {
            trackingQuery = new DexKitBridgeRunner.QueryResult(0,
                    throwable.getClass().getSimpleName());
        }
        boolean trackingComplete = completeAdtimaQuery(trackingQuery);
        DexKitAdtimaFingerprint.AnchorResolution tracking =
                DexKitAdtimaFingerprint.resolveTrackingGate(offline.method,
                        adtimaHits(trackingQuery), trackingComplete);
        if (anchorStatus != null) {
            anchorStatus.put(DexKitAdtimaFingerprint.TRACKING_GATE_CLASS, tracking.status);
            anchorStatus.put(DexKitAdtimaFingerprint.TRACKING_GATE_METHOD, tracking.status);
        }
        return DexKitAdtimaFingerprint.descriptors(offline, tracking);
    }

    private static boolean completeAdtimaQuery(DexKitBridgeRunner.QueryResult result) {
        return result != null && result.error.isEmpty()
                && result.matchCount == result.hits.size();
    }

    private static List<DexKitAdtimaFingerprint.MethodHit> adtimaHits(
            DexKitBridgeRunner.QueryResult result) {
        List<DexKitAdtimaFingerprint.MethodHit> hits = new ArrayList<>();
        if (result == null) return hits;
        for (DexKitBridgeRunner.RawHit raw : result.hits) {
            hits.add(new DexKitAdtimaFingerprint.MethodHit(raw.className, raw.methodName,
                    raw.returnTypeName, raw.paramTypeNames, raw.isStatic));
        }
        return hits;
    }
}
