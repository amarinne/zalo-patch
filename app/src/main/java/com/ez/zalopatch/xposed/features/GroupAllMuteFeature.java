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
        String target = ownerName + "#<init>(boolean...)";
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
        DexKitNotificationFingerprint.InputHolderLayout layout =
                DexKitNotificationFingerprint.resolveInputHolderLayout(owner);
        if (layout == null) {
            SelfCheckRegistry.markStale(FEATURE, target,
                    "notification input holder constructor signature changed");
            return;
        }
        Constructor<?> ctor = layout.constructor;
        final String resolvedTarget = ownerName + layout.signature();
        ctor.setAccessible(true);
        XpHooks.hookConstructor(FEATURE, ctor, new XpHooks.Before() {
            @Override
            public void before(XpHooks.HookParam param) {
                try {
                    if (param.args == null || param.args.length != layout.paramCount) {
                        return;
                    }
                    if (!(param.args[layout.mentionMeIndex] instanceof Boolean)
                            || !(param.args[layout.mentionAllIndex] instanceof Boolean)
                            || !(param.args[layout.mutedChatIndex] instanceof Boolean)
                            || !(param.args[layout.allowedByMuteMentionExceptionIndex] instanceof Boolean)) {
                        return;
                    }
                    boolean isMentionMe = (Boolean) param.args[layout.mentionMeIndex];
                    boolean isMentionAll = (Boolean) param.args[layout.mentionAllIndex];
                    boolean isMutedChat = (Boolean) param.args[layout.mutedChatIndex];
                    boolean isAllowedByMuteMentionException =
                            (Boolean) param.args[layout.allowedByMuteMentionExceptionIndex];
                    if (!DexKitNotificationFingerprint.shouldSuppressGroupAll(
                            isMentionMe, isMentionAll, isMutedChat,
                            isAllowedByMuteMentionException)) {
                        return;
                    }
                    param.args[layout.mutedChatIndex] = Boolean.TRUE;
                    param.args[layout.allowedByMuteMentionExceptionIndex] = Boolean.FALSE;
                    SelfCheckRegistry.markSuppressed(FEATURE, resolvedTarget,
                            "muted @All in muted group");
                } catch (Throwable throwable) {
                    SelfCheckRegistry.markFailed(FEATURE, resolvedTarget, throwable);
                    XpLog.e("ZaloPatch: group @All mute hook failed", throwable);
                }
            }
        });
        SelfCheckRegistry.markInstalled(FEATURE, resolvedTarget, 1);
    }
}
