package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.CallRecordingLifecycle;
import com.ez.zalopatch.DexKitCallFingerprint;
import com.ez.zalopatch.DexKitCallPeerFingerprint;
import com.ez.zalopatch.DexKitMeFingerprint;
import com.ez.zalopatch.DexKitMediaFingerprint;
import com.ez.zalopatch.DexKitNotificationFingerprint;
import com.ez.zalopatch.DexKitPasscodeFingerprint;
import com.ez.zalopatch.DexKitRemoteConfigFingerprint;
import com.ez.zalopatch.DexKitTelemetryFingerprint;
import com.ez.zalopatch.DexKitUpdatePopupsFingerprint;
import com.ez.zalopatch.DexKitWebviewFingerprint;
import com.ez.zalopatch.DexMatch;
import com.ez.zalopatch.DexMethod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

final class DexKitSystemResolvers {
    private DexKitSystemResolvers() {
    }

    private static void putStatus(Map<String, String> status, String key, String value) {
        if (status != null) status.put(key, value);
    }

    private static boolean failed(DexKitBridgeRunner.QueryResult query) {
        return query == null || !query.error.isEmpty();
    }

    private static String errorOf(DexKitBridgeRunner.QueryResult query) {
        return query == null ? "query_missing" : query.error;
    }

    private static void put(Map<String, String> resolved, String classAnchor, String methodAnchor,
                            DexMatch<DexMethod> match) {
        if (!match.resolved()) return;
        resolved.put(classAnchor, match.get().owner());
        resolved.put(methodAnchor, match.get().name());
    }

    static Map<String, String> resolveWebview(DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> results, Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult redirect = results.get(DexKitWebviewFingerprint.ANCHOR_REDIRECT);
        DexKitBridgeRunner.QueryResult dispatch = results.get(DexKitWebviewFingerprint.ANCHOR_DISPATCH);
        if (redirect == null || dispatch == null) {
            putStatus(anchorStatus, DexKitWebviewFingerprint.ANCHOR_REDIRECT, "query_missing");
            putStatus(anchorStatus, DexKitWebviewFingerprint.ANCHOR_DISPATCH, "query_missing");
            return resolved;
        }
        if (!redirect.error.isEmpty() || !dispatch.error.isEmpty()) {
            putStatus(anchorStatus, DexKitWebviewFingerprint.ANCHOR_REDIRECT, redirect.error);
            putStatus(anchorStatus, DexKitWebviewFingerprint.ANCHOR_DISPATCH, dispatch.error);
            return resolved;
        }
        Predicate<String> isInterface = name -> isInterface(host.loader(), name);
        DexMatch<String> redirectMatch = DexKitWebviewFingerprint.evaluateRedirect(redirect.hits);
        List<DexMethod> dispatchHits = dispatch.hits;
        String companionField = companionFieldType(host.loader());
        DexMatch<String> companion = DexKitWebviewFingerprint.evaluateCompanionField(
                companionField, dispatchHits, isInterface);
        if (!companion.resolved()) {
            if (!companionField.isEmpty() && !host.sourceDir().isEmpty()) {
                DexKitBridgeRunner.QueryResult globalDispatch = DexKitBridgeRunner.scanMethods(
                        host.sourceDir(), java.util.Collections.singletonList(
                                new DexKitBridgeRunner.MethodSpec(
                                        DexKitWebviewFingerprint.ANCHOR_DISPATCH, null,
                                        DexKitWebviewFingerprint.TYPE_VOID, 6)))
                        .get(DexKitWebviewFingerprint.ANCHOR_DISPATCH);
                if (!failed(globalDispatch)) dispatchHits = globalDispatch.hits;
            }
            putStatus(anchorStatus, "symbols.webview.companion_field", companion.status());
            companion = DexKitWebviewFingerprint.evaluateCompanion(dispatchHits, isInterface);
        }
        putStatus(anchorStatus, DexKitWebviewFingerprint.ANCHOR_REDIRECT, redirectMatch.status());
        putStatus(anchorStatus, DexKitWebviewFingerprint.ANCHOR_COMPANION, companion.status());
        if (!redirectMatch.resolved() || !companion.resolved()) return resolved;
        DexMatch<String> dispatchMatch = DexKitWebviewFingerprint.evaluateDispatch(
                companion.get(), dispatchHits, isInterface);
        putStatus(anchorStatus, DexKitWebviewFingerprint.ANCHOR_DISPATCH, dispatchMatch.status());
        if (!dispatchMatch.resolved()) return resolved;
        resolved.put(DexKitWebviewFingerprint.ANCHOR_REDIRECT, redirectMatch.get());
        resolved.put(DexKitWebviewFingerprint.ANCHOR_COMPANION, companion.get());
        resolved.put(DexKitWebviewFingerprint.ANCHOR_DISPATCH, dispatchMatch.get());
        return resolved;
    }

