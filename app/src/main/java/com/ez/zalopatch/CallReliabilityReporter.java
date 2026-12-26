package com.ez.zalopatch;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Hook-process reporter that sends Zalo's host-only notification and background restriction state
 * to the companion app on startup and activity resume, throttled on unchanged payloads.
 *
 * <p>In integrated (host-owned) mode this sends nothing because the in-app settings UI reads the
 * live state directly inside Zalo.
 */
public final class CallReliabilityReporter {
    static final long UNCHANGED_THROTTLE_MS = 60_000L;
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ZaloPatchCallReliability");
        thread.setDaemon(true);
        return thread;
    });
    private static CallReliability.HostSnapshot lastSent;
    private static long lastSentElapsedMs;

    private CallReliabilityReporter() {
    }

    public static void install(Context context) {
        if (context == null || !HostPackages.canLoad(context.getPackageName(), context.getClassLoader())) {
            return;
        }
        RuntimeMode.Decision mode = RuntimeMode.isResolved()
                ? RuntimeMode.current() : RuntimeMode.resolve(context);
        if (mode.isHostOwned()) {
            return;
        }
        Context appContext = context.getApplicationContext();
        if (appContext == null) appContext = context;
        if (INSTALLED.compareAndSet(false, true) && appContext instanceof Application app) {
            Context finalApp = appContext;
            app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityResumed(Activity activity) {
                    scheduleReport(finalApp);
                }

                @Override public void onActivityCreated(Activity activity, Bundle savedInstanceState) { }
                @Override public void onActivityStarted(Activity activity) { }
                @Override public void onActivityPaused(Activity activity) { }
                @Override public void onActivityStopped(Activity activity) { }
                @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) { }
                @Override public void onActivityDestroyed(Activity activity) { }
            });
        }
        scheduleReport(appContext);
    }

    private static void scheduleReport(Context appContext) {
        EXECUTOR.execute(() -> reportNow(appContext));
    }

    static boolean shouldSend(
            CallReliability.HostSnapshot previous,
            long previousElapsedMs,
            CallReliability.HostSnapshot current,
            long nowElapsedMs) {
        if (current == null || !current.reported()) return false;
        if (previous == null) return true;
        if (!current.samePayload(previous)) return true;
        return nowElapsedMs - previousElapsedMs >= UNCHANGED_THROTTLE_MS;
    }

    private static void reportNow(Context context) {
        try {
            long zaloVersion = SymbolSchema.installedZaloVersionCode(context);
            if (zaloVersion <= 0L) return;
            CallReliability.HostSnapshot snapshot = CallReliability.readHostLive(
                    context, BuildConfig.VERSION_CODE, zaloVersion);
            long now = SystemClock.elapsedRealtime();
            if (!shouldSend(lastSent, lastSentElapsedMs, snapshot, now)) {
                return;
            }
            Bundle extras = new Bundle();
            extras.putInt("schema", snapshot.schemaVersion());
            extras.putInt("module_version_code", snapshot.moduleVersionCode());
            extras.putLong("zalo_version_code", snapshot.zaloVersionCode());
            extras.putInt("notifications", snapshot.notificationsEnabled());
            extras.putInt("call_channel_importance", snapshot.callChannelImportance());
            extras.putInt("chat_channel_importance", snapshot.chatChannelImportance());
            extras.putInt("full_screen", snapshot.fullScreenIntent());
            extras.putInt("background_restricted", snapshot.backgroundRestricted());
            extras.putInt("data_restricted", snapshot.dataRestricted());

            boolean sent = sendViaProvider(context, extras) || sendFallback(context, extras);
            if (sent) {
                lastSent = snapshot;
                lastSentElapsedMs = now;
            }
        } catch (Throwable throwable) {
            if (HookConfig.isDebugEnabled()) {
                Log.i("ZaloPatch", "Call reliability report skipped: "
                        + throwable.getClass().getSimpleName());
            }
        }
    }

    private static boolean sendViaProvider(Context context, Bundle extras) {
        Context providerContext = HookConfig.resolveModuleContextForHooks();
        if (providerContext == null) providerContext = context;
        try {
            Bundle response = providerContext.getContentResolver().call(
                    ModuleIpcContract.providerUri(),
                    ModuleIpcContract.METHOD_RECORD_CALL_RELIABILITY, null, extras);
            return response != null && response.getBoolean("recorded", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean sendFallback(Context context, Bundle extras) {
        try {
            return ModuleIpcContract.sendModuleBroadcast(context,
                    ModuleIpcContract.ACTION_RECORD_CALL_RELIABILITY, extras);
        } catch (Throwable throwable) {
            if (HookConfig.isDebugEnabled()) {
                Log.i("ZaloPatch", "Call reliability fallback failed: "
                        + throwable.getClass().getSimpleName());
            }
            return false;
        }
    }
}
