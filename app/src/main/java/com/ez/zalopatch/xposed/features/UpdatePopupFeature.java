package com.ez.zalopatch.xposed.features;

import android.content.ContextWrapper;
import android.content.Intent;

import com.ez.zalopatch.DexKitUpdatePopupsFingerprint;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpLog;
import com.ez.zalopatch.xposed.core.XpReflect;

import java.lang.reflect.Method;

/**
 * Suppresses Google Play in-app update/review prompts and Zalo's remote update
 * reminder/badge popups when {@code ui.disable_update_popups} is enabled.
 */
public final class UpdatePopupFeature extends Feature {
    private static final String FEATURE = Tweaks.KEY_DISABLE_UPDATE_POPUPS;
    private final boolean nativeRoutesReady;

    public UpdatePopupFeature(ClassLoader classLoader, boolean nativeRoutesReady) {
        super(classLoader);
        this.nativeRoutesReady = nativeRoutesReady;
    }

    @Override
    public String getFeatureName() {
        return "UpdatePopups";
    }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(FEATURE)) {
            SelfCheckRegistry.markDisabled(FEATURE, "update & rating popups");
            return;
        }
        try {
            int hooked = hookPlayCoreServiceBinds();
            int nativeHooked = nativeRoutesReady ? hookZaloUpdateAndReviewGates() : 0;
            int total = hooked + nativeHooked;
            if (total == 0) {
                SelfCheckRegistry.markStale(FEATURE, "update & rating popups",
                        "no update or rating hooks installed");
                return;
            }
            SelfCheckRegistry.markInstalled(FEATURE,
                    nativeHooked > 0 ? "Play Core + Zalo update/review gates"
                            : "Play Core bindService", total);
        } catch (Throwable throwable) {
            SelfCheckRegistry.markFailed(FEATURE, "update & rating popups", throwable);
            XpLog.e("ZaloPatch: update/rating popup suppression failed", throwable);
        }
    }

    private int hookPlayCoreServiceBinds() {
        int hooked = 0;
        Class<?> contextImpl = XpReflect.findClassIfExists("android.app.ContextImpl", classLoader);
        if (contextImpl != null) {
            hooked += hookBindServiceMethods(contextImpl, "ContextImpl");
        }
        hooked += hookBindServiceMethods(ContextWrapper.class, "ContextWrapper");
        return hooked;
    }

    private int hookBindServiceMethods(Class<?> clazz, String label) {
        int hooked = 0;
        for (Method method : clazz.getDeclaredMethods()) {
            int intentIndex = bindServiceIntentIndex(method);
            if (intentIndex < 0) {
                continue;
            }
            method.setAccessible(true);
            XpHooks.hookMethod(FEATURE, method, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE)
                            || param.args == null || intentIndex >= param.args.length
                            || !(param.args[intentIndex] instanceof Intent intent)) {
                        return;
                    }
                    String action = intent.getAction();
                    if (!UpdatePopupPolicy.isBlockedPlayServiceAction(action)) {
                        return;
                    }
                    param.setResult(UpdatePopupPolicy.serviceFallbackFor(method.getReturnType()));
                    SelfCheckRegistry.incrementHit(FEATURE, label + "#" + method.getName(),
                            UpdatePopupPolicy.labelForAction(action));
                }
            });
            hooked++;
        }
        return hooked;
    }

    private int hookZaloUpdateAndReviewGates() {
        SymbolProfile schema = SymbolSchema.activeForHooks(
                HookConfig.resolveModuleContextForHooks());
        int hooked = 0;
        hooked += hookStaticGate(
                schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_CLASS, ""),
                schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_METHOD, ""),
                Boolean.FALSE, "InAppReviewManager",
                (owner, name) -> DexKitUpdatePopupsFingerprint.reviewMethod(owner, name));
        hooked += hookStaticGate(
                schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_MANAGER_CLASS, ""),
                schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_PUSH_METHOD, ""),
                null, "Zalo remote update push",
                (owner, name) -> DexKitUpdatePopupsFingerprint.updatePushMethod(owner, name));
        hooked += hookStaticGate(
                schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_BADGE_CLASS, ""),
                schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_BADGE_METHOD, ""),
                Boolean.FALSE, "Zalo update badge/prompt",
                (owner, name) -> DexKitUpdatePopupsFingerprint.updateBadgeMethod(owner, name));
        return hooked;
    }

    private interface MethodResolver {
        Method resolve(Class<?> owner, String name);
    }

    private int hookStaticGate(String ownerName, String methodName, Object result, String detail,
                               MethodResolver resolver) {
        if (ownerName.isEmpty() || methodName.isEmpty()) {
            return 0;
        }
        Class<?> owner = XpReflect.findClassIfExists(ownerName, classLoader);
        Method method = resolver.resolve(owner, methodName);
        if (method == null) {
            return 0;
        }
        method.setAccessible(true);
        String target = ownerName + "#" + methodName;
        XpHooks.hookMethod(FEATURE, method, new XpHooks.Before() {
            @Override
            public void before(XpHooks.HookParam param) {
                if (!HookConfig.isEnabled(FEATURE)) {
                    return;
                }
                param.setResult(result);
                SelfCheckRegistry.incrementHit(FEATURE, target, detail);
            }
        });
        return 1;
    }

    private static int bindServiceIntentIndex(Method method) {
        if (!method.getName().startsWith("bind") || !method.getName().contains("Service")) {
            return -1;
        }
        Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < types.length; i++) {
            if (Intent.class.isAssignableFrom(types[i])) {
                return i;
            }
        }
        return -1;
    }
}
