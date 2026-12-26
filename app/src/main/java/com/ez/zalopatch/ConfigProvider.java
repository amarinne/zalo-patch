package com.ez.zalopatch;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.UriMatcher;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Binder;
import android.os.Process;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Function;

public final class ConfigProvider extends ContentProvider {
    public static final String AUTHORITY = ModuleIpcContract.AUTHORITY;
    public static final Uri URI = ModuleIpcContract.prefsUri();
    private static final String HOST_PACKAGE = ModuleIpcContract.PARAM_HOST_PACKAGE;
    private static final String SELF_CHECK_PREFIX = "selfcheck.";
    private static final String KEY_SELF_CHECK_GENERATION = "internal.selfcheck_generation";
    private static final String KEY_SELF_CHECK_RUN_ID = "internal.selfcheck_run_id";
    private static final Object SELF_CHECK_LOCK = new Object();
    private static final UriMatcher MATCHER = new UriMatcher(UriMatcher.NO_MATCH);
    private static final int ALL_PREFS = 1;
    private static final int ONE_PREF = 2;
    private static final int SELF_CHECK = 3;
    private static final int ONE_SELF_CHECK = 4;
    private static final int SYMBOL_SCHEMA = 5;
    private static final int NOTIFICATION_HISTORY = 6;
    private static final int DEXKIT_CACHE = 7;
    private static final int RUNTIME_ENVIRONMENT = 8;
    private static final int MODULE_UPDATE = 9;
    private static final int CALL_RELIABILITY = 10;

    static {
        MATCHER.addURI(AUTHORITY, "prefs", ALL_PREFS);
        MATCHER.addURI(AUTHORITY, "prefs/*", ONE_PREF);
        MATCHER.addURI(AUTHORITY, "self_check", SELF_CHECK);
        MATCHER.addURI(AUTHORITY, "self_check/*", ONE_SELF_CHECK);
        MATCHER.addURI(AUTHORITY, "symbol_schema", SYMBOL_SCHEMA);
        MATCHER.addURI(AUTHORITY, "notification_history", NOTIFICATION_HISTORY);
        MATCHER.addURI(AUTHORITY, "dexkit_cache", DEXKIT_CACHE);
        MATCHER.addURI(AUTHORITY, "runtime_environment", RUNTIME_ENVIRONMENT);
        MATCHER.addURI(AUTHORITY, "module_update", MODULE_UPDATE);
        MATCHER.addURI(AUTHORITY, "call_reliability", CALL_RELIABILITY);
    }

    @Override
    public boolean onCreate() {
        if (getContext() != null) {
            CallRecordingStore.recoverAsync(getContext());
        }
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (!hostOrShellCaller()) return null;
        if (getContext() == null) {
            return null;
        }
        Context host = callerContext(uri.getQueryParameter(HOST_PACKAGE));
        if (host == null) return null;
        TweakStore.initialize(host);
        return switch (MATCHER.match(uri)) {
            case SELF_CHECK -> querySelfCheck(TweakStore.preferences(host), null);
            case ONE_SELF_CHECK -> querySelfCheck(TweakStore.preferences(host), uri.getLastPathSegment());
            case SYMBOL_SCHEMA -> querySymbolSchema(host);
            case DEXKIT_CACHE -> queryDexkitCache(host);
            case RUNTIME_ENVIRONMENT -> queryRuntimeEnvironment(host);
            case MODULE_UPDATE -> queryModuleUpdate(getContext(), host);
            case CALL_RELIABILITY -> queryCallReliability(host);
            case NOTIFICATION_HISTORY -> null;
            case ONE_PREF -> queryPreferences(host, uri.getLastPathSegment());
            default -> queryPreferences(host, null);
        };
    }

