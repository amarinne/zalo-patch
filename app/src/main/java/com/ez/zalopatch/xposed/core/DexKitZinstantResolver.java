package com.ez.zalopatch.xposed.core;

import android.content.Context;
import android.os.Bundle;

import com.ez.zalopatch.BuildConfig;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitPilotPolicy;
import com.ez.zalopatch.DexKitZinstantFingerprint;
import com.ez.zalopatch.DexMatch;
import com.ez.zalopatch.HashUtils;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

final class DexKitZinstantResolver {
    static final String FEATURE_CACHE = "dexkit_cache";
    static final String FEATURE_SCAN = "dexkit_scan";
    private static final AtomicBoolean SCAN_RUNNING = new AtomicBoolean(false);
    private static final AtomicBoolean SCAN_DONE_THIS_PROCESS = new AtomicBoolean(false);

    private DexKitZinstantResolver() {
    }

    record Pilot(boolean messageCompatible, String messageError, String adBindOverride, boolean feedCompatible,
            String feedError, String feedBindOverride, String source) {
        Pilot {
            messageError = messageError == null ? "" : messageError;
            adBindOverride = adBindOverride == null ? "" : adBindOverride;
            feedError = feedError == null ? "" : feedError;
            feedBindOverride = feedBindOverride == null ? "" : feedBindOverride;
            source = source == null ? "unavailable" : source;
        }

        static Pilot fromDecision(DexKitPilotPolicy.Decision decision) {
            return new Pilot(decision.messageCompatible, decision.messageError,
                    decision.adOverride, decision.feedCompatible, decision.feedError,
                    decision.feedOverride, decision.source);
        }
    }

