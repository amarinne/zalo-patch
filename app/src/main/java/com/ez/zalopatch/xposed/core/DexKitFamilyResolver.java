package com.ez.zalopatch.xposed.core;

import android.content.Context;

import com.ez.zalopatch.BuildConfig;
import com.ez.zalopatch.DexKitAdtimaFingerprint;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.DexKitFamilyRetry;
import com.ez.zalopatch.DexKitFamilyState;
import com.ez.zalopatch.DexKitMeFingerprint;
import com.ez.zalopatch.DexKitMiniChatFingerprint;
import com.ez.zalopatch.DexKitOriginalPhotoFingerprint;
import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.DexKitPasscodeFingerprint;
import com.ez.zalopatch.DexKitPilotPolicy;
import com.ez.zalopatch.DexKitReactionSendFingerprint;
import com.ez.zalopatch.DexKitRemoteConfigFingerprint;
import com.ez.zalopatch.DexKitStoryAdFingerprint;
import com.ez.zalopatch.DexKitStoryFingerprint;
import com.ez.zalopatch.DexKitTelemetryFingerprint;
import com.ez.zalopatch.DexKitVideoAdsFingerprint;
import com.ez.zalopatch.DexKitWebviewFingerprint;
import com.ez.zalopatch.DexKitZinstantFingerprint;
import com.ez.zalopatch.FingerprintResolver;
import com.ez.zalopatch.HashUtils;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

final class DexKitFamilyResolver {
    static final String FEATURE_OVERLAY = "dexkit_overlay";
    private static final int CLAIM_RETRIES = 2;
    private static final long CLAIM_RETRY_WAIT_MS = 45_000L;
    static final String FEATURE_SCAN = "dexkit_scan";
    private static final AtomicBoolean SCAN_RUNNING = new AtomicBoolean(false);

    private DexKitFamilyResolver() {
    }

    /** Overlay outcome consumed by {@code MainFeatures} for family gating. */
    static final class Result {
        final boolean adopted;
        final SymbolPreflight.Result preflight;
        final DexKitOverlayPreflight.FamilyStates families;
        final Map<String, String> resolved;

        Result(boolean adopted, SymbolPreflight.Result preflight, DexKitOverlayPreflight.FamilyStates families,
               Map<String, String> resolved) {
            this.adopted = adopted;
            this.preflight = preflight;
            this.families = families == null ? new DexKitOverlayPreflight.FamilyStates() : families;
            this.resolved = resolved == null
                    ? new LinkedHashMap<String, String>() : resolved;
        }

        static Result empty() {
            return new Result(false, null, new DexKitOverlayPreflight.FamilyStates(),
                    new LinkedHashMap<String, String>());
        }
    }

    static DexKitOverlayPreflight.FamilyStates familyStates(
            SymbolProfile overlay, ClassLoader loader,
            Map<String, String> extended, SymbolProfile exact) {
        return DexKitOverlayPreflight.familyStates(overlay, loader, extended, exact);
    }

    static boolean anchorsQualified(SymbolProfile exact, SymbolProfile overlay,
            Map<String, String> extended, String... anchors) {
        return DexKitOverlayPreflight.anchorsQualified(exact, overlay, extended, anchors);
    }

    static Map<String, String> resolveRemoteConfig(
            Map<String, DexKitBridgeRunner.QueryResult> stringResults,
            Map<String, String> anchorStatus) {
        return DexKitSystemResolvers.resolveRemoteConfig(stringResults, anchorStatus);
    }

    static Map<String, String> resolveStoryRequests(
            Map<String, DexKitBridgeRunner.QueryResult> results,
            Map<String, String> status) {
        return DexKitMessagingResolvers.resolveStoryRequests(results, status);
    }