    private Cursor queryPreferences(Context host, String targetKey) {
        SharedPreferences prefs = TweakStore.preferences(host);
        MatrixCursor cursor = new MatrixCursor(new String[]{"key", "type", "value"});
        if (targetKey != null) {
            Tweaks.SettingDef setting = Tweaks.find(targetKey);
            if (setting != null) {
                addSettingRow(cursor, host, setting);
                return cursor;
            }
            if (ConfigSnapshot.TRANSLATION_KEY.equals(targetKey)) {
                String live = hostCaller() ? prefs.getString(targetKey, null) : null;
                if (live != null) addRawRow(cursor, targetKey, live);
                return cursor;
            }
            Object value = ConfigSnapshot.KEY.equals(targetKey)
                    ? prefs.getString(targetKey, null)
                    : (prefs.contains(targetKey) ? prefs.getAll().get(targetKey) : null);
            if (value != null) addRawRow(cursor, targetKey, TranslationApiConfig.redactPreferenceValue(targetKey, value));
            return cursor;
        }
        for (Tweaks.SettingDef setting : Tweaks.ALL) addSettingRow(cursor, host, setting);
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            String key = entry.getKey();
            if (Tweaks.find(key) == null && !ConfigSnapshot.KEY.equals(key)
                    && !ConfigSnapshot.TRANSLATION_KEY.equals(key)) {
                addRawRow(cursor, key, TranslationApiConfig.redactPreferenceValue(key, entry.getValue()));
            }
        }
        return cursor;
    }

    private static Cursor querySymbolSchema(Context context) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                "source", "schema_version", "schema_revision", "min_code", "max_code", "valid",
                "validation", "json", "installed_code", "profile_count", "supported_codes",
                "artifact_status", "artifact_generation", "artifact_verification",
                "artifact_compatible", "catalog_status", "catalog_sequence", "catalog_digest"
        });
        SymbolProfile active = SymbolSchema.active(context);
        ZaloArtifactState.Compatibility compatibility = ZaloArtifactState.currentCompatibility(context);
        cursor.addRow(new Object[]{
                active.source(),
                active.schemaVersion(),
                active.schemaRevision(),
                active.minCode(),
                active.maxCode(),
                active.valid() ? 1 : 0,
                active.validation(),
                active.json(),
                active.installedVersionCode(),
                active.profileCount(),
                active.supportedVersionCodes(),
                compatibility.status(),
                compatibility.generation(),
                active.string("artifact.verification", "unverified"),
                compatibility.compatible() ? 1 : 0,
                TweakStore.preferences(context).getString(
                        ZaloArtifactState.KEY_CATALOG_STATUS, "missing"),
                TweakStore.preferences(context).getInt(
                        ZaloArtifactState.KEY_CATALOG_SEQUENCE, 0),
                TweakStore.preferences(context).getString(
                        ZaloArtifactState.KEY_CATALOG_DIGEST, "")
        });
        return cursor;
    }

    private static Cursor queryRuntimeEnvironment(Context context) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                "reported", "framework", "framework_name", "runtime_mode", "config_owner",
                "runtime_evidence", "module_version", "zalo_version", "updated_at"
        });
        RuntimeEnvironment.Snapshot snapshot = RuntimeEnvironment.current(context);
        cursor.addRow(new Object[]{
                snapshot.reported() ? 1 : 0,
                snapshot.framework().value(),
                snapshot.frameworkName(),
                snapshot.loader().wireValue,
                snapshot.owner().wireValue,
                snapshot.evidence(),
                snapshot.moduleVersionCode(),
                snapshot.zaloVersionCode(),
                snapshot.updatedAtMs()
        });
        return cursor;
    }

    private static Cursor queryCallReliability(Context context) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                "reported", "schema_version", "module_version", "zalo_version", "updated_at",
                "notifications", "call_channel_importance", "chat_channel_importance",
                "full_screen", "background_restricted", "data_restricted"
        });
        CallReliability.HostSnapshot snapshot = CallReliabilityStore.current(context);
        cursor.addRow(new Object[]{
                snapshot.reported() ? 1 : 0,
                snapshot.schemaVersion(),
                snapshot.moduleVersionCode(),
                snapshot.zaloVersionCode(),
                snapshot.updatedAtMs(),
                snapshot.notificationsEnabled(),
                snapshot.callChannelImportance(),
                snapshot.chatChannelImportance(),
                snapshot.fullScreenIntent(),
                snapshot.backgroundRestricted(),
                snapshot.dataRestricted()
        });
        return cursor;
    }

    private static Cursor queryModuleUpdate(
            Context moduleContext, Context host) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                "current_version_code", "current_version_name", "running_mode",
                "detected_framework", "install_strategy", "auto_check_enabled",
                "status", "error", "update_available", "latest_version_name",
                "latest_version_code", "asset_name", "checked_at"
        });
        ModuleUpdatePolicy.ModeInfo mode = ModuleUpdateStore.resolveCompanionMode(
                host, FrameworkConfig.serviceFrameworkName(moduleContext));
        ModuleUpdateStore.Snapshot snapshot = ModuleUpdateStore.load(moduleContext);
        ModuleUpdatePolicy.ReleaseInfo release = snapshot.release();
        cursor.addRow(new Object[]{
                BuildConfig.VERSION_CODE,
                BuildConfig.VERSION_NAME,
                mode.mode().wireValue,
                mode.detectedFrameworkName(),
                mode.installStrategy().wireValue,
                UiSettings.autoUpdateCheckEnabled(moduleContext) ? 1 : 0,
                snapshot.status(),
                snapshot.error(),
                snapshot.isUpdateAvailable() ? 1 : 0,
                release == null ? "" : release.versionName(),
                release == null ? 0 : release.versionCode(),
                release == null ? "" : release.assetName(),
                snapshot.checkedAtMs()
        });
        return cursor;
    }

    private static Cursor queryDexkitCache(Context context) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                "json", "source", "valid", "validation",
                "scan_allowed", "scan_failures", "scan_reason"
        });
        DexKitCache.Entry entry = DexKitStore.load(context);
        DexKitPilotPolicy.ScanState state = DexKitStore.scanState(
                context, System.currentTimeMillis(), dexkitScope(context));
        if (entry == null) {
            cursor.addRow(new Object[]{"", "DexKit pilot cache", 0, "no cache",
                    state.allowed() ? 1 : 0, state.failures(), state.reason()});
            return cursor;
        }
        cursor.addRow(new Object[]{DexKitCache.serialize(entry), "DexKit pilot cache", 1, "",
                state.allowed() ? 1 : 0, state.failures(), state.reason()});
        return cursor;
    }

    private static String dexkitScope(Context context) {
        try {
            android.content.pm.PackageInfo info = context.getPackageManager()
                    .getPackageInfo(HostPackages.target(context), 0);
            return dexkitScope(android.os.Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode, info.lastUpdateTime);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String dexkitScope(long versionCode, long lastUpdateTime) {
        if (versionCode <= 0L || lastUpdateTime <= 0L) {
            return "";
        }
        return DexKitPilotPolicy.budgetScope(versionCode, lastUpdateTime,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT,
                BuildConfig.VERSION_CODE);
    }

    private static Cursor querySelfCheck(SharedPreferences prefs, String onlyFeature) {
        MatrixCursor cursor = new MatrixCursor(new String[]{"feature", "status", "install_count", "hit_count", "target", "detail", "error", "updated_at", "artifact_generation", "run_id"});
        if (onlyFeature != null) {
            addSelfCheckRow(cursor, prefs, onlyFeature);
            return cursor;
        }
        TreeSet<String> features = new TreeSet<>();
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith(SELF_CHECK_PREFIX)) {
                continue;
            }
            int end = key.lastIndexOf('.');
            if (end > SELF_CHECK_PREFIX.length()) {
                features.add(key.substring(SELF_CHECK_PREFIX.length(), end));
            }
        }
        for (String feature : features) {
            addSelfCheckRow(cursor, prefs, feature);
        }
        return cursor;
    }

    private static void addSelfCheckRow(MatrixCursor cursor, SharedPreferences prefs, String feature) {
        String prefix = SELF_CHECK_PREFIX + feature + ".";
        if (!prefs.contains(prefix + "status")) {
            return;
        }
        cursor.addRow(new Object[]{
                feature,
                prefs.getString(prefix + "status", ""),
                prefs.getInt(prefix + "install_count", 0),
                prefs.getInt(prefix + "hit_count", 0),
                prefs.getString(prefix + "target", ""),
                prefs.getString(prefix + "detail", ""),
                prefs.getString(prefix + "error", ""),
                prefs.getLong(prefix + "updated_at", 0L),
                prefs.getString(prefix + "artifact_generation", ""),
                prefs.getString(prefix + "run_id", "")
        });
    }

    private static void addSettingRow(MatrixCursor cursor, Context context, Tweaks.SettingDef setting) {
        if (setting instanceof Tweaks.Toggle) {
            boolean value = SettingsStore.getBoolean(context, setting.key());
            cursor.addRow(new Object[]{setting.key(), Boolean.class.getSimpleName(), String.valueOf(value)});
        } else if (setting instanceof Tweaks.StringSetting) {
            String value = SettingsStore.getString(context, setting.key());
            cursor.addRow(new Object[]{setting.key(), String.class.getSimpleName(), value});
        } else {
            int value = SettingsStore.getInt(context, setting.key());
            cursor.addRow(new Object[]{setting.key(), Integer.class.getSimpleName(), String.valueOf(value)});
        }
    }

    private static void addRawRow(MatrixCursor cursor, String key, Object value) {
        String type = value == null ? "null" : value.getClass().getSimpleName();
        cursor.addRow(new Object[]{key, type, value == null ? null : String.valueOf(value)});
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.dir/vnd." + AUTHORITY + ".prefs";
    }

    /** Each method states who may call it. Anyone else gets null, as does an unknown method. */
    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (getContext() == null || method == null) return null;
        return switch (method) {
            case ModuleIpcContract.METHOD_IS_HOST_ALLOWED -> result("allowed", arg != null
                    && arg.equals(HostPackages.callerPackage(getContext(), Binder.getCallingUid())));

            case ModuleIpcContract.METHOD_REPORT_CALL_FINALIZATION ->
                    moduleCaller() && extras != null ? reportCallFinalization(arg, extras) : null;

            case ModuleIpcContract.METHOD_SET_HOST_PACKAGES -> operatorCaller() ? setHostPackages(arg) : null;
            case ModuleIpcContract.METHOD_RESTART_ZALO -> operatorCaller() ? restartZalo(extras) : null;
            case ModuleIpcContract.METHOD_REQUEST_LSPOSED_SCOPE -> operatorCaller() ? requestLsposedScope(extras) : null;
            case ModuleIpcContract.METHOD_RUNNING_TARGETS -> operatorCaller() ? runningTargets(extras) : null;
            case ModuleIpcContract.METHOD_SET_CALL_FOCUS -> operatorCaller() ? setCallFocus(extras) : null;
            case ModuleIpcContract.METHOD_SAVE_SETTINGS ->
                    onHost(operatorCaller(), extras, host -> saveSettings(host, extras));

            case ModuleIpcContract.METHOD_RECORD_SELF_CHECK -> fromHost(extras, ConfigProvider::recordSelfCheck);
            case ModuleIpcContract.METHOD_RECORD_NOTIFICATION_HISTORY ->
                    fromHost(extras, ConfigProvider::recordNotificationHistory);
            case ModuleIpcContract.METHOD_RECORD_RUNTIME_DISCOVERY_EVIDENCE -> fromHost(extras, (host, values) ->
                    result("recorded", RemapEvidenceStore.record(host, values.getLong("version_code", -1L),
                            values.getString("kind", ""), values.getString("value", ""))));
            case ModuleIpcContract.METHOD_RECORD_RUNTIME_ENVIRONMENT ->
                    fromHost(extras, ConfigProvider::recordRuntimeEnvironment);
            case ModuleIpcContract.METHOD_RECORD_CALL_RELIABILITY ->
                    fromHost(extras, ConfigProvider::recordCallReliability);
            case ModuleIpcContract.METHOD_RECORD_DEXKIT_CACHE -> fromHost(extras, this::recordDexKitCache);
            case ModuleIpcContract.METHOD_RECORD_DEXKIT_SCAN_FAILURE ->
                    fromHost(extras, ConfigProvider::recordDexKitScanFailure);
            case ModuleIpcContract.METHOD_COMPLETE_RUNTIME_DISCOVERY ->
                    onHost(hostCaller(), null, host -> completeRuntimeDiscovery(host, arg));
            case ModuleIpcContract.METHOD_CLEAR_DEXKIT_CACHE ->
                    onHost(hostCaller(), null, ConfigProvider::clearDexKitCache);
            case ModuleIpcContract.METHOD_CLAIM_DEXKIT_SCAN ->
                    onHost(hostCaller(), null, host -> claimDexKitScan(host, extras));

            case ModuleIpcContract.METHOD_RECONCILE_ZALO_ARTIFACT -> onHost(hostOrShellCaller(),
                    extras, host -> result("scheduled", ZaloArtifactState.schedule(host)));
            case ModuleIpcContract.METHOD_SETTINGS_STATE ->
                    onHost(hostOrShellCaller(), extras, ConfigProvider::settingsState);
            case ModuleIpcContract.METHOD_CHECK_MODULE_UPDATE ->
                    onHost(hostOrShellCaller(), extras, this::checkModuleUpdate);
            case ModuleIpcContract.METHOD_SYNC_PROPERTIES, ModuleIpcContract.METHOD_APPLY_CONFIG ->
                    onHost(hostOrShellCaller(), extras, ConfigProvider::applyConfig);
            default -> null;
        };
    }

    /**
     * Runs for the one host this caller may act on. Without {@code selector}, that is the caller's own.
     * A rejected caller's extras stay unread: any app can call this, and reading a Bundle unparcels it.
     */
    private Bundle onHost(boolean allowed, Bundle selector, Function<Context, Bundle> action) {
        Context host = allowed ? callerContext(requestedHost(selector)) : null;
        return host == null ? null : action.apply(host);
    }

    /** A report from a hooked host, always about itself. */
    private Bundle fromHost(Bundle extras, BiFunction<Context, Bundle, Bundle> action) {
        return onHost(hostCaller() && extras != null, null, host -> action.apply(host, extras));
    }

    private static Bundle result(String key, boolean value) {
        Bundle result = new Bundle();
        result.putBoolean(key, value);
        return result;
    }

    private Bundle reportCallFinalization(String name, Bundle extras) {
        if (!CallRecordingStore.isPendingName(name)) return null;
        CallRecordingStore.reportFinalization(getContext(), name, extras.getLong("size"),
                extras.getString("error", ""));
        return Bundle.EMPTY;
    }

    private Bundle setHostPackages(String packages) {
        try {
            return result("saved", HostPackages.save(getContext(), packages));
        } catch (IllegalArgumentException invalid) {
            Bundle result = new Bundle();
            result.putString("error", invalid.getMessage());
            return result;
        }
    }

    private static Bundle recordSelfCheck(Context host, Bundle extras) {
        ContentValues values = extras.getParcelable("values");
        String feature = extras.getString("feature", "");
        Bundle result = new Bundle();
        result.putInt("recorded", values == null || feature.isEmpty() ? 0 : recordSelfCheck(host, feature, values));
        return result;
    }

    private static Bundle recordNotificationHistory(Context host, Bundle extras) {
        ContentValues values = extras.getParcelable("values");
        if (values == null || !SettingsChanges.runtimeBoolean(host, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY)) {
            return null;
        }
        Bundle result = new Bundle();
        result.putLong("id", new NotificationHistoryStore(host).record(values));
        return result;
    }

    private static Bundle recordRuntimeEnvironment(Context host, Bundle extras) {
        // Validate the reported epoch without relabeling a delayed old-process report as
        // evidence for a newer installed version. The caller UID already selects the host.
        long zaloVersion = extras.getLong("zalo_version_code", -1L);
        if (zaloVersion <= 0L || zaloVersion != HostPackages.installedTargetVersionCode(host)) return null;
        return result("recorded", RuntimeEnvironment.record(host,
                extras.getString("framework", "unknown"),
                extras.getString("framework_name", ""),
                extras.getString("runtime_mode", "unknown"),
                extras.getString("config_owner", "companion"),
                extras.getString("runtime_evidence", ""),
                extras.getInt("module_version_code", -1),
                zaloVersion));
    }

    private static Bundle recordCallReliability(Context host, Bundle extras) {
        if (!CallReliabilityStore.sameAndroidUser(Binder.getCallingUid(), Process.myUid())) {
            return null;
        }
        long installed = HostPackages.installedTargetVersionCode(host);
        boolean recorded = CallReliabilityStore.recordFromBundle(host, extras, installed);
        return recorded ? result("recorded", true) : null;
    }

    private Bundle setCallFocus(Bundle extras) {
        if (!CallFocusAccess.supported(android.os.Build.VERSION.SDK_INT)) return null;
        String requested = requestedHost(extras);
        Context host = callerContext(requested);
        if (host == null) return null;
        String mode = extras == null ? CallFocusAccess.MODE_GET
                : extras.getString("mode", CallFocusAccess.MODE_GET);
        if (mode == null || mode.isEmpty()) mode = CallFocusAccess.MODE_GET;
        boolean readOnly = CallFocusAccess.MODE_GET.equals(mode);
        boolean undo = CallFocusAccess.MODE_UNDO.equals(mode);
        if (!readOnly && !undo && !CallFocusAccess.isValidWriteMode(mode)) {
            return null;
        }
        ZaloRestart.InstanceTarget target = ZaloRestart.captureTarget(
                host, HostPackages.target(host));
        if (target == null) return null;
        DiagnosticRootProcessRunner runner = new DiagnosticRootProcessRunner();
        CallFocusAccess.Status status = readOnly
                ? CallFocusAccess.readBlocking(target, runner::run)
                : undo
                ? CallFocusAccess.undoBlocking(target, runner::run)
                : CallFocusAccess.setExplicitBlocking(target, mode, runner::run);
        Bundle out = result("ok", status.ok());
        out.putString("mode", status.mode().wireValue());
        out.putBoolean("root_denied", status.rootDenied());
        out.putBoolean("can_undo", status.canUndo());
        out.putString("package", target.selection.packageName());
        out.putInt("user_id", target.selection.androidUserId());
        return out;
    }

    private static Bundle completeRuntimeDiscovery(Context host, String version) {
        long versionCode;
        try {
            versionCode = Long.parseLong(version == null ? "" : version);
        } catch (NumberFormatException ignored) {
            return null;
        }
        DiagnosticsState.completeRuntimeDiscovery(host, versionCode);
        ZaloArtifactState.requestRemapUpload(host);
        return result("completed", true);
    }

    private Bundle recordDexKitCache(Context host, Bundle extras) {
        boolean recorded = DexKitStore.save(host, extras.getString("json", ""));
        android.util.Log.i("ZaloPatch", "DexKit cache record recorded=" + recorded);
        if (recorded) {
            FrameworkConfig.syncDexKitMirror(host);
            if (!HostPackages.renamed(host)) ZaloArtifactState.requestRemapUpload(getContext());
        }
        return result("recorded", recorded);
    }

    private static String dexkitScope(Bundle extras) {
        return extras == null ? "" : dexkitScope(extras.getLong("version_code", -1L),
                extras.getLong("last_update_time", -1L));
    }

    private static Bundle recordDexKitScanFailure(Context host, Bundle extras) {
        String scope = dexkitScope(extras);
        if (scope.isEmpty()) return null;
        DexKitStore.recordFailure(host, System.currentTimeMillis(), scope);
        FrameworkConfig.syncDexKitMirror(host);
        return result("recorded", true);
    }

    private static Bundle clearDexKitCache(Context host) {
        Bundle result = result("cleared", DexKitStore.clear(host));
        // Clear the property mirror too, so a mirror-backed process cannot keep
        // reusing the entry this call was meant to invalidate. Report the mirror
        // state instead of claiming success from the store delete alone.
        FrameworkConfig.syncDexKitMirror(host);
        result.putBoolean("mirror_cleared", DexKitMirror.cacheMirrorEmpty(host));
        return result;
    }

    private static Bundle claimDexKitScan(Context host, Bundle extras) {
        DexKitPilotPolicy.ScanState state = DexKitStore.claimScanSlot(
                host, System.currentTimeMillis(), dexkitScope(extras));
        Bundle result = result("allowed", state.allowed());
        result.putString("reason", state.reason());
        result.putInt("failures", state.failures());
        return result;
    }

    private static Bundle settingsState(Context host) {
        ConfigSnapshot active = SettingsChanges.active(host);
        Bundle result = result("activation_known", active != null);
        result.putInt("pending", SettingsChanges.pendingCount(host));
        result.putString("active_snapshot_id", active == null ? "" : active.id());
        result.putLong("saved_revision", SettingsChanges.generation(host));
        return result;
    }

    private static Bundle saveSettings(Context host, Bundle extras) {
        TweakStore.initialize(host);
        boolean saved;
        try {
            saved = SettingsStore.save(host, settingsFrom(extras));
        } catch (Exception invalid) {
            saved = false;
        }
        Bundle result = result("saved", saved);
        result.putInt("pending", SettingsChanges.pendingCount(host));
        result.putBoolean("activation_known", SettingsChanges.active(host) != null);
        return result;
    }

    /** All or nothing: one unknown or mistyped setting rejects the whole request. */
    private static Map<String, Object> settingsFrom(Bundle extras) throws Exception {
        if (extras == null) throw new IllegalArgumentException("Missing settings");
        Map<String, Object> changes = new HashMap<>();
        for (String key : extras.keySet()) {
            if (HOST_PACKAGE.equals(key)) continue;
            Object value = extras.get(key);
            Tweaks.SettingDef setting = Tweaks.find(key);
            if (NotificationRuleStore.MIRROR_KEY.equals(key) && value instanceof String rules) {
                changes.put(NotificationRuleStore.PREF_KEY,
                        NotificationRuleStore.encode(NotificationRuleStore.decode(rules)));
            } else if (setting == null || !setting.visible()) {
                throw new IllegalArgumentException("Unknown setting");
            } else if (setting instanceof Tweaks.Toggle && value instanceof Boolean) {
                changes.put(key, value);
            } else if (setting instanceof Tweaks.IntChoice && value instanceof Integer number) {
                changes.put(key, Tweaks.coerceInt(key, number));
            } else if (setting instanceof Tweaks.StringSetting && value instanceof String text) {
                changes.put(key, Tweaks.normalizeString(key, text));
            } else {
                throw new IllegalArgumentException("Wrong setting type");
            }
        }
        return changes;
    }

    private Bundle restartZalo(Bundle extras) {
        int userId = extras == null ? -1 : extras.getInt("user_id", -1);
        if (extras != null && extras.containsKey(HOST_PACKAGE)) {
            // Selected-package path: explicit registered same-user target, validated before
            // scheduling. A bad selector must fail closed, not restart the original.
            Context host = callerContext(requestedHost(extras));
            if (host == null || !selectedRestartUserValid(userId, ZaloInstance.androidUser(Process.myUid()))) {
                return null;
            }
            ZaloRestart.InstanceTarget target = ZaloRestart.captureTarget(host, HostPackages.target(host));
            if (target == null) return null;
            ZaloRestart.runScoped(target, ignored -> {});
            return result("requested", true);
        }
        // Legacy no-selector command, including the old explicit canonical user_id, stays
        // byte-for-byte compatible for existing deploy tooling.
        if (userId < -1) return null;
        ZaloRestart.run(getContext(), userId < 0 ? null : ZaloRestart.Target.single(userId), ignored -> {});
        return result("requested", true);
    }

    /** False for a selector that names no registered host; no selector means the original. */
    private boolean selectorValid(String requestedHost) {
        return requestedHost == null || callerContext(requestedHost) != null;
    }

    private Bundle requestLsposedScope(Bundle extras) {
        String requestedHost = requestedHost(extras);
        if (!selectorValid(requestedHost)) return null;
        return LsposedScopeHelper.handleProviderCall(getContext(), requestedHost,
                extras != null && extras.getBoolean("check_only", false),
                extras != null && extras.getBoolean("force", false));
    }

    private Bundle runningTargets(Bundle extras) {
        String requestedHost = requestedHost(extras);
        if (!selectorValid(requestedHost)) return null;
        Context module = HostPackages.base(getContext().getApplicationContext());
        return RunningTargetStatus.toProviderBundle(
                FrameworkConfig.supportsScopeRequests(module),
                FrameworkConfig.runningTargets(module),
                requestedHost == null ? HostPackages.ZALO : requestedHost,
                BuildConfig.VERSION_CODE);
    }

    private Bundle checkModuleUpdate(Context host) {
        ModuleUpdateStore.Snapshot snapshot = ModuleUpdateStore.checkNow(getContext());
        ModuleUpdatePolicy.ModeInfo mode = ModuleUpdateStore.resolveCompanionMode(
                host, FrameworkConfig.serviceFrameworkName(getContext()));
        Bundle result = result("update_available", snapshot.isUpdateAvailable());
        result.putString("status", snapshot.status());
        result.putString("error", snapshot.error());
        result.putString("running_mode", mode.mode().wireValue);
        result.putString("detected_framework", mode.detectedFrameworkName());
        result.putString("install_strategy", mode.installStrategy().wireValue);
        if (snapshot.release() != null) {
            result.putString("latest_version_name", snapshot.release().versionName());
            result.putInt("latest_version_code", snapshot.release().versionCode());
            result.putString("asset_name", snapshot.release().assetName());
            result.putBoolean("can_direct_install",
                    ModuleUpdatePolicy.canDirectInstall(mode, snapshot.release()));
        }
        return result;
    }

    private static Bundle applyConfig(Context host) {
        TweakStore.initialize(host);
        boolean synced = FrameworkConfig.apply(host);
        ConfigSnapshot published = ConfigSnapshot.decode(TweakStore.preferences(host)
                .getString(ConfigSnapshot.KEY, null), BuildConfig.VERSION_CODE);
        Bundle result = result("synced", synced);
        result.putString("transport", FrameworkConfig.hasRemoteService()
                ? "framework_remote" : "provider_snapshot");
        result.putString("snapshot_id", synced && published != null ? published.id() : "");
        result.putInt("notification_rule_count", NotificationRuleStore.load(host).total());
        return result;
    }

    private static String requestedHost(Bundle extras) {
        if (extras == null || !extras.containsKey(HOST_PACKAGE)) return null;
        Object value = extras.get(HOST_PACKAGE);
        // An explicit malformed selector must not become the implicit original target.
        return value instanceof String ? (String) value : "";
    }

    /**
     * The selected-package restart is same-user only. The legacy no-selector path keeps its
     * explicit canonical user_id; a selected target cannot be pointed at another Android user.
     */
    static boolean selectedRestartUserValid(int requestedUser, int moduleUser) {
        return requestedUser >= -1 && (requestedUser == -1 || requestedUser == moduleUser);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        if (getContext() == null || values == null) {
            return null;
        }
        if (!hostCaller()) {
            return null;
        }
        int match = MATCHER.match(uri);
        Context host = callerContext(uri.getQueryParameter(HOST_PACKAGE));
        if (host == null) return null;
        TweakStore.initialize(host);
        if (match == NOTIFICATION_HISTORY) {
            if (!SettingsChanges.runtimeBoolean(host, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY)) {
                return null;
            }
            long id = new NotificationHistoryStore(host).record(values);
            return id >= 0L ? Uri.withAppendedPath(uri, String.valueOf(id)) : null;
        }
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        if (getContext() == null || MATCHER.match(uri) != ONE_SELF_CHECK
                || values == null) {
            return 0;
        }
        if (!hostCaller()) return -1;
        String feature = uri.getLastPathSegment();
        if (feature == null || feature.isEmpty()) return 0;
        Context host = callerContext(null);
        return host == null ? -1 : recordSelfCheck(host, feature, values);
    }

    static int recordSelfCheck(Context context, String feature,
                               ContentValues values) {
        if (context == null) return -1;
        TweakStore.initialize(context);
        SharedPreferences preferences = TweakStore.preferences(context);
        ArtifactEvidenceIdentity identity = ZaloArtifactState.evidenceIdentity(context);
        String currentEpoch = HashUtils.sha256(identity.epochMaterial());
        if (!identity.matches(values.getAsString("artifact_lightweight"),
                values.getAsString("artifact_generation"),
                values.getAsInteger("module_version_code"),
                values.getAsString("profile_sha256"))) {
            return -2;
        }
        synchronized (SELF_CHECK_LOCK) {
            String storedEpoch = preferences.getString(KEY_SELF_CHECK_GENERATION, "");
            String storedRunId = preferences.getString(KEY_SELF_CHECK_RUN_ID, "");
            String runId = values.getAsString("run_id");
            int admission = ArtifactEvidenceIdentity.processAdmission(currentEpoch, storedEpoch,
                    storedRunId, feature, runId);
            if (admission != 1) return admission;
            boolean clearExisting = false;
            if (!currentEpoch.equals(storedEpoch)) {
                clearExisting = true;
                storedRunId = "";
            }
            if (storedRunId.isEmpty()) {
                storedRunId = runId;
            } else if (!runId.equals(storedRunId)) {
                if ("symbol_schema".equals(feature)) {
                    clearExisting = true;
                    storedRunId = runId;
                } else {
                    return 0;
                }
            }
            SharedPreferences.Editor editor = preferences.edit();
            if (clearExisting) {
                clearSelfCheckKeys(preferences, editor);
            }
            String prefix = SELF_CHECK_PREFIX + feature + ".";
            put(editor, prefix, values, "status");
            put(editor, prefix, values, "target");
            put(editor, prefix, values, "detail");
            put(editor, prefix, values, "error");
            put(editor, prefix, values, "artifact_generation");
            put(editor, prefix, values, "run_id");
            putInt(editor, prefix, values, "install_count");
            putInt(editor, prefix, values, "hit_count");
            putLong(editor, prefix, values, "updated_at");
            editor.putString(KEY_SELF_CHECK_GENERATION, currentEpoch);
            if (!storedRunId.isEmpty()) editor.putString(KEY_SELF_CHECK_RUN_ID, storedRunId);
            editor.apply();
        }
        if ("symbol_schema".equals(feature)) {
            // A target's admitted report may only acknowledge its own publication.
            FrameworkConfig.acknowledge(context, values.getAsString("config_snapshot_id"));
        }
        RuntimeStatusTraceStore.record(context, feature, values);
        return 1;
    }

    private static void put(SharedPreferences.Editor editor, String prefix, ContentValues values, String key) {
        if (values.containsKey(key)) {
            editor.putString(prefix + key, values.getAsString(key));
        }
    }

    private static void putInt(SharedPreferences.Editor editor, String prefix, ContentValues values, String key) {
        Integer value = values.getAsInteger(key);
        if (value != null) {
            editor.putInt(prefix + key, value);
        }
    }

    private static void putLong(SharedPreferences.Editor editor, String prefix, ContentValues values, String key) {
        Long value = values.getAsLong(key);
        if (value != null) {
            editor.putLong(prefix + key, value);
        }
    }

    private static boolean moduleCaller() {
        return Binder.getCallingUid() == Process.myUid();
    }

    private boolean shellCaller() {
        return uidOwnsPackage("com.android.shell");
    }

    /** The module's own screens or adb shell. */
    private boolean operatorCaller() {
        return moduleCaller() || shellCaller();
    }

    /** A registered Zalo package, or the module acting for one. */
    private boolean hostCaller() {
        return HostPackages.callerPackage(getContext(), Binder.getCallingUid()) != null;
    }

    private boolean hostOrShellCaller() {
        return hostCaller() || shellCaller();
    }

    private Context callerContext(String requestedPackage) {
        if (requestedPackage != null) {
            if (!HostPackages.explicitHostAllowed(Binder.getCallingUid(), Process.myUid(),
                    shellCaller())
                    || !HostPackages.allows(HostPackages.additional(getContext()), requestedPackage)) {
                return null;
            }
            return HostPackages.scoped(getContext(), requestedPackage);
        }
        String caller = HostPackages.callerPackage(getContext(), Binder.getCallingUid());
        if (caller == null && shellCaller()) {
            // The shell CLI keeps its existing implicit original default; it still cannot select
            // an unregistered package, and every other unresolved caller fails closed.
            caller = HostPackages.ZALO;
        }
        return caller == null ? null : HostPackages.scoped(getContext(), caller);
    }

    private boolean uidOwnsPackage(String packageName) {
        if (getContext() == null) return false;
        String[] packages = getContext().getPackageManager()
                .getPackagesForUid(Binder.getCallingUid());
        if (packages == null) return false;
        for (String candidate : packages) {
            if (packageName.equals(candidate)) return true;
        }
        return false;
    }

    private static void clearSelfCheckKeys(SharedPreferences preferences,
                                           SharedPreferences.Editor editor) {
        for (String key : preferences.getAll().keySet()) {
            if (key.startsWith(SELF_CHECK_PREFIX)) editor.remove(key);
        }
        editor.remove(KEY_SELF_CHECK_GENERATION);
        editor.remove(KEY_SELF_CHECK_RUN_ID);
    }
}