    static Pilot selectPilot(Context context, ClassLoader loader, boolean exactValid,
                             SymbolPreflight.Result exactPreflight,
                             SymbolPreflight.Result effective, boolean fallbackAdopted) {
        boolean messageEnabled = HookConfig.isEnabled(Tweaks.KEY_HIDE_MESSAGE_ADS);
        boolean feedEnabled = HookConfig.isEnabled(Tweaks.KEY_HIDE_FEED_ADS);
        DexKitPilotPolicy.Coverage coverage = new DexKitPilotPolicy.Coverage();
        coverage.messageEnabled = messageEnabled;
        coverage.feedEnabled = feedEnabled;
        coverage.exactMessage = exactValid && exactPreflight != null
                && exactPreflight.ok(PreflightFamily.ZINSTANT_MESSAGE);
        coverage.exactFeed = exactValid && exactPreflight != null && exactPreflight.ok(PreflightFamily.ZINSTANT_FEED);
        coverage.exactMessageError = exactPreflight == null ? "no preflight"
                : exactPreflight.reason(PreflightFamily.ZINSTANT_MESSAGE);
        coverage.exactFeedError = exactPreflight == null ? "no preflight"
                : exactPreflight.reason(PreflightFamily.ZINSTANT_FEED);
        boolean needMessage = messageEnabled && !coverage.exactMessage;
        boolean needFeed = feedEnabled && !coverage.exactFeed;
        if (!needMessage && !needFeed) {
            comparisonMode(context);
            DexKitPilotPolicy.Decision decision = DexKitPilotPolicy.decide(coverage);
            applyRow(FEATURE_CACHE, decision.cacheRow);
            return Pilot.fromDecision(decision);
        }
        DexKitScanTransport.HostIdentity host = DexKitScanTransport.hostIdentity(context);
        DexKitScanTransport.CacheRead read = DexKitScanTransport.readCache(context, host);
        coverage.cachePresent = read != null && read.entry != null;
        boolean bound = host != null && coverage.cachePresent
                && DexKitScanTransport.cacheBinds(read.entry, host);
        coverage.cacheBound = bound;
        if (bound) {
            DexKitCache.Entry entry = read.entry;
            coverage.cacheQueryRevision = entry.queryRevision();
            coverage.cacheScanDurationMs = entry.scanDurationMs();
            coverage.cacheMatchAd = entry.matchAd();
            coverage.cacheMatchFeed = entry.matchFeed();
            coverage.cacheDigest = entry.codeDigest();
            coverage.cacheNegative = entry.negative();
            coverage.cacheReason = entry.reason();
            coverage.cacheAdPresent = DexKitCache.isMethodName(entry.adBind());
            coverage.cacheFeedPresent = DexKitCache.isMethodName(entry.feedBind());
            coverage.cacheAdName = entry.adBind();
            coverage.cacheFeedName = entry.feedBind();
            coverage.cachePartialAttempts = entry.partialAttempts();
            coverage.cacheAdUsable = coverage.cacheAdPresent
                    && DexKitScanTransport.preflights(loader, entry.adBind(), "");
            coverage.cacheFeedUsable = coverage.cacheFeedPresent
                    && DexKitScanTransport.preflights(loader, "", entry.feedBind());
        }
        if (!bound) {
            if (needMessage) coverage.liveAdName = liveBinder(loader, DexKitZinstantFingerprint.ANCHOR_AD_BIND);
            if (needFeed) coverage.liveFeedName = liveBinder(loader, DexKitZinstantFingerprint.ANCHOR_FEED_BIND);
        }
        if (read == null) {
            coverage.dexkitAvailable = false;
            coverage.unavailableReason = "provider unavailable";
        } else if (host == null) {
            coverage.dexkitAvailable = false;
            coverage.unavailableReason = "apk path unavailable";
        } else {
            coverage.dexkitAvailable = read.scanAllowed;
            coverage.unavailableReason = read.scanReason;
        }
        coverage.neighborAdopted = fallbackAdopted;
        coverage.neighborMessage = effective != null && effective.ok(PreflightFamily.ZINSTANT_MESSAGE);
        coverage.neighborFeed = effective != null && effective.ok(PreflightFamily.ZINSTANT_FEED);
        coverage.neighborMessageError = effective == null ? "no preflight"
                : effective.reason(PreflightFamily.ZINSTANT_MESSAGE);
        coverage.neighborFeedError = effective == null ? "no preflight"
                : effective.reason(PreflightFamily.ZINSTANT_FEED);
        DexKitPilotPolicy.Decision decision = DexKitPilotPolicy.decide(coverage);
        applyRow(FEATURE_CACHE, decision.cacheRow);
        if (decision.markScanRow) {
            applyRow(FEATURE_SCAN, decision.scanRow);
        }
        boolean familyOwned = bound && !read.entry.families().isEmpty();
        if (decision.clearCache && !familyOwned) {
            DexKitScanTransport.clearCache(context);
        }
        if (decision.kickScan && host != null && !familyOwned) {
            int previousAttempts = bound && read != null && read.entry != null
                    ? read.entry.partialAttempts() : 0;
            maybeScanInBackground(context, host, previousAttempts);
        }
        return Pilot.fromDecision(decision);
    }

    /** The cold scan reads the same two stable classes the same way, so no restart is needed. */
    static String liveBinder(ClassLoader loader, String anchor) {
        DexKitBridgeRunner.QueryResult declared = DexKitBridgeRunner.reflectMethods(loader,
                DexKitZinstantFingerprint.expectedOwner(anchor), DexKitZinstantFingerprint.RETURN_VOID,
                DexKitZinstantFingerprint.expectedParamCount(anchor));
        if (declared == null) return "";
        DexMatch<String> binder = DexKitScanTransport.zinstantBinder(loader, anchor, declared);
        return binder.resolved() ? binder.get() : "";
    }

    static void applyRow(String feature, DexKitPilotPolicy.Row row) {
        if ("disabled".equals(row.status())) {
            SelfCheckRegistry.markDisabled(feature, row.target());
            return;
        }
        SelfCheckRegistry.markStatus(feature, row.status(), row.target(), row.detail(), row.error());
    }