    static Result resolve(Context context, ClassLoader loader, SymbolProfile exact,
                          SymbolPreflight.Result exactPreflight, SymbolProfile fallback) {
        if (completeExactCoverage(exact, exactPreflight)) {
            // Profile syntax alone does not prove coverage. Partial exact profiles
            // leave the remaining families eligible for bound DexKit discovery.
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "disabled", "exact profile in use",
                    "DexKit overlay idle while structural preflight covers every feature family", "");
            return Result.empty();
        }
        DexKitScanTransport.HostIdentity host = DexKitScanTransport.hostIdentity(context);
        if (host == null) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "host unavailable", "", "");
            return Result.empty();
        }
        DexKitScanTransport.CacheRead read = DexKitScanTransport.readCache(context, host);
        boolean bound = read != null && read.entry != null
                && DexKitScanTransport.cacheBinds(read.entry, host);
        if (!bound) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale",
                    read == null ? "no transport" : "no cache",
                    read == null || read.entry != null ? ""
                            : "no dexkit result for this host code yet", "");
            if (read != null && read.scanAllowed) {
                maybeScanInBackground(context, host, null, exact, fallback);
            }
            return Result.empty();
        }
        DexKitCache.Entry checked = DexKitFamilyRetry.preflight(read.entry,
                DexKitOverlayPreflight.preflightFilter(context, host, loader, read.entry, exact, fallback));
        boolean adOk = checked.adBind.isEmpty()
                || DexKitScanTransport.preflights(loader, checked.adBind, "");
        boolean feedOk = checked.feedBind.isEmpty()
                || DexKitScanTransport.preflights(loader, "", checked.feedBind);
        if (!adOk || !feedOk) {
            Map<String, DexKitFamilyState.State> states = new LinkedHashMap<>(checked.families);
            DexKitFamilyState.State old = states.get("zinstant");
            states.put("zinstant", new DexKitFamilyState.State("preflight_rejected",
                    old == null ? 0 : old.attempts));
            checked = new DexKitCache.Entry(checked.versionCode, checked.codeDigest,
                    checked.lastUpdateTime, checked.apkSize, checked.queryRevision,
                    checked.resolverFormat, checked.moduleVersion,
                    adOk ? checked.adBind : "", feedOk ? checked.feedBind : "", false,
                    "preflight_rejected", checked.matchAd, checked.matchFeed,
                    checked.scanDurationMs, checked.scannedAt, checked.partialAttempts,
                    checked.extended, states);
        }
        Result active = activate(context, loader, host, checked, exact, fallback);
        // Preserve healthy families while recovery runs. The existing provider/mirror
        // claim and global failure backoff still guard every native scan.
        if (read.scanAllowed && !DexKitFamilyRetry.pending(checked).isEmpty()) {
            maybeScanInBackground(context, host, checked, exact, fallback);
        }
        return active;
    }

    static boolean completeExactCoverage(SymbolProfile exact,
                                                 SymbolPreflight.Result checked) {
        if (exact == null || !exact.valid || checked == null) return false;
        return checked.inboxMedia && checked.inboxCategories && checked.me
                && checked.bottomTabs && checked.zinstantMessage && checked.zinstantFeed
                && checked.statusPrivacySeen && checked.statusPrivacyTyping
                && checked.storySeen && checked.storySuggested
                && checked.passcodeGrace && checked.backupScheduled
                && checked.webviewExternalize && checked.telemetryDao && checked.remoteConfig
                && checked.callRecording
                && checked.inboxRows && checked.bottomTabsSymbols && checked.chatReaction
                && checked.zinstantSymbols && checked.originalPhoto && checked.adtima && checked.storyAds
                && checked.reactionSend && checked.recall && checked.miniChat && allVideoAds(checked);
    }

    private static boolean allVideoAds(SymbolPreflight.Result checked) {
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            if (!Boolean.TRUE.equals(checked.videoAds.get(route))) return false;
        }
        return true;
    }

    private static Result activate(Context context, ClassLoader loader,
                                   DexKitScanTransport.HostIdentity host,
                                   DexKitCache.Entry entry, SymbolProfile exact,
                                   SymbolProfile fallback) {
        JSONObject merged = DexKitOverlayPreflight.composeSymbols(exact, fallback, entry.extended,
                entry.adBind, entry.feedBind);
        String signer = DexKitOverlayPreflight.signerSha256(context);
        SymbolProfile overlay = SymbolSchema.dexkitOverlayForHooks(
                DexKitOverlay.buildProfile(host.versionCode, entry.codeDigest, signer, merged,
                        "static-verified"),
                host.versionCode);
        if (overlay == null) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "overlay invalid", "", "");
            return Result.empty();
        }
        SymbolPreflight.Result preflight = SymbolPreflight.inspect(overlay, loader);
        DexKitOverlayPreflight.FamilyStates families = DexKitOverlayPreflight.familyStates(overlay, loader, entry.extended, exact);
        // Reader-only adoption fallback: the scan-time resolver validated the reader
        // shape and the cache binds it to this exact APK. If the family gate stayed
        // shut for any reason while reader anchors are present, arm on the reader;
        // the hook's exact-shape lookup plus runGuarded remains the final safety.
        if (!families.passcode && entry.extended != null
                && entry.extended.containsKey(
                        DexKitPasscodeFingerprint.ANCHOR_READER_CLASS)
                && entry.extended.containsKey(
                        DexKitPasscodeFingerprint.ANCHOR_READER_METHOD)) {
            families.passcode = true;
        }
        XpLog.i("ZaloPatch: DexKit activate families passcode=" + families.passcode
                + " me=" + families.me + " inboxCategories=" + families.inboxCategories
                + " readerInExtended=" + (entry.extended != null
                        && entry.extended.containsKey(
                                DexKitPasscodeFingerprint.ANCHOR_READER_CLASS))
                + " setterInExtended=" + (entry.extended != null
                        && (entry.extended.containsKey(
                                DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS)
                        || entry.extended.containsKey(
                                DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD))));
        if (preflight.resolved() == 0 && !families.passcode) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "overlay resolved nothing",
                    preflight.breakdown(), "");
            return Result.empty();
        }
        SymbolSchema.adoptForHooks(overlay, host.versionCode);
        int resolved = DexKitOverlay.countResolved(merged, entry.extended);
        SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "ok",
                preflight.resolved() + "/" + preflight.total() + " families, "
                        + resolved + " dexkit anchors",
                preflight.breakdown(), "");
        Map<String, String> resolvedMap = new LinkedHashMap<>(entry.extended);
        return new Result(true, preflight, families, resolvedMap);
    }

    private static void maybeScanInBackground(Context context,
                                              DexKitScanTransport.HostIdentity host,
                                              DexKitCache.Entry previous, SymbolProfile exact,
                                              SymbolProfile fallback) {
        if (!DexKitScanTransport.markFamilyScanKicked()) {
            return;
        }
        if (!SCAN_RUNNING.compareAndSet(false, true)) {
            return;
        }
        final Context appContext = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        final DexKitScanTransport.HostIdentity snapshot = host;
        final DexKitCache.Entry previousEntry = previous;
        final SymbolProfile exactSnapshot = exact;
        final SymbolProfile fallbackSnapshot = fallback;
        SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "pending", "family scan started",
                "cold scan off the UI thread; applies at the next restart", "");
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    runScan(appContext, snapshot, previousEntry, exactSnapshot, fallbackSnapshot);
                } catch (Throwable throwable) {
                    // An uncaught worker error must be visible as a terminal state, not a
                    // scan that looks like it is still running.
                    SelfCheckRegistry.markStatus(FEATURE_SCAN, "failed",
                            "family scan threw",
                            throwable.getClass().getSimpleName()
                                    + (throwable.getMessage() == null ? ""
                                    : " " + throwable.getMessage()), "");
                    SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "failed",
                            "family scan threw",
                            throwable.getClass().getSimpleName(), "");
                } finally {
                    SCAN_RUNNING.set(false);
                }
            }
        }, "dexkit-family-scan");
        worker.setDaemon(true);
        worker.start();
    }

    private static void runScan(Context context, DexKitScanTransport.HostIdentity host,
                                DexKitCache.Entry previous, SymbolProfile exact,
                                SymbolProfile fallback) {
        Set<String> pending = DexKitFamilyRetry.pending(previous);
        long started = System.nanoTime();
        android.os.Bundle claim = DexKitScanTransport.claimScan(context, host);
        for (int retry = 0; claim != null && !claim.getBoolean("allowed", false)
                && claim.getString("reason", "").contains("already in progress")
                && retry < CLAIM_RETRIES; retry++) {
            // A sibling process may have died holding the slot. The TTL releases it, so a
            // bounded wait-and-retry is enough; without it this process has already spent its
            // single attempt and would report pending forever.
            try {
                Thread.sleep(CLAIM_RETRY_WAIT_MS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
            claim = DexKitScanTransport.claimScan(context, host);
        }
        if (claim == null || !claim.getBoolean("allowed", false)) {
            String reason = claim == null ? "scan unavailable"
                    : claim.getString("reason", "scan unavailable");
            boolean inProgress = reason.contains("already in progress");
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, inProgress ? "stale" : "stale",
                    inProgress ? "scan slot held beyond retry" : reason, "", "");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "stale",
                    inProgress ? "scan slot held beyond retry" : reason, "", "");
            return;
        }
        String loadError;
        try {
            loadError = DexKitBridgeRunner.ensureLoaded();
        } catch (Throwable throwable) {
            loadError = throwable.getClass().getSimpleName();
        }
        if (loadError != null) {
            DexKitScanTransport.recordFailure(context, host, "native_load_failed: " + loadError);
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "native_load_failed",
                    loadError, "");
            return;
        }
        String codeDigest;
        try {
            codeDigest = HashUtils.sha256(new File(host.sourceDir));
        } catch (Throwable throwable) {
            DexKitScanTransport.recordFailure(context, host, "apk_hash_failed");
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "apk_hash_failed",
                    throwable.getClass().getSimpleName(), "");
            return;
        }
        if (previous != null && !codeDigest.equals(previous.codeDigest)) {
            previous = null;
            pending = DexKitFamilyRetry.pending(null);
        }
        Map<String, DexKitBridgeRunner.QueryResult> results;
        try {
            List<DexKitBridgeRunner.MethodSpec> specs = new ArrayList<>();
            for (DexKitBridgeRunner.MethodSpec spec : familySpecs(DexKitOverlayPreflight.loaderOf(host))) {
                if (pending.contains(queryFamily(spec.id))) specs.add(spec);
            }
            results = specs.isEmpty() ? new LinkedHashMap<>()
                    : DexKitBridgeRunner.scanMethods(host.sourceDir, specs);
        } catch (Throwable throwable) {
            results = new LinkedHashMap<>();
            for (DexKitBridgeRunner.MethodSpec spec : familySpecs(DexKitOverlayPreflight.loaderOf(host))) {
                if (pending.contains(queryFamily(spec.id))) {
                    results.put(spec.id, new DexKitBridgeRunner.QueryResult(0, "query_error"));
                }
            }
        }
        Map<String, DexKitBridgeRunner.QueryResult> stringResults;
        try {
            List<DexKitBridgeRunner.StringSpec> specs = new ArrayList<>();
            for (DexKitBridgeRunner.StringSpec spec : stringSpecs()) {
                String family = queryFamily(spec.id);
                if (pending.contains(family)) specs.add(spec);
            }
            stringResults = specs.isEmpty() ? new LinkedHashMap<>()
                    : DexKitBridgeRunner.scanStrings(host.sourceDir, specs);
        } catch (Throwable throwable) {
            stringResults = new LinkedHashMap<>();
            for (DexKitBridgeRunner.StringSpec spec : stringSpecs()) {
                stringResults.put(spec.id, new DexKitBridgeRunner.QueryResult(0, "query_error"));
            }
        }
        XpLog.i("ZaloPatch: DexKit family scan matches "
                + matchSummary(results, stringResults));
        boolean retained = DexKitZinstantFingerprint.isRetainedVersion(host.versionCode);
        Map<String, DexKitFamilyState.State> states = previous == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(previous.families);
        DexKitCache.Entry pilotEntry = previous;
        if (pending.contains("zinstant")) {
            DexKitPilotPolicy.ScanInputs inputs = zinstantInputs(host, codeDigest, results,
                    previous == null ? 0 : previous.partialAttempts, started);
            boolean queryError = !inputs.adQueryError.isEmpty() || !inputs.feedQueryError.isEmpty();
            // Cache transient state explicitly, alongside unrelated healthy families.
            // A failed query retains only its previously preflight-approved descriptor.
            pilotEntry = DexKitFamilyRetry.pilotResult(inputs, previous);
            String status = queryError ? "query_error"
                    : (inputs.adStatus.startsWith("ambiguous")
                    || inputs.feedStatus.startsWith("ambiguous")) ? "ambiguous"
                    : DexKitCache.fullyResolved(pilotEntry) ? "resolved" : "no_match";
            states.put("zinstant", DexKitFamilyRetry.scanned(states.get("zinstant"), status));
        }
        Map<String, String> extended = previous == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(previous.extended);
        Map<String, String> anchorStatus = new LinkedHashMap<>();
        for (String family : pending) {
            if ("zinstant".equals(family)) continue;
            Map<String, String> found = new LinkedHashMap<>();
            try {
                switch (family) {
                    case "webview":
                        found = DexKitSystemResolvers.resolveWebview(host, codeDigest, results, retained, anchorStatus);
                        break;
                    case "passcode":
                    case "backup":
                        found = DexKitSystemResolvers.resolvePasscode(codeDigest, stringResults, retained, anchorStatus);
                        break;
                    case "remote_config":
                        found = DexKitSystemResolvers.resolveRemoteConfig(stringResults, anchorStatus);
                        break;
                    case "telemetry":
                        found = DexKitSystemResolvers.resolveTelemetry(results, stringResults, anchorStatus);
                        break;
                    case "bottom_tabs":
                        found = DexKitBottomTabsResolver.resolve(context, host, anchorStatus, true);
                        break;
                    case "me": found = DexKitSystemResolvers.resolveMe(results, anchorStatus); break;
                    case "inbox": found = DexKitInboxResolver.resolve(host, anchorStatus); break;
                    case "call_recording":
                        found = DexKitSystemResolvers.resolveCallCallback(host, anchorStatus);
                        break;
                    case "original_photo":
                        try {
                            found = DexKitOriginalPhotoResolver.resolve(host, anchorStatus);
                        } catch (IllegalArgumentException unavailable) {
                            anchorStatus.put(DexKitOriginalPhotoFingerprint.PREFIX + "state", unavailable.getMessage());
                        }
                        break;
                    case "media":
                        found = DexKitSystemResolvers.resolveMediaState(host, anchorStatus);
                        break;
                    case "story_ads":
                        found = DexKitAdsResolvers.resolveStoryAds(DexKitOverlayPreflight.loaderOf(host), results, anchorStatus);
                        break;
                    case "chat": found = DexKitMessagingResolvers.resolveChat(host, results, anchorStatus); break;
                    case "reaction_send":
                        found = DexKitMessagingResolvers.resolveReactionSend(host, results, anchorStatus);
                        break;
                    case "recall":
                        found = DexKitRecallResolver.resolve(host, anchorStatus);
                        break;
                    case "mini_chat":
                        try {
                            found = DexKitMiniChatResolver.resolve(host, anchorStatus);
                        } catch (IllegalArgumentException unavailable) {
                            anchorStatus.put(DexKitMiniChatFingerprint.PREFIX + "state", unavailable.getMessage());
                        }
                        break;
                    case "stories": found = DexKitMessagingResolvers.resolveStoryRequests(results, anchorStatus); break;
                    case "adtima": found = DexKitAdsResolvers.resolveAdtima(host.sourceDir, results, anchorStatus); break;
                    default:
                        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
                            if (family.equals(route.family())) {
                                found = DexKitAdsResolvers.resolveVideoAds(host, route, results, anchorStatus);
                                break;
                            }
                        }
                        break;
                }
            } catch (Throwable error) {
                anchorStatus.put("symbols." + family + ".query", "query_error");
            }
            String status = DexKitFamilyRetry.status(family, found, anchorStatus);
            states.put(family, DexKitFamilyRetry.scanned(states.get(family), status));
            DexKitFamilyRetry.mergeScan(extended, found, family, status);
        }
        DexKitCache.Entry entry = DexKitCache.restamp(
                DexKitFamilyRetry.withStates(
                        DexKitCache.replaceExtended(pilotEntry, extended), states),
                BuildConfig.VERSION_CODE, DexKitZinstantFingerprint.QUERY_REVISION,
                DexKitCache.RESOLVER_FORMAT);
        // A negative pilot does not exempt independent families from live validation.
        entry = DexKitFamilyRetry.preflight(entry,
                DexKitOverlayPreflight.preflightFilter(context, host, DexKitOverlayPreflight.loaderOf(host), entry, exact, fallback));
        XpLog.i("ZaloPatch: DexKit anchor status " + anchorStatusForLog(anchorStatus));
        android.os.Bundle recorded = DexKitScanTransport.recordCache(
                context, DexKitCache.serialize(entry));
        String summary = describe(entry, stringResults, anchorStatus);
        if (recorded != null && recorded.getBoolean("recorded", false)) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "pending", "cache ready",
                    summary + "; applies at the next restart", "");
            // Terminal scan lifecycle: the family worker owns the scan row, so pollers can
            // distinguish "running" from "done" instead of reading a kick-time snapshot.
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "ok", "family scan complete",
                    summary + "; recorded, applies at the next restart", "");
        } else if (DexKitScanTransport.reportCacheFallback(
                context, DexKitCache.serialize(entry))) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "pending", "fallback reported",
                    summary + "; sent by broadcast, applies after the module records it"
                            + " and Zalo restarts", "");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "ok", "family scan complete",
                    summary + "; delivered by broadcast", "");
        } else {
            DexKitScanTransport.recordFailure(context, host, "cache_rejected");
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "cache_rejected", "", "");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "failed", "cache_rejected",
                    summary, "");
        }
    }

    static String queryFamily(String id) {
        if (id.equals(DexKitZinstantFingerprint.ANCHOR_AD_BIND)
                || id.equals(DexKitZinstantFingerprint.ANCHOR_FEED_BIND)) return "zinstant";
        if (id.equals(DexKitWebviewFingerprint.ANCHOR_REDIRECT)
                || id.equals(DexKitWebviewFingerprint.ANCHOR_DISPATCH)) return "webview";
        if (id.equals(DexKitPasscodeFingerprint.QUERY_PASSCODE_CALLERS)) return "passcode";
        if (id.equals(DexKitPasscodeFingerprint.QUERY_BACKUP_CALLERS)) return "backup";
        if (id.equals(DexKitRemoteConfigFingerprint.QUERY_STORY_CALLERS)
                || id.equals(DexKitRemoteConfigFingerprint.QUERY_COMMUNITY_CALLERS)) {
            return "remote_config";
        }
        if (id.equals(DexKitAdtimaFingerprint.QUERY_OFFLINE_WINDOW)
                || id.equals(DexKitAdtimaFingerprint.QUERY_ADTIMA_CALL)
                || id.equals(DexKitAdtimaFingerprint.QUERY_CURRENT_TIME)
                || id.equals(DexKitAdtimaFingerprint.QUERY_LONG_VALUE)
                || id.equals(DexKitAdtimaFingerprint.QUERY_TRACKING_GATE)) return "adtima";
        if (id.equals(DexKitTelemetryFingerprint.QUERY_ACCESSORS)
                || id.startsWith(DexKitTelemetryFingerprint.QUERY_TABLE_PREFIX)) return "telemetry";
        if (id.equals(DexKitMeFingerprint.QUERY_BUILDERS)
                || id.equals(DexKitMeFingerprint.QUERY_FULL_ZINSTANT_PREDICATE)) return "me";
        if (id.equals(DexKitChatFingerprint.QUERY_SEND_SHAPES)
                || id.equals(DexKitChatFingerprint.QUERY_ACK_METHODS)
                || id.equals(DexKitChatFingerprint.QUERY_TYPING_USE_CASE)) return "chat";
        if (id.equals(DexKitStoryFingerprint.QUERY_SEEN)
                || id.equals(DexKitStoryFingerprint.QUERY_SUGGESTED)) return "stories";
        if (id.equals(DexKitStoryAdFingerprint.QUERY_BIND)) return "story_ads";
        if (id.equals(DexKitReactionSendFingerprint.QUERY_LISTENER_CALLBACK)
                || id.equals(DexKitReactionSendFingerprint.QUERY_FACTORY)) return "reaction_send";
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            if (id.equals(route.query())) return route.family();
        }
        return "";
    }

    static List<DexKitBridgeRunner.StringSpec> stringSpecs() {
        List<DexKitBridgeRunner.StringSpec> specs = new ArrayList<>();
        specs.add(new DexKitBridgeRunner.StringSpec(
                DexKitPasscodeFingerprint.QUERY_PASSCODE_CALLERS,
                DexKitPasscodeFingerprint.PASSCODE_KEY));
        specs.add(new DexKitBridgeRunner.StringSpec(
                DexKitPasscodeFingerprint.QUERY_BACKUP_CALLERS,
                DexKitPasscodeFingerprint.BACKUP_KEY_PREFIX));
        specs.add(new DexKitBridgeRunner.StringSpec(
                DexKitRemoteConfigFingerprint.QUERY_STORY_CALLERS,
                DexKitRemoteConfigFingerprint.STORY_KEY, true, true));
        specs.add(new DexKitBridgeRunner.StringSpec(
                DexKitRemoteConfigFingerprint.QUERY_COMMUNITY_CALLERS,
                DexKitRemoteConfigFingerprint.COMMUNITY_KEY, true, true));
        for (Map.Entry<String, String> labelTable
                : DexKitTelemetryFingerprint.labelTables().entrySet()) {
            specs.add(new DexKitBridgeRunner.StringSpec(
                    DexKitTelemetryFingerprint.QUERY_TABLE_PREFIX + labelTable.getValue(),
                    "FROM " + labelTable.getValue()));
        }
        return specs;
    }

    static List<DexKitBridgeRunner.MethodSpec> familySpecs() {
        return familySpecs(null);
    }

    /**
     * The full query set. The reaction-send callback query is owner-scoped to the listener
     * named by the stable {@code ReactionPickerView#getListener()}, so it needs a loader;
     * without one (replay tooling) that spec is simply absent and the family stays pending.
     */
    static List<DexKitBridgeRunner.MethodSpec> familySpecs(ClassLoader loader) {
        List<DexKitBridgeRunner.MethodSpec> specs = new ArrayList<>();
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitStoryAdFingerprint.QUERY_BIND,
                null, "void", null, false, null, false, DexKitStoryAdFingerprint.MARKERS));
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitZinstantFingerprint.ANCHOR_AD_BIND,
                DexKitZinstantFingerprint.expectedOwner(DexKitZinstantFingerprint.ANCHOR_AD_BIND),
                DexKitZinstantFingerprint.RETURN_VOID,
                DexKitZinstantFingerprint.expectedParamCount(
                        DexKitZinstantFingerprint.ANCHOR_AD_BIND)));
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitZinstantFingerprint.ANCHOR_FEED_BIND,
                DexKitZinstantFingerprint.expectedOwner(
                        DexKitZinstantFingerprint.ANCHOR_FEED_BIND),
                DexKitZinstantFingerprint.RETURN_VOID,
                DexKitZinstantFingerprint.expectedParamCount(
                        DexKitZinstantFingerprint.ANCHOR_FEED_BIND)));
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitWebviewFingerprint.ANCHOR_REDIRECT,
                DexKitWebviewFingerprint.OWNER_WEB_VIEW,
                DexKitWebviewFingerprint.TYPE_URI, 1));
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitWebviewFingerprint.ANCHOR_DISPATCH,
                null, DexKitWebviewFingerprint.TYPE_VOID, 6));
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitTelemetryFingerprint.QUERY_ACCESSORS,
                DexKitTelemetryFingerprint.OWNER_DB_IMPL, null, 0));
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitMeFingerprint.QUERY_BUILDERS,
                DexKitMeFingerprint.OWNER_TAB_ME, null, 1));
        specs.add(new DexKitBridgeRunner.MethodSpec(
                DexKitMeFingerprint.QUERY_FULL_ZINSTANT_PREDICATE,
                DexKitMeFingerprint.OWNER_TAB_ME, "boolean", 0, false, null, false,
                java.util.Collections.singletonList(
                        DexKitMeFingerprint.FULL_ZINSTANT_CONFIG_KEY)));
        // The command constant alone separates the two request routes. The former mandatory
        // "storyId" literal moved out of the serializer on 261102901, so the query keys on
        // the command number plus the payload/parse proof collected after the hit.
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitStoryFingerprint.QUERY_SEEN,
                null, "void", 2, true, DexKitStoryFingerprint.SEEN_COMMAND, true));
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitStoryFingerprint.QUERY_SUGGESTED,
                null, "void", 3, true, DexKitStoryFingerprint.SUGGESTED_COMMAND, true));
        // Chat repository: legacy paired void/4 shapes plus split ACK and SendTypingUseCase.
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitChatFingerprint.QUERY_SEND_SHAPES,
                null, "void", 4));
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitChatFingerprint.QUERY_ACK_METHODS,
                null, "void", 4, false, null, false, java.util.Arrays.asList(
                        DexKitChatFingerprint.ACK_LOG_MARKER,
                        DexKitChatFingerprint.REPOSITORY_TAG)));
        specs.add(new DexKitBridgeRunner.MethodSpec(DexKitChatFingerprint.QUERY_TYPING_USE_CASE,
                null, "void", 2, false, null, false,
                java.util.Collections.singletonList(DexKitChatFingerprint.TYPING_USE_CASE_TAG)));
        // Intersect exact string and invocation queries. Each query independently requires
        // a static boolean no-arg method; no call-list extraction is used for this family.
        specs.add(new DexKitBridgeRunner.MethodSpec(
                DexKitAdtimaFingerprint.QUERY_OFFLINE_WINDOW, null, "boolean", 0,
                false, null, false, java.util.Collections.singletonList(DexKitAdtimaFingerprint.OFFLINE_WINDOW_LITERAL),
                null, null));
        specs.add(new DexKitBridgeRunner.MethodSpec(
                DexKitAdtimaFingerprint.QUERY_ADTIMA_CALL, null, "boolean", 0,
                false, null, false, java.util.Collections.emptyList(), DexKitAdtimaFingerprint.ADTIMA_OWNER, null));
        // The Android callees are qualified by exact owner/name/prototype only. DexKit's
        // access-flag data for platform methods is diagnostic, not part of this predicate.
        specs.add(new DexKitBridgeRunner.MethodSpec(
                DexKitAdtimaFingerprint.QUERY_CURRENT_TIME, null, "boolean", 0,
                false, null, false, java.util.Collections.emptyList(), null,
                DexKitAdtimaFingerprint.CURRENT_TIME_DESCRIPTOR));
        specs.add(new DexKitBridgeRunner.MethodSpec(
                DexKitAdtimaFingerprint.QUERY_LONG_VALUE, null, "boolean", 0,
                false, null, false, java.util.Collections.emptyList(), null,
                DexKitAdtimaFingerprint.LONG_VALUE_DESCRIPTOR));
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            specs.add(new DexKitBridgeRunner.MethodSpec(route.query(), route.returnType,
                    route.parameters.size(), route.semanticMethod,
                    DexKitVideoAdsFingerprint.strings(route)));
        }
        String reactionListener = DexKitReactionSendFingerprint.listenerClassOf(loader);
        if (!reactionListener.isEmpty()) {
            specs.add(new DexKitBridgeRunner.MethodSpec(
                    DexKitReactionSendFingerprint.QUERY_LISTENER_CALLBACK,
                    reactionListener, "void", 2));
        }
        return specs;
    }

    private static DexKitPilotPolicy.ScanInputs zinstantInputs(
            DexKitScanTransport.HostIdentity host, String codeDigest,
            Map<String, DexKitBridgeRunner.QueryResult> results,
            int previousPartialAttempts, long started) {
        DexKitBridgeRunner.QueryResult ad = results.get(DexKitZinstantFingerprint.ANCHOR_AD_BIND);
        DexKitBridgeRunner.QueryResult feed =
                results.get(DexKitZinstantFingerprint.ANCHOR_FEED_BIND);
        if (ad == null) {
            ad = new DexKitBridgeRunner.QueryResult(0, "not run");
        }
        if (feed == null) {
            feed = new DexKitBridgeRunner.QueryResult(0, "not run");
        }
        boolean retained = DexKitZinstantFingerprint.isRetainedVersion(host.versionCode);
        FingerprintResolver.Resolution adResolution = DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_AD_BIND,
                DexKitScanTransport.withViewFlags(
                        host.loader, DexKitZinstantFingerprint.ANCHOR_AD_BIND, ad),
                codeDigest, codeDigest, retained);
        FingerprintResolver.Resolution feedResolution = DexKitZinstantFingerprint.evaluate(
                DexKitZinstantFingerprint.ANCHOR_FEED_BIND,
                DexKitScanTransport.withViewFlags(
                        host.loader, DexKitZinstantFingerprint.ANCHOR_FEED_BIND, feed),
                codeDigest, codeDigest, retained);
        DexKitPilotPolicy.ScanInputs inputs = new DexKitPilotPolicy.ScanInputs();
        inputs.adStatus = adResolution.status;
        inputs.adSymbol = adResolution.symbol;
        inputs.feedStatus = feedResolution.status;
        inputs.feedSymbol = feedResolution.symbol;
        inputs.adQueryError = ad.error;
        inputs.feedQueryError = feed.error;
        inputs.matchAd = ad.matchCount;
        inputs.matchFeed = feed.matchCount;
        inputs.versionCode = host.versionCode;
        inputs.codeDigest = codeDigest;
        inputs.lastUpdateTime = host.lastUpdateTime;
        try {
            inputs.apkSize = new File(host.sourceDir).length();
        } catch (Throwable ignored) {
            inputs.apkSize = -1L;
        }
        inputs.queryRevision = DexKitZinstantFingerprint.QUERY_REVISION;
        inputs.resolverFormat = DexKitCache.RESOLVER_FORMAT;
        inputs.moduleVersion = BuildConfig.VERSION_CODE;
        inputs.durationMs = (System.nanoTime() - started) / 1000000L;
        inputs.scannedAt = System.currentTimeMillis();
        inputs.previousPartialAttempts = previousPartialAttempts;
        return inputs;
    }

    private static String describe(DexKitCache.Entry entry,
                                     Map<String, DexKitBridgeRunner.QueryResult> stringResults,
                                     Map<String, String> anchorStatus) {
        int extended = entry.extended == null ? 0 : entry.extended.size();
        StringBuilder statuses = new StringBuilder();
        if (anchorStatus != null) {
            for (Map.Entry<String, String> item : anchorStatus.entrySet()) {
                if (!"resolved".equals(item.getValue())) {
                    if (statuses.length() > 0) {
                        statuses.append(' ');
                    }
                    statuses.append(shortAnchor(item.getKey())).append('=').append(item.getValue());
                }
            }
        }
        String failures = statuses.length() == 0 ? "all resolved" : statuses.toString();
        return (entry.negative ? "confirmed miss " : "cache ready ")
                + "rev " + entry.queryRevision + " · ad " + entry.matchAd
                + " feed " + entry.matchFeed + " · +" + extended + " family anchors · "
                + matchSummary(null, stringResults) + " · " + failures;
    }

    static String anchorStatusForLog(Map<String, String> anchorStatus) {
        if (anchorStatus == null || anchorStatus.isEmpty()) {
            return "{}";
        }
        StringBuilder output = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> item : anchorStatus.entrySet()) {
            if (!first) {
                output.append(", ");
            }
            first = false;
            output.append(shortAnchor(item.getKey())).append('=').append(item.getValue());
        }
        return output.append('}').toString();
    }

    private static String shortAnchor(String path) {
        if (path == null) {
            return "?";
        }
        int lastDot = path.lastIndexOf('.');
        return lastDot < 0 ? path : path.substring(lastDot + 1);
    }

    private static String matchSummary(Map<String, DexKitBridgeRunner.QueryResult> results,
                                       Map<String, DexKitBridgeRunner.QueryResult> stringResults) {
        StringBuilder summary = new StringBuilder();
        appendMatches(summary, results, DexKitZinstantFingerprint.ANCHOR_AD_BIND);
        appendMatches(summary, results, DexKitZinstantFingerprint.ANCHOR_FEED_BIND);
        appendMatches(summary, results, DexKitWebviewFingerprint.ANCHOR_REDIRECT);
        appendMatches(summary, results, DexKitWebviewFingerprint.ANCHOR_DISPATCH);
        appendMatches(summary, stringResults, DexKitPasscodeFingerprint.QUERY_PASSCODE_CALLERS);
        appendMatches(summary, stringResults, DexKitPasscodeFingerprint.QUERY_BACKUP_CALLERS);
        appendMatches(summary, stringResults,
                DexKitRemoteConfigFingerprint.QUERY_STORY_CALLERS);
        appendMatches(summary, stringResults,
                DexKitRemoteConfigFingerprint.QUERY_COMMUNITY_CALLERS);
        appendMatches(summary, results, DexKitTelemetryFingerprint.QUERY_ACCESSORS);
        appendMatches(summary, results, DexKitMeFingerprint.QUERY_BUILDERS);
        appendMatches(summary, results, DexKitMeFingerprint.QUERY_FULL_ZINSTANT_PREDICATE);
        appendMatches(summary, results, DexKitChatFingerprint.QUERY_ACK_METHODS);
        appendMatches(summary, results, DexKitChatFingerprint.QUERY_TYPING_USE_CASE);
        for (Map.Entry<String, String> labelTable
                : DexKitTelemetryFingerprint.labelTables().entrySet()) {
            appendMatches(summary, stringResults,
                    DexKitTelemetryFingerprint.QUERY_TABLE_PREFIX + labelTable.getValue());
        }
        return summary.toString();
    }

    private static void appendMatches(StringBuilder summary,
                                      Map<String, DexKitBridgeRunner.QueryResult> results,
                                      String id) {
        int count = -1;
        if (results != null && results.get(id) != null) {
            count = results.get(id).matchCount;
        }
        if (summary.length() > 0) {
            summary.append(' ');
        }
        summary.append(id).append('=').append(count < 0 ? "?" : String.valueOf(count));
    }
}
