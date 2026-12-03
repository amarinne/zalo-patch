package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.CallRecordingLifecycle;
import com.ez.zalopatch.DexKitCallFingerprint;
import com.ez.zalopatch.DexKitCallPeerFingerprint;
import com.ez.zalopatch.DexKitMeFingerprint;
import com.ez.zalopatch.DexKitMediaFingerprint;
import com.ez.zalopatch.DexKitPasscodeFingerprint;
import com.ez.zalopatch.DexKitRemoteConfigFingerprint;
import com.ez.zalopatch.DexKitTelemetryFingerprint;
import com.ez.zalopatch.DexKitWebviewFingerprint;
import com.ez.zalopatch.FingerprintResolver;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class DexKitSystemResolvers {
    private DexKitSystemResolvers() {
    }

    static Map<String, String> resolveWebview(DexKitScanTransport.HostIdentity host,
            String codeDigest, Map<String, DexKitBridgeRunner.QueryResult> results,
            boolean retained, Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult redirect =
                results.get(DexKitWebviewFingerprint.ANCHOR_REDIRECT);
        DexKitBridgeRunner.QueryResult dispatch =
                results.get(DexKitWebviewFingerprint.ANCHOR_DISPATCH);
        if (redirect == null || dispatch == null) {
            if (anchorStatus != null) {
                anchorStatus.put(DexKitWebviewFingerprint.ANCHOR_REDIRECT, "query_missing");
                anchorStatus.put(DexKitWebviewFingerprint.ANCHOR_DISPATCH, "query_missing");
            }
            return resolved;
        }
        if (!redirect.error.isEmpty() || !dispatch.error.isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put(DexKitWebviewFingerprint.ANCHOR_REDIRECT, redirect.error);
                anchorStatus.put(DexKitWebviewFingerprint.ANCHOR_DISPATCH, dispatch.error);
            }
            return resolved;
        }
        FingerprintResolver.Resolution redirectResolution =
                DexKitWebviewFingerprint.evaluateRedirect(
                        webviewHits(host.loader, redirect), codeDigest, codeDigest, retained);
        List<DexKitWebviewFingerprint.MethodHit> dispatchHits =
                webviewHits(host.loader, dispatch);
        // Stable-surface trace: the view's static Companion field names the dispatch owner
        // per release, so the global dispatch-shape scan cannot be defeated by volume.
        FingerprintResolver.Resolution companionResolution =
                DexKitWebviewFingerprint.evaluateCompanionField(
                        companionFieldType(host.loader), dispatchHits,
                        codeDigest, codeDigest, retained);
        if (!"resolved".equals(companionResolution.status)) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.webview.companion_field",
                        companionResolution.status);
            }
            companionResolution = DexKitWebviewFingerprint.evaluateCompanion(
                    dispatchHits, codeDigest, codeDigest, retained);
        }
        if (!"resolved".equals(redirectResolution.status)
                || !"resolved".equals(companionResolution.status)) {
            if (anchorStatus != null) {
                anchorStatus.put(DexKitWebviewFingerprint.ANCHOR_REDIRECT,
                        redirectResolution.status);
                anchorStatus.put(DexKitWebviewFingerprint.ANCHOR_COMPANION,
                        companionResolution.status);
            }
            return resolved;
        }
        FingerprintResolver.Resolution dispatchResolution =
                DexKitWebviewFingerprint.evaluateDispatch(companionResolution.symbol,
                        webviewHits(host.loader, dispatch), codeDigest, codeDigest, retained);
        if (anchorStatus != null) {
            anchorStatus.put(DexKitWebviewFingerprint.ANCHOR_REDIRECT, redirectResolution.status);
            anchorStatus.put(DexKitWebviewFingerprint.ANCHOR_COMPANION,
                    companionResolution.status);
            anchorStatus.put(DexKitWebviewFingerprint.ANCHOR_DISPATCH,
                    dispatchResolution.status);
        }
        if (!"resolved".equals(dispatchResolution.status)) {
            return resolved;
        }
        resolved.put(DexKitWebviewFingerprint.ANCHOR_REDIRECT, redirectResolution.symbol);
        resolved.put(DexKitWebviewFingerprint.ANCHOR_COMPANION, companionResolution.symbol);
        resolved.put(DexKitWebviewFingerprint.ANCHOR_DISPATCH, dispatchResolution.symbol);
        return resolved;
    }

    /**
     * Resolves the passcode and backup anchors from string-anchored caller linkage.
     * Family coherence: reader, setter, and backup resolve together per their pairing
     * rules; a partial set resolves nothing.
     */
    static Map<String, String> resolvePasscode(String codeDigest,
            Map<String, DexKitBridgeRunner.QueryResult> stringResults, boolean retained,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult passcode =
                stringResults.get(DexKitPasscodeFingerprint.QUERY_PASSCODE_CALLERS);
        DexKitBridgeRunner.QueryResult backup =
                stringResults.get(DexKitPasscodeFingerprint.QUERY_BACKUP_CALLERS);
        boolean passcodeError = passcode == null || !passcode.error.isEmpty();
        boolean backupError = backup == null || !backup.error.isEmpty();
        if (passcodeError) passcode = new DexKitBridgeRunner.QueryResult(0, "query_error");
        if (backupError) backup = new DexKitBridgeRunner.QueryResult(0, "query_error");
        FingerprintResolver.Resolution reader =
                DexKitPasscodeFingerprint.evaluateReader(
                        callerHits(passcode), codeDigest, codeDigest, retained);
        FingerprintResolver.Resolution setter =
                DexKitPasscodeFingerprint.evaluateSetter(
                        callerHits(passcode),
                        "resolved".equals(reader.status) ? reader.symbol : "",
                        codeDigest, codeDigest, retained);
        FingerprintResolver.Resolution backupMethod =
                DexKitPasscodeFingerprint.evaluateBackup(
                        callerHits(backup), codeDigest, codeDigest, retained);
        if (anchorStatus != null) {
            anchorStatus.put("symbols.passcode.reader", passcodeError ? "query_error" : reader.status);
            anchorStatus.put("symbols.passcode.setter", setter.status);
            anchorStatus.put("symbols.backup.reader", backupError ? "query_error" : backupMethod.status);
        }
        // Each family can recover without withholding a healthy sibling.
        String[] readerParts = DexKitPasscodeFingerprint.splitIdentity(reader.symbol);
        String[] setterParts = DexKitPasscodeFingerprint.splitIdentity(setter.symbol);
        String[] backupParts = DexKitPasscodeFingerprint.splitIdentity(backupMethod.symbol);
        if (!passcodeError && "resolved".equals(reader.status)
                && !readerParts[0].isEmpty() && !readerParts[1].isEmpty()) {
            resolved.put(DexKitPasscodeFingerprint.ANCHOR_READER_CLASS, readerParts[0]);
            resolved.put(DexKitPasscodeFingerprint.ANCHOR_READER_METHOD, readerParts[1]);
            if ("resolved".equals(setter.status) && !setterParts[0].isEmpty()
                    && !setterParts[1].isEmpty()) {
                resolved.put(DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS, setterParts[0]);
                resolved.put(DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD, setterParts[1]);
            }
        }
        if (!backupError && "resolved".equals(backupMethod.status)
                && !backupParts[0].isEmpty() && !backupParts[1].isEmpty()) {
            resolved.put(DexKitPasscodeFingerprint.ANCHOR_BACKUP_CLASS, backupParts[0]);
            resolved.put(DexKitPasscodeFingerprint.ANCHOR_BACKUP_METHOD, backupParts[1]);
        }
        return resolved;
    }

    /** Resolves one unique static int reader shared by both exact config-key sites. */
    static Map<String, String> resolveRemoteConfig(
            Map<String, DexKitBridgeRunner.QueryResult> stringResults,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult story = stringResults == null ? null
                : stringResults.get(DexKitRemoteConfigFingerprint.QUERY_STORY_CALLERS);
        DexKitBridgeRunner.QueryResult community = stringResults == null ? null
                : stringResults.get(DexKitRemoteConfigFingerprint.QUERY_COMMUNITY_CALLERS);
        boolean queryError = story == null || community == null
                || !story.error.isEmpty() || !community.error.isEmpty()
                || story.matchCount != story.hits.size()
                || community.matchCount != community.hits.size();
        if (queryError) {
            if (anchorStatus != null) {
                anchorStatus.put(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD,
                        "query_error");
            }
            return resolved;
        }
        DexKitRemoteConfigFingerprint.Resolution reader =
                DexKitRemoteConfigFingerprint.evaluate(remoteConfigCallerHits(story),
                        remoteConfigCallerHits(community));
        if (anchorStatus != null) {
            anchorStatus.put(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD,
                    reader.status);
        }
        if (!"resolved".equals(reader.status)) {
            return resolved;
        }
        String[] parts = DexKitRemoteConfigFingerprint.splitIdentity(reader.symbol);
        if (parts[0].isEmpty() || parts[1].isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD,
                        "malformed_identity");
            }
            return resolved;
        }
        resolved.put(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, parts[0]);
        resolved.put(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD, parts[1]);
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
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult accessors =
                results.get(DexKitTelemetryFingerprint.QUERY_ACCESSORS);
        if (accessors == null || !accessors.error.isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.telemetry.dao",
                        accessors == null ? "query_missing" : accessors.error);
            }
            return resolved;
        }
        List<DexKitTelemetryFingerprint.AccessorHit> hits = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : accessors.hits) {
            if (raw.paramCount != 0) {
                continue;
            }
            hits.add(new DexKitTelemetryFingerprint.AccessorHit(
                    raw.className, raw.methodName, raw.returnTypeName));
        }
        Map<String, Set<String>> tableUsers = new LinkedHashMap<>();
        boolean tablesOk = true;
        for (Map.Entry<String, String> labelTable
                : DexKitTelemetryFingerprint.labelTables().entrySet()) {
            DexKitBridgeRunner.QueryResult table =
                    stringResults.get(DexKitTelemetryFingerprint.QUERY_TABLE_PREFIX
                            + labelTable.getValue());
            if (table == null || !table.error.isEmpty()) {
                tablesOk = false;
                if (anchorStatus != null) {
                    anchorStatus.put("symbols.telemetry.table." + labelTable.getValue(),
                            table == null ? "query_missing" : table.error);
                }
                continue;
            }
            Set<String> users = new java.util.LinkedHashSet<>();
            for (DexKitBridgeRunner.RawHit raw : table.hits) {
                users.add(DexKitTelemetryFingerprint.normalize(raw.className));
            }
            tableUsers.put(labelTable.getValue(), users);
        }
        if (!tablesOk) {
            return resolved;
        }
        Map<String, String> diagnosis =
                DexKitTelemetryFingerprint.diagnose(hits, tableUsers);
        if (anchorStatus != null) {
            for (Map.Entry<String, String> labelTable
                    : DexKitTelemetryFingerprint.labelTables().entrySet()) {
                anchorStatus.put("symbols.telemetry." + labelTable.getKey(),
                        diagnosis.get(labelTable.getKey()));
            }
        }
        return DexKitTelemetryFingerprint.evaluate(hits, tableUsers);
    }

    static Map<String, String> resolveMe(
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.QueryResult builders = results.get(DexKitMeFingerprint.QUERY_BUILDERS);
        if (builders == null || !builders.error.isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.me.builder",
                        builders == null ? "query_missing" : builders.error);
            }
            return resolved;
        }
        List<DexKitMeFingerprint.MethodHit> hits = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : builders.hits) {
            hits.add(new DexKitMeFingerprint.MethodHit(
                    raw.className, raw.methodName, raw.returnTypeName, raw.paramCount));
        }
        DexKitMeFingerprint.Resolution resolution = DexKitMeFingerprint.evaluate(hits);
        if (anchorStatus != null) {
            anchorStatus.put("symbols.me.builder", resolution.status
                    + " (" + hits.size() + " one-param methods)");
        }
        if (resolution.resolved()) {
            resolved.put(DexKitMeFingerprint.ANCHOR_BUILDER, resolution.symbol);
        }
        DexKitBridgeRunner.QueryResult predicateQuery =
                results.get(DexKitMeFingerprint.QUERY_FULL_ZINSTANT_PREDICATE);
        if (predicateQuery == null || !predicateQuery.error.isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.me.full_zinstant_predicate",
                        predicateQuery == null ? "query_missing" : predicateQuery.error);
            }
            return resolved;
        }
        List<DexKitMeFingerprint.MethodHit> predicateHits = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : predicateQuery.hits) {
            predicateHits.add(new DexKitMeFingerprint.MethodHit(
                    raw.className, raw.methodName, raw.returnTypeName, raw.paramCount));
        }
        DexKitMeFingerprint.Resolution predicate =
                DexKitMeFingerprint.evaluateFullZinstantPredicate(predicateHits);
        if (anchorStatus != null) {
            anchorStatus.put("symbols.me.full_zinstant_predicate", predicate.status);
        }
        if (predicate.resolved()) {
            resolved.put(DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE, predicate.symbol);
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
        List<DexKitBridgeRunner.SubclassSpec> specs = new ArrayList<>();
        specs.add(new DexKitBridgeRunner.SubclassSpec("call.callbacks",
                DexKitCallFingerprint.CALLBACK_BASE, ""));
        Map<String, DexKitBridgeRunner.ClassQueryResult> results;
        try {
            results = DexKitBridgeRunner.findSubclassesWithField(host.sourceDir, specs);
        } catch (Throwable throwable) {
            anchorStatus.put("symbols.call_recording.callback", "query_error");
            return resolved;
        }
        DexKitBridgeRunner.ClassQueryResult found = results.get("call.callbacks");
        if (found == null || !found.error.isEmpty()) {
            anchorStatus.put("symbols.call_recording.callback", "query_error");
            return resolved;
        }
        List<DexKitCallFingerprint.Candidate> candidates = new ArrayList<>();
        for (String className : found.classNames) {
            try {
                Class<?> type = Class.forName(className, false, host.loader);
                candidates.add(new DexKitCallFingerprint.Candidate(className,
                        observedCallbacksOn(type)));
            } catch (Throwable ignored) {
            }
        }
        DexKitCallFingerprint.Resolution resolution =
                DexKitCallFingerprint.evaluate(candidates);
        anchorStatus.put("symbols.call_recording.callback",
                resolution.status + " (" + found.classNames.size() + " subclasses)");
        if (resolution.resolved()) {
            resolved.put(DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS, resolution.className);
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
        List<DexKitBridgeRunner.InvokerSpec> specs = new ArrayList<>();
        specs.add(new DexKitBridgeRunner.InvokerSpec("call.peer_predicate",
                DexKitCallPeerFingerprint.PEER_JNI_CLASS,
                DexKitCallPeerFingerprint.PEER_PREDICATE_METHOD));
        Map<String, DexKitBridgeRunner.QueryResult> results;
        try {
            results = DexKitBridgeRunner.findInvokers(host.sourceDir, specs);
        } catch (Throwable throwable) {
            anchorStatus.put("symbols.call_recording.peer", "query_error");
            return resolved;
        }
        DexKitBridgeRunner.QueryResult invokers = results.get("call.peer_predicate");
        if (invokers == null || !invokers.error.isEmpty()) {
            anchorStatus.put("symbols.call_recording.peer", "query_error");
            return resolved;
        }
        java.util.Set<String> owners = new java.util.LinkedHashSet<>();
        for (DexKitBridgeRunner.RawHit hit : invokers.hits) {
            if (hit != null && !hit.className.isEmpty()) {
                owners.add(hit.className);
            }
        }
        List<DexKitCallPeerFingerprint.Candidate> candidates = new ArrayList<>();
        for (String owner : owners) {
            try {
                Class<?> type = Class.forName(owner, false, host.loader);
                String accessor = staticSelfAccessorOf(type);
                String container = singleLongContainerOf(type);
                String handle = container.isEmpty() ? ""
                        : singleLongFieldOf(fieldTypeOf(type, container));
                candidates.add(new DexKitCallPeerFingerprint.Candidate(
                        owner, accessor, container, handle));
            } catch (Throwable ignored) {
            }
        }
        DexKitCallPeerFingerprint.Resolution resolution =
                DexKitCallPeerFingerprint.evaluate(candidates);
        anchorStatus.put("symbols.call_recording.peer",
                resolution.status + " (" + owners.size() + " predicate invokers)");
        if (!resolution.resolved()) {
            return resolved;
        }
        resolved.put(DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS, resolution.className);
        resolved.put(DexKitCallPeerFingerprint.ANCHOR_ACCESSOR, resolution.accessor);
        resolved.put(DexKitCallPeerFingerprint.ANCHOR_CONTAINER, resolution.containerField);
        resolved.put(DexKitCallPeerFingerprint.ANCHOR_HANDLE, resolution.handleField);
        return resolved;
    }

    /**
     * The chat big-file expiry state: the enum declaring both expiry states, plus the
     * static classifier that reads them. Both must be unambiguous; rewriting the wrong
     * method would remap an unrelated state machine.
     */
    static Map<String, String> resolveMediaState(
            DexKitScanTransport.HostIdentity host,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        List<DexKitBridgeRunner.EnumSpec> enumSpecs = new ArrayList<>();
        enumSpecs.add(new DexKitBridgeRunner.EnumSpec("media.states",
                DexKitMediaFingerprint.STATE_EXPIRED,
                DexKitMediaFingerprint.STATE_NOT_EXPIRED));
        Map<String, DexKitBridgeRunner.ClassQueryResult> enumResults;
        try {
            enumResults = DexKitBridgeRunner.findEnumsUsingStrings(host.sourceDir, enumSpecs);
        } catch (Throwable throwable) {
            anchorStatus.put("symbols.media.state", "query_error");
            return resolved;
        }
        DexKitBridgeRunner.ClassQueryResult found = enumResults.get("media.states");
        if (found == null || !found.error.isEmpty()) {
            anchorStatus.put("symbols.media.state", "query_error");
            return resolved;
        }
        List<DexKitMediaFingerprint.Candidate> candidates = new ArrayList<>();
        for (String className : found.classNames) {
            try {
                Class<?> type = Class.forName(className, false, host.loader);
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
        DexKitMediaFingerprint.Resolution resolution =
                DexKitMediaFingerprint.evaluate(candidates);
        anchorStatus.put("symbols.media.state",
                resolution.status + " (" + found.classNames.size() + " enum candidates)");
        if (!resolution.resolved()) {
            return resolved;
        }
        resolved.put(DexKitMediaFingerprint.ANCHOR_STATE_CLASS, resolution.className);
        resolved.putAll(resolveMediaClassifier(host, resolution.className, anchorStatus));
        return resolved;
    }

    private static Map<String, String> resolveMediaClassifier(
            DexKitScanTransport.HostIdentity host, String stateClass,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        List<DexKitBridgeRunner.MethodSpec> specs = new ArrayList<>();
        specs.add(new DexKitBridgeRunner.MethodSpec("media.classifier", null, stateClass,
                null, true));
        Map<String, DexKitBridgeRunner.QueryResult> results;
        try {
            results = DexKitBridgeRunner.scanMethods(host.sourceDir, specs);
        } catch (Throwable throwable) {
            anchorStatus.put("symbols.media.classifier", "query_error");
            return resolved;
        }
        DexKitBridgeRunner.QueryResult methods = results.get("media.classifier");
        if (methods == null || !methods.error.isEmpty()) {
            anchorStatus.put("symbols.media.classifier", "query_error");
            return resolved;
        }
        String expiredRef = stateClass + "#" + DexKitMediaFingerprint.STATE_EXPIRED;
        String freshRef = stateClass + "#" + DexKitMediaFingerprint.STATE_NOT_EXPIRED;
        List<DexKitMediaFingerprint.ClassifierCandidate> candidates = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit hit : methods.hits) {
            if (hit == null || !hit.isStatic || hit.className.isEmpty()
                    || hit.methodName.isEmpty()) {
                continue;
            }
            List<String> used = new ArrayList<>();
            if (hit.usedFields.contains(expiredRef)) {
                used.add(DexKitMediaFingerprint.STATE_EXPIRED);
            }
            if (hit.usedFields.contains(freshRef)) {
                used.add(DexKitMediaFingerprint.STATE_NOT_EXPIRED);
            }
            candidates.add(new DexKitMediaFingerprint.ClassifierCandidate(
                    hit.className, hit.methodName, used));
        }
        DexKitMediaFingerprint.ClassifierResolution resolution =
                DexKitMediaFingerprint.evaluateClassifier(candidates);
        anchorStatus.put("symbols.media.classifier",
                resolution.status + " (" + methods.matchCount + " returning methods)");
        if (!resolution.resolved()) {
            return resolved;
        }
        resolved.put(DexKitMediaFingerprint.ANCHOR_CLASSIFIER_CLASS, resolution.ownerClass);
        resolved.put(DexKitMediaFingerprint.ANCHOR_CLASSIFIER_METHOD, resolution.methodName);
        return resolved;
    }

    /** The single static no-arg method returning the owner's own type, or "". */
    private static String staticSelfAccessorOf(Class<?> owner) {
        String found = "";
        for (java.lang.reflect.Method method : owner.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || method.getParameterTypes().length != 0
                    || method.getReturnType() != owner) {
                continue;
            }
            if (!found.isEmpty()) {
                return "";
            }
            found = method.getName();
        }
        return found;
    }

    /** The single non-static field whose type declares exactly one long field, or "". */
    private static String singleLongContainerOf(Class<?> owner) {
        String found = "";
        for (java.lang.reflect.Field field : owner.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            Class<?> fieldType = field.getType();
            if (fieldType.isPrimitive() || fieldType.isArray()) {
                continue;
            }
            if (!singleLongFieldOf(fieldType).isEmpty()) {
                if (!found.isEmpty()) {
                    return "";
                }
                found = field.getName();
            }
        }
        return found;
    }

    private static Class<?> fieldTypeOf(Class<?> owner, String fieldName) {
        try {
            return owner.getDeclaredField(fieldName).getType();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** The single long field on a class, or "" when zero or several. */
    private static String singleLongFieldOf(Class<?> type) {
        if (type == null) {
            return "";
        }
        String found = "";
        for (java.lang.reflect.Field field : type.getDeclaredFields()) {
            if (field.getType() != Long.TYPE) {
                continue;
            }
            if (!found.isEmpty()) {
                return "";
            }
            found = field.getName();
        }
        return found;
    }

    /** Declared no-arg/void callback methods the feature observes, on one class. */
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

    private static List<DexKitPasscodeFingerprint.CallerHit> callerHits(
            DexKitBridgeRunner.QueryResult result) {
        List<DexKitPasscodeFingerprint.CallerHit> hits = new ArrayList<>();
        if (result == null) {
            return hits;
        }
        for (DexKitBridgeRunner.RawHit raw : result.hits) {
            List<DexKitPasscodeFingerprint.Callee> invoked = new ArrayList<>();
            for (DexKitBridgeRunner.RawHit callee : raw.invoked) {
                invoked.add(new DexKitPasscodeFingerprint.Callee(callee.className,
                        callee.methodName, callee.returnTypeName, callee.paramTypeNames,
                        callee.isStatic));
            }
            hits.add(new DexKitPasscodeFingerprint.CallerHit(
                    raw.className, raw.methodName, invoked));
        }
        return hits;
    }

    private static List<DexKitRemoteConfigFingerprint.CallerHit> remoteConfigCallerHits(
            DexKitBridgeRunner.QueryResult result) {
        List<DexKitRemoteConfigFingerprint.CallerHit> hits = new ArrayList<>();
        if (result == null) {
            return hits;
        }
        for (DexKitBridgeRunner.RawHit raw : result.hits) {
            List<DexKitRemoteConfigFingerprint.Callee> invoked = new ArrayList<>();
            for (DexKitBridgeRunner.RawHit callee : raw.invoked) {
                invoked.add(new DexKitRemoteConfigFingerprint.Callee(callee.className,
                        callee.methodName, callee.returnTypeName, callee.paramTypeNames,
                        callee.isStatic));
            }
            hits.add(new DexKitRemoteConfigFingerprint.CallerHit(
                    raw.className, raw.methodName, invoked));
        }
        return hits;
    }

    /**
     * Type name of the stable view's static {@code Companion} field, or "" when the field
     * is absent. This is the only stable link to the obfuscated dispatch owner.
     */
    static String companionFieldType(ClassLoader loader) {
        if (loader == null) {
            return "";
        }
        try {
            Class<?> view = Class.forName(DexKitWebviewFingerprint.OWNER_WEB_VIEW, false, loader);
            java.lang.reflect.Field companion =
                    view.getDeclaredField("Companion");
            if (!java.lang.reflect.Modifier.isStatic(companion.getModifiers())) {
                return "";
            }
            Class<?> type = companion.getType();
            return type == null ? "" : type.getName();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static List<DexKitWebviewFingerprint.MethodHit> webviewHits(ClassLoader loader,
            DexKitBridgeRunner.QueryResult result) {
        List<DexKitWebviewFingerprint.MethodHit> hits = new ArrayList<>();
        if (result == null) {
            return hits;
        }
        for (DexKitBridgeRunner.RawHit raw : result.hits) {
            boolean firstInterface = isInterface(loader, raw, 0);
            boolean lastInterface = isInterface(loader, raw, raw.paramTypeNames.size() - 1);
            hits.add(new DexKitWebviewFingerprint.MethodHit(raw.className, raw.methodName,
                    raw.returnTypeName, raw.paramTypeNames, raw.isStatic,
                    firstInterface, lastInterface));
        }
        return hits;
    }

    private static boolean isInterface(ClassLoader loader, DexKitBridgeRunner.RawHit raw,
                                       int index) {
        try {
            if (loader == null || raw == null || index < 0
                    || index >= raw.paramTypeNames.size()) {
                return false;
            }
            return Class.forName(raw.paramTypeNames.get(index), false, loader).isInterface();
        } catch (Throwable ignored) {
            return false;
        }
    }
}
