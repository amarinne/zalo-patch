package com.ez.zalopatch;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

/**
 * Hook-process reporter that publishes the single frozen {@link RuntimeMode.Decision} to the
 * companion app. Performs zero independent framework classification.
 */
public final class RuntimeEnvironmentReporter {
    private static volatile boolean latestReported;

    private RuntimeEnvironmentReporter() {
    }

    public static RuntimeEnvironment.Framework latestFramework() {
        return RuntimeEnvironment.Framework.fromLoader(RuntimeMode.current().loader);
    }

    public static boolean hasLatestReport() {
        return latestReported;
    }

    public static void report(Context context) {
        if (context == null || !HostPackages.canLoad(context.getPackageName(), context.getClassLoader())) {
            return;
        }
        RuntimeMode.Decision mode = RuntimeMode.isResolved()
                ? RuntimeMode.current() : RuntimeMode.resolve(context);
        RuntimeEnvironment.Framework framework = RuntimeEnvironment.Framework.fromLoader(mode.loader);
        long zaloVersion = SymbolSchema.installedZaloVersionCode(context);
        latestReported = true;
        if (mode.isHostOwned()) {
            return;
        }
        Bundle extras = new Bundle();
        extras.putString("framework", framework.value());
        extras.putString("framework_name", RuntimeMode.frameworkName());
        extras.putString("runtime_mode", mode.loader.wireValue);
        extras.putString("config_owner", mode.owner.wireValue);
        extras.putString("runtime_evidence", mode.evidence);
        extras.putInt("module_version_code", BuildConfig.VERSION_CODE);
        extras.putLong("zalo_version_code", zaloVersion);
        Context providerContext = HookConfig.resolveModuleContextForHooks();
        if (providerContext == null) providerContext = context;
        try {
            Bundle response = providerContext.getContentResolver().call(
                    ModuleIpcContract.providerUri(),
                    ModuleIpcContract.METHOD_RECORD_RUNTIME_ENVIRONMENT, null, extras);
            if (response != null && response.getBoolean("recorded", false)) return;
        } catch (Throwable ignored) {
        }
        sendFallback(context, extras);
    }

    private static void sendFallback(Context context, Bundle extras) {
        try {
            ModuleIpcContract.sendModuleBroadcast(context,
                    ModuleIpcContract.ACTION_RECORD_RUNTIME_ENVIRONMENT, extras);
        } catch (Throwable throwable) {
            Log.i("ZaloPatch", "Runtime environment fallback failed: "
                    + throwable.getClass().getSimpleName());
        }
    }
}
