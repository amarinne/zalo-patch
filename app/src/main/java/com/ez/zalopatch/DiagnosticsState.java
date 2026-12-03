package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;

public final class DiagnosticsState {
    public static final String KEY_RUNTIME_DISCOVERY_REQUESTED =
            ModulePreferences.KEY_RUNTIME_DISCOVERY_REQUESTED;
    public static final String KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE =
            ModulePreferences.KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE;

    private DiagnosticsState() {
    }

    public static boolean isRuntimeDiscoveryRequested(Context context) {
        return ModulePreferences.open(context).getBoolean(KEY_RUNTIME_DISCOVERY_REQUESTED, false);
    }

    public static long runtimeDiscoveryLastVersionCode(Context context) {
        return ModulePreferences.open(context).getLong(KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE, -1L);
    }

    public static boolean requestRuntimeDiscovery(Context context) {
        long installedVersion = HostPackages.installedTargetVersionCode(context);
        if (installedVersion > 0L
                && installedVersion == runtimeDiscoveryLastVersionCode(context)) {
            return true;
        }
        RemapEvidenceStore.clear(context);
        boolean committed = ModulePreferences.open(context)
                .edit()
                .putBoolean(KEY_RUNTIME_DISCOVERY_REQUESTED, true)
                .commit();
        TweakStore.initialize(context);
        return committed && FrameworkConfig.refreshState(context);
    }

    public static void clearRuntimeDiscoveryRequest(Context context) {
        ModulePreferences.open(context)
                .edit()
                .putBoolean(KEY_RUNTIME_DISCOVERY_REQUESTED, false)
                .commit();
        TweakStore.initialize(context);
        FrameworkConfig.refreshState(context);
    }

    public static void completeRuntimeDiscovery(Context context, long versionCode) {
        SharedPreferences.Editor editor = ModulePreferences.open(context).edit();
        editor.putBoolean(KEY_RUNTIME_DISCOVERY_REQUESTED, false);
        editor.putLong(KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE, versionCode);
        editor.apply();
        TweakStore.initialize(context);
        FrameworkConfig.refreshState(context);
    }

}
