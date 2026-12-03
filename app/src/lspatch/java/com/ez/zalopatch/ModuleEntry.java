package com.ez.zalopatch;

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
        SymbolSchema.setModuleApkPathFromClassLoader(ModuleEntry.class.getClassLoader());
        bootstrap.hookContextCapture(param.classLoader, param.processName);
    }
}
