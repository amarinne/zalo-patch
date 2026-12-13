package com.ez.zalopatch;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.UriMatcher;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Binder;
import android.os.Process;

import java.util.Map;

public final class ConfigProvider extends ContentProvider {
    public static final String AUTHORITY = ModuleIpcContract.AUTHORITY;
    public static final Uri URI = ModuleIpcContract.prefsUri();
    public static final Uri NOTIFICATION_HISTORY_URI = ModuleIpcContract.notificationHistoryUri();
    private static final String HOST_PACKAGE = ModuleIpcContract.PARAM_HOST_PACKAGE;
    private static final String SELF_CHECK_PREFIX = "selfcheck.";
    private static final String KEY_SELF_CHECK_GENERATION = "internal.selfcheck_generation";
    private static final String KEY_SELF_CHECK_RUN_ID = "internal.selfcheck_run_id";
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
        if (!syncCallerAllowed()) return null;
        if (getContext() == null) {
            return null;
        }
        android.content.Context host = callerContext(uri.getQueryParameter(HOST_PACKAGE));
        if (host == null) return null;
        TweakStore.initialize(host);
        SharedPreferences prefs = TweakStore.preferences(host);
        int match = MATCHER.match(uri);
        if (match == SELF_CHECK || match == ONE_SELF_CHECK) {
            return querySelfCheck(uri, TweakStore.preferences(host), match == ONE_SELF_CHECK);
        }
        if (match == SYMBOL_SCHEMA) {
            return querySymbolSchema(host);
        }
        if (match == DEXKIT_CACHE) {
            return queryDexkitCache(host);
        }
        if (match == RUNTIME_ENVIRONMENT) {
            return queryRuntimeEnvironment(host);
        }
        if (match == MODULE_UPDATE) {
            return queryModuleUpdate(getContext(), host);
        }
        if (match == NOTIFICATION_HISTORY) {
            return null;
        }
        MatrixCursor cursor = new MatrixCursor(new String[]{"key", "type", "value"});
        String targetKey = null;
        if (match == ONE_PREF && uri.getPathSegments().size() >= 2) {
            targetKey = uri.getLastPathSegment();
        }

