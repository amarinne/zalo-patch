package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.DexKitRemoteConfigFingerprint;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpReflect;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Disables Zalo's built-in DNS-over-HTTPS resolver ({@code doh.zconf.me}) so Android Private DNS
 * and local DNS filters handle Zalo queries cleanly.
 */
public final class NetworkDohFeature extends Feature {
    public static final String FEATURE = Tweaks.KEY_DISABLE_DOH;

    private final boolean remoteConfigReady;

    public NetworkDohFeature(ClassLoader classLoader) {
        this(classLoader, false);
    }

    public NetworkDohFeature(ClassLoader classLoader, boolean remoteConfigReady) {
        super(classLoader);
        this.remoteConfigReady = remoteConfigReady;
    }

    @Override
    public String getFeatureName() {
        return "NetworkDoh";
    }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(Tweaks.KEY_DISABLE_DOH)) {
            SelfCheckRegistry.markDisabled(FEATURE, "NativeSocket#nativeSetDohUrl");
            return;
        }
        String target = NetworkDohDecision.NATIVE_SOCKET_CLASS + "#"
                + NetworkDohDecision.NATIVE_SET_DOH_URL_METHOD + "(String)";
        runGuarded("disable built-in DoH", FEATURE, target, () -> {
            Class<?> nativeSocket = XpReflect.findClass(
                    NetworkDohDecision.NATIVE_SOCKET_CLASS, classLoader);
            Method setDohUrl = nativeSocket.getDeclaredMethod(
                    NetworkDohDecision.NATIVE_SET_DOH_URL_METHOD, String.class);
            setDohUrl.setAccessible(true);
            XpHooks.hookMethod(FEATURE, setDohUrl, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(Tweaks.KEY_DISABLE_DOH)
                            || param.args == null || param.args.length < 1) {
                        return;
                    }
                    String current = param.args[0] instanceof String s ? s : null;
                    String effective = NetworkDohDecision.effectiveDohUrl(true, current);
                    if (!NetworkDohDecision.DISABLED_DOH_URL.equals(current)) {
                        param.args[0] = effective;
                        SelfCheckRegistry.incrementHit(FEATURE,
                                "NativeSocket#nativeSetDohUrl",
                                "DoH URL cleared");
                    }
                }
            });
            int installed = 1;
            if (remoteConfigReady && tryHookRemoteConfigStringReader()) {
                installed++;
            }
            SelfCheckRegistry.markInstalled(FEATURE, target, installed);
        });
    }

    private boolean tryHookRemoteConfigStringReader() {
        try {
            SymbolProfile schema = SymbolSchema.activeForHooks(
                    HookConfig.resolveModuleContextForHooks());
            String configClass = schema.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, "");
            if (configClass.isEmpty()) {
                return false;
            }
            Class<?> owner = XpReflect.findClass(configClass, classLoader);
            Method stringReader = uniqueStaticStringReader(owner);
            if (stringReader == null) {
                return false;
            }
            stringReader.setAccessible(true);
            XpHooks.hookMethod(FEATURE, stringReader, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (param.args == null || param.args.length < 1
                            || !(param.args[0] instanceof String key)
                            || !NetworkDohDecision.CONFIG_DOH_SERVER_KEY.equals(key)) {
                        return;
                    }
                    if (!HookConfig.isEnabled(Tweaks.KEY_DISABLE_DOH) || param.hasThrowable()) {
                        return;
                    }
                    String current = param.getResult() instanceof String s ? s : null;
                    String effective = NetworkDohDecision.effectiveConfigString(true, key, current);
                    if (!NetworkDohDecision.DISABLED_DOH_URL.equals(current)) {
                        param.setResult(effective);
                        SelfCheckRegistry.incrementHit(FEATURE,
                                configClass + "#" + stringReader.getName(),
                                "network@doh_server cleared");
                    }
                }
            });
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Method uniqueStaticStringReader(Class<?> owner) {
        Method found = null;
        for (Method m : owner.getDeclaredMethods()) {
            if (!Modifier.isStatic(m.getModifiers()) || m.getReturnType() != String.class) {
                continue;
            }
            Class<?>[] params = m.getParameterTypes();
            if (params.length == 2 && params[0] == String.class && params[1] == String.class) {
                if (found != null) {
                    return null;
                }
                found = m;
            }
        }
        return found;
    }
}
