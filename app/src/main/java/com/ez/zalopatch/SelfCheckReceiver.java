package com.ez.zalopatch;

import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import java.util.concurrent.atomic.AtomicBoolean;

public final class SelfCheckReceiver extends BroadcastReceiver {
    public static final String ACTION_UPDATE = ModuleIpcContract.ACTION_SELF_CHECK_UPDATE;
    public static final String ACTION_RECORD_NOTIFICATION_HISTORY =
            ModuleIpcContract.ACTION_RECORD_NOTIFICATION_HISTORY;
    public static final String ACTION_COMPLETE_RUNTIME_DISCOVERY =
            ModuleIpcContract.ACTION_COMPLETE_RUNTIME_DISCOVERY;
    public static final String ACTION_RECORD_RUNTIME_DISCOVERY_EVIDENCE =
            ModuleIpcContract.ACTION_RECORD_RUNTIME_DISCOVERY_EVIDENCE;
    public static final String ACTION_RECORD_RUNTIME_ENVIRONMENT =
            ModuleIpcContract.ACTION_RECORD_RUNTIME_ENVIRONMENT;
    public static final String ACTION_RECORD_CALL_RELIABILITY =
            ModuleIpcContract.ACTION_RECORD_CALL_RELIABILITY;
    public static final String ACTION_RECORD_DEXKIT_CACHE =
            ModuleIpcContract.ACTION_RECORD_DEXKIT_CACHE;
    public static final String ACTION_RECORD_DEXKIT_FAILURE =
            ModuleIpcContract.ACTION_RECORD_DEXKIT_FAILURE;
    public static final String ACTION_CLEAR_DEXKIT_CACHE =
            ModuleIpcContract.ACTION_CLEAR_DEXKIT_CACHE;
    public static final String EXTRA_VALUES = ModuleIpcContract.EXTRA_VALUES;
    private static final AtomicBoolean REJECTION_LOGGED = new AtomicBoolean(false);

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        if (Build.VERSION.SDK_INT < 34) return;
        int senderUid = getSentFromUid();
        String caller = HostPackages.callerPackage(context, senderUid);
        if (caller == null) {
            if (REJECTION_LOGGED.compareAndSet(false, true)) {
                Log.w("ZaloPatch", "SelfCheck fallback rejected sender "
                        + rejectedSenderDescription());
            }
            return;
        }
        handleAllowed(HostPackages.scoped(context, caller), intent, senderUid);
    }

    static void handleAllowed(Context context, Intent intent) {
        handleAllowed(context, intent, Process.myUid());
    }

    static void handleAllowed(Context context, Intent intent, int senderUid) {
        if (ACTION_RECORD_CALL_RELIABILITY.equals(intent.getAction())) {
            if (!CallReliabilityStore.sameAndroidUser(senderUid, Process.myUid())) return;
            CallReliabilityStore.recordFromIntent(context, intent,
                    HostPackages.installedTargetVersionCode(context));
            return;
        }
        if (ACTION_RECORD_RUNTIME_ENVIRONMENT.equals(intent.getAction())) {
            long reportedVersion = intent.getLongExtra("zalo_version_code", -1L);
            if (reportedVersion <= 0L
                    || reportedVersion != HostPackages.installedTargetVersionCode(context)) return;
            RuntimeEnvironment.record(context,
                    intent.getStringExtra("framework"),
                    intent.getStringExtra("framework_name"),
                    intent.getStringExtra("runtime_mode"),
                    intent.getStringExtra("config_owner"),
                    intent.getStringExtra("runtime_evidence"),
                    intent.getIntExtra("module_version_code", -1),
                    reportedVersion);
            return;
        }
        if (ACTION_COMPLETE_RUNTIME_DISCOVERY.equals(intent.getAction())) {
            DiagnosticsState.completeRuntimeDiscovery(
                    context, intent.getLongExtra("version_code", -1L));
            ZaloArtifactState.requestRemapUpload(context);
            return;
        }
        if (ACTION_RECORD_RUNTIME_DISCOVERY_EVIDENCE.equals(intent.getAction())) {
            RemapEvidenceStore.record(context, intent.getLongExtra("version_code", -1L),
                    intent.getStringExtra("kind"), intent.getStringExtra("value"));
            return;
        }
        if (ACTION_RECORD_DEXKIT_CACHE.equals(intent.getAction())) {
            String json = intent.getStringExtra("json");
            if (json != null && !json.isEmpty()) {
                if (DexKitStore.save(context, json)) {
                    FrameworkConfig.syncDexKitMirror(context);
                    if (!HostPackages.renamed(context)) ZaloArtifactState.requestRemapUpload(context);
                }
            }
            return;
        }
        if (ACTION_RECORD_DEXKIT_FAILURE.equals(intent.getAction())) {
            String scope = intent.getStringExtra("scope");
            if (scope != null && !scope.isEmpty()) {
                DexKitStore.recordFailure(context, System.currentTimeMillis(), scope);
                FrameworkConfig.syncDexKitMirror(context);
            }
            return;
        }
        if (ACTION_CLEAR_DEXKIT_CACHE.equals(intent.getAction())) {
            DexKitStore.clear(context);
            FrameworkConfig.syncDexKitMirror(context);
            return;
        }
        if (ACTION_RECORD_NOTIFICATION_HISTORY.equals(intent.getAction())) {
            Object extra = intent.getParcelableExtra(EXTRA_VALUES);
            if (!(extra instanceof ContentValues)) return;
            ContentValues values = (ContentValues) extra;
            if (SettingsChanges.runtimeBoolean(context, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY)) {
                try {
                    long id = new NotificationHistoryStore(context).record(values);
                    if (id >= 0L || id == -2L) {
                        recordHistoryStatus(context, "active", intent, "");
                    } else {
                        recordHistoryStatus(context, "failed", intent, "history_insert_failed");
                    }
                } catch (Throwable throwable) {
                    recordHistoryStatus(context, "failed", intent,
                            throwable.getClass().getSimpleName());
                }
            }
            return;
        }
        if (!ACTION_UPDATE.equals(intent.getAction())) return;
        ContentValues values = selfCheckValues(intent);
        String feature = intent.getStringExtra("feature");
        if (feature != null && !feature.isEmpty()) {
            ConfigProvider.recordSelfCheck(context, feature, values);
        }
    }

    private static void recordHistoryStatus(
            Context context, String status, Intent intent, String error) {
        android.content.SharedPreferences preferences = TweakStore.preferences(context);
        String prefix = "selfcheck.notifications.history.";
        int hits = preferences.getInt(prefix + "hit_count", 0);
        android.content.SharedPreferences.Editor editor = preferences.edit()
                .putString(prefix + "status", status)
                .putString(prefix + "target", intent.getStringExtra("target") == null
                        ? "NotificationManager.notify" : intent.getStringExtra("target"))
                .putString(prefix + "detail", intent.getStringExtra("detail") == null
                        ? "" : intent.getStringExtra("detail"))
                .putString(prefix + "error", error == null ? "" : error)
                .putLong(prefix + "updated_at", System.currentTimeMillis());
        if ("active".equals(status)) editor.putInt(prefix + "hit_count", hits + 1);
        editor.apply();
        if ("failed".equals(status)) {
            ContentValues trace = new ContentValues();
            trace.put("status", status);
            trace.put("target", intent.getStringExtra("target"));
            trace.put("error", error);
            trace.put("updated_at", System.currentTimeMillis());
            trace.put("artifact_generation", preferences.getString(
                    ZaloArtifactState.KEY_GENERATION, ""));
            trace.put("run_id", preferences.getString("internal.selfcheck_run_id", ""));
            RuntimeStatusTraceStore.record(context, "notifications.history", trace);
        }
    }

    private static ContentValues selfCheckValues(Intent intent) {
        ContentValues values = new ContentValues();
        values.put("status", intent.getStringExtra("status"));
        values.put("target", intent.getStringExtra("target"));
        values.put("install_count", intent.getIntExtra("install_count", 0));
        values.put("hit_count", intent.getIntExtra("hit_count", 0));
        values.put("detail", intent.getStringExtra("detail"));
        values.put("error", intent.getStringExtra("error"));
        values.put("updated_at", intent.getLongExtra("updated_at", 0L));
        values.put("artifact_lightweight", intent.getStringExtra("artifact_lightweight"));
        values.put("artifact_generation", intent.getStringExtra("artifact_generation"));
        values.put("module_version_code", intent.getIntExtra("module_version_code", -1));
        values.put("profile_sha256", intent.getStringExtra("profile_sha256"));
        values.put("run_id", intent.getStringExtra("run_id"));
        values.put("config_snapshot_id", intent.getStringExtra("config_snapshot_id"));
        return values;
    }

    private String rejectedSenderDescription() {
        if (Build.VERSION.SDK_INT < 34) {
            return "identity unavailable below API 34";
        }
        return "package=" + getSentFromPackage() + " uid=" + getSentFromUid();
    }
}
