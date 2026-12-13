package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.DexKitChatLimitsFingerprint;
import com.ez.zalopatch.DexKitRemoteConfigFingerprint;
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
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Unlocks chat ergonomics limits:
 * <ul>
 *   <li>{@code chat.unlimited_quick_messages}: bypasses the quick-message maximum count cap.</li>
 *   <li>{@code chat.higher_select_limits}: raises multi-select messages to 200 and batch photo
 *       send limit to 100 via Zalo's keyed remote-config integer reader.</li>
 * </ul>
 */
@NullMarked
public final class ChatLimitsFeature extends Feature {
    private static final String FEATURE_QUICK_MESSAGES = Tweaks.KEY_UNLIMITED_QUICK_MESSAGES;
    private static final String FEATURE_SELECT_LIMITS = Tweaks.KEY_HIGHER_SELECT_LIMITS;

    private final boolean quickMessageReady;
    private final String quickMessageError;
    private final boolean remoteConfigReady;
    private final String remoteConfigError;

    public ChatLimitsFeature(ClassLoader classLoader,
                             boolean quickMessageReady,
                             @Nullable String quickMessageError,
                             boolean remoteConfigReady,
                             @Nullable String remoteConfigError) {
        super(classLoader);
        this.quickMessageReady = quickMessageReady;
        this.quickMessageError = quickMessageError == null ? "" : quickMessageError;
        this.remoteConfigReady = remoteConfigReady;
        this.remoteConfigError = remoteConfigError == null ? "" : remoteConfigError;
    }

    @Override
    public String getFeatureName() {
        return "ChatLimits";
    }

    @Override
    public void doHook() {
        installQuickMessageLimits();
        installSelectLimits();
    }

