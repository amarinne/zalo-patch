package com.ez.zalopatch;

import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.features.ReactionEmojiResources;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class ModuleEntry implements IXposedHookLoadPackage, IXposedHookZygoteInit {
    private final ModuleBootstrap bootstrap = new ModuleBootstrap();

    @Override
    public void initZygote(StartupParam param) {
        ReactionEmojiResources.setModuleApkPath(param.modulePath);
        SymbolSchema.setModuleApkPath(param.modulePath);
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam param) {
        if (!HostPackages.canLoad(param.packageName, param.classLoader)) return;
        RuntimeMode.setFrameworkEvidence(XpHooks.frameworkName(), XpHooks.apiVersion());
        HookConfig.identify(param.packageName);
        HookConfig.init();
        RuntimeMode.setModuleApkPathFallbackFromClassLoader(ModuleEntry.class.getClassLoader());
        ReactionEmojiResources.setModuleApkPathIfUnset(RuntimeMode.moduleApkPath());
        bootstrap.hookContextCapture(param.classLoader, param.processName);
    }
}
