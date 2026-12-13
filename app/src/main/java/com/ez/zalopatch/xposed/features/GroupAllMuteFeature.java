package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.DexKitNotificationFingerprint;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpLog;
import com.ez.zalopatch.xposed.core.XpReflect;

import java.lang.reflect.Constructor;

/**
 * Suppresses {@code @All} group mention notifications in already-muted groups by updating
 * Zalo's notification {@code InputDataHolder} before in-app and out-app dispatch. Direct
 * {@code @me} mentions remain unaffected.
 */
public final class GroupAllMuteFeature extends Feature {
    static final String FEATURE = "notifications.mute_group_all";

    private final boolean preflight;
    private final String preflightError;

    public GroupAllMuteFeature(ClassLoader classLoader, boolean preflight, String preflightError) {
        super(classLoader);
        this.preflight = preflight;
        this.preflightError = preflightError == null ? "" : preflightError;
    }

    @Override
    public String getFeatureName() {
        return "GroupAllMute";
    }

    @Override
    public void doHook() {
        try {
            installHook();
        } catch (Throwable throwable) {
            SelfCheckRegistry.markFailed(FEATURE, "notification InputDataHolder", throwable);
            XpLog.e("ZaloPatch: group @All mute feature failed", throwable);
        }
    }

    private void installHook() {
        if (!HookConfig.isEnabled(Tweaks.KEY_NOTIFICATION_MUTE_GROUP_ALL)) {
            SelfCheckRegistry.markDisabled(FEATURE, "notification InputDataHolder");
            return;
        }
        if (!preflight) {
            SelfCheckRegistry.markStale(FEATURE, "structural preflight",
                    preflightError.isEmpty() ? "notification input holder is unavailable"
                            : preflightError);
            return;
        }
        SymbolProfile schema = SymbolSchema.activeForHooks(
                HookConfig.resolveModuleContextForHooks());
        String ownerName = schema.string(
                DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS, "");
        String target = ownerName + "#<init>(ZZZZZZZ)";
        if (ownerName.isEmpty()) {
            SelfCheckRegistry.markStale(FEATURE,
                    DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS,
                    "notification input holder is unavailable");
            return;
        }
        Class<?> owner;
        try {
            owner = XpReflect.findClass(ownerName, classLoader);
        } catch (ClassNotFoundException missing) {
            SelfCheckRegistry.markStale(FEATURE, target,
                    "notification input holder class is missing");
            return;
        }
        Constructor<?> ctor = DexKitNotificationFingerprint.inputHolderConstructor(owner);
        if (ctor == null) {
            SelfCheckRegistry.markStale(FEATURE, target,
                    "notification input holder constructor signature changed");
            return;
        }
        ctor.setAccessible(true);
        XpHooks.hookConstructor(FEATURE, ctor, new XpHooks.Before() {
            @Override
            public void before(XpHooks.HookParam param) {
                try {
                    if (param.args == null || param.args.length != 7) {
                        return;
                    }
                    if (!(param.args[1] instanceof Boolean)
                            || !(param.args[2] instanceof Boolean)
                            || !(param.args[3] instanceof Boolean)
                            || !(param.args[4] instanceof Boolean)) {
                        return;
                    }
                    boolean isMentionMe = (Boolean) param.args[1];
                    boolean isMentionAll = (Boolean) param.args[2];
                    boolean isMutedChat = (Boolean) param.args[3];
                    boolean isAllowedByMuteMentionException = (Boolean) param.args[4];
                    if (!DexKitNotificationFingerprint.shouldSuppressGroupAll(
                            isMentionMe, isMentionAll, isMutedChat,
                            isAllowedByMuteMentionException)) {
                        return;
                    }
                    param.args[3] = Boolean.TRUE;
                    param.args[4] = Boolean.FALSE;
                    SelfCheckRegistry.markSuppressed(FEATURE, target,
                            "muted @All in muted group");
                } catch (Throwable throwable) {
                    SelfCheckRegistry.markFailed(FEATURE, target, throwable);
                    XpLog.e("ZaloPatch: group @All mute hook failed", throwable);
                }
            }
        });
        SelfCheckRegistry.markInstalled(FEATURE, target, 1);
    }
}