    /**
     * Resolves the passcode and backup anchors from string-anchored caller linkage. Each
     * family can recover without withholding a healthy sibling; the setter needs the reader.
     */
    static Map<String, String> resolvePasscode(
            Map<String, DexKitBridgeRunner.QueryResult> stringResults, Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult passcode =
                stringResults.get(DexKitPasscodeFingerprint.QUERY_PASSCODE_CALLERS);
        DexKitBridgeRunner.QueryResult backup =
                stringResults.get(DexKitPasscodeFingerprint.QUERY_BACKUP_CALLERS);
        List<DexMethod> passcodeCallers = failed(passcode) ? List.of() : passcode.hits;
        List<DexMethod> backupCallers = failed(backup) ? List.of() : backup.hits;
        DexMatch<DexMethod> reader = DexKitPasscodeFingerprint.evaluateReader(passcodeCallers);
        DexMatch<DexMethod> setter = DexKitPasscodeFingerprint.evaluateSetter(passcodeCallers, reader);
        DexMatch<DexMethod> backupReader = DexKitPasscodeFingerprint.evaluateBackup(backupCallers);
        putStatus(anchorStatus, "symbols.passcode.reader", failed(passcode) ? "query_error" : reader.status());
        putStatus(anchorStatus, "symbols.passcode.setter", setter.status());
        putStatus(anchorStatus, "symbols.backup.reader", failed(backup) ? "query_error" : backupReader.status());
        put(resolved, DexKitPasscodeFingerprint.ANCHOR_READER_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_READER_METHOD, reader);
        put(resolved, DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD, setter);
        put(resolved, DexKitPasscodeFingerprint.ANCHOR_BACKUP_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_BACKUP_METHOD, backupReader);
        return resolved;
    }

    /** Resolves one unique static int reader shared by both exact config-key sites. */
    static Map<String, String> resolveRemoteConfig(
            Map<String, DexKitBridgeRunner.QueryResult> stringResults, Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult story = stringResults == null ? null
                : stringResults.get(DexKitRemoteConfigFingerprint.QUERY_STORY_CALLERS);
        DexKitBridgeRunner.QueryResult community = stringResults == null ? null
                : stringResults.get(DexKitRemoteConfigFingerprint.QUERY_COMMUNITY_CALLERS);
        if (story == null || community == null || !story.complete() || !community.complete()) {
            putStatus(anchorStatus, DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD, "query_error");
            return resolved;
        }
        DexMatch<DexMethod> reader = DexKitRemoteConfigFingerprint.evaluate(story.hits, community.hits);
        putStatus(anchorStatus, DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD, reader.status());
        put(resolved, DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS,
                DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD, reader);
        return resolved;
    }

    /**
     * Resolves the telemetry analytics-DAO accessors through table linkage: each
     * stable Room table's SELECTs must live in exactly one accessor's DAO type,
     * and the four labels must map to four distinct accessors. Family coherence:
     * partial sets resolve nothing.
     */
    static Map<String, String> resolveTelemetry(
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, DexKitBridgeRunner.QueryResult> stringResults,
            Map<String, String> anchorStatus) {
        DexKitBridgeRunner.QueryResult accessors = results.get(DexKitTelemetryFingerprint.QUERY_ACCESSORS);
        if (failed(accessors)) {
            putStatus(anchorStatus, "symbols.telemetry.dao", errorOf(accessors));
            return new LinkedHashMap<>();
        }
        List<DexMethod> hits = new ArrayList<>(accessors.hits);
        hits.removeIf(hit -> hit.paramCount() != 0);
        Map<String, Set<String>> tableUsers = new LinkedHashMap<>();
        boolean tablesOk = true;
        for (String table : DexKitTelemetryFingerprint.labelTables().values()) {
            DexKitBridgeRunner.QueryResult query =
                    stringResults.get(DexKitTelemetryFingerprint.QUERY_TABLE_PREFIX + table);
            if (failed(query)) {
                tablesOk = false;
                putStatus(anchorStatus, "symbols.telemetry.table." + table, errorOf(query));
                continue;
            }
            Set<String> users = new LinkedHashSet<>();
            for (DexMethod hit : query.hits) users.add(DexMethod.normalizeType(hit.owner()));
            tableUsers.put(table, users);
        }
        if (!tablesOk) return new LinkedHashMap<>();
        DexKitTelemetryFingerprint.diagnose(hits, tableUsers).forEach(
                (label, status) -> putStatus(anchorStatus, "symbols.telemetry." + label, status));
        return DexKitTelemetryFingerprint.evaluate(hits, tableUsers);
    }

