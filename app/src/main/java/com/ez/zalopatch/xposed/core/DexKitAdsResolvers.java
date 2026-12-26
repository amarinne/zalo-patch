package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexMatch;
import com.ez.zalopatch.DexMethod;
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
        if (query == null || !query.complete()) {
            status.put(anchor, "query_error");
            return found;
        }
        if (query.matchCount != 1) {
            status.put(anchor, query.matchCount == 0 ? "no_match" : "ambiguous");
            return found;
        }
        DexMethod hit = query.hits.get(0);
        try {
            Class<?> owner = Class.forName(hit.owner(), false, loader);
            if (android.view.View.class.isAssignableFrom(owner)
                    && DexKitStoryAdFingerprint.isLiveBinder(hit, owner)) {
                found.put(DexKitStoryAdFingerprint.ANCHOR_CLASS, hit.owner());
                found.put(anchor, hit.name());
            }
        } catch (Throwable ignored) { }
        status.put(anchor, found.isEmpty() ? "preflight_rejected" : "resolved");
        return found;
    }

    static Map<String, String> resolveVideoAds(DexKitScanTransport.HostIdentity host,
            DexKitVideoAdsFingerprint.Route route,
            Map<String, DexKitBridgeRunner.QueryResult> results, Map<String, String> status) {
        DexKitBridgeRunner.QueryResult query = results.get(route.query());
        boolean complete = query != null && query.complete();
        List<DexKitVideoAdsFingerprint.Candidate> candidates = new ArrayList<>();
        if (complete) for (DexMethod hit : query.hits) {
            if (!route.dedicatedOwner(hit.owner())) continue;
            try {
                List<String> implementations = java.util.Collections.emptyList();
                if (route.implementations()) {
                    DexKitBridgeRunner.ClassQueryResult subclasses = DexKitBridgeRunner.findSubclassesWithField(
                            host.sourceDir(), java.util.Collections.singletonList(
                                    new DexKitBridgeRunner.SubclassSpec(route.query(), hit.owner(), "")))
                            .get(route.query());
                    if (subclasses == null || !subclasses.error.isEmpty()
                            || subclasses.matchCount != subclasses.classNames.size()
                            || subclasses.classNames.isEmpty() || subclasses.classNames.size() > 8) {
                        complete = false;
                        break;
                    }
                    implementations = subclasses.classNames;
                }
                candidates.add(VideoAdsTargets.candidate(host.loader(), hit.owner(), hit.name(),
                        implementations));
            } catch (Throwable throwable) {
                // An uninspectable dedicated candidate makes uniqueness unavailable.
                complete = false;
                break;
            }
        }
        DexMatch<Map<String, String>> view =
                DexKitVideoAdsFingerprint.evaluate(route, candidates, complete);
        status.put(route.anchor("resolution"), view.status());
        return view.resolved() ? new LinkedHashMap<>(view.get()) : new LinkedHashMap<>();
    }

    /** Resolve Adtima's two Boolean gates as one coherent artifact-bound family. */
    static Map<String, String> resolveAdtima(String apkPath,
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, String> anchorStatus) {
        DexKitBridgeRunner.QueryResult offlineQuery = results.get(DexKitAdtimaFingerprint.QUERY_OFFLINE_WINDOW);
        DexMatch<DexMethod> offline = DexMatch.none("query_error");
        if (offlineQuery != null && offlineQuery.complete()) {
            java.util.Set<String> owners = new java.util.LinkedHashSet<>();
            for (DexMethod hit : offlineQuery.hits) {
                if (hit.hasShape(true, "boolean")) owners.add(hit.owner());
            }
            DexKitBridgeRunner.QueryResult evidence = owners.isEmpty()
                    ? new DexKitBridgeRunner.QueryResult(0, "")
                    : DexKitBridgeRunner.scanMethodsInClasses(apkPath, owners,
                            List.of(new DexKitBridgeRunner.MethodSpec(
                                    DexKitAdtimaFingerprint.QUERY_ADTIMA_CALL, null, "boolean", 0)
                                    .staticOnly()
                                    .invokeOwner(DexKitAdtimaFingerprint.ADTIMA_OWNER)
                                    .invoke(DexKitAdtimaFingerprint.CURRENT_TIME_DESCRIPTOR,
                                            DexKitAdtimaFingerprint.LONG_VALUE_DESCRIPTOR)))
                            .get(DexKitAdtimaFingerprint.QUERY_ADTIMA_CALL);
            if (evidence != null && evidence.complete()) {
                offline = DexKitAdtimaFingerprint.resolveOfflineWindow(offlineQuery.hits, evidence.hits);
            }
        }
        anchorStatus.put(DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS, offline.status());
        anchorStatus.put(DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD, offline.status());
        DexMatch<DexMethod> tracking = DexMatch.none("no_offline_window");
        if (offline.resolved()) {
            DexKitBridgeRunner.QueryResult callers = DexKitBridgeRunner.scanMethods(apkPath,
                    List.of(new DexKitBridgeRunner.MethodSpec(
                            DexKitAdtimaFingerprint.QUERY_TRACKING_GATE, null, "boolean", 0)
                            .staticOnly().invoke(DexKitAdtimaFingerprint.descriptor(offline.get()))))
                    .get(DexKitAdtimaFingerprint.QUERY_TRACKING_GATE);
            tracking = callers == null || !callers.complete() ? DexMatch.none("query_error")
                    : DexKitAdtimaFingerprint.resolveTrackingGate(offline.get(), callers.hits);
        }
        anchorStatus.put(DexKitAdtimaFingerprint.TRACKING_GATE_CLASS, tracking.status());
        anchorStatus.put(DexKitAdtimaFingerprint.TRACKING_GATE_METHOD, tracking.status());
        return DexKitAdtimaFingerprint.descriptors(offline, tracking);
    }
}
