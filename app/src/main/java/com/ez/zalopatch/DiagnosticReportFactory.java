package com.ez.zalopatch;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/** Maps allowlisted module state to the shared product-neutral intake envelope. */
final class DiagnosticReportFactory {
    private DiagnosticReportFactory() {
    }

    static DiagnosticReportDraft createMetadataOnly(
            Context context, String category, String description) throws Exception {
        return create(context, DiagnosticReportContract.newReportId(), category, description,
                null);
    }

    static DiagnosticReportDraft createCaptured(
            Context context, DiagnosticCaptureManager.FinishedCapture capture) throws Exception {
        if (capture == null) throw new IllegalArgumentException("capture required");
        return create(context, capture.session().reportId(), capture.session().category(),
                capture.session().description(), capture);
    }

    private static DiagnosticReportDraft create(Context context, String reportId, String category,
                                                String description,
                                                DiagnosticCaptureManager.FinishedCapture capture)
            throws Exception {
        if (!DiagnosticReportContract.validReportId(reportId)
                || !DiagnosticReportContract.validCategory(category)
                || !DiagnosticReportContract.validDescription(description)) {
            throw new IllegalArgumentException("invalid diagnostic report");
        }
        TweakStore.initialize(context);
        long createdAt = capture == null ? System.currentTimeMillis() : capture.finishedAtWallMs();
        JSONObject root = new JSONObject();
        root.put("envelopeVersion", 1);
        root.put("reportId", reportId);
        root.put("product", DiagnosticReportContract.PRODUCT);
        root.put("productReportVersion", DiagnosticReportContract.PRODUCT_REPORT_VERSION);
        root.put("createdAtUtc", utc(createdAt));
        root.put("category", category);
        root.put("description", description);
        PackageSnapshot packages = packageSnapshot(context);
        String rootStatus = capture == null
                ? RootAccess.hasFreshCache(context)
                ? RootAccess.cached(context).reportValue() : "not_checked"
                : capture.data().rootAccessStatus();
        root.put("commonMetadata", commonMetadata(context, packages));
        root.put("productMetadata", productMetadata(
                context, packages, rootStatus, capture));
        root.put("capture", captureMetadata(capture, createdAt, rootStatus));
        root.put("rawDiagnostics", rawDiagnostics(context, capture));
        String json = root.toString();
        if (!DiagnosticReportContract.validDraftJson(json)) {
            throw new IllegalArgumentException("invalid or oversized diagnostic report");
        }
        return new DiagnosticReportDraft(reportId, category, description, json);
    }

    static String prettyJson(String json) {
        try {
            return new JSONObject(json).toString(2);
        } catch (Exception ignored) {
            return json == null ? "" : json;
        }
    }

    private static JSONObject commonMetadata(Context context, PackageSnapshot packages)
            throws Exception {
        JSONObject common = new JSONObject();
        common.put("appVersionName", bounded(BuildConfig.VERSION_NAME, 256));
        common.put("appVersionCode", BuildConfig.VERSION_CODE);
        common.put("buildType", bounded(BuildConfig.BUILD_TYPE, 64));
        common.put("manufacturer", bounded(Build.MANUFACTURER, 256));
        common.put("brand", bounded(Build.BRAND, 256));
        common.put("model", bounded(Build.MODEL, 256));
        common.put("device", bounded(Build.DEVICE, 256));
        common.put("product", bounded(Build.PRODUCT, 256));
        common.put("androidRelease", bounded(Build.VERSION.RELEASE, 64));
        common.put("androidApi", Build.VERSION.SDK_INT);
        common.put("androidSecurityPatch", bounded(Build.VERSION.SECURITY_PATCH, 64));
        common.put("androidDisplay", bounded(Build.DISPLAY, 256));
        common.put("androidIncremental", bounded(Build.VERSION.INCREMENTAL, 256));
        common.put("buildFingerprint", bounded(Build.FINGERPRINT, 1024));
        common.put("xiaomiOsProperties", new JSONObject());
        JSONArray locales = new JSONArray();
        android.os.LocaleList configured = context.getResources().getConfiguration().getLocales();
        for (int index = 0; index < configured.size() && index < 8; index++) {
            locales.put(bounded(configured.get(index).toLanguageTag(), 64));
        }
        common.put("locales", locales);
        JSONObject versions = new JSONObject();
        versions.put("zalo_patch", packages.module.toJson());
        versions.put("zalo", packages.zalo.toJson());
        common.put("packageVersions", versions);
        return common;
    }