    static Map<String, String> resolveMe(
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult builders = results.get(DexKitMeFingerprint.QUERY_BUILDERS);
        if (failed(builders)) {
            putStatus(anchorStatus, "symbols.me.builder", errorOf(builders));
            return resolved;
        }
        DexMatch<String> builder = DexKitMeFingerprint.evaluate(builders.hits);
        putStatus(anchorStatus, "symbols.me.builder",
                builder.status() + " (" + builders.hits.size() + " one-param methods)");
        if (builder.resolved()) resolved.put(DexKitMeFingerprint.ANCHOR_BUILDER, builder.get());
        DexKitBridgeRunner.QueryResult predicateQuery =
                results.get(DexKitMeFingerprint.QUERY_FULL_ZINSTANT_PREDICATE);
        if (failed(predicateQuery)) {
            putStatus(anchorStatus, "symbols.me.full_zinstant_predicate", errorOf(predicateQuery));
            return resolved;
        }
        DexMatch<String> predicate =
                DexKitMeFingerprint.evaluateFullZinstantPredicate(predicateQuery.hits);
        putStatus(anchorStatus, "symbols.me.full_zinstant_predicate", predicate.status());
        if (predicate.resolved()) {
            resolved.put(DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE, predicate.get());
        }
        return resolved;
    }

    /**
     * The registered ZRTC callback implementation. Zalo registers a CallCallback
     * subclass that overrides every lifecycle method, so hooking the stable base class
     * installs hooks that never fire (hit_count stayed 0 with 20 installed). The anchor is
     * the class relation: the unique subclass of the stable base that overrides an
     * observed callback. The mapped letter is gone from the APK.
     */
    static Map<String, String> resolveCallCallback(
            DexKitScanTransport.HostIdentity host,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.ClassQueryResult found = DexKitBridgeRunner.findSubclassesWithField(host.sourceDir(),
                List.of(new DexKitBridgeRunner.SubclassSpec("call.callbacks",
                        DexKitCallFingerprint.CALLBACK_BASE, ""))).get("call.callbacks");
        if (found == null || !found.error.isEmpty()) {
            anchorStatus.put("symbols.call_recording.callback", "query_error");
            return resolved;
        }
        List<DexKitCallFingerprint.Candidate> candidates = new ArrayList<>();
        for (String className : found.classNames) {
            try {
                Class<?> type = Class.forName(className, false, host.loader());
                candidates.add(new DexKitCallFingerprint.Candidate(className,
                        observedCallbacksOn(type)));
            } catch (Throwable ignored) {
            }
        }
        DexMatch<String> callback = DexKitCallFingerprint.evaluate(candidates);
        anchorStatus.put("symbols.call_recording.callback",
                callback.status() + " (" + found.classNames.size() + " subclasses)");
        if (callback.resolved()) {
            resolved.put(DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS, callback.get());
        }
        resolved.putAll(resolveCallPeerManager(host, anchorStatus));
        return resolved;
    }

