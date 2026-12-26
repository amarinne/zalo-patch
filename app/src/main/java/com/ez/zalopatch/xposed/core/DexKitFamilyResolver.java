package com.ez.zalopatch.xposed.core;

import android.content.Context;

import com.ez.zalopatch.BuildConfig;
import com.ez.zalopatch.DexKitAdtimaFingerprint;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitCallConfirmFingerprint;
import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.DexKitChatLimitsFingerprint;
import com.ez.zalopatch.DexKitConversationProtectionFingerprint;
import com.ez.zalopatch.DexKitDeletedGroupFingerprint;
import com.ez.zalopatch.DexKitFamilyRetry;
import com.ez.zalopatch.DexKitFamilyState;
import com.ez.zalopatch.DexKitInboxFingerprint;
import com.ez.zalopatch.DexKitMeFingerprint;
import com.ez.zalopatch.DexKitMediaFingerprint;
import com.ez.zalopatch.DexKitNotificationFingerprint;
import com.ez.zalopatch.DexKitOriginalPhotoFingerprint;
import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.DexKitPasscodeFingerprint;
import com.ez.zalopatch.DexKitPilotPolicy;
import com.ez.zalopatch.DexKitReactionSendFingerprint;
import com.ez.zalopatch.DexKitRecallFingerprint;
import com.ez.zalopatch.DexKitRemoteConfigFingerprint;
import com.ez.zalopatch.DexKitStoryAdFingerprint;
import com.ez.zalopatch.DexKitStoryFingerprint;
import com.ez.zalopatch.DexKitTelemetryFingerprint;
import com.ez.zalopatch.DexKitTranslationFingerprint;
import com.ez.zalopatch.DexKitUpdatePopupsFingerprint;
import com.ez.zalopatch.DexKitVideoAdsFingerprint;
import com.ez.zalopatch.DexKitWebviewFingerprint;
import com.ez.zalopatch.DexKitZinstantFingerprint;
import com.ez.zalopatch.DexMatch;
import com.ez.zalopatch.HashUtils;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
    record Result(boolean adopted, SymbolPreflight.Result preflight, Set<PreflightFamily> families,
            Map<String, String> resolved) {
        static Result empty() {
            return new Result(false, null, Collections.emptySet(), new LinkedHashMap<>());
        }
    }

    static Result resolve(Context context, ClassLoader loader, SymbolProfile exact,
                          SymbolPreflight.Result exactPreflight, SymbolProfile fallback) {
        long started = System.nanoTime();
        if (completeExactCoverage(exact, exactPreflight)) {
            DexKitTrace.startup(exact.installedVersionCode(), "exact", "covered", started);
            // Profile syntax alone does not prove coverage. Partial exact profiles
            // leave the remaining families eligible for bound DexKit discovery.
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "disabled", "exact profile in use",
                    "DexKit overlay idle while structural preflight covers every feature family", "");
            return Result.empty();
        }
        DexKitScanTransport.HostIdentity host = DexKitScanTransport.hostIdentity(context);
        if (host == null) {
            DexKitTrace.startup(0, "host", "unavailable", started);
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "host unavailable", "", "");
            return Result.empty();
        }
        DexKitScanTransport.CacheRead read = DexKitScanTransport.readCache(context, host);
        boolean bound = read != null && read.entry != null
                && DexKitScanTransport.cacheBinds(read.entry, host);
        if (!bound) {
            DexKitTrace.startup(host.versionCode(), "cache", read == null ? "unavailable"
                    : read.entry == null ? "miss" : "stale", started);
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
        boolean adOk = checked.adBind().isEmpty()
                || DexKitScanTransport.preflights(loader, checked.adBind(), "");
        boolean feedOk = checked.feedBind().isEmpty()
                || DexKitScanTransport.preflights(loader, "", checked.feedBind());
        if (!adOk || !feedOk) {
            Map<String, DexKitFamilyState.State> states = new LinkedHashMap<>(checked.families());
            DexKitFamilyState.State old = states.get("zinstant");
            states.put("zinstant", new DexKitFamilyState.State("preflight_rejected",
                    old == null ? 0 : old.attempts()));
            checked = new DexKitCache.Entry(checked.versionCode(), checked.codeDigest(),
                    checked.headerDigest(), checked.lastUpdateTime(), checked.apkSize(),
                    checked.queryRevision(), checked.resolverFormat(), checked.moduleVersion(),
                    adOk ? checked.adBind() : "", feedOk ? checked.feedBind() : "", false,
                    "preflight_rejected", checked.matchAd(), checked.matchFeed(),
                    checked.scanDurationMs(), checked.scannedAt(), checked.partialAttempts(),
                    checked.extended(), states);
        }
        Result active = activate(context, loader, host, checked, exact, fallback);
        DexKitTrace.startup(host.versionCode(), "cache", active.adopted ? "adopted" : "rejected", started);
        DexKitTrace.families(checked, Collections.emptySet());
        // Preserve healthy families while recovery runs. The existing provider/mirror
        // claim and global failure backoff still guard every native scan.
        if (read.scanAllowed && !DexKitFamilyRetry.pending(checked).isEmpty()) {
            maybeScanInBackground(context, host, checked, exact, fallback);
        }
        return active;
    }

    static boolean completeExactCoverage(SymbolProfile exact,
                                                 SymbolPreflight.Result checked) {
        if (exact == null || !exact.valid() || checked == null) return false;
        return checked.resolved() == checked.total();
    }

    private static Result activate(Context context, ClassLoader loader,
                                   DexKitScanTransport.HostIdentity host,
                                   DexKitCache.Entry entry, SymbolProfile exact,
                                   SymbolProfile fallback) {
        JSONObject merged = DexKitOverlayPreflight.composeSymbols(exact, fallback, entry.extended(),
                entry.adBind(), entry.feedBind());
        String signer = DexKitOverlayPreflight.signerSha256(context);
        SymbolProfile overlay = SymbolSchema.dexkitOverlayForHooks(
                DexKitOverlay.buildProfile(host.versionCode(), entry.codeDigest(), signer, merged,
                        "static-verified"),
                host.versionCode());
        if (overlay == null) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "overlay invalid", "", "");
            return Result.empty();
        }
        SymbolPreflight.Result preflight = SymbolPreflight.inspect(overlay, loader);
        Set<PreflightFamily> families = DexKitOverlayPreflight.armedFamilies(
                preflight, overlay, loader, entry.extended(), exact);
        if (preflight.resolved() == 0) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "overlay resolved nothing",
                    preflight.breakdown(), "");
            return Result.empty();
        }
        SymbolSchema.adoptForHooks(overlay, host.versionCode());
        int resolved = DexKitOverlay.countResolved(merged, entry.extended());
        SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "ok",
                preflight.resolved() + "/" + preflight.total() + " families, "
                        + resolved + " dexkit anchors",
                preflight.breakdown(), "");
        return new Result(true, preflight, families, new LinkedHashMap<>(entry.extended()));
    }

    private static void maybeScanInBackground(Context context,
                                              DexKitScanTransport.HostIdentity host,
                                              DexKitCache.Entry previous, SymbolProfile exact,
                                              SymbolProfile fallback) {
        if (!DexKitScanTransport.markFamilyScanKicked() || !SCAN_RUNNING.compareAndSet(false, true)) {
            return;
        }
        Context appContext = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "pending", "family scan started",
                "cold scan off the UI thread; applies at the next restart", "");
        Thread worker = new Thread(() -> {
            try {
                runScan(appContext, host, previous, exact, fallback);
            } catch (Throwable throwable) {
                SelfCheckRegistry.markStatus(FEATURE_SCAN, "failed", "family scan threw",
                        throwable.getClass().getSimpleName()
                                + (throwable.getMessage() == null ? "" : " " + throwable.getMessage()), "");
                SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "failed", "family scan threw",
                        throwable.getClass().getSimpleName(), "");
            } finally {
                SCAN_RUNNING.set(false);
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
        DexKitScanTransport.ClaimResult claimResult = DexKitScanTransport.claimScan(context, host);
        android.os.Bundle claim = claimResult.bundle;
        for (int retry = 0; claim != null && !claim.getBoolean("allowed", false)
                && claim.getString("reason", "").contains("already in progress")
                && retry < CLAIM_RETRIES; retry++) {
            claimResult.close();
            // A sibling process may have died holding the slot. The TTL releases it, so a
            // bounded wait-and-retry is enough; without it this process has already spent its
            // single attempt and would report pending forever.
            try {
                Thread.sleep(CLAIM_RETRY_WAIT_MS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
            claimResult = DexKitScanTransport.claimScan(context, host);
            claim = claimResult.bundle;
        }
        try (DexKitScanTransport.ClaimResult heldClaim = claimResult) {
            if (claim == null || !claim.getBoolean("allowed", false)) {
                DexKitTrace.startup(host.versionCode(), "claim", "deferred", started);
                String reason = claim == null ? "scan unavailable"
                        : claim.getString("reason", "scan unavailable");
                boolean inProgress = reason.contains("already in progress");
                SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale",
                        inProgress ? "scan slot held beyond retry" : reason, "", "");
                SelfCheckRegistry.markStatus(FEATURE_SCAN, "stale",
                        inProgress ? "scan slot held beyond retry" : reason, "", "");
                return;
            }
            runClaimedScan(context, host, previous, exact, fallback, pending, started);
        }
    }

    private static final List<String> SCHEDULE_ORDER = Arrays.asList(
            "recall", "original_photo", "stories", "call_recording",
            "bottom_tabs", "inbox", "media", "adtima",
            "video_ads_template", "video_ads_native", "video_ads_photo_item", "video_ads_video_item",
            "video_ads_outstream", "translation", "save_media", "mini_chat", "chat",
            "call_confirm", "conversation_protection", "chat_limits",
            "webview", "zinstant", "telemetry", "me",
            "reaction_send", "story_ads", "passcode", "backup", "remote_config",
            "notifications", "update_popups");

    private static final String VIDEO_ADS_PACKAGE = "com.zing.zalo.shortvideo.ui";

    private record FamilyOutcome(Map<String, String> found, Map<String, String> localStatus,
                                 DexKitCache.Entry pilotEntry, String zinstantStatus) {}

    record ColdScanOutput(DexKitCache.Entry entry,
                          Map<String, DexKitBridgeRunner.QueryResult> stringResults,
                          Map<String, String> anchorStatus,
                          Map<String, String> rawExtended,
                          String errorKind, String errorDetail, long durationMs) {}

    private static final String STORY_PARSE_LONG = "Ljava/lang/Long;->parseLong(Ljava/lang/String;)J";
    private static final String STORY_WRITE_BYTE = "Ljava/io/ByteArrayOutputStream;->write(I)V";

    static ColdScanOutput executeColdScan(Context context, String signerOverride,
                                          DexKitScanTransport.HostIdentity host,
                                          DexKitCache.Entry previous, SymbolProfile exact,
                                          SymbolProfile fallback, Set<String> pending,
                                          long started, boolean calibrateTabs) {
        ExecutorService pool = Executors.newFixedThreadPool(3, runnable -> {
            Thread thread = new Thread(runnable, "dexkit-scan-worker");
            thread.setDaemon(true);
            return thread;
        });
        DexKitBridgeRunner.Session session = null;
        Map<String, DexKitBridgeRunner.QueryResult> publicStrings;
        Map<String, String> anchorStatus;
        Map<String, String> rawExtended;
        DexKitCache.Entry entry;
        try {
            Future<String> digestFuture = pool.submit(
                    () -> HashUtils.sha256(new File(host.sourceDir())));
            String loadError;
            try {
                loadError = DexKitBridgeRunner.ensureLoaded();
            } catch (Throwable throwable) {
                loadError = throwable.getClass().getSimpleName();
            }
            if (loadError != null) {
                return new ColdScanOutput(null, null, null, null, "native_load_failed", loadError,
                        (System.nanoTime() - started) / 1000000L);
            }
            try {
                session = DexKitBridgeRunner.openSession(host.sourceDir(), 4, 2);
            } catch (Throwable ignored) {
                // Defer bridge errors until digestFuture resolves so missing APK reports apk_hash_failed.
            }
            Map<String, DexKitBridgeRunner.QueryResult> allStrings = new LinkedHashMap<>();
            Map<String, DexKitBridgeRunner.ClassQueryResult> allEnums = new LinkedHashMap<>();
            Future<Map<String, DexKitBridgeRunner.ClassQueryResult>> enumFuture = null;
            if (session != null) {
                enumFuture = submitEnumBatch(pool, session, host.sourceDir(), pending);
                allStrings.putAll(runStringBatch(host.sourceDir(), unifiedStringSpecs(pending)));
            }
            String codeDigest;
            try {
                codeDigest = digestFuture.get();
            } catch (Throwable throwable) {
                Throwable cause = throwable instanceof ExecutionException
                        && throwable.getCause() != null ? throwable.getCause() : throwable;
                return new ColdScanOutput(null, null, null, null, "apk_hash_failed",
                        cause.getClass().getSimpleName(), (System.nanoTime() - started) / 1000000L);
            }
            collectEnums(enumFuture, allEnums);
            if (previous != null && !codeDigest.equals(previous.codeDigest())) {
                Set<String> alreadyQueried = pending;
                previous = null;
                pending = DexKitFamilyRetry.pending(null);
                if (session != null) {
                    Set<String> extra = new LinkedHashSet<>(pending);
                    extra.removeAll(alreadyQueried);
                    Future<Map<String, DexKitBridgeRunner.ClassQueryResult>> extraEnumFuture =
                            submitEnumBatch(pool, session, host.sourceDir(), extra);
                    allStrings.putAll(runStringBatch(host.sourceDir(), unifiedStringSpecs(extra)));
                    collectEnums(extraEnumFuture, allEnums);
                }
            }
            publicStrings = new LinkedHashMap<>();
            DexKitBridgeRunner.QueryResult queryErr = new DexKitBridgeRunner.QueryResult(0, "query_error");
            for (String family : REPORTED_STRING_FAMILIES) {
                if (!pending.contains(family)) continue;
                for (DexKitBridgeRunner.StringSpec spec : stringSpecs(family)) {
                    publicStrings.put(spec.id, allStrings.getOrDefault(spec.id, queryErr));
                }
            }
            XpLog.i("ZaloPatch: DexKit family scan matches "
                    + matchSummary(allStrings));

            final DexKitBridgeRunner.Session boundSession = session;
            final DexKitCache.Entry baseEntry = previous;
            final Map<String, DexKitBridgeRunner.QueryResult> stringsView =
                    Collections.unmodifiableMap(allStrings);
            final Map<String, DexKitBridgeRunner.ClassQueryResult> enumsView =
                    Collections.unmodifiableMap(allEnums);

            Future<DexKitBridgeRunner.QueryResult> storySeenFuture = null;
            Future<DexKitBridgeRunner.QueryResult> storySuggestedFuture = null;
            if (pending.contains("stories")) {
                storySeenFuture = pool.submit(() -> withBoundSession(boundSession,
                        () -> scanSingleMethod(host.sourceDir(), storySpec(false))));
                storySuggestedFuture = pool.submit(() -> withBoundSession(boundSession,
                        () -> scanSingleMethod(host.sourceDir(), storySpec(true))));
            }
            Future<DexKitBridgeRunner.QueryResult> videoItemFuture = null;
            if (pending.contains(DexKitVideoAdsFingerprint.Route.PHOTO_ITEM.family())
                    || pending.contains(DexKitVideoAdsFingerprint.Route.VIDEO_ITEM.family())) {
                videoItemFuture = pool.submit(() -> withBoundSession(boundSession,
                        () -> scanSingleMethod(host.sourceDir(),
                                videoAdsSpec(DexKitVideoAdsFingerprint.Route.PHOTO_ITEM))));
            }

            final Future<DexKitBridgeRunner.QueryResult> seenFut = storySeenFuture;
            final Future<DexKitBridgeRunner.QueryResult> sugFut = storySuggestedFuture;
            final Future<DexKitBridgeRunner.QueryResult> itemFut = videoItemFuture;
            Map<String, Future<FamilyOutcome>> futures = new LinkedHashMap<>();
            for (String family : SCHEDULE_ORDER) {
                if (!pending.contains(family)) continue;
                futures.put(family, pool.submit(() -> withBoundSession(boundSession, () ->
                        resolveOneFamily(family, context, host, codeDigest,
                                baseEntry, started, calibrateTabs, stringsView, enumsView,
                                seenFut, sugFut, itemFut))));
            }

            Map<String, DexKitFamilyState.State> states = new LinkedHashMap<>();
            DexKitCache.Entry pilotEntry = previous;
            Map<String, String> extended = new LinkedHashMap<>();
            if (previous != null) {
                states.putAll(previous.families());
                extended.putAll(previous.extended());
            }
            anchorStatus = new LinkedHashMap<>();
            for (String family : DexKitFamilyState.FAMILIES) {
                if (!pending.contains(family)) continue;
                FamilyOutcome outcome;
                try {
                    outcome = futures.get(family).get();
                } catch (Throwable error) {
                    Map<String, String> errStatus = new LinkedHashMap<>();
                    errStatus.put("symbols." + family + ".query", "query_error");
                    outcome = new FamilyOutcome(new LinkedHashMap<>(), errStatus, null, "query_error");
                }
                if ("zinstant".equals(family)) {
                    if (outcome.pilotEntry() != null) {
                        pilotEntry = outcome.pilotEntry();
                    }
                    states.put("zinstant", DexKitFamilyRetry.scanned(
                            states.get("zinstant"), outcome.zinstantStatus()));
                    continue;
                }
                anchorStatus.putAll(outcome.localStatus());
                String status = DexKitFamilyRetry.status(family, outcome.found(), anchorStatus);
                states.put(family, DexKitFamilyRetry.scanned(states.get(family), status));
                DexKitFamilyRetry.mergeScan(extended, outcome.found(), family, status);
            }
            rawExtended = new LinkedHashMap<>(extended);
            entry = DexKitCache.restamp(
                    DexKitFamilyRetry.withStates(
                            DexKitCache.replaceExtended(pilotEntry, extended), states),
                    BuildConfig.VERSION_CODE, DexKitZinstantFingerprint.QUERY_REVISION,
                    DexKitCache.RESOLVER_FORMAT);
        } finally {
            shutdownPool(pool);
            if (session != null) {
                session.close();
            }
        }
        entry = DexKitFamilyRetry.preflight(entry,
                DexKitOverlayPreflight.preflightFilter(context, signerOverride, host,
                        DexKitOverlayPreflight.loaderOf(host), entry, exact, fallback));
        return new ColdScanOutput(entry, publicStrings, anchorStatus, rawExtended, "", "",
                (System.nanoTime() - started) / 1000000L);
    }

    private static <T> T withBoundSession(DexKitBridgeRunner.Session session, Callable<T> task)
            throws Exception {
        DexKitBridgeRunner.bindSession(session);
        try {
            return task.call();
        } finally {
            DexKitBridgeRunner.unbindSession();
        }
    }

    private static void shutdownPool(ExecutorService pool) {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(5, TimeUnit.SECONDS)) {
                pool.shutdownNow();
                pool.awaitTermination(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException interrupted) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static Future<Map<String, DexKitBridgeRunner.ClassQueryResult>> submitEnumBatch(
            ExecutorService pool, DexKitBridgeRunner.Session session, String apkPath,
            Set<String> families) {
        List<DexKitBridgeRunner.EnumSpec> specs = batchEnumSpecs(families);
        if (specs.isEmpty()) return null;
        return pool.submit(() -> withBoundSession(session,
                () -> DexKitBridgeRunner.findEnumsUsingStrings(apkPath, specs)));
    }

    private static void collectEnums(
            Future<Map<String, DexKitBridgeRunner.ClassQueryResult>> future,
            Map<String, DexKitBridgeRunner.ClassQueryResult> out) {
        if (future == null) return;
        try {
            out.putAll(future.get());
        } catch (Throwable ignored) {
            // Individual resolvers will retry or record query_error.
        }
    }

    private static List<DexKitBridgeRunner.EnumSpec> batchEnumSpecs(Set<String> families) {
        List<DexKitBridgeRunner.EnumSpec> specs = new ArrayList<>();
        if (families.contains("media")) {
            specs.add(new DexKitBridgeRunner.EnumSpec("media.states",
                    DexKitMediaFingerprint.STATE_EXPIRED,
                    DexKitMediaFingerprint.STATE_NOT_EXPIRED));
        }
        if (families.contains("original_photo")) {
            specs.add(new DexKitBridgeRunner.EnumSpec("orig.quality",
                    "STANDARD", "HD", "ORIGINAL"));
        }
        return specs;
    }

    private static Map<String, DexKitBridgeRunner.QueryResult> runStringBatch(
            String apkPath, List<DexKitBridgeRunner.StringSpec> specs) {
        if (specs.isEmpty()) return new LinkedHashMap<>();
        try {
            return DexKitBridgeRunner.scanStrings(apkPath, specs);
        } catch (Throwable throwable) {
            Map<String, DexKitBridgeRunner.QueryResult> errors = new LinkedHashMap<>();
            for (DexKitBridgeRunner.StringSpec spec : specs) {
                errors.put(spec.id, new DexKitBridgeRunner.QueryResult(0, "query_error"));
            }
            return errors;
        }
    }

    private static DexKitBridgeRunner.QueryResult scanSingleMethod(
            String apkPath, DexKitBridgeRunner.MethodSpec spec) {
        try {
            return DexKitBridgeRunner.scanMethods(apkPath, Collections.singletonList(spec))
                    .getOrDefault(spec.id, new DexKitBridgeRunner.QueryResult(0, "query_error"));
        } catch (Throwable throwable) {
            return new DexKitBridgeRunner.QueryResult(0, "query_error");
        }
    }

    private static final Map<String, List<DexKitBridgeRunner.StringSpec>> STRING_SPECS_BY_FAMILY =
            buildUnifiedStringSpecs();
    /** Families whose raw string match counts appear in the scan summary. */
    private static final List<String> REPORTED_STRING_FAMILIES =
            Arrays.asList("passcode", "backup", "remote_config", "telemetry");

    /** The command number plus the serializer's stable payload write and story-id parse. */
    static DexKitBridgeRunner.MethodSpec storySpec(boolean suggested) {
        return new DexKitBridgeRunner.MethodSpec(
                suggested ? DexKitStoryFingerprint.QUERY_SUGGESTED : DexKitStoryFingerprint.QUERY_SEEN,
                null, "void", null)
                .params(DexKitStoryFingerprint.parameterNames(suggested))
                .modifiers(java.lang.reflect.Modifier.PUBLIC)
                .number(suggested ? DexKitStoryFingerprint.SUGGESTED_COMMAND
                        : DexKitStoryFingerprint.SEEN_COMMAND)
                .invoke(STORY_PARSE_LONG, STORY_WRITE_BYTE);
    }

    static DexKitBridgeRunner.MethodSpec videoAdsSpec(DexKitVideoAdsFingerprint.Route route) {
        return new DexKitBridgeRunner.MethodSpec(
                route.query(), null, route.returnType, route.parameters.size())
                .name(route.semanticMethod).pkg(VIDEO_ADS_PACKAGE);
    }

    private static DexKitBridgeRunner.StringSpec ss(String id, String value, boolean invokes, boolean exact) {
        return new DexKitBridgeRunner.StringSpec(id, value, invokes, exact);
    }

    private static DexKitBridgeRunner.StringSpec ss(String id, List<String> values,
            String ret, Integer params, String name) {
        return new DexKitBridgeRunner.StringSpec(id, values, false, true, ret, params, name);
    }

    private static Map<String, List<DexKitBridgeRunner.StringSpec>> buildUnifiedStringSpecs() {
        Map<String, List<DexKitBridgeRunner.StringSpec>> m = new LinkedHashMap<>();
        m.put("passcode", Collections.singletonList(ss(DexKitPasscodeFingerprint.QUERY_PASSCODE_CALLERS,
                DexKitPasscodeFingerprint.PASSCODE_KEY, true, false)));
        m.put("backup", Collections.singletonList(ss(DexKitPasscodeFingerprint.QUERY_BACKUP_CALLERS,
                DexKitPasscodeFingerprint.BACKUP_KEY_PREFIX, true, false)));
        m.put("remote_config", Arrays.asList(
                ss(DexKitRemoteConfigFingerprint.QUERY_STORY_CALLERS, DexKitRemoteConfigFingerprint.STORY_KEY, true, true),
                ss(DexKitRemoteConfigFingerprint.QUERY_COMMUNITY_CALLERS, DexKitRemoteConfigFingerprint.COMMUNITY_KEY, true, true)));
        List<DexKitBridgeRunner.StringSpec> telemetry = new ArrayList<>();
        for (String table : DexKitTelemetryFingerprint.labelTables().values()) {
            telemetry.add(ss(DexKitTelemetryFingerprint.QUERY_TABLE_PREFIX + table, "FROM " + table, false, false));
        }
        m.put("telemetry", telemetry);
        m.put("story_ads", Collections.singletonList(
                ss(DexKitStoryAdFingerprint.QUERY_BIND, DexKitStoryAdFingerprint.MARKERS, "void", null, null)));
        m.put("chat", Arrays.asList(
                ss(DexKitChatFingerprint.QUERY_ACK_METHODS, Arrays.asList(
                        DexKitChatFingerprint.ACK_LOG_MARKER, DexKitChatFingerprint.REPOSITORY_TAG), "void", 4, null),
                ss(DexKitChatFingerprint.QUERY_TYPING_USE_CASE,
                        Collections.singletonList(DexKitChatFingerprint.TYPING_USE_CASE_TAG), "void", 2, null),
                ss("chat.manager", "SendSeenManager", false, false),
                ss(DexKitChatFingerprint.QUERY_SEEN_TRANSPORT,
                        Collections.singletonList(DexKitChatFingerprint.SEEN_TRANSPORT_TAG), "void", 5, null),
                ss(DexKitChatFingerprint.QUERY_ONLINE_PREF,
                        Collections.singletonList(DexKitChatFingerprint.ONLINE_PREF_LITERAL), "boolean", 0, null)));
        m.put("adtima", Collections.singletonList(ss(DexKitAdtimaFingerprint.QUERY_OFFLINE_WINDOW,
                Collections.singletonList(DexKitAdtimaFingerprint.OFFLINE_WINDOW_LITERAL), "boolean", 0, null)));
        for (DexKitVideoAdsFingerprint.Route r : Arrays.asList(
                DexKitVideoAdsFingerprint.Route.OUTSTREAM, DexKitVideoAdsFingerprint.Route.TEMPLATE)) {
            m.put(r.family(), Collections.singletonList(
                    ss(r.query(), DexKitVideoAdsFingerprint.strings(r), r.returnType, r.parameters.size(), null)));
        }
        m.put("inbox", Arrays.asList(
                ss(DexKitInboxFingerprint.QUERY_MEDIA_BOX_UID,
                        Collections.singletonList(DexKitInboxFingerprint.MEDIA_BOX_SENTINEL), "java.lang.String", 0, null),
                ss(DexKitInboxFingerprint.QUERY_BIZ_BOX_UID,
                        Collections.singletonList(DexKitInboxFingerprint.BIZ_BOX_SENTINEL), "java.lang.String", 0, null),
                ss(DexKitDeletedGroupFingerprint.QUERY_TABLE_OWNERS, DexKitDeletedGroupFingerprint.TABLE, false, false),
                ss("inbox.seen_oa_msg", "seen_oa_msg", false, false)));
        m.put("update_popups", Arrays.asList(
                ss(DexKitUpdatePopupsFingerprint.QUERY_REVIEW,
                        DexKitUpdatePopupsFingerprint.REVIEW_STRINGS, "boolean", 1, null),
                ss(DexKitUpdatePopupsFingerprint.QUERY_UPDATE_PUSH,
                        DexKitUpdatePopupsFingerprint.UPDATE_PUSH_STRINGS, "void", 1, null),
                ss(DexKitUpdatePopupsFingerprint.QUERY_UPDATE_BADGE,
                        DexKitUpdatePopupsFingerprint.UPDATE_BADGE_STRINGS, "boolean", 0, null)));
        m.put("original_photo", Arrays.asList(
                ss("orig.quality", DexKitOriginalPhotoFingerprint.QUALITY_PROPERTY, false, false),
                ss("orig.remembered", DexKitOriginalPhotoFingerprint.REMEMBERED_QUALITY, false, false),
                ss("orig.outgoing", DexKitOriginalPhotoFingerprint.PHOTO_PROVIDER, false, false),
                ss("orig.share", DexKitOriginalPhotoFingerprint.SHARE_PHOTOS, true, false),
                ss("orig.camera_state", DexKitOriginalPhotoFingerprint.CAMERA_STATE, false, false)));
        m.put("recall", Arrays.asList(
                ss("recall.writer", DexKitRecallFingerprint.WRITER_LITERAL, false, false),
                ss("recall.preview", DexKitRecallFingerprint.PREVIEW_LITERAL, false, false),
                ss("recall.compact", "ChatContent{msgID=", false, false)));
        m.put("translation", Arrays.asList(
                ss("trans.slot.init", DexKitTranslationFingerprint.SLOT_STRINGS, "void", 1, null),
                ss("trans.entry.toString", DexKitTranslationFingerprint.ENTRY_STRINGS, "java.lang.String", 0, "toString"),
                ss("trans.hide", Collections.singletonList(DexKitTranslationFingerprint.HIDE_LITERAL), "void", 1, null),
                ss("trans.change_lang", DexKitTranslationFingerprint.CHANGE_LANG_STRINGS, "void", 1, null),
                ss("trans.ctrl_lang_key", Collections.singletonList(DexKitTranslationFingerprint.LANG_KEY_LITERAL), "boolean", 1, null),
                ss("recall.compact", "ChatContent{msgID=", false, false)));
        m.put("mini_chat", Collections.singletonList(
                ss("mini_chat.task", Collections.singletonList("MiniChatController"), "void", 0, null)));
        m.put("notifications", Collections.singletonList(
                ss(DexKitNotificationFingerprint.QUERY_INPUT_HOLDER,
                        DexKitNotificationFingerprint.MARKERS, "java.lang.String", 0, "toString")));
        m.put("call_confirm", Arrays.asList(
                ss(DexKitCallConfirmFingerprint.QUERY_MAKE_CALL,
                        Collections.singletonList(DexKitCallConfirmFingerprint.MAKE_CALL_MARKER),
                        "void", 4, null),
                ss(DexKitCallConfirmFingerprint.QUERY_GROUP_CALL,
                        DexKitCallConfirmFingerprint.GROUP_CALL_MARKERS, "void", 0, null),
                ss(DexKitCallConfirmFingerprint.QUERY_JOIN_GROUP_CALL,
                        DexKitCallConfirmFingerprint.JOIN_GROUP_CALL_MARKERS, "void", 5, null)));
        m.put("conversation_protection", Collections.singletonList(
                ss(DexKitConversationProtectionFingerprint.QUERY_SCREENSHOT_GUARD,
                        Collections.singletonList(DexKitConversationProtectionFingerprint.SCREENSHOT_GUARD_MARKER),
                        "void", 1, null)));
        m.put("chat_limits", Arrays.asList(
                ss(DexKitChatLimitsFingerprint.QUERY_QM_CAP,
                        Collections.singletonList(DexKitChatLimitsFingerprint.QUICK_MESSAGE_MAX_COUNT_KEY),
                        "boolean", 0, null),
                ss(DexKitChatLimitsFingerprint.QUERY_QM_LIMIT,
                        Collections.singletonList(DexKitChatLimitsFingerprint.QUICK_MESSAGE_MAX_COUNT_KEY),
                        "int", 0, null)));
        return m;
    }

    static List<DexKitBridgeRunner.StringSpec> stringSpecs(String family) {
        return STRING_SPECS_BY_FAMILY.getOrDefault(family, Collections.emptyList());
    }

    private static List<DexKitBridgeRunner.StringSpec> unifiedStringSpecs(Set<String> families) {
        List<DexKitBridgeRunner.StringSpec> specs = new ArrayList<>();
        for (String family : families) specs.addAll(stringSpecs(family));
        return specs;
    }

    /** Resolvers that throw IllegalArgumentException with a semantic status instead of a query failure. */
    private static final Set<String> STATE_REPORTING_FAMILIES = Set.of("original_photo", "mini_chat",
            "translation", "call_confirm", "conversation_protection", "chat_limits", "save_media");

    private static FamilyOutcome resolveOneFamily(
            String family, Context context, DexKitScanTransport.HostIdentity host,
            String codeDigest, DexKitCache.Entry previous, long started,
            boolean calibrateTabs, Map<String, DexKitBridgeRunner.QueryResult> allStrings,
            Map<String, DexKitBridgeRunner.ClassQueryResult> allEnums,
            Future<DexKitBridgeRunner.QueryResult> storySeenFuture,
            Future<DexKitBridgeRunner.QueryResult> storySuggestedFuture,
            Future<DexKitBridgeRunner.QueryResult> videoItemFuture) {
        Map<String, String> found = new LinkedHashMap<>();
        Map<String, String> localStatus = new LinkedHashMap<>();
        try {
            switch (family) {
                case "zinstant": return resolveZinstantFamily(host, codeDigest, previous, started);
                case "webview": {
                    ClassLoader loader = DexKitOverlayPreflight.loaderOf(host);
                    String companion = DexKitSystemResolvers.companionFieldType(loader);
                    Map<String, DexKitBridgeRunner.QueryResult> wr = new LinkedHashMap<>();
                    wr.put(DexKitWebviewFingerprint.ANCHOR_REDIRECT, DexKitBridgeRunner.reflectOrScan(
                            host.sourceDir(), loader, new DexKitBridgeRunner.MethodSpec(
                                    DexKitWebviewFingerprint.ANCHOR_REDIRECT,
                                    DexKitWebviewFingerprint.OWNER_WEB_VIEW,
                                    DexKitWebviewFingerprint.TYPE_URI, 1)));
                    wr.put(DexKitWebviewFingerprint.ANCHOR_DISPATCH, DexKitBridgeRunner.reflectOrScan(
                            host.sourceDir(), loader, new DexKitBridgeRunner.MethodSpec(
                                    DexKitWebviewFingerprint.ANCHOR_DISPATCH,
                                    companion.isEmpty() ? null : companion,
                                    DexKitWebviewFingerprint.TYPE_VOID, 6)));
                    found = DexKitSystemResolvers.resolveWebview(host, wr, localStatus);
                    break;
                }
                case "passcode":
                case "backup": found = DexKitSystemResolvers.resolvePasscode(allStrings, localStatus); break;
                case "remote_config": found = DexKitSystemResolvers.resolveRemoteConfig(allStrings, localStatus); break;
                case "telemetry": {
                    DexKitBridgeRunner.QueryResult acc = DexKitBridgeRunner.reflectOrScan(
                            host.sourceDir(), DexKitOverlayPreflight.loaderOf(host),
                            new DexKitBridgeRunner.MethodSpec(DexKitTelemetryFingerprint.QUERY_ACCESSORS,
                                    DexKitTelemetryFingerprint.OWNER_DB_IMPL, null, 0));
                    found = DexKitSystemResolvers.resolveTelemetry(
                            Collections.singletonMap(DexKitTelemetryFingerprint.QUERY_ACCESSORS, acc),
                            allStrings, localStatus);
                    break;
                }
                case "bottom_tabs": found = DexKitBottomTabsResolver.resolve(context, host, localStatus, calibrateTabs); break;
                case "me": {
                    Map<String, DexKitBridgeRunner.QueryResult> mr = new LinkedHashMap<>();
                    mr.put(DexKitMeFingerprint.QUERY_BUILDERS, DexKitBridgeRunner.reflectOrScan(
                            host.sourceDir(), DexKitOverlayPreflight.loaderOf(host),
                            new DexKitBridgeRunner.MethodSpec(DexKitMeFingerprint.QUERY_BUILDERS,
                                    DexKitMeFingerprint.OWNER_TAB_ME, null, 1)));
                    mr.put(DexKitMeFingerprint.QUERY_FULL_ZINSTANT_PREDICATE, scanSingleMethod(
                            host.sourceDir(), new DexKitBridgeRunner.MethodSpec(
                                    DexKitMeFingerprint.QUERY_FULL_ZINSTANT_PREDICATE,
                                    DexKitMeFingerprint.OWNER_TAB_ME, "boolean", 0)
                                    .string(DexKitMeFingerprint.FULL_ZINSTANT_CONFIG_KEY)));
                    found = DexKitSystemResolvers.resolveMe(mr, localStatus);
                    break;
                }
                case "inbox": found = DexKitInboxResolver.resolve(host, allStrings, localStatus); break;
                case "call_recording": found = DexKitSystemResolvers.resolveCallCallback(host, localStatus); break;
                case "original_photo": found = DexKitOriginalPhotoResolver.resolve(host, allStrings, allEnums, localStatus); break;
                case "media": found = DexKitSystemResolvers.resolveMediaState(host, allEnums, localStatus); break;
                case "story_ads": found = DexKitAdsResolvers.resolveStoryAds(DexKitOverlayPreflight.loaderOf(host), allStrings, localStatus); break;
                case "notifications": found = DexKitSystemResolvers.resolveNotifications(DexKitOverlayPreflight.loaderOf(host), allStrings, localStatus); break;
                case "chat": found = DexKitMessagingResolvers.resolveChat(host, allStrings, allStrings, localStatus); break;
                case "reaction_send": {
                    ClassLoader loader = DexKitOverlayPreflight.loaderOf(host);
                    String listener = DexKitReactionSendFingerprint.listenerClassOf(loader);
                    Map<String, DexKitBridgeRunner.QueryResult> rr = listener.isEmpty()
                            ? new LinkedHashMap<>()
                            : Collections.singletonMap(DexKitReactionSendFingerprint.QUERY_LISTENER_CALLBACK,
                                    DexKitBridgeRunner.reflectOrScan(host.sourceDir(), loader,
                                            new DexKitBridgeRunner.MethodSpec(
                                                    DexKitReactionSendFingerprint.QUERY_LISTENER_CALLBACK,
                                                    listener, "void", 2)));
                    found = DexKitMessagingResolvers.resolveReactionSend(host, rr, localStatus);
                    break;
                }
                case "recall": found = DexKitRecallResolver.resolve(host, allStrings, localStatus); break;
                case "mini_chat": found = DexKitMiniChatResolver.resolve(host, allStrings, localStatus); break;
                case "translation": found = DexKitTranslationResolver.resolve(host, allStrings, localStatus); break;
                case "call_confirm": found = DexKitChatErgonomicsResolvers.resolveCallConfirm(host, allStrings, localStatus); break;
                case "conversation_protection": found = DexKitChatErgonomicsResolvers.resolveConversationProtection(host, allStrings, localStatus); break;
                case "chat_limits": found = DexKitChatErgonomicsResolvers.resolveChatLimits(host, allStrings, localStatus); break;
                case "save_media": found = DexKitSaveMediaResolver.resolve(host, localStatus); break;
                case "stories": {
                    Map<String, DexKitBridgeRunner.QueryResult> sr = new LinkedHashMap<>();
                    sr.put(DexKitStoryFingerprint.QUERY_SEEN, storySeenFuture.get());
                    sr.put(DexKitStoryFingerprint.QUERY_SUGGESTED, storySuggestedFuture.get());
                    found = DexKitMessagingResolvers.resolveStoryRequests(sr, localStatus);
                    break;
                }
                case "adtima": found = DexKitAdsResolvers.resolveAdtima(host.sourceDir(), allStrings, localStatus); break;
                case "update_popups": found = DexKitSystemResolvers.resolveUpdatePopups(allStrings, localStatus); break;
                default:
                    found = resolveVideoAdsFamily(family, host, allStrings, videoItemFuture, localStatus);
                    break;
            }
        } catch (Throwable error) {
            if (error instanceof IllegalArgumentException && STATE_REPORTING_FAMILIES.contains(family)) {
                localStatus.put("symbols." + family + ".state", error.getMessage());
            } else {
                localStatus.put("symbols." + family + ".query", "query_error");
            }
        }
        return new FamilyOutcome(found, localStatus, null, "");
    }

    private static FamilyOutcome resolveZinstantFamily(DexKitScanTransport.HostIdentity host,
            String codeDigest, DexKitCache.Entry previous, long started) {
        ClassLoader loader = DexKitOverlayPreflight.loaderOf(host);
        Map<String, DexKitBridgeRunner.QueryResult> zr = new LinkedHashMap<>();
        for (String anchor : new String[]{
                DexKitZinstantFingerprint.ANCHOR_AD_BIND,
                DexKitZinstantFingerprint.ANCHOR_FEED_BIND}) {
            zr.put(anchor, DexKitBridgeRunner.reflectOrScan(host.sourceDir(), loader,
                    new DexKitBridgeRunner.MethodSpec(anchor,
                            DexKitZinstantFingerprint.expectedOwner(anchor),
                            DexKitZinstantFingerprint.RETURN_VOID,
                            DexKitZinstantFingerprint.expectedParamCount(anchor))));
        }
        DexKitPilotPolicy.ScanInputs inputs = zinstantInputs(host, codeDigest, zr,
                previous == null ? 0 : previous.partialAttempts(), started);
        boolean queryError = !inputs.adQueryError.isEmpty() || !inputs.feedQueryError.isEmpty();
        DexKitCache.Entry pilot = DexKitFamilyRetry.pilotResult(inputs, previous);
        String status = queryError ? "query_error"
                : (inputs.adStatus.startsWith("ambiguous") || inputs.feedStatus.startsWith("ambiguous"))
                ? "ambiguous" : DexKitCache.fullyResolved(pilot) ? "resolved" : "no_match";
        return new FamilyOutcome(new LinkedHashMap<>(), new LinkedHashMap<>(), pilot, status);
    }

    private static Map<String, String> resolveVideoAdsFamily(String family,
            DexKitScanTransport.HostIdentity host, Map<String, DexKitBridgeRunner.QueryResult> allStrings,
            Future<DexKitBridgeRunner.QueryResult> videoItemFuture, Map<String, String> localStatus)
            throws Exception {
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            if (!family.equals(route.family())) continue;
            DexKitBridgeRunner.QueryResult q = (route == DexKitVideoAdsFingerprint.Route.OUTSTREAM
                    || route == DexKitVideoAdsFingerprint.Route.TEMPLATE) ? allStrings.get(route.query())
                    : route.item() ? videoItemFuture.get()
                    : scanSingleMethod(host.sourceDir(), videoAdsSpec(route));
            return DexKitAdsResolvers.resolveVideoAds(host, route,
                    Collections.singletonMap(route.query(), q), localStatus);
        }
        return new LinkedHashMap<>();
    }

    private static void runClaimedScan(Context context, DexKitScanTransport.HostIdentity host,
                                       DexKitCache.Entry previous, SymbolProfile exact,
                                       SymbolProfile fallback, Set<String> pending, long started) {
        ColdScanOutput out = executeColdScan(context, null, host, previous, exact, fallback, pending, started, true);
        if (previous != null && out.entry() != null && !previous.codeDigest().equals(out.entry().codeDigest())) {
            pending = DexKitFamilyRetry.pending(null);
        }
        XpLog.i(DexKitTrace.summary(host.versionCode(), "scan",
                out.errorKind().isEmpty() ? "complete" : out.errorKind(), 1, out.durationMs()));
        if (!out.errorKind().isEmpty()) {
            DexKitScanTransport.recordFailure(context, host,
                    "native_load_failed".equals(out.errorKind()) ? out.errorKind() + ": " + out.errorDetail() : out.errorKind());
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", out.errorKind(), out.errorDetail(), "");
            return;
        }
        DexKitCache.Entry entry = out.entry();
        DexKitTrace.families(entry, pending);
        android.os.Bundle recorded = DexKitScanTransport.recordCache(context, DexKitCache.serialize(entry));
        String summary = describe(entry, out.stringResults(), out.anchorStatus());
        if (recorded != null && recorded.getBoolean("recorded", false)) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "pending", "cache ready",
                    summary + "; applies at the next restart", "");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "ok", "family scan complete",
                    summary + "; recorded, applies at the next restart", "");
        } else if (DexKitScanTransport.reportCacheFallback(context, DexKitCache.serialize(entry))) {
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "pending", "fallback reported",
                    summary + "; sent by broadcast, applies after the module records it and Zalo restarts", "");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "ok", "family scan complete",
                    summary + "; delivered by broadcast", "");
        } else {
            DexKitScanTransport.recordFailure(context, host, "cache_rejected");
            SelfCheckRegistry.markStatus(FEATURE_OVERLAY, "stale", "cache_rejected", "", "");
            SelfCheckRegistry.markStatus(FEATURE_SCAN, "failed", "cache_rejected", summary, "");
        }
    }

    private static DexKitPilotPolicy.ScanInputs zinstantInputs(
            DexKitScanTransport.HostIdentity host, String codeDigest,
            Map<String, DexKitBridgeRunner.QueryResult> results,
            int previousPartialAttempts, long started) {
        DexKitBridgeRunner.QueryResult missing = new DexKitBridgeRunner.QueryResult(0, "not run");
        DexKitBridgeRunner.QueryResult ad = results.getOrDefault(DexKitZinstantFingerprint.ANCHOR_AD_BIND, missing);
        DexKitBridgeRunner.QueryResult feed = results.getOrDefault(DexKitZinstantFingerprint.ANCHOR_FEED_BIND, missing);
        DexMatch<String> adMatch = DexKitScanTransport.zinstantBinder(
                host.loader(), DexKitZinstantFingerprint.ANCHOR_AD_BIND, ad);
        DexMatch<String> feedMatch = DexKitScanTransport.zinstantBinder(
                host.loader(), DexKitZinstantFingerprint.ANCHOR_FEED_BIND, feed);
        DexKitPilotPolicy.ScanInputs inputs = new DexKitPilotPolicy.ScanInputs();
        inputs.adStatus = adMatch.status(); inputs.adSymbol = adMatch.value();
        inputs.feedStatus = feedMatch.status(); inputs.feedSymbol = feedMatch.value();
        inputs.adQueryError = ad.error; inputs.feedQueryError = feed.error;
        inputs.matchAd = ad.matchCount; inputs.matchFeed = feed.matchCount;
        inputs.versionCode = host.versionCode(); inputs.codeDigest = codeDigest;
        inputs.headerDigest = !host.headerDigest().isEmpty()
                ? host.headerDigest() : DexKitScanTransport.computeHeaderDigest(host.sourceDir());
        inputs.lastUpdateTime = host.lastUpdateTime();
        inputs.apkSize = host.apkSize() > 0L
                ? host.apkSize() : DexKitScanTransport.fileLength(host.sourceDir());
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
        int extended = entry.extended().size();
        java.util.StringJoiner statuses = new java.util.StringJoiner(" ");
        if (anchorStatus != null) {
            for (Map.Entry<String, String> item : anchorStatus.entrySet()) {
                if (!"resolved".equals(item.getValue())) statuses.add(shortAnchor(item.getKey()) + "=" + item.getValue());
            }
        }
        String failures = statuses.length() == 0 ? "all resolved" : statuses.toString();
        return (entry.negative() ? "confirmed miss " : "cache ready ")
                + "rev " + entry.queryRevision() + " · ad " + entry.matchAd()
                + " feed " + entry.matchFeed() + " · +" + extended + " family anchors · "
                + matchSummary(stringResults) + " · " + failures;
    }

    private static String shortAnchor(String path) {
        return path.substring(path.lastIndexOf('.') + 1);
    }

    private static String matchSummary(Map<String, DexKitBridgeRunner.QueryResult> results) {
        java.util.StringJoiner summary = new java.util.StringJoiner(" ");
        results.forEach((id, result) -> summary.add(id + "=" + result.matchCount));
        return summary.toString();
    }
}
