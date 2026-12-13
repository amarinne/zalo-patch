package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpReflect;

import java.lang.reflect.Method;

/**
 * Removes Google Drive media backup upload age cutoff and Drive retention pruning cutoff
 * by overriding Zalo's shared integer preference reader for those two keys.
 */
public final class BackupMediaAgeFeature extends Feature {
    public static final String FEATURE = Tweaks.KEY_BACKUP_UNLIMITED_MEDIA_AGE;

    private final boolean preflight;
    private final String preflightError;

    public BackupMediaAgeFeature(ClassLoader classLoader, boolean preflight, String preflightError) {
        super(classLoader);
        this.preflight = preflight;
        this.preflightError = preflightError == null ? "" : preflightError;
    }

    @Override
    public String getFeatureName() {
        return "BackupMediaAge";
    }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(Tweaks.KEY_BACKUP_UNLIMITED_MEDIA_AGE)) {
            SelfCheckRegistry.markDisabled(FEATURE, "Drive media backup age limit override");
            return;
        }
        if (!preflight) {
            SelfCheckRegistry.markStale(FEATURE, "structural preflight", preflightError);
            return;
        }
        SymbolProfile schema = SymbolSchema.activeForHooks(
                HookConfig.resolveModuleContextForHooks());
        String readerClass = schema.string("symbols.passcode.prefs_int_reader_class", "");
        String readerMethod = schema.string("symbols.passcode.prefs_int_reader_method", "");
        String target = "source=" + schema.source + " " + readerClass + "#" + readerMethod
                + "(I,String,Z)I";
        runGuarded("unlimited Drive media age", FEATURE, target, () -> {
            Class<?> owner = XpReflect.findClass(readerClass, classLoader);
            Method read = owner.getDeclaredMethod(readerMethod,
                    int.class, String.class, boolean.class);
            read.setAccessible(true);
            XpHooks.hookMethod(FEATURE, read, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (param.args == null || param.args.length < 2
                            || !(param.args[1] instanceof String key)
                            || !BackupMediaAgeDecision.isManagedKey(key)) {
                        return;
                    }
                    if (!HookConfig.isEnabled(Tweaks.KEY_BACKUP_UNLIMITED_MEDIA_AGE)
                            || param.hasThrowable()
                            || !(param.getResult() instanceof Number number)) {
                        return;
                    }
                    int nativeValue = number.intValue();
                    int effective = BackupMediaAgeDecision.effectiveInt(true, key, nativeValue);
                    if (effective == nativeValue) {
                        return;
                    }
                    param.setResult(effective);
                    SelfCheckRegistry.incrementHit(FEATURE,
                            readerClass + "#" + readerMethod,
                            key + "=" + effective);
                }
            });
            SelfCheckRegistry.markInstalled(FEATURE, target, 1);
        });
    }
}