    /**
     * The active-peer manager: the class that invokes {@code PeerJNI.zrtc_peer_is_in_call}
     * and holds a container object whose single {@code long} field is the native peer
     * handle. That handle is the only way the recorder can start, and the native
     * {@code PeerJNI} hooks never dispatch, so this Java state is the load-bearing anchor.
     */
    private static Map<String, String> resolveCallPeerManager(
            DexKitScanTransport.HostIdentity host, Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult invokers = DexKitBridgeRunner.findInvokers(host.sourceDir(),
                List.of(new DexKitBridgeRunner.InvokerSpec("call.peer_predicate",
                        DexKitCallPeerFingerprint.PEER_JNI_CLASS,
                        DexKitCallPeerFingerprint.PEER_PREDICATE_METHOD))).get("call.peer_predicate");
        if (failed(invokers)) {
            anchorStatus.put("symbols.call_recording.peer", "query_error");
            return resolved;
        }
        Set<String> owners = new LinkedHashSet<>();
        for (DexMethod hit : invokers.hits) owners.add(hit.owner());
        List<DexKitCallPeerFingerprint.Candidate> candidates = new ArrayList<>();
        for (String owner : owners) {
            try {
                Class<?> type = Class.forName(owner, false, host.loader());
                String accessor = staticSelfAccessorOf(type);
                String container = singleLongContainerOf(type);
                String handle = container.isEmpty() ? ""
                        : singleLongFieldOf(fieldTypeOf(type, container));
                candidates.add(new DexKitCallPeerFingerprint.Candidate(
                        owner, accessor, container, handle));
            } catch (Throwable ignored) {
            }
        }
        DexMatch<DexKitCallPeerFingerprint.Candidate> peer = DexKitCallPeerFingerprint.evaluate(candidates);
        anchorStatus.put("symbols.call_recording.peer",
                peer.status() + " (" + owners.size() + " predicate invokers)");
        if (peer.resolved()) {
            resolved.put(DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS, peer.get().className());
            resolved.put(DexKitCallPeerFingerprint.ANCHOR_ACCESSOR, peer.get().accessor());
            resolved.put(DexKitCallPeerFingerprint.ANCHOR_CONTAINER, peer.get().containerField());
            resolved.put(DexKitCallPeerFingerprint.ANCHOR_HANDLE, peer.get().handleField());
        }
        return resolved;
    }