        if (targetKey != null) {
            Tweaks.SettingDef setting = Tweaks.find(targetKey);
            if (setting != null) {
                addSettingRow(cursor, host, setting);
                return cursor;
            }
            if (ConfigSnapshot.TRANSLATION_KEY.equals(targetKey)) {
                String live = callerAllowed() ? prefs.getString(targetKey, null) : null;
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

    private static Cursor querySymbolSchema(android.content.Context context) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                "source", "schema_version", "schema_revision", "min_code", "max_code", "valid",
                "validation", "json", "installed_code", "profile_count", "supported_codes",
                "artifact_status", "artifact_generation", "artifact_verification",
                "artifact_compatible", "catalog_status", "catalog_sequence", "catalog_digest"
        });
        SymbolProfile active = SymbolSchema.active(context);
        ZaloArtifactState.Compatibility compatibility = ZaloArtifactState.currentCompatibility(context);
        cursor.addRow(new Object[]{
                active.source,
                active.schemaVersion,
                active.schemaRevision,
                active.minCode,
                active.maxCode,
                active.valid ? 1 : 0,
                active.validation,
                active.json,
                active.installedVersionCode,
                active.profileCount,
                active.supportedVersionCodes,
                compatibility.status,
                compatibility.generation,
                active.string("artifact.verification", "unverified"),
                compatibility.compatible ? 1 : 0,
                TweakStore.preferences(context).getString(
                        ZaloArtifactState.KEY_CATALOG_STATUS, "missing"),
                TweakStore.preferences(context).getInt(
                        ZaloArtifactState.KEY_CATALOG_SEQUENCE, 0),
                TweakStore.preferences(context).getString(
                        ZaloArtifactState.KEY_CATALOG_DIGEST, "")
        });
        return cursor;
    }

    private static Cursor queryRuntimeEnvironment(android.content.Context context) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                "reported", "framework", "framework_name", "runtime_mode", "config_owner",
                "runtime_evidence", "module_version", "zalo_version", "updated_at"
        });
        RuntimeEnvironment.Snapshot snapshot = RuntimeEnvironment.current(context);
        cursor.addRow(new Object[]{
                snapshot.reported ? 1 : 0,
                snapshot.framework.value(),
                snapshot.frameworkName,
                snapshot.loader.wireValue,
                snapshot.owner.wireValue,
                snapshot.evidence,
                snapshot.moduleVersionCode,
                snapshot.zaloVersionCode,
                snapshot.updatedAtMs
        });
        return cursor;
    }

    private static Cursor queryModuleUpdate(
            android.content.Context moduleContext, android.content.Context host) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                "current_version_code", "current_version_name", "running_mode",
                "detected_framework", "install_strategy", "auto_check_enabled",
                "status", "error", "update_available", "latest_version_name",
                "latest_version_code", "asset_name", "checked_at"
        });
        ModuleUpdatePolicy.ModeInfo mode = ModuleUpdateStore.resolveCompanionMode(
                host, FrameworkConfig.serviceFrameworkName(moduleContext));
        ModuleUpdateStore.Snapshot snapshot = ModuleUpdateStore.load(moduleContext);
        ModuleUpdatePolicy.ReleaseInfo release = snapshot.release;
        cursor.addRow(new Object[]{
                BuildConfig.VERSION_CODE,
                BuildConfig.VERSION_NAME,
                mode.mode.wireValue,
                mode.detectedFrameworkName,
                mode.installStrategy().wireValue,
                UiSettings.autoUpdateCheckEnabled(moduleContext) ? 1 : 0,
                snapshot.status,
                snapshot.error,
                snapshot.isUpdateAvailable() ? 1 : 0,
                release == null ? "" : release.versionName,
                release == null ? 0 : release.versionCode,
                release == null ? "" : release.assetName,
                snapshot.checkedAtMs
        });
        return cursor;
    }

    private static Cursor queryDexkitCache(android.content.Context context) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                "json", "source", "valid", "validation",
                "scan_allowed", "scan_failures", "scan_reason"
        });
        DexKitCache.Entry entry = DexKitStore.load(context);
        DexKitPilotPolicy.ScanState state = DexKitStore.scanState(
                context, System.currentTimeMillis(), dexkitScope(context));
        if (entry == null) {
            cursor.addRow(new Object[]{"", "DexKit pilot cache", 0, "no cache",
                    state.allowed ? 1 : 0, state.failures, state.reason});
            return cursor;
        }
        cursor.addRow(new Object[]{DexKitCache.serialize(entry), "DexKit pilot cache", 1, "",
                state.allowed ? 1 : 0, state.failures, state.reason});
        return cursor;
    }

    private static String dexkitScope(android.content.Context context) {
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

    private static Cursor querySelfCheck(Uri uri, SharedPreferences prefs, boolean one) {
        MatrixCursor cursor = new MatrixCursor(new String[]{"feature", "status", "install_count", "hit_count", "target", "detail", "error", "updated_at", "artifact_generation", "run_id"});
        if (one && uri.getPathSegments().size() >= 2) {
            addSelfCheckRow(cursor, prefs, uri.getLastPathSegment());
            return cursor;
        }
        java.util.TreeSet<String> features = new java.util.TreeSet<>();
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

    private static void addSettingRow(MatrixCursor cursor, android.content.Context context, Tweaks.SettingDef setting) {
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

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (getContext() == null) {
            return null;
        }
        if (ModuleIpcContract.METHOD_REPORT_CALL_FINALIZATION.equals(method)) {
            if (Binder.getCallingUid() != Process.myUid() || extras == null
                    || !CallRecordingStore.isPendingName(arg)) return null;
            CallRecordingStore.reportFinalization(getContext(), arg, extras.getLong("size"),
                    extras.getString("error", ""));
            return Bundle.EMPTY;
        }
        if (ModuleIpcContract.METHOD_IS_HOST_ALLOWED.equals(method)) {
            Bundle result = new Bundle();
            result.putBoolean("allowed", arg != null
                    && arg.equals(HostPackages.callerPackage(getContext(), Binder.getCallingUid())));
            return result;
        }
        if (ModuleIpcContract.METHOD_SET_HOST_PACKAGES.equals(method)) {
            if (Binder.getCallingUid() != Process.myUid() && !uidOwnsPackage("com.android.shell")) return null;
            Bundle result = new Bundle();
            try {
                result.putBoolean("saved", HostPackages.save(getContext(), arg));
            } catch (IllegalArgumentException invalid) {
                result.putString("error", invalid.getMessage());
            }
            return result;
        }
        if (ModuleIpcContract.METHOD_RECORD_SELF_CHECK.equals(method)) {
            if (!callerAllowed() || extras == null) return null;
            ContentValues values = extras.getParcelable("values");
            String feature = extras.getString("feature", "");
            android.content.Context host = callerContext(null);
            int recorded = values == null || feature.isEmpty() || host == null
                    ? 0 : recordSelfCheck(host, feature, values);
            Bundle result = new Bundle();
            result.putInt("recorded", recorded);
            return result;
        }
        if (ModuleIpcContract.METHOD_RECORD_NOTIFICATION_HISTORY.equals(method)) {
            android.content.Context host = callerContext(null);
            if (!callerAllowed() || extras == null || host == null
                    || !SettingsChanges.runtimeBoolean(host, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY)) {
                return null;
            }
            ContentValues values = extras.getParcelable("values");
            if (values == null) return null;
            long id = new NotificationHistoryStore(host).record(values);
            Bundle result = new Bundle();
            result.putLong("id", id);
            return result;
        }
        if (ModuleIpcContract.METHOD_RECONCILE_ZALO_ARTIFACT.equals(method)) {
            if (!syncCallerAllowed()) return null;
            Bundle result = new Bundle();
            android.content.Context host = callerContext(requestedHost(extras));
            if (host == null) return null;
            result.putBoolean("scheduled", ZaloArtifactState.schedule(host));
            return result;
        }
        if (ModuleIpcContract.METHOD_RECORD_RUNTIME_DISCOVERY_EVIDENCE.equals(method)) {
            android.content.Context host = callerContext(null);
            if (!callerAllowed() || extras == null || host == null) return null;
            long versionCode = extras.getLong("version_code", -1L);
            boolean recorded = RemapEvidenceStore.record(host, versionCode,
                    extras.getString("kind", ""), extras.getString("value", ""));
            Bundle result = new Bundle();
            result.putBoolean("recorded", recorded);
            return result;
        }
        if (ModuleIpcContract.METHOD_RECORD_RUNTIME_ENVIRONMENT.equals(method)) {
            if (!callerAllowed() || extras == null) return null;
            android.content.Context host = callerContext(null);
            if (host == null) return null;
            // Validate the reported epoch without relabeling a delayed old-process report as
            // evidence for a newer installed version. The caller UID already selects the host.
            long zaloVersion = extras.getLong("zalo_version_code", -1L);
            if (zaloVersion <= 0L
                    || zaloVersion != HostPackages.installedTargetVersionCode(host)) return null;
            boolean recorded = RuntimeEnvironment.record(host,
                    extras.getString("framework", "unknown"),
                    extras.getString("framework_name", ""),
                    extras.getString("runtime_mode", "unknown"),
                    extras.getString("config_owner", "companion"),
                    extras.getString("runtime_evidence", ""),
                    extras.getInt("module_version_code", -1),
                    zaloVersion);
            Bundle result = new Bundle();
            result.putBoolean("recorded", recorded);
            return result;
        }
        if (ModuleIpcContract.METHOD_COMPLETE_RUNTIME_DISCOVERY.equals(method)) {
            if (!callerAllowed()) return null;
            long versionCode;
            try {
                versionCode = Long.parseLong(arg == null ? "" : arg);
            } catch (NumberFormatException ignored) {
                return null;
            }
            android.content.Context host = callerContext(null);
            if (host == null) return null;
            DiagnosticsState.completeRuntimeDiscovery(host, versionCode);
            ZaloArtifactState.requestRemapUpload(host);
            Bundle result = new Bundle();
            result.putBoolean("completed", true);
            return result;
        }
        if (ModuleIpcContract.METHOD_RECORD_DEXKIT_CACHE.equals(method)) {
            if (!callerAllowed() || extras == null) return null;
            android.content.Context host = callerContext(null);
            if (host == null) return null;
            boolean recorded = DexKitStore.save(host, extras.getString("json", ""));
            android.util.Log.i("ZaloPatch", "DexKit cache record recorded=" + recorded);
            if (recorded) {
                FrameworkConfig.syncDexKitMirror(host);
                if (!HostPackages.renamed(host)) ZaloArtifactState.requestRemapUpload(getContext());
            }
            Bundle result = new Bundle();
            result.putBoolean("recorded", recorded);
            return result;
        }
        if (ModuleIpcContract.METHOD_RECORD_DEXKIT_SCAN_FAILURE.equals(method)) {
            if (!callerAllowed() || extras == null) return null;
            String scope = dexkitScope(extras.getLong("version_code", -1L),
                    extras.getLong("last_update_time", -1L));
            if (scope.isEmpty()) return null;
            android.content.Context host = callerContext(null);
            if (host == null) return null;
            DexKitStore.recordFailure(host, System.currentTimeMillis(), scope);
            FrameworkConfig.syncDexKitMirror(host);
            Bundle result = new Bundle();
            result.putBoolean("recorded", true);
            return result;
        }
        if (ModuleIpcContract.METHOD_CLEAR_DEXKIT_CACHE.equals(method)) {
            if (!callerAllowed()) return null;
            android.content.Context context = callerContext(null);
            if (context == null) return null;
            boolean cleared = DexKitStore.clear(context);
            // Clear the property mirror too, so a mirror-backed process cannot keep
            // reusing the entry this call was meant to invalidate. Report the mirror
            // state instead of claiming success from the store delete alone.
            FrameworkConfig.syncDexKitMirror(context);
            Bundle result = new Bundle();
            result.putBoolean("cleared", cleared);
            result.putBoolean("mirror_cleared", DexKitMirror.cacheMirrorEmpty(context));
            return result;
        }
        if (ModuleIpcContract.METHOD_CLAIM_DEXKIT_SCAN.equals(method)) {
            if (!callerAllowed()) return null;
            String scope = extras == null ? "" : dexkitScope(
                    extras.getLong("version_code", -1L),
                    extras.getLong("last_update_time", -1L));
            android.content.Context host = callerContext(null);
            if (host == null) return null;
            DexKitPilotPolicy.ScanState state = DexKitStore.claimScanSlot(
                    host, System.currentTimeMillis(), scope);
            Bundle result = new Bundle();
            result.putBoolean("allowed", state.allowed);
            result.putString("reason", state.reason);
            result.putInt("failures", state.failures);
            return result;
        }
        if (ModuleIpcContract.METHOD_SETTINGS_STATE.equals(method)) {
            if (!syncCallerAllowed()) return null;
            android.content.Context host = callerContext(requestedHost(extras));
            if (host == null) return null;
            Bundle result = new Bundle();
            result.putInt("pending", SettingsChanges.pendingCount(host));
            ConfigSnapshot active = SettingsChanges.active(host);
            result.putBoolean("activation_known", active != null);
            result.putString("active_snapshot_id", active == null ? "" : active.id);
            result.putLong("saved_revision", SettingsChanges.generation(host));
            return result;
        }
        if (ModuleIpcContract.METHOD_SAVE_SETTINGS.equals(method)) {
            if (Binder.getCallingUid() != Process.myUid() && !uidOwnsPackage("com.android.shell")) return null;
            android.content.Context host = callerContext(requestedHost(extras));
            if (host == null) return null;
            TweakStore.initialize(host);
            Bundle result = new Bundle();
            java.util.Map<String, Object> changes = new java.util.HashMap<>();
            try {
                if (extras == null) throw new IllegalArgumentException("Missing settings");
                for (String key : extras.keySet()) {
                    if (HOST_PACKAGE.equals(key)) continue;
                    Object value = extras.get(key);
                    Tweaks.SettingDef setting = Tweaks.find(key);
                    if (NotificationRuleStore.MIRROR_KEY.equals(key) && value instanceof String) {
                        changes.put(NotificationRuleStore.PREF_KEY,
                                NotificationRuleStore.encode(NotificationRuleStore.decode((String) value)));
                    } else if (setting != null && setting.visible()) {
                        if (setting instanceof Tweaks.Toggle && value instanceof Boolean) changes.put(key, value);
                        else if (setting instanceof Tweaks.IntChoice && value instanceof Integer) changes.put(key, Tweaks.coerceInt(key, (Integer) value));
                        else if (setting instanceof Tweaks.StringSetting && value instanceof String) changes.put(key, Tweaks.normalizeString(key, (String) value));
                        else throw new IllegalArgumentException("Wrong setting type");
                    } else throw new IllegalArgumentException("Unknown setting");
                }
                result.putBoolean("saved", SettingsStore.save(host, changes));
            } catch (Exception invalid) { result.putBoolean("saved", false); }
            result.putInt("pending", SettingsChanges.pendingCount(host));
            result.putBoolean("activation_known", SettingsChanges.active(host) != null);
            return result;
        }
        if (ModuleIpcContract.METHOD_RESTART_ZALO.equals(method)) {
            if (Binder.getCallingUid() != Process.myUid() && !uidOwnsPackage("com.android.shell")) return null;
            if (extras != null && extras.containsKey(HOST_PACKAGE)) {
                // Selected-package path: explicit registered same-user target, validated before
                // scheduling. A bad selector must fail closed, not restart the original.
                android.content.Context host = callerContext(requestedHost(extras));
                if (host == null) return null;
                int requestedUser = extras.getInt("user_id", -1);
                if (!selectedRestartUserValid(requestedUser,
                        ZaloInstance.androidUser(Process.myUid()))) {
                    return null;
                }
                ZaloRestart.InstanceTarget target = ZaloRestart.captureTarget(
                        host, HostPackages.target(host));
                if (target == null) return null;
                ZaloRestart.runScoped(target, ignored -> {});
                Bundle result = new Bundle();
                result.putBoolean("requested", true);
                return result;
            }
            // Legacy no-selector command, including the old explicit canonical user_id, stays
            // byte-for-byte compatible for existing deploy tooling.
            int userId = extras == null ? -1 : extras.getInt("user_id", -1);
            if (userId < -1) return null;
            ZaloRestart.run(getContext(), userId < 0 ? null : ZaloRestart.Target.single(userId), ignored -> {});
            Bundle result = new Bundle();
            result.putBoolean("requested", true);
            return result;
        }
        if (ModuleIpcContract.METHOD_REQUEST_LSPOSED_SCOPE.equals(method)) {
            if (Binder.getCallingUid() != Process.myUid() && !uidOwnsPackage("com.android.shell")) {
                return null;
            }
            String requestedHost = requestedHost(extras);
            if (requestedHost != null && callerContext(requestedHost) == null) {
                return null;
            }
            boolean checkOnly = extras != null && extras.getBoolean("check_only", false);
            boolean force = extras != null && extras.getBoolean("force", false);
            return LsposedScopeHelper.handleProviderCall(
                    getContext(), requestedHost, checkOnly, force);
        }
        if (ModuleIpcContract.METHOD_RUNNING_TARGETS.equals(method)) {
            if (Binder.getCallingUid() != Process.myUid() && !uidOwnsPackage("com.android.shell")) {
                return null;
            }
            android.content.Context context = getContext();
            if (context == null) return null;
            String requestedHost = requestedHost(extras);
            if (requestedHost != null && callerContext(requestedHost) == null) {
                return null;
            }
            android.content.Context module = HostPackages.base(context.getApplicationContext());
            String targetPackage = (requestedHost == null || requestedHost.isEmpty())
                    ? HostPackages.ZALO : requestedHost;
            return RunningTargetStatus.toProviderBundle(
                    FrameworkConfig.supportsScopeRequests(module),
                    FrameworkConfig.runningTargets(module),
                    targetPackage,
                    BuildConfig.VERSION_CODE);
        }
        if (ModuleIpcContract.METHOD_CHECK_MODULE_UPDATE.equals(method)) {
            if (!syncCallerAllowed() || getContext() == null) return null;
            android.content.Context host = callerContext(requestedHost(extras));
            if (host == null) return null;
            ModuleUpdateStore.Snapshot snapshot = ModuleUpdateStore.checkNow(getContext());
            ModuleUpdatePolicy.ModeInfo mode = ModuleUpdateStore.resolveCompanionMode(
                    host, FrameworkConfig.serviceFrameworkName(getContext()));
            Bundle result = new Bundle();
            result.putString("status", snapshot.status);
            result.putString("error", snapshot.error);
            result.putBoolean("update_available", snapshot.isUpdateAvailable());
            result.putString("running_mode", mode.mode.wireValue);
            result.putString("detected_framework", mode.detectedFrameworkName);
            result.putString("install_strategy", mode.installStrategy().wireValue);
            if (snapshot.release != null) {
                result.putString("latest_version_name", snapshot.release.versionName);
                result.putInt("latest_version_code", snapshot.release.versionCode);
                result.putString("asset_name", snapshot.release.assetName);
                result.putBoolean("can_direct_install",
                        ModuleUpdatePolicy.canDirectInstall(mode, snapshot.release));
            }
            return result;
        }
        if (!ModuleIpcContract.METHOD_SYNC_PROPERTIES.equals(method)
                && !ModuleIpcContract.METHOD_APPLY_CONFIG.equals(method)) {
            return null;
        }
        if (!syncCallerAllowed()) return null;
        android.content.Context host = callerContext(requestedHost(extras));
        if (host == null) return null;
        TweakStore.initialize(host);
        boolean synced = FrameworkConfig.apply(host);
        Bundle result = new Bundle();
        NotificationRuleStore.RuleSet rules = NotificationRuleStore.load(host);
        result.putBoolean("synced", synced);
        result.putString("transport", FrameworkConfig.hasRemoteService()
                ? "framework_remote" : "provider_snapshot");
        ConfigSnapshot published = ConfigSnapshot.decode(TweakStore.preferences(host)
                .getString(ConfigSnapshot.KEY, null), BuildConfig.VERSION_CODE);
        result.putString("snapshot_id", synced && published != null ? published.id : "");
        result.putInt("notification_rule_count", rules.total());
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

    private boolean syncCallerAllowed() {
        return callerAllowed() || uidOwnsPackage("com.android.shell");
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        if (getContext() == null || values == null) {
            return null;
        }
        if (!callerAllowed()) {
            return null;
        }
        int match = MATCHER.match(uri);
        android.content.Context host = callerContext(uri.getQueryParameter(HOST_PACKAGE));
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
        if (!callerAllowed()) return -1;
        String feature = uri.getLastPathSegment();
        if (feature == null || feature.isEmpty()) return 0;
        android.content.Context host = callerContext(null);
        return host == null ? -1 : recordSelfCheck(host, feature, values);
    }

    static int recordSelfCheck(android.content.Context context, String feature,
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
        String storedEpoch = preferences.getString(KEY_SELF_CHECK_GENERATION, "");
        String storedRunId = preferences.getString(KEY_SELF_CHECK_RUN_ID, "");
        String runId = values.getAsString("run_id");
        int admission = ArtifactEvidenceIdentity.processAdmission(currentEpoch, storedEpoch,
                storedRunId, feature, runId);
        if (admission != 1) return admission;
        if (!currentEpoch.equals(storedEpoch)) {
            clearSelfCheck(preferences);
            storedRunId = "";
        }
        if (storedRunId.isEmpty()) {
            storedRunId = runId;
        } else if (!runId.equals(storedRunId)) {
            if ("symbol_schema".equals(feature)) {
                clearSelfCheck(preferences);
                storedRunId = runId;
            } else {
                return 0;
            }
        }
        SharedPreferences.Editor editor = preferences.edit();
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

    private boolean callerAllowed() {
        return HostPackages.callerPackage(getContext(), Binder.getCallingUid()) != null;
    }

    private android.content.Context callerContext(String requestedPackage) {
        if (requestedPackage != null) {
            if (!HostPackages.explicitHostAllowed(Binder.getCallingUid(), Process.myUid(),
                    uidOwnsPackage("com.android.shell"))
                    || !HostPackages.allows(HostPackages.additional(getContext()), requestedPackage)) {
                return null;
            }
            return HostPackages.scoped(getContext(), requestedPackage);
        }
        String caller = HostPackages.callerPackage(getContext(), Binder.getCallingUid());
        if (caller == null && uidOwnsPackage("com.android.shell")) {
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

    private static void clearSelfCheck(SharedPreferences preferences) {
        SharedPreferences.Editor editor = preferences.edit();
        for (String key : preferences.getAll().keySet()) {
            if (key.startsWith(SELF_CHECK_PREFIX)) editor.remove(key);
        }
        editor.remove(KEY_SELF_CHECK_GENERATION);
        editor.remove(KEY_SELF_CHECK_RUN_ID);
        editor.apply();
    }
}
