package com.ez.zalopatch;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.ez.zalopatch.xposed.core.MainFeatures;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpLog;
import com.ez.zalopatch.xposed.features.ZcloudBannerFeature;

import java.util.concurrent.atomic.AtomicBoolean;

final class ModuleBootstrap {
    private static final String TAG = "ZaloPatch";
    private static final long RESOURCE_HOOK_OBSERVATION_WINDOW_MS = 5_000L;
    private final AtomicBoolean featuresStarted = new AtomicBoolean(false);

    void hookContextCapture(ClassLoader classLoader, String hostProcessName) {
        try {
            XpHooks.After onAttached = (XpHooks.HookParam param) -> {
                if (param.args == null || param.args.length == 0
                        || !(param.args[0] instanceof Context)) {
                    return;
                }
                Context context = (Context) param.args[0];
                if (!HostPackages.admitted(context)) return;
                HookConfig.setAppContext(context);
                ClassLoader appClassLoader = context.getClassLoader();
                startFeatures(
                        appClassLoader != null ? appClassLoader : classLoader,
                        HostPackages.mainProcess(context, hostProcessName));
            };
            XpHooks.hookAllMethods("entry", Application.class, "attach", onAttached);
        } catch (Throwable throwable) {
            XpLog.e(TAG + ": Application#attach hook failed", throwable);
        }
    }

    void startFeatures(ClassLoader classLoader, boolean mainProcess) {
        if (!featuresStarted.compareAndSet(false, true)) {
            return;
        }
        Handler mainHandler = new Handler(Looper.getMainLooper());
        mainHandler.post(() -> {
            HookConfig.logStartupSnapshot();
            MainFeatures.start(classLoader, mainProcess, ZcloudBannerFeature.observed());
            if (mainProcess) {
                mainHandler.postDelayed(() -> RuntimeEnvironmentReporter.report(
                                HookConfig.resolveFallbackContextForHooks(),
                                ZcloudBannerFeature.observed()
                                        ? RuntimeEnvironment.ResourceHooks.OBSERVED
                                        : RuntimeEnvironment.ResourceHooks.UNAVAILABLE),
                        RESOURCE_HOOK_OBSERVATION_WINDOW_MS);
            }
        });
    }
}