    static void comparisonMode(Context context) {
        try {
            DexKitScanTransport.HostIdentity host = DexKitScanTransport.hostIdentity(context);
            DexKitScanTransport.CacheRead read = DexKitScanTransport.readCache(context, host);
            if (host == null || read == null || read.entry == null
                    || !DexKitScanTransport.cacheBinds(read.entry, host)) {
                SelfCheckRegistry.markStatus(FEATURE_SCAN, "ok", "standby",
                        "exact profile active; no comparable dexkit result", "");
                return;
            }
            String schemaAd = SymbolSchema.string(context, "symbols.zinstant.ad_bind_method", "");
            String schemaFeed = SymbolSchema.string(context, "symbols.zinstant.feed_bind_method", "");
            boolean adAgree = read.entry.adBind().equals(schemaAd);
            boolean feedAgree = read.entry.feedBind().equals(schemaFeed);
            String detail = "comparison rev " + read.entry.queryRevision()
                    + " ad " + (adAgree ? "agree" : "disagree")
                    + " feed " + (feedAgree ? "agree" : "disagree");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "ok", "comparison", detail, "");
        } catch (Throwable throwable) {
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "ok", "comparison unavailable", "",
                    throwable.getClass().getSimpleName());
        }
    }

    static void maybeScanInBackground(Context context, DexKitScanTransport.HostIdentity host,
                                      int previousPartialAttempts) {
        if (DexKitScanTransport.familyScanKicked()) {
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "pending", "family scan covers",
                    "the extended family scan already resolves the pilot anchors", "");
            return;
        }
        if (!SCAN_DONE_THIS_PROCESS.compareAndSet(false, true)) {
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "pending", "scan already completed",
                    "one discovery session per process", "");
            return;
        }
        if (!SCAN_RUNNING.compareAndSet(false, true)) {
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "pending", "scan already running",
                    "one discovery session per process", "");
            return;
        }
        final Context appContext = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        final DexKitScanTransport.HostIdentity snapshot = host;
        final int previousAttempts = previousPartialAttempts;
        SelfCheckRegistry.markStatus(FEATURE_SCAN, "pending", "scan started",
                "cold scan off the UI thread; cache applies at the next restart", "");
        Thread worker = new Thread(() -> {
            try {
                runScan(appContext, snapshot, previousAttempts);
            } finally {
                SCAN_RUNNING.set(false);
            }
        }, "dexkit-scan");
        worker.setDaemon(true);
        worker.start();
    }

    static void runScan(Context context, DexKitScanTransport.HostIdentity host,
                        int previousPartialAttempts) {
        long started = System.nanoTime();
        try (DexKitScanTransport.ClaimResult claimResult =
                     DexKitScanTransport.claimScan(context, host)) {
            Bundle claim = claimResult.bundle;
            if (claim == null || !claim.getBoolean("allowed", false)) {
                DexKitTrace.startup(host.versionCode(), "pilot_claim", "deferred", started);
                String reason = claim == null ? "scan unavailable"
                        : claim.getString("reason", "scan unavailable");
                if (reason.contains("already in progress")) {
                    SelfCheckRegistry.markStatus(FEATURE_SCAN, "pending",
                            "scan already claimed", "awaiting sibling result", "");
                } else {
                    SelfCheckRegistry.markStatus(FEATURE_SCAN, "stale", reason, "", "");
                }
                return;
            }
            runClaimedScan(context, host, previousPartialAttempts, started);
        }
    }

    private static void runClaimedScan(Context context, DexKitScanTransport.HostIdentity host,
                                       int previousPartialAttempts, long started) {
        String loadError;
        try {
            loadError = DexKitBridgeRunner.ensureLoaded();
        } catch (Throwable throwable) {
            loadError = throwable.getClass().getSimpleName();
        }
        if (loadError != null) {
            DexKitTrace.pilot(host.versionCode(), "native_load_failed", started, null);
            DexKitScanTransport.recordFailure(context, host, "native_load_failed: " + loadError);
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "stale", "native_load_failed",
                    loadError + "; existing fallback policy applies", "");
            return;
        }
        String codeDigest;
        String headerDigest;
        long apkSize;
        try {
            codeDigest = HashUtils.sha256(new File(host.sourceDir()));
            headerDigest = !host.headerDigest().isEmpty()
                    ? host.headerDigest() : HashUtils.apkHeaderDigest(new File(host.sourceDir()));
            apkSize = host.apkSize() > 0L
                    ? host.apkSize() : DexKitScanTransport.fileLength(host.sourceDir());
        } catch (Throwable throwable) {
            DexKitTrace.pilot(host.versionCode(), "apk_hash_failed", started, null);
            DexKitScanTransport.recordFailure(context, host, "apk_hash_failed");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "stale", "apk_hash_failed",
                    throwable.getClass().getSimpleName(), "");
            return;
        }
        DexKitBridgeRunner.QueryResult[] results;
        try {
            results = DexKitBridgeRunner.scanBaseApk(host.sourceDir());
        } catch (Throwable throwable) {
            DexKitTrace.pilot(host.versionCode(), "bridge_failed", started, null);
            DexKitScanTransport.recordFailure(context, host, "bridge_failed");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "failed", "bridge_failed",
                    "", throwable.getClass().getSimpleName());
            return;
        }
        DexMatch<String> ad = DexKitScanTransport.zinstantBinder(
                host.loader(), DexKitZinstantFingerprint.ANCHOR_AD_BIND, results[0]);
        DexMatch<String> feed = DexKitScanTransport.zinstantBinder(
                host.loader(), DexKitZinstantFingerprint.ANCHOR_FEED_BIND, results[1]);
        long durationMs = (System.nanoTime() - started) / 1000000L;
        DexKitPilotPolicy.ScanInputs scanInputs = new DexKitPilotPolicy.ScanInputs();
        scanInputs.adStatus = ad.status();
        scanInputs.adSymbol = ad.value();
        scanInputs.feedStatus = feed.status();
        scanInputs.feedSymbol = feed.value();
        scanInputs.adQueryError = results[0].error;
        scanInputs.feedQueryError = results[1].error;
        scanInputs.matchAd = results[0].matchCount;
        scanInputs.matchFeed = results[1].matchCount;
        scanInputs.versionCode = host.versionCode();
        scanInputs.codeDigest = codeDigest;
        scanInputs.headerDigest = headerDigest;
        scanInputs.lastUpdateTime = host.lastUpdateTime();
        scanInputs.apkSize = apkSize;
        scanInputs.queryRevision = DexKitZinstantFingerprint.QUERY_REVISION;
        scanInputs.resolverFormat = DexKitCache.RESOLVER_FORMAT;
        scanInputs.moduleVersion = BuildConfig.VERSION_CODE;
        scanInputs.durationMs = durationMs;
        scanInputs.scannedAt = System.currentTimeMillis();
        scanInputs.previousPartialAttempts = previousPartialAttempts;
        DexKitPilotPolicy.ScanOutcome outcome =
                DexKitPilotPolicy.resolveScanOutcome(scanInputs);
        if (!outcome.record) {
            DexKitTrace.pilot(host.versionCode(), "query_error", started, null);
            DexKitScanTransport.recordFailure(context, host, outcome.retryReason);
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "stale", outcome.retryReason, "", "");
            return;
        }
        DexKitCache.Entry entry = outcome.entry;
        if (!entry.negative()) {
            List<String> errors = new ArrayList<>();
            if (!SymbolPreflight.checkZinstantDescriptors(host.loader(), entry.adBind(),
                    entry.feedBind(), errors)) {
                DexKitTrace.pilot(host.versionCode(), "preflight_failed", started, null);
                DexKitScanTransport.recordFailure(context, host, "preflight_failed");
                SelfCheckRegistry.markStatus(FEATURE_SCAN, "stale", "preflight_failed",
                        String.join("; ", errors), "");
                return;
            }
        }
        DexKitTrace.pilot(host.versionCode(), entry.negative() ? "no_match"
                : DexKitCache.fullyResolved(entry) ? "resolved" : "partial", started, entry);
        Bundle recorded = DexKitScanTransport.recordCache(context, DexKitCache.serialize(entry));
        if (recorded != null && recorded.getBoolean("recorded", false)) {
            String detail = (entry.negative() ? "confirmed miss " : "cache ready ")
                    + "rev " + entry.queryRevision()
                    + " · " + entry.scanDurationMs() + "ms · ad " + entry.matchAd()
                    + " feed " + entry.matchFeed();
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "pending",
                    entry.negative() ? "no_match" : "cache ready",
                    detail + "; applies at the next restart", "");
        } else if (DexKitScanTransport.reportCacheFallback(context,
                DexKitCache.serialize(entry))) {
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "pending",
                    entry.negative() ? "no_match" : "fallback reported",
                    "scan outcome sent by broadcast; applies after the module records it"
                            + " and Zalo restarts", "");
        } else {
            DexKitScanTransport.recordFailure(context, host, "cache_rejected");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "stale", "cache_rejected",
                    "module process refused the scan result", "");
        }
    }
}