    private static JSONObject productMetadata(
            Context context, PackageSnapshot packages, String rootStatus,
            DiagnosticCaptureManager.FinishedCapture capture) throws Exception {
        String selectedPackage = reportPackage(context);
        SymbolProfile schema = SymbolSchema.active(context);
        List<SelfCheckData.Row> rows = SelfCheckData.load(context);
        SelfCheckData.Counts counts = SelfCheckData.counts(rows);
        boolean runtimeSelfCheckPresent = SelfCheckData.hasHostRuntime(rows)
                && ZaloArtifactState.currentEvidenceEpoch(context).equals(
                        TweakStore.preferences(context).getString("internal.selfcheck_generation", ""));
        JSONObject product = new JSONObject();
        JSONObject selectedTarget = new JSONObject();
        selectedTarget.put("packageName", bounded(selectedPackage, 256));
        selectedTarget.put("androidUser", ownAndroidUser());
        selectedTarget.put("original", HostPackages.ZALO.equals(selectedPackage));
        product.put("selectedTarget", selectedTarget);
        product.put("debugLoggingEnabled", HookConfig.isDebugEnabled());
        product.put("traceLoggingEnabled", systemPropertyEnabled("debug.zalopatch.trace"));
        product.put("rootAccessStatus", rootStatus);
        RuntimeEnvironment.Snapshot environment = RuntimeEnvironment.current(context);
        product.put("runtimeFramework", environment.framework().value());
        product.put("runtimeMode", environment.loader().wireValue);
        product.put("configOwner", environment.owner().wireValue);
        product.put("runtimeEvidence", bounded(environment.evidence(), 128));
        product.put("runtimeEnvironmentReported", environment.reported());
        FrameworkConfig.ServiceMetadata serviceMeta = FrameworkConfig.serviceMetadata(context);
        JSONObject frameworkService = new JSONObject();
        frameworkService.put("serviceBound", serviceMeta.serviceBound());
        frameworkService.put("apiVersion", serviceMeta.apiVersion());
        frameworkService.put("frameworkName", bounded(serviceMeta.frameworkName(), 128));
        frameworkService.put("frameworkVersion", bounded(serviceMeta.frameworkVersion(), 128));
        frameworkService.put("frameworkVersionCode", serviceMeta.frameworkVersionCode());
        frameworkService.put("remoteCapability", serviceMeta.remoteCapability());
        frameworkService.put("apiProtectionEnabled", serviceMeta.apiProtectionEnabled());
        product.put("frameworkService", frameworkService);
        Context baseModule = HostPackages.base(context);
        java.util.Set<String> registeredClones = HostPackages.additional(baseModule);
        RunningTargetStatus.QueryResult runningQuery = FrameworkConfig.runningTargets(baseModule);
        LsposedScopeHelper.Snapshot scopeSnapshot = LsposedScopeHelper.inspect(baseModule);
        boolean multiUserProfiles = LsposedScopeHelper.hasMultipleUserProfiles(baseModule, runningQuery);
        product.put("configState", buildConfigStateJson(
                SettingsChanges.active(context),
                FrameworkConfig.hasPublishedSnapshot(context),
                FrameworkConfig.usesRemoteTransport()));
        product.put("lsposedScope", buildLsposedScopeJson(
                scopeSnapshot, selectedPackage, multiUserProfiles));
        product.put("runningTargets", buildRunningTargetsJson(
                runningQuery, selectedPackage, BuildConfig.VERSION_CODE, registeredClones));
        product.put("registeredClones", buildRegisteredClonesJson(baseModule, registeredClones));
        product.put("pendingSettingsChanges", SettingsChanges.pendingCount(context));
        product.put("customNotificationRuleCount", NotificationRuleStore.load(context).total());

        JSONObject schemaJson = new JSONObject();
        schemaJson.put("source", bounded(schema.source(), 64));
        schemaJson.put("schemaVersion", schema.schemaVersion());
        schemaJson.put("schemaRevision", schema.schemaRevision());
        schemaJson.put("valid", schema.valid());
        schemaJson.put("validation", bounded(schema.validation(), 1024));
        schemaJson.put("installedZaloVersionCode", schema.installedVersionCode());
        schemaJson.put("profileCount", schema.profileCount());
        schemaJson.put("supportedVersionCodes", bounded(schema.supportedVersionCodes(), 512));
        product.put("symbolSchema", schemaJson);
        product.put("remapEvidence", remapEvidence(context, capture));

        JSONObject countJson = new JSONObject();
        countJson.put("failed", counts.of(SelfCheckStatus.FAILED));
        countJson.put("stale", counts.of(SelfCheckStatus.STALE));
        countJson.put("installedNoHits", counts.of(SelfCheckStatus.INSTALLED_NO_HITS));
        countJson.put("active", counts.of(SelfCheckStatus.ACTIVE));
        countJson.put("disabled", counts.of(SelfCheckStatus.DISABLED));
        countJson.put("other", counts.of(SelfCheckStatus.OTHER));
        product.put("selfCheckCounts", countJson);
        JSONArray selfCheck = new JSONArray();
        for (int index = 0; index < rows.size() && index < 128; index++) {
            SelfCheckData.Row row = rows.get(index);
            JSONObject item = new JSONObject();
            item.put("feature", bounded(row.feature(), 128));
            item.put("status", bounded(row.status(), 32));
            item.put("installCount", Math.max(0, row.installCount()));
            item.put("hitCount", Math.max(0, row.hitCount()));
            // Detail and error-message fields stay out of the report by contract; detail carries
            // free text such as notification channel ids and conversation counts. Evidence a
            // reviewer needs belongs in target, which is a bounded feature descriptor.
            item.put("target", bounded(row.target(), 512));
            JSONObject outcome = OutcomeEvidence.parse(row.detail());
            if (outcome != null) item.put("outcomeEvidence", outcome);
            item.put("updatedAt", Math.max(0L, row.updatedAt()));
            selfCheck.put(item);
        }
        product.put("selfCheckRows", selfCheck);
        JSONArray runtimeTrace = new JSONArray();
        List<JSONObject> traceEvents = RuntimeStatusTraceStore.load(context);
        int traceStart = Math.max(0, traceEvents.size() - 64);
        for (int index = traceStart; index < traceEvents.size(); index++) {
            runtimeTrace.put(traceEvents.get(index));
        }
        product.put("runtimeStatusTrace", runtimeTrace);

        JSONObject setup = new JSONObject();
        setup.put("setupState", setupState(packages.zalo.present, schema.valid(),
                runtimeSelfCheckPresent, counts));
        setup.put("zaloPackagePresent", packages.zalo.present);
        setup.put("symbolSchemaValid", schema.valid());
        setup.put("runtimeSelfCheckPresent", runtimeSelfCheckPresent);
        boolean internetGranted = context.checkSelfPermission(
                android.Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED;
        setup.put("internetPermissionGranted", internetGranted);
        setup.put("rootAccessStatus", rootStatus);
        setup.put("failedCount", counts.of(SelfCheckStatus.FAILED));
        setup.put("staleCount", counts.of(SelfCheckStatus.STALE));
        product.put("setupChecks", setup);
        return product;
    }

    static JSONObject buildConfigStateJson(ConfigSnapshot active, boolean publishedPresent,
                                           boolean usesRemoteTransport) throws Exception {
        JSONObject state = new JSONObject();
        state.put("activeSnapshotModuleVersion", active == null ? 0 : active.moduleVersion());
        state.put("publishedSnapshotPresent", publishedPresent);
        state.put("usesRemoteTransport", usesRemoteTransport);
        return state;
    }

    static JSONObject buildLsposedScopeJson(LsposedScopeHelper.Snapshot scope,
                                            String selectedPackage,
                                            boolean multiUserProfiles) throws Exception {
        JSONObject json = new JSONObject();
        if (scope == null) {
            json.put("status", LsposedScopeHelper.Status.UNAVAILABLE.wireValue);
            json.put("scopeReadable", false);
            json.put("multiUserProfiles", multiUserProfiles);
            json.put("selectedTargetInScope", false);
            json.put("installedTargetCount", 0);
            json.put("inScopeTargetCount", 0);
            json.put("missingTargetCount", 0);
            json.put("missingTargets", new JSONArray());
            json.put("error", "");
            return json;
        }
        int inScopeCount = 0;
        if (scope.scopeReadable()) {
            for (String target : scope.installedTargets()) {
                if (scope.currentScope().contains(target)) inScopeCount++;
            }
        }
        JSONArray missing = new JSONArray();
        for (int index = 0; index < scope.missingTargets().size() && index < 16; index++) {
            missing.put(bounded(scope.missingTargets().get(index), 256));
        }
        json.put("status", scope.status().wireValue);
        json.put("scopeReadable", scope.scopeReadable());
        json.put("multiUserProfiles", multiUserProfiles || scope.multiUserProfiles());
        json.put("selectedTargetInScope", scope.scopeReadable()
                && selectedPackage != null && scope.currentScope().contains(selectedPackage));
        json.put("installedTargetCount", scope.installedTargets().size());
        json.put("inScopeTargetCount", inScopeCount);
        json.put("missingTargetCount", scope.missingTargets().size());
        json.put("missingTargets", missing);
        json.put("error", bounded(sanitizedThrowableType(scope.error()), 128));
        return json;
    }

    static JSONObject buildRunningTargetsJson(RunningTargetStatus.QueryResult query,
                                              String selectedPackage, int moduleVersionCode,
                                              java.util.Set<String> registeredClones)
            throws Exception {
        RunningTargetStatus.Summary summary = RunningTargetStatus.evaluate(
                query, selectedPackage, moduleVersionCode);
        boolean available = query != null && query.available;
        JSONObject json = new JSONObject();
        json.put("available", available);
        json.put("status", summary.state().wireValue);
        json.put("versionMismatch", summary.versionMismatch());
        json.put("matchingCount", summary.matchingTargets().size());
        JSONArray matchingUsers = new JSONArray();
        for (int userId : summary.androidUserIds()) matchingUsers.put(userId);
        json.put("matchingUserIds", matchingUsers);
        java.util.Set<Integer> allUsers = new java.util.TreeSet<>();
        JSONArray targets = new JSONArray();
        int allCount = 0;
        if (available) {
            for (RunningTargetStatus.Target item : query.targets) {
                if (item == null) continue;
                allCount++;
                if (item.androidUserId >= 0) allUsers.add(item.androidUserId);
                if (targets.length() >= 16) continue;
                JSONObject row = new JSONObject();
                row.put("processName", sanitizeTargetProcess(item.processName, registeredClones));
                row.put("androidUserId", item.androidUserId);
                row.put("state", item.state.wireValue);
                row.put("loadedVersionCode", Math.max(0L, item.loadedVersionCode));
                targets.put(row);
            }
        }
        JSONArray allUsersJson = new JSONArray();
        for (int userId : allUsers) allUsersJson.put(userId);
        json.put("allHookedCount", allCount);
        json.put("allHookedUserIds", allUsersJson);
        json.put("targets", targets);
        return json;
    }

    private static String sanitizeTargetProcess(String processName,
                                                java.util.Set<String> registeredClones) {
        if (processName == null || processName.isEmpty()) return "";
        int colon = processName.indexOf(':');
        String pkg = colon < 0 ? processName : processName.substring(0, colon);
        java.util.Set<String> allowed = registeredClones == null
                ? java.util.Collections.emptySet() : registeredClones;
        return HostPackages.allows(allowed, pkg) ? bounded(processName, 256) : "<other>";
    }

    private static JSONArray buildRegisteredClonesJson(Context baseModule,
                                                       java.util.Set<String> registeredClones)
            throws Exception {
        JSONArray clones = new JSONArray();
        if (baseModule == null || registeredClones == null || registeredClones.isEmpty()) {
            return clones;
        }
        for (String clonePkg : registeredClones) {
            if (clones.length() >= 16) break;
            Context cloneCtx = HostPackages.scoped(baseModule, clonePkg);
            PackageVersion ver = installedPackage(baseModule, clonePkg);
            SymbolProfile cloneSchema = SymbolSchema.active(cloneCtx);
            RuntimeEnvironment.Snapshot cloneEnv = RuntimeEnvironment.current(
                    cloneCtx, ver.present ? ver.versionCode : -1L);
            SelfCheckData.Counts cloneCounts;
            try {
                cloneCounts = SelfCheckData.counts(SelfCheckData.load(cloneCtx));
            } catch (Throwable unavailable) {
                cloneCounts = new SelfCheckData.Counts();
            }
            JSONObject item = new JSONObject();
            item.put("packageName", bounded(clonePkg, 256));
            item.put("installed", ver.present);
            item.put("versionName", bounded(ver.versionName, 256));
            item.put("versionCode", ver.versionCode);
            item.put("symbolSchemaValid", cloneSchema.valid());
            item.put("runtimeReported", cloneEnv.reported());
            item.put("runtimeMode", cloneEnv.loader().wireValue);
            item.put("pendingSettingsChanges", SettingsChanges.pendingCount(cloneCtx));
            item.put("selfCheckActive", cloneCounts.of(SelfCheckStatus.ACTIVE));
            item.put("selfCheckStale", cloneCounts.of(SelfCheckStatus.STALE));
            item.put("selfCheckFailed", cloneCounts.of(SelfCheckStatus.FAILED));
            clones.put(item);
        }
        return clones;
    }

    /**
     * Reconciliation stores either one of its own fixed explanations or "Type: message" built from
     * a throwable. Raw exception messages are excluded from reports, so keep only the type half.
     */
    private static String sanitizedErrorType(String error) {
        if (error == null || error.isEmpty()) {
            return "";
        }
        int separator = error.indexOf(": ");
        if (separator <= 0) {
            return error;
        }
        String type = error.substring(0, separator);
        return type.matches("[A-Za-z0-9_.$]+") ? type : "";
    }

    private static String sanitizedThrowableType(String error) {
        if (error == null || error.isEmpty()) {
            return "";
        }
        int separator = error.indexOf(": ");
        String candidate = separator > 0 ? error.substring(0, separator) : error.trim();
        return candidate.matches("[A-Za-z0-9_.$]*(?:Exception|Error|Throwable)") ? candidate : "";
    }

    private static JSONObject remapEvidence(
            Context context, DiagnosticCaptureManager.FinishedCapture capture) throws Exception {
        JSONObject evidence = new JSONObject();
        boolean compatibility = capture != null
                && "compatibility".equals(capture.session().category());
        evidence.put("requestedForReport", compatibility);
        SymbolProfile activeProfile = SymbolSchema.active(context);
        evidence.put("exactBundledProfileMapped", SymbolSchema.bundled(context).valid());
        evidence.put("exactProfileMapped", activeProfile.valid());
        evidence.put("profileSource", bounded(activeProfile.source(), 64));
        long installedVersion = SymbolSchema.installedZaloVersionCode(context);
        long completedVersion = DiagnosticsState.runtimeDiscoveryLastVersionCode(context);
        evidence.put("installedZaloVersionCode", installedVersion);
        evidence.put("lastCompletedVersionCode", completedVersion);
        evidence.put("completedForInstalledVersion",
                installedVersion > 0L && installedVersion == completedVersion);

        JSONObject artifact = new JSONObject();
        try {
            ZaloArtifactIdentity identity = ZaloArtifactIdentity.capture(context, true);
            artifact.put("baseApkSha256", identity.baseApkSha256);
            artifact.put("signerSha256", identity.signerSha256);
            JSONArray splits = new JSONArray();
            for (ZaloArtifactIdentity.Split split : identity.splits) {
                JSONObject item = new JSONObject();
                item.put("name", bounded(split.name(), 256));
                item.put("sha256", split.sha256());
                splits.put(item);
            }
            artifact.put("splits", splits);
        } catch (Exception exception) {
            artifact.put("error", exception.getClass().getSimpleName());
        }
        android.content.SharedPreferences preferences = TweakStore.preferences(context);
        artifact.put("status", bounded(
                preferences.getString(ZaloArtifactState.KEY_STATUS, "pending"), 32));
        artifact.put("matchEvidence", bounded(preferences.getString(
                ZaloArtifactState.KEY_EVIDENCE, ZaloArtifactState.EVIDENCE_UNKNOWN), 32));
        artifact.put("reconciledBaseApkSha256", bounded(
                preferences.getString(ZaloArtifactState.KEY_BASE_SHA256, ""), 64));
        artifact.put("profileRevision",
                preferences.getInt(ZaloArtifactState.KEY_PROFILE_REVISION, 0));
        artifact.put("statusErrorType", bounded(sanitizedErrorType(
                preferences.getString(ZaloArtifactState.KEY_ERROR, "")), 128));
        artifact.put("catalogStatus", bounded(
                preferences.getString(ZaloArtifactState.KEY_CATALOG_STATUS, "missing"), 32));
        artifact.put("reconcileSuppressed", ZaloArtifactState.reconcileSuppressed(context));
        evidence.put("artifact", artifact);

        RemapEvidenceStore.Snapshot stored = RemapEvidenceStore.load(context);
        java.util.LinkedHashSet<String> candidateLines =
                new java.util.LinkedHashSet<>(stored.candidates());
        java.util.LinkedHashSet<String> surfaceLines =
                new java.util.LinkedHashSet<>(stored.surfaces());
        boolean logTruncated = false;
        if (capture != null) {
            collectRemapLines(capture.data().logs(), candidateLines, surfaceLines);
            collectRemapLines(capture.data().lsposedLines(), candidateLines, surfaceLines);
            logTruncated = Boolean.TRUE.equals(
                    capture.data().truncationFlags().get("diagnosticEventsAndLogs"))
                    || Boolean.TRUE.equals(
                    capture.data().truncationFlags().get("lsposedModuleLines"));
        }
        JSONArray candidates = new JSONArray();
        JSONArray surfaces = new JSONArray();
        int evidenceBytes = 0;
        boolean structuredTruncated = false;
        for (String line : candidateLines) {
            String bounded = bounded(line, 8192);
            int bytes = DiagnosticReportContract.utf8Bytes(bounded);
            if (evidenceBytes + bytes > 96 * 1024) {
                structuredTruncated = true;
                break;
            }
            candidates.put(bounded);
            evidenceBytes += bytes;
        }
        for (String line : surfaceLines) {
            String bounded = bounded(line, 8192);
            int bytes = DiagnosticReportContract.utf8Bytes(bounded);
            if (evidenceBytes + bytes > 96 * 1024) {
                structuredTruncated = true;
                break;
            }
            surfaces.put(bounded);
            evidenceBytes += bytes;
        }
        evidence.put("storedEvidenceVersionCode", stored.versionCode());
        evidence.put("structuredEvidencePresent", !stored.candidates().isEmpty()
                || !stored.surfaces().isEmpty());
        evidence.put("candidates", candidates);
        evidence.put("stableSurfaceMetadata", surfaces);
        evidence.put("candidateCount", candidates.length());
        evidence.put("surfaceMetadataCount", surfaces.length());
        evidence.put("sourceLogsTruncated", logTruncated);
        evidence.put("structuredEvidenceTruncated", structuredTruncated);
        evidence.put("complete", compatibility
                && installedVersion > 0L
                && installedVersion == completedVersion
                && stored.versionCode() == installedVersion
                && candidates.length() > 0
                && surfaces.length() > 0
                && !structuredTruncated);
        return evidence;
    }

    private static void collectRemapLines(
            String value, java.util.Set<String> candidates, java.util.Set<String> surfaces) {
        if (value == null || value.isEmpty()) return;
        for (String raw : value.split("\\r?\\n")) {
            int marker = raw.indexOf("[RuntimeDiscovery] ");
            if (marker < 0) continue;
            String line = raw.substring(marker + "[RuntimeDiscovery] ".length()).trim();
            if (line.startsWith("CANDIDATE ")) {
                candidates.add(line);
            } else if (line.startsWith("VIEW ")
                    || line.startsWith("fields ->")
                    || line.startsWith("methods ->")) {
                surfaces.add(line);
            }
        }
    }

    static void collectRemapLinesForTest(
            String value, java.util.Set<String> candidates, java.util.Set<String> surfaces) {
        collectRemapLines(value, candidates, surfaces);
    }

    private static JSONObject captureMetadata(
            DiagnosticCaptureManager.FinishedCapture capture, long finishedAtMs,
            String rootStatus)
            throws Exception {
        JSONObject metadata = new JSONObject();
        if (capture == null) {
            metadata.put("outcome", "not_requested");
            metadata.put("startedAtUtc", JSONObject.NULL);
            metadata.put("finishedAtUtc", utc(finishedAtMs));
            metadata.put("previousDiagnosticLoggingEnabled", JSONObject.NULL);
            metadata.put("rootAccessStatus", rootStatus);
            metadata.put("commandFailures", new JSONArray());
            metadata.put("truncationFlags", new JSONObject());
            return metadata;
        }
        metadata.put("outcome", capture.data().outcome());
        metadata.put("startedAtUtc", utc(capture.session().startedAtWallMs()));
        metadata.put("finishedAtUtc", utc(capture.finishedAtWallMs()));
        metadata.put("previousDiagnosticLoggingEnabled",
                capture.session().debugLoggingManaged()
                        ? capture.session().previousDebugLogging() : JSONObject.NULL);
        metadata.put("rootAccessStatus", capture.data().rootAccessStatus());
        JSONArray failures = new JSONArray();
        for (String failure : capture.data().commandFailures()) failures.put(failure);
        metadata.put("commandFailures", failures);
        JSONObject truncation = new JSONObject();
        for (Map.Entry<String, Boolean> entry : capture.data().truncationFlags().entrySet()) {
            truncation.put(entry.getKey(), entry.getValue());
        }
        metadata.put("truncationFlags", truncation);
        return metadata;
    }

    private static JSONObject rawDiagnostics(
            Context context, DiagnosticCaptureManager.FinishedCapture capture) throws Exception {
        JSONObject raw = new JSONObject();
        raw.put("diagnosticEventsAndLogs", capture == null ? "" : capture.data().logs());
        raw.put("crashExcerpt", capture == null ? "" : capture.data().crashExcerpt());
        raw.put("lsposedModuleLines", capture == null ? "" : capture.data().lsposedLines());
        JSONObject settings = new JSONObject();
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            if (!setting.visible()) continue;
            if (setting instanceof Tweaks.Toggle) {
                settings.put(setting.key(), SettingsStore.getBoolean(context, setting.key()));
            } else if (setting instanceof Tweaks.StringSetting) {
                settings.put(setting.key(), SettingsStore.getString(context, setting.key()));
            } else {
                settings.put(setting.key(), SettingsStore.getInt(context, setting.key()));
            }
        }
        raw.put("runtimeSettings", settings);
        return raw;
    }

