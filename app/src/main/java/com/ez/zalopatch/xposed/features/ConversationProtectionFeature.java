package com.ez.zalopatch.xposed.features;

import android.view.Window;
import android.view.WindowManager;

import com.ez.zalopatch.DexKitConversationProtectionFingerprint;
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
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Unblocks screenshots, screen recording, copying, forwarding, and media saving in protected
 * conversations.
 *
 * <p>Operates across three layers:
 * <ol>
 *   <li>Strips {@link WindowManager.LayoutParams#FLAG_SECURE} on {@link Window#setFlags} and
 *       {@link Window#addFlags}.</li>
 *   <li>Forces Zalo's screenshot-guard controller (activity windows and Mini Chat overlays) off.</li>
 *   <li>Overrides {@code chat.chat_privacy.block_sharing_enable} to {@code 0} on the keyed
 *       remote-config reader so copy, forward, save, and protected-chat flow gates return false.</li>
 * </ol>
 */
@NullMarked
public final class ConversationProtectionFeature extends Feature {
    private static final String FEATURE = Tweaks.KEY_BYPASS_CONVERSATION_PROTECTION;
    static final int FLAG_SECURE = WindowManager.LayoutParams.FLAG_SECURE;

    private final boolean remoteConfigReady;
    private final String remoteConfigError;
    private final boolean guardReady;
    private final String guardError;

    public ConversationProtectionFeature(ClassLoader classLoader,
                                         boolean remoteConfigReady,
                                         @Nullable String remoteConfigError,
                                         boolean guardReady,
                                         @Nullable String guardError) {
        super(classLoader);
        this.remoteConfigReady = remoteConfigReady;
        this.remoteConfigError = remoteConfigError == null ? "" : remoteConfigError;
        this.guardReady = guardReady;
        this.guardError = guardError == null ? "" : guardError;
    }

    @Override
    public String getFeatureName() {
        return "ConversationProtection";
    }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(FEATURE)) {
            SelfCheckRegistry.markDisabled(FEATURE, "protected conversation bypass");
            return;
        }
        int hooked = 0;
        StringBuilder target = new StringBuilder();
        hooked += installWindowFlagHooks(target);
        hooked += installScreenshotGuardHook(target);
        hooked += installBlockSharingConfigHook(target);

        if (hooked > 0) {
            SelfCheckRegistry.markInstalled(FEATURE, target.toString(), hooked);
            return;
        }
        String reason = !remoteConfigError.isEmpty() ? remoteConfigError
                : !guardError.isEmpty() ? guardError
                : "no conversation protection hooks installed";
        SelfCheckRegistry.markStale(FEATURE, "conversation protection", reason);
    }

    private int installWindowFlagHooks(StringBuilder target) {
        int count = 0;
        try {
            Method setFlags = Window.class.getDeclaredMethod("setFlags", int.class, int.class);
            XpHooks.hookMethod(FEATURE, setFlags, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE) || param.args == null || param.args.length < 2
                            || !(param.args[0] instanceof Number flagsNum)) {
                        return;
                    }
                    int flags = flagsNum.intValue();
                    if (hasSecureFlag(flags)) {
                        param.args[0] = stripSecureFlag(flags);
                        SelfCheckRegistry.incrementHit(FEATURE, "Window#setFlags",
                                "FLAG_SECURE stripped");
                    }
                }
            });
            count++;

            Method addFlags = Window.class.getDeclaredMethod("addFlags", int.class);
            XpHooks.hookMethod(FEATURE, addFlags, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE) || param.args == null || param.args.length < 1
                            || !(param.args[0] instanceof Number flagsNum)) {
                        return;
                    }
                    int flags = flagsNum.intValue();
                    if (hasSecureFlag(flags)) {
                        param.args[0] = stripSecureFlag(flags);
                        SelfCheckRegistry.incrementHit(FEATURE, "Window#addFlags",
                                "FLAG_SECURE stripped");
                    }
                }
            });
            count++;
            appendTarget(target, "Window#setFlags/addFlags");
        } catch (Throwable throwable) {
            XpLog.e("ZaloPatch: Window FLAG_SECURE hook failed", throwable);
        }
        return count;
    }

    private int installScreenshotGuardHook(StringBuilder target) {
        if (!guardReady) {
            return 0;
        }
        try {
            SymbolProfile schema = SymbolSchema.activeForHooks(
                    HookConfig.resolveModuleContextForHooks());
            Map<String, String> symbols = new LinkedHashMap<>();
            for (String path : DexKitConversationProtectionFingerprint.paths()) {
                symbols.put(path, schema.string(path, ""));
            }
            DexKitConversationProtectionFingerprint.Binding binding =
                    DexKitConversationProtectionFingerprint.bind(symbols, classLoader);
            String desc = binding.guardClass.getName() + "#" + binding.guardMethod.getName() + "(Z)V";
            XpHooks.hookMethod(FEATURE, binding.guardMethod, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE) || param.args == null || param.args.length < 1) {
                        return;
                    }
                    if (shouldRewriteScreenshotGuard(param.args[0])) {
                        param.args[0] = Boolean.FALSE;
                        SelfCheckRegistry.incrementHit(FEATURE, desc,
                                "screenshot guard disabled");
                    }
                }
            });
            appendTarget(target, desc);
            return 1;
        } catch (Throwable throwable) {
            XpLog.e("ZaloPatch: screenshot guard hook failed", throwable);
            return 0;
        }
    }

    private int installBlockSharingConfigHook(StringBuilder target) {
        if (!remoteConfigReady) {
            return 0;
        }
        try {
            SymbolProfile schema = SymbolSchema.activeForHooks(
                    HookConfig.resolveModuleContextForHooks());
            String ownerName = schema.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, "");
            String methodName = schema.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD, "");
            if (ownerName.isEmpty() || methodName.isEmpty()) {
                return 0;
            }
            Class<?> owner = XpReflect.findClass(ownerName, classLoader);
            Method reader = owner.getDeclaredMethod(methodName, String.class, int.class);
            if (reader.getReturnType() != int.class || !Modifier.isStatic(reader.getModifiers())) {
                return 0;
            }
            reader.setAccessible(true);
            String desc = ownerName + "#" + methodName + "(String,int)int";
            XpHooks.hookMethod(FEATURE, reader, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE) || param.hasThrowable()
                            || param.args == null || param.args.length < 1
                            || !(param.args[0] instanceof String key)
                            || !isBlockSharingConfigKey(key)) {
                        return;
                    }
                    param.setResult(0);
                    SelfCheckRegistry.incrementHit(FEATURE, desc,
                            "block-sharing gate bypassed");
                }
            });
            appendTarget(target, desc);
            return 1;
        } catch (Throwable throwable) {
            XpLog.e("ZaloPatch: block-sharing config hook failed", throwable);
            return 0;
        }
    }

    private static void appendTarget(StringBuilder target, String entry) {
        if (target.length() > 0) {
            target.append(" + ");
        }
        target.append(entry);
    }

    static boolean isBlockSharingConfigKey(@Nullable String key) {
        return DexKitConversationProtectionFingerprint.BLOCK_SHARING_ENABLE_KEY.equals(key);
    }

    static boolean hasSecureFlag(int flags) {
        return (flags & FLAG_SECURE) != 0;
    }

    static int stripSecureFlag(int flags) {
        return flags & ~FLAG_SECURE;
    }

    static boolean shouldRewriteScreenshotGuard(@Nullable Object enableArg) {
        return Boolean.TRUE.equals(enableArg);
    }
}