    private void installQuickMessageLimits() {
        if (!HookConfig.isEnabled(FEATURE_QUICK_MESSAGES)) {
            SelfCheckRegistry.markDisabled(FEATURE_QUICK_MESSAGES, "quick-message cap override");
            return;
        }
        if (!quickMessageReady) {
            SelfCheckRegistry.markStale(FEATURE_QUICK_MESSAGES, "structural preflight",
                    quickMessageError.isEmpty()
                            ? "quick-message cap route requires exact-profile or current-host discovery"
                            : quickMessageError);
            return;
        }
        List<XpHooks.Handle> installed = new ArrayList<>();
        String target = "quick-message limits";
        try {
            SymbolProfile schema = SymbolSchema.activeForHooks(
                    HookConfig.resolveModuleContextForHooks());
            Map<String, String> symbols = new LinkedHashMap<>();
            for (String path : DexKitChatLimitsFingerprint.paths()) {
                symbols.put(path, schema.string(path, ""));
            }
            DexKitChatLimitsFingerprint.Binding binding =
                    DexKitChatLimitsFingerprint.bind(symbols, classLoader);
            String capDesc = binding.capClass.getName() + "#" + binding.capMethod.getName() + "()Z";
            String limitDesc = binding.limitClass.getName() + "#" + binding.limitMethod.getName() + "()I";
            target = "source=" + schema.source + " " + capDesc + " + " + limitDesc;

            installed.add(XpHooks.hookMethod(FEATURE_QUICK_MESSAGES, binding.capMethod, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE_QUICK_MESSAGES) || param.hasThrowable()) {
                        return;
                    }
                    if (param.getResult() instanceof Boolean reached) {
                        boolean effective = overrideQuickMessageCapReached(reached);
                        if (effective != reached) {
                            param.setResult(effective);
                            SelfCheckRegistry.incrementHit(FEATURE_QUICK_MESSAGES, capDesc,
                                    "quick-message cap cleared");
                        }
                    }
                }
            }));

            installed.add(XpHooks.hookMethod(FEATURE_QUICK_MESSAGES, binding.limitMethod, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE_QUICK_MESSAGES) || param.hasThrowable()) {
                        return;
                    }
                    if (param.getResult() instanceof Number current) {
                        int effective = overrideQuickMessageLimit(current.intValue());
                        if (effective != current.intValue()) {
                            param.setResult(effective);
                            SelfCheckRegistry.incrementHit(FEATURE_QUICK_MESSAGES, limitDesc,
                                    "quick-message cap raised to " + effective);
                        }
                    }
                }
            }));

            SelfCheckRegistry.markInstalled(FEATURE_QUICK_MESSAGES, target, installed.size());
        } catch (Throwable throwable) {
            for (XpHooks.Handle handle : installed) {
                if (handle != null) {
                    handle.unhook();
                }
            }
            SelfCheckRegistry.markFailed(FEATURE_QUICK_MESSAGES, target, throwable);
            XpLog.e("ZaloPatch: quick-message limits hook failed", throwable);
        }
    }

    private void installSelectLimits() {
        if (!HookConfig.isEnabled(FEATURE_SELECT_LIMITS)) {
            SelfCheckRegistry.markDisabled(FEATURE_SELECT_LIMITS, "multi-select and photo limits");
            return;
        }
        if (!remoteConfigReady) {
            SelfCheckRegistry.markStale(FEATURE_SELECT_LIMITS, "structural preflight",
                    remoteConfigError.isEmpty()
                            ? "required config getter is unavailable"
                            : remoteConfigError);
            return;
        }
        SymbolProfile schema = SymbolSchema.activeForHooks(
                HookConfig.resolveModuleContextForHooks());
        String ownerName = schema.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, "");
        String methodName = schema.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD, "");
        String target = ownerName + "#" + methodName + "(String,int)int";
        if (ownerName.isEmpty() || methodName.isEmpty()) {
            SelfCheckRegistry.markStale(FEATURE_SELECT_LIMITS, "symbols.remote_config.int_reader",
                    "required config getter is unavailable");
            return;
        }
        try {
            Class<?> owner = XpReflect.findClass(ownerName, classLoader);
            Method reader = owner.getDeclaredMethod(methodName, String.class, int.class);
            if (reader.getReturnType() != int.class || !Modifier.isStatic(reader.getModifiers())) {
                SelfCheckRegistry.markStale(FEATURE_SELECT_LIMITS, target,
                        "config getter signature changed after preflight");
                return;
            }
            reader.setAccessible(true);
            XpHooks.hookMethod(FEATURE_SELECT_LIMITS, reader, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE_SELECT_LIMITS) || param.hasThrowable()
                            || param.args == null || param.args.length < 1
                            || !(param.args[0] instanceof String key)) {
                        return;
                    }
                    Integer expanded = overrideSelectLimit(key);
                    if (expanded == null) {
                        return;
                    }
                    param.setResult(expanded);
                    SelfCheckRegistry.incrementHit(FEATURE_SELECT_LIMITS, target,
                            key + "=" + expanded);
                }
            });
            SelfCheckRegistry.markInstalled(FEATURE_SELECT_LIMITS, target, 1);
        } catch (Throwable throwable) {
            SelfCheckRegistry.markFailed(FEATURE_SELECT_LIMITS, target, throwable);
            XpLog.e("ZaloPatch: multi-select limits hook failed", throwable);
        }
    }

    static boolean overrideQuickMessageCapReached(boolean original) {
        return false;
    }

    static int overrideQuickMessageLimit(int original) {
        return Math.max(original, DexKitChatLimitsFingerprint.UNLIMITED_QUICK_MESSAGES_CAP);
    }

    static @Nullable Integer overrideSelectLimit(@Nullable String key) {
        if (DexKitChatLimitsFingerprint.MULTI_SELECT_MESSAGES_KEY.equals(key)) {
            return DexKitChatLimitsFingerprint.EXPANDED_MULTI_SELECT_MESSAGES;
        }
        if (DexKitChatLimitsFingerprint.MAX_PHOTO_CHAT_SEND_KEY.equals(key)) {
            return DexKitChatLimitsFingerprint.EXPANDED_BATCH_PHOTO_SEND;
        }
        return null;
    }
}
