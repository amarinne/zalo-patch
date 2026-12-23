package com.ez.zalopatch;

import android.content.Context;

import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpLog;
import com.ez.zalopatch.xposed.features.BottomTabsFeature;
import com.ez.zalopatch.xposed.features.CallRecordingFeature;
import com.ez.zalopatch.xposed.features.NotificationFeature;
import com.ez.zalopatch.xposed.features.ReactionEmojiResources;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

public final class ZaloPatchModule extends XposedModule {
    private static final String TAG = "ZaloPatch";
    private final ModuleBootstrap bootstrap = new ModuleBootstrap();
    private volatile String processName = "";

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        processName = param.getProcessName();
        XpHooks.attach(this);
        RuntimeMode.setFrameworkEvidence(XpHooks.frameworkName(), XpHooks.apiVersion());
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!HostPackages.canLoad(param.getPackageName(), param.getClassLoader())) {
            return;
        }
        if (XpHooks.framework() == null) {
            XpHooks.attach(this);
        }
        RuntimeMode.setFrameworkEvidence(XpHooks.frameworkName(), XpHooks.apiVersion());
        // Package identity must be fixed before the remote group selects a snapshot.
        HookConfig.identify(param.getPackageName());
        HookConfig.initRemote(new HookConfig.RemoteConfig() {
            @Override public long properties() { return getFrameworkProperties(); }
            @Override public String readSnapshot() {
                return getRemotePreferences(HookConfig.remoteGroup())
                        .getString(ConfigSnapshot.KEY, null);
            }
            @Override public String readTranslationLiveSnapshot() {
                return getRemotePreferences(HookConfig.remoteGroup())
                        .getString(ConfigSnapshot.TRANSLATION_KEY, null);
            }
        });
        HookConfig.init();
        try {
            ReactionEmojiResources.setModuleApplicationInfo(getModuleApplicationInfo());
            SymbolSchema.setModuleApkPath(getModuleApplicationInfo().sourceDir);
        } catch (Throwable throwable) {
            XpLog.w(TAG + ": module APK path unavailable: " + throwable);
        }
        RuntimeMode.setModuleApkPathFallbackFromClassLoader(ZaloPatchModule.class.getClassLoader());
        ReactionEmojiResources.setModuleApkPathIfUnset(RuntimeMode.moduleApkPath());
        XpLog.i(TAG + ": loaded into "
                + (processName.isEmpty() ? param.getPackageName() : processName));
        bootstrap.hookContextCapture(param.getClassLoader(), processName);
    }

    static boolean allowsHotReload(boolean debugBuild, boolean recordingActive) {
        return debugBuild && !recordingActive;
    }

    @Override
    public boolean onHotReloading(XposedModuleInterface.HotReloadingParam param) {
        boolean recordingActive = CallRecordingFeature.blocksHotReload();
        if (!allowsHotReload(BuildConfig.DEBUG, recordingActive)) {
            XpLog.w(TAG + (BuildConfig.DEBUG
                    ? ": hot reload rejected while a recording is active"
                    : ": hot reload disabled in release build"));
            return false;
        }
        CallRecordingFeature.prepareHotReload();
        NotificationFeature.prepareHotReload();
        BottomTabsFeature.retireForHotReload();
        XpLog.i(TAG + ": hot reload accepted");
        return true;
    }

    /**
     * New code path for hot reload. Package lifecycle callbacks are not replayed, so
     * old hooks are removed and the feature set is reinstalled against the live Zalo
     * application, whose context and class loader outlive the module generation.
     */
    @Override
    public void onHotReloaded(XposedModuleInterface.HotReloadedParam param) {
        try {
            for (io.github.libxposed.api.XposedInterface.HookHandle old
                    : param.getOldHookHandles()) {
                try {
                    old.unhook();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable throwable) {
            XpLog.w(TAG + ": old hook cleanup failed: " + throwable);
        }
        XpHooks.attach(this);
        RuntimeMode.setFrameworkEvidence(XpHooks.frameworkName(), XpHooks.apiVersion());
        // Identity precedes snapshot selection on hot reload too; the live application context
        // is the only reliable source after package lifecycle callbacks were skipped.
        Context application = HookConfig.resolveFallbackContextForHooks();
        if (application == null) return;
        try {
            ReactionEmojiResources.setModuleApplicationInfo(getModuleApplicationInfo());
            SymbolSchema.setModuleApkPath(getModuleApplicationInfo().sourceDir);
        } catch (Throwable throwable) {
            XpLog.w(TAG + ": module APK path unavailable: " + throwable);
        }
        RuntimeMode.setModuleApkPathFallbackFromClassLoader(ZaloPatchModule.class.getClassLoader());
        ReactionEmojiResources.setModuleApkPathIfUnset(RuntimeMode.moduleApkPath());
        RuntimeMode.resolveFresh(application);
        if (!HostPackages.admitted(application)) return;
        HookConfig.identify(application.getPackageName());
        HookConfig.initRemote(new HookConfig.RemoteConfig() {
            @Override public long properties() { return getFrameworkProperties(); }
            @Override public String readSnapshot() {
                return getRemotePreferences(HookConfig.remoteGroup())
                        .getString(ConfigSnapshot.KEY, null);
            }
            @Override public String readTranslationLiveSnapshot() {
                return getRemotePreferences(HookConfig.remoteGroup())
                        .getString(ConfigSnapshot.TRANSLATION_KEY, null);
            }
        });
        HookConfig.init();
        HookConfig.reload();
        boolean mainProcess = HostPackages.mainProcess(application, param.getProcessName());
        HookConfig.setAppContext(application);
        ClassLoader appClassLoader = application.getClassLoader();
        ClassLoader classLoader = appClassLoader != null
                ? appClassLoader
                : ZaloPatchModule.class.getClassLoader();
        XpLog.i(TAG + ": hot reloaded in " + param.getProcessName());
        bootstrap.startFeatures(classLoader, mainProcess);
    }
}
