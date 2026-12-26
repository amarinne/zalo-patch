package com.ez.zalopatch.xposed.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import androidx.core.content.ContextCompat;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolSchema;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public abstract class Feature {
    protected final ClassLoader classLoader;
    private final Set<String> loggedSymbolFailures = ConcurrentHashMap.newKeySet();

    protected Feature(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    public abstract String getFeatureName();

    public abstract void doHook() throws Throwable;

    protected final boolean runGuarded(String label, String feature, String target,
                                       ThrowingRunnable body) {
        try {
            body.run();
            SelfCheckRegistry.markInstalled(feature, target, 1);
            log(label + " installed");
            return true;
        } catch (Throwable throwable) {
            SelfCheckRegistry.markStale(feature, target,
                    throwable.getClass().getSimpleName() + " " + throwable.getMessage());
            log(label + " skipped: " + throwable.getClass().getSimpleName() + " "
                    + throwable.getMessage());
            return false;
        }
    }

    /**
     * Listens for one debug broadcast. It has to be exported because shell-sent broadcasts cross
     * UIDs, so callers register it only in debug-started processes, every broadcast re-checks the
     * live debug property, and handlers accept fixed values only.
     */
    protected static void onDebugBroadcast(String action, Consumer<Intent> handler) {
        Context context = HookConfig.resolveFallbackContextForHooks();
        if (context == null) throw new IllegalStateException("application context unavailable");
        ContextCompat.registerReceiver(context, new BroadcastReceiver() {
            @Override
            public void onReceive(Context ignored, Intent intent) {
                if (HookConfig.isDebugCurrentlyEnabled() && intent != null
                        && action.equals(intent.getAction())) {
                    handler.accept(intent);
                }
            }
        }, new IntentFilter(action), ContextCompat.RECEIVER_EXPORTED);
    }

    protected interface ThrowingRunnable {
        void run() throws Throwable;
    }

    protected static String schemaString(String path) {
        return schemaString(path, "");
    }

    protected static String schemaString(String path, String fallback) {
        return SymbolSchema.string(HookConfig.resolveModuleContextForHooks(), path, fallback);
    }

    /** Logs a missing symbol once per process, and only while debug diagnostics are on. */
    protected final void logSymbolFailure(String kind, String symbol, Throwable throwable) {
        if (HookConfig.isDebugEnabled() && loggedSymbolFailures.add(kind + ":" + symbol)) {
            log("Symbol resolution miss " + kind + "=" + symbol
                    + " exception=" + throwable.getClass().getSimpleName());
        }
    }

    protected static String classNameOf(Object object) {
        return object == null ? "null" : object.getClass().getName();
    }

    protected final void log(String message) {
        String fullMessage = "ZaloPatch: [" + getFeatureName() + "] " + message;
        XpLog.i(fullMessage);
        if (HookConfig.isDebugEnabled()) {
            Log.i("ZaloPatch", fullMessage);
        }
    }
}