    private static PackageSnapshot packageSnapshot(Context context) {
        return new PackageSnapshot(
                new PackageVersion(true, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                installedPackage(context, HostPackages.target(context)));
    }

    static String reportPackage(Context context) {
        return HostPackages.transportHost(context);
    }

    static int ownAndroidUser() {
        try {
            return ZaloInstance.androidUser(android.os.Process.myUid());
        } catch (Throwable unavailable) {
            return -1;
        }
    }

    @SuppressWarnings("deprecation")
    private static PackageVersion installedPackage(Context context, String packageName) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(packageName, 0);
            long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            return new PackageVersion(true, info.versionName == null ? "" : info.versionName,
                    Math.max(0L, code));
        } catch (PackageManager.NameNotFoundException ignored) {
            return new PackageVersion(false, "", 0L);
        }
    }

    static String setupState(
            boolean zaloPresent, boolean schemaValid, boolean runtimeSelfCheckPresent,
            SelfCheckData.Counts counts) {
        if (!zaloPresent || !schemaValid || counts.of(SelfCheckStatus.FAILED) > 0) return "failed";
        if (!runtimeSelfCheckPresent || counts.of(SelfCheckStatus.STALE) > 0) return "warning";
        return "ready";
    }

    private static boolean systemPropertyEnabled(String key) {
        return SystemProps.getBooleanFlag(key);
    }

    private static String bounded(String value, int maxBytes) {
        return DiagnosticReportContract.boundedToken(value, maxBytes);
    }

    private static String utc(long timeMs) {
        SimpleDateFormat format = new SimpleDateFormat(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(timeMs));
    }

    private record PackageSnapshot(PackageVersion module, PackageVersion zalo) {}

    private record PackageVersion(boolean present, String versionName, long versionCode) {
        JSONObject toJson() throws Exception {
            JSONObject json = new JSONObject();
            json.put("present", present);
            json.put("versionName", bounded(versionName, 256));
            json.put("versionCode", versionCode);
            return json;
        }
    }
}