    /**
     * The chat big-file expiry state: the enum declaring both expiry states, plus the
     * static classifier that reads them. Both must be unambiguous; rewriting the wrong
     * method would remap an unrelated state machine.
     */
    static Map<String, String> resolveMediaState(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.ClassQueryResult> precomputedEnums,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.ClassQueryResult found = precomputedEnums == null
                ? null : precomputedEnums.get("media.states");
        if (found == null) {
            found = DexKitBridgeRunner.findEnumsUsingStrings(host.sourceDir(),
                    List.of(new DexKitBridgeRunner.EnumSpec("media.states",
                            DexKitMediaFingerprint.STATE_EXPIRED,
                            DexKitMediaFingerprint.STATE_NOT_EXPIRED))).get("media.states");
        }
        if (found == null || !found.error.isEmpty()) {
            anchorStatus.put("symbols.media.state", "query_error");
            return resolved;
        }
        List<DexKitMediaFingerprint.Candidate> candidates = new ArrayList<>();
        for (String className : found.classNames) {
            try {
                Class<?> type = Class.forName(className, false, host.loader());
                if (!type.isEnum()) {
                    continue;
                }
                List<String> states = new ArrayList<>();
                for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                    if (field.isEnumConstant()) {
                        states.add(field.getName());
                    }
                }
                candidates.add(new DexKitMediaFingerprint.Candidate(className, states));
            } catch (Throwable ignored) {
            }
        }
        DexMatch<String> state = DexKitMediaFingerprint.evaluate(candidates);
        anchorStatus.put("symbols.media.state",
                state.status() + " (" + found.classNames.size() + " enum candidates)");
        if (!state.resolved()) return resolved;
        resolved.put(DexKitMediaFingerprint.ANCHOR_STATE_CLASS, state.get());
        DexKitBridgeRunner.QueryResult methods = DexKitBridgeRunner.scanMethods(host.sourceDir(),
                List.of(new DexKitBridgeRunner.MethodSpec("media.classifier", null, state.get(), null)
                        .details(false).staticOnly())).get("media.classifier");
        if (failed(methods)) {
            anchorStatus.put("symbols.media.classifier", "query_error");
            return resolved;
        }
        DexMatch<DexMethod> classifier =
                DexKitMediaFingerprint.evaluateClassifier(methods.hits, state.get());
        anchorStatus.put("symbols.media.classifier",
                classifier.status() + " (" + methods.matchCount + " returning methods)");
        put(resolved, DexKitMediaFingerprint.ANCHOR_CLASSIFIER_CLASS,
                DexKitMediaFingerprint.ANCHOR_CLASSIFIER_METHOD, classifier);
        return resolved;
    }

    private static String staticSelfAccessorOf(Class<?> owner) {
        String found = "";
        for (java.lang.reflect.Method method : owner.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || method.getParameterTypes().length != 0 || method.getReturnType() != owner) continue;
            if (!found.isEmpty()) return "";
            found = method.getName();
        }
        return found;
    }

    private static String singleLongContainerOf(Class<?> owner) {
        String found = "";
        for (java.lang.reflect.Field field : owner.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            Class<?> fieldType = field.getType();
            if (fieldType.isPrimitive() || fieldType.isArray() || singleLongFieldOf(fieldType).isEmpty()) continue;
            if (!found.isEmpty()) return "";
            found = field.getName();
        }
        return found;
    }

    private static Class<?> fieldTypeOf(Class<?> owner, String fieldName) {
        try { return owner.getDeclaredField(fieldName).getType(); } catch (Throwable ignored) { return null; }
    }

    private static String singleLongFieldOf(Class<?> type) {
        if (type == null) return "";
        String found = "";
        for (java.lang.reflect.Field field : type.getDeclaredFields()) {
            if (field.getType() != Long.TYPE) continue;
            if (!found.isEmpty()) return "";
            found = field.getName();
        }
        return found;
    }

    private static List<String> observedCallbacksOn(Class<?> type) {
        List<String> found = new ArrayList<>();
        for (java.lang.reflect.Method method : type.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    && CallRecordingLifecycle.observes(method.getName())) {
                found.add(method.getName());
            }
        }
        return found;
    }

    static Map<String, String> resolveNotifications(ClassLoader loader,
            Map<String, DexKitBridgeRunner.QueryResult> results, Map<String, String> status) {
        Map<String, String> found = new LinkedHashMap<>();
        String anchor = DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS;
        DexKitBridgeRunner.QueryResult query =
                results == null ? null : results.get(DexKitNotificationFingerprint.QUERY_INPUT_HOLDER);
        if (query == null || !query.complete()) {
            putStatus(status, anchor, "query_error");
            return found;
        }
        if (query.matchCount != 1) {
            putStatus(status, anchor, query.matchCount == 0 ? "no_match" : "ambiguous");
            return found;
        }
        DexMethod hit = query.hits.get(0);
        try {
            if (DexKitNotificationFingerprint.isInputHolder(hit, Class.forName(hit.owner(), false, loader))) {
                found.put(anchor, hit.owner());
            }
        } catch (Throwable ignored) {
        }
        putStatus(status, anchor, found.isEmpty() ? "preflight_rejected" : "resolved");
        return found;
    }

    static String companionFieldType(ClassLoader loader) {
        if (loader == null) return "";
        try {
            Class<?> view = Class.forName(DexKitWebviewFingerprint.OWNER_WEB_VIEW, false, loader);
            java.lang.reflect.Field companion = view.getDeclaredField("Companion");
            if (!java.lang.reflect.Modifier.isStatic(companion.getModifiers())) return "";
            Class<?> type = companion.getType();
            return type == null ? "" : type.getName();
        } catch (Throwable ignored) {
            return "";
        }
    }

    static Map<String, String> resolveUpdatePopups(
            Map<String, DexKitBridgeRunner.QueryResult> stringResults,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult review = stringResults.get(DexKitUpdatePopupsFingerprint.QUERY_REVIEW);
        DexKitBridgeRunner.QueryResult push = stringResults.get(DexKitUpdatePopupsFingerprint.QUERY_UPDATE_PUSH);
        DexKitBridgeRunner.QueryResult badge = stringResults.get(DexKitUpdatePopupsFingerprint.QUERY_UPDATE_BADGE);
        if (failed(review) || failed(push) || failed(badge)) {
            putStatus(anchorStatus, "symbols.update_popups.query", "query_error");
            return resolved;
        }
        DexMatch<DexMethod> reviewGate = DexKitUpdatePopupsFingerprint.resolveReviewGate(review.hits);
        DexMatch<DexMethod> updatePush = DexKitUpdatePopupsFingerprint.resolveUpdatePush(push.hits);
        DexMatch<DexMethod> updateBadge = DexKitUpdatePopupsFingerprint.resolveUpdateBadge(badge.hits);
        putStatus(anchorStatus, "symbols.update_popups.review", reviewGate.status());
        putStatus(anchorStatus, "symbols.update_popups.push", updatePush.status());
        putStatus(anchorStatus, "symbols.update_popups.badge", updateBadge.status());
        if (reviewGate.resolved() && updatePush.resolved() && updateBadge.resolved()) {
            put(resolved, DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_CLASS,
                    DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_METHOD, reviewGate);
            put(resolved, DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_MANAGER_CLASS,
                    DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_PUSH_METHOD, updatePush);
            put(resolved, DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_BADGE_CLASS,
                    DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_BADGE_METHOD, updateBadge);
        }
        return resolved;
    }

    private static boolean isInterface(ClassLoader loader, String name) {
        try {
            return loader != null && Class.forName(name, false, loader).isInterface();
        } catch (Throwable ignored) {
            return false;
        }
    }
}
