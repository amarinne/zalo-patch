package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;

import java.lang.reflect.Method;
import java.util.List;

import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpReflect;

public final class ZinstantFeature extends Feature {
    private static final String FEATURE_FEED_AD = "zinstant.feed_ad";
    private static final String FEATURE_MESSAGE_AD = "zinstant.message_ad";
    private static final String FEATURE_NETWORK = "zinstant.network";
    private static final String FEATURE_SCRIPT = "zinstant.script";
    private static final String ZINSTANT_AD_ITEM_VIEW_CLASS = "com.zing.zalo.ui.widget.ZinstantAdItemView";
    private static final String ZINSTANT_FEED_ADS_CLASS = "com.zing.zalo.social.presentation.timeline.components.ads.FeedItemZInstantAds";
    private static final String ZINSTANT_COMMUNICATOR_CLASS = "com.zing.zalo.zinstant.utils.ZinstantCommunicatorHelper";
    private static final String ZINSTANT_SCRIPT_HELPER_CLASS = "com.zing.zalo.zinstant.utils.ScriptHelperImpl";
    private final com.ez.zalopatch.xposed.core.UiOutcomeObserver messageOutcome = new com.ez.zalopatch.xposed.core.UiOutcomeObserver();
    private final com.ez.zalopatch.xposed.core.UiOutcomeObserver feedOutcome = new com.ez.zalopatch.xposed.core.UiOutcomeObserver();
    private boolean hideMessageAds;
    private boolean hideFeedAds;
    private boolean hidePromoServices;
    private final boolean messageViewCompatible;
    private final String messageViewError;
    private final boolean feedViewCompatible;
    private final String feedViewError;
    private final boolean zinstantNetworkCompatible;
    private final String zinstantNetworkError;
    private final boolean zinstantScriptCompatible;
    private final String zinstantScriptError;
    private final String adBindOverride;
    private final String feedBindOverride;

    public ZinstantFeature(ClassLoader classLoader, boolean messageViewCompatible,
                           String messageViewError, boolean feedViewCompatible,
                           String feedViewError) {
        this(classLoader, messageViewCompatible, messageViewError, feedViewCompatible,
                feedViewError, "", "", true, "", true, "");
    }

    public ZinstantFeature(ClassLoader classLoader, boolean messageViewCompatible,
                           String messageViewError, boolean feedViewCompatible,
                           String feedViewError, String adBindOverride, String feedBindOverride) {
        this(classLoader, messageViewCompatible, messageViewError, feedViewCompatible,
                feedViewError, adBindOverride, feedBindOverride, true, "", true, "");
    }

    /**
     * Pilot override path: non-empty bind names come from a validated DexKit cache entry that
     * already passed live preflight, instead of the exact catalog/bundled profile. Empty means
     * "read from schema" exactly as before. Network and script suppression are gated by
     * schema-driven preflight results rather than Java fallback method lists.
     */
    public ZinstantFeature(ClassLoader classLoader, boolean messageViewCompatible,
                           String messageViewError, boolean feedViewCompatible,
                           String feedViewError, String adBindOverride, String feedBindOverride,
                           boolean zinstantNetworkCompatible, String zinstantNetworkError,
                           boolean zinstantScriptCompatible, String zinstantScriptError) {
        super(classLoader);
        this.messageViewCompatible = messageViewCompatible;
        this.messageViewError = messageViewError;
        this.feedViewCompatible = feedViewCompatible;
        this.feedViewError = feedViewError;
        this.adBindOverride = adBindOverride == null ? "" : adBindOverride;
        this.feedBindOverride = feedBindOverride == null ? "" : feedBindOverride;
        this.zinstantNetworkCompatible = zinstantNetworkCompatible;
        this.zinstantNetworkError = zinstantNetworkError == null ? "" : zinstantNetworkError;
        this.zinstantScriptCompatible = zinstantScriptCompatible;
        this.zinstantScriptError = zinstantScriptError == null ? "" : zinstantScriptError;
    }

    @Override
    public String getFeatureName() {
        return "Zinstant";
    }

    @Override
    public void doHook() throws Throwable {
        hideMessageAds = HookConfig.isEnabled(Tweaks.KEY_HIDE_MESSAGE_ADS);
        hideFeedAds = HookConfig.isEnabled(Tweaks.KEY_HIDE_FEED_ADS);
        hidePromoServices = HookConfig.isEnabled(Tweaks.KEY_HIDE_PROMO_SERVICES);
        if (!hideMessageAds) {
            SelfCheckRegistry.markDisabled(FEATURE_MESSAGE_AD, ZINSTANT_AD_ITEM_VIEW_CLASS);
        } else if (!messageViewCompatible) {
            SelfCheckRegistry.markStale(FEATURE_MESSAGE_AD, "structural preflight",
                    messageViewError);
        }
        if (!hideFeedAds) {
            SelfCheckRegistry.markDisabled(FEATURE_FEED_AD, ZINSTANT_FEED_ADS_CLASS);
        } else if (!feedViewCompatible) {
            SelfCheckRegistry.markStale(FEATURE_FEED_AD, "structural preflight",
                    feedViewError);
        }
        if (!shouldHidePromoServices()) {
            SelfCheckRegistry.markDisabled(FEATURE_NETWORK, ZINSTANT_COMMUNICATOR_CLASS);
            SelfCheckRegistry.markDisabled(FEATURE_SCRIPT, ZINSTANT_SCRIPT_HELPER_CLASS);
        }
        if (messageViewCompatible || feedViewCompatible) {
            hookZinstantAdViews();
            hookActivityViewScan();
        }
        hookZinstantNetwork();
        log("Zinstant suppression hooks installed");
    }

    private boolean shouldHideMessageAds() {
        return hideMessageAds && messageViewCompatible;
    }

    private boolean shouldHideFeedAds() {
        return hideFeedAds && feedViewCompatible;
    }

    private boolean shouldHidePromoServices() {
        return hidePromoServices;
    }

    private void hookZinstantAdViews() {
        if (messageViewCompatible) {
        try {
            Class<?> adViewClass = XpReflect.findClass(ZINSTANT_AD_ITEM_VIEW_CLASS, classLoader);
            XpHooks.hookAllConstructors(FEATURE_MESSAGE_AD, adViewClass, null, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (shouldHideMessageAds()) {
                        messageOutcome.afterBind(FEATURE_MESSAGE_AD, "message_ad", (View) param.thisObject, () -> true);
                        collapseView((View) param.thisObject);
                        SelfCheckRegistry.markSuppressed(FEATURE_MESSAGE_AD, ZINSTANT_AD_ITEM_VIEW_CLASS, "constructor collapse");
                    }
                }
            });
            int hooked = hookVoidViewMethods(adViewClass, adBindMethod(), 3, this::shouldHideMessageAds);
            if (shouldHideMessageAds()) {
                SelfCheckRegistry.markInstalled(FEATURE_MESSAGE_AD, ZINSTANT_AD_ITEM_VIEW_CLASS, hooked + 1);
            }
            log("Zinstant ad-item suppression installed -> bindMethods=" + hooked);
        } catch (Throwable throwable) {
            if (shouldHideMessageAds()) {
                SelfCheckRegistry.markStale(FEATURE_MESSAGE_AD, ZINSTANT_AD_ITEM_VIEW_CLASS, throwable.getMessage());
            }
            log("Failed to hook ZinstantAdItemView: " + throwable);
        }
        }

        if (feedViewCompatible) {
        try {
            Class<?> feedAdsClass = XpReflect.findClass(ZINSTANT_FEED_ADS_CLASS, classLoader);
            XpHooks.hookAllConstructors(FEATURE_FEED_AD, feedAdsClass, null, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (shouldHideFeedAds()) {
                        feedOutcome.afterBind(FEATURE_FEED_AD, "feed_ad", (View) param.thisObject, () -> true);
                        collapseView((View) param.thisObject);
                        SelfCheckRegistry.markSuppressed(FEATURE_FEED_AD, ZINSTANT_FEED_ADS_CLASS, "constructor collapse");
                    }
                }
            });
            int hooked = hookVoidViewMethods(feedAdsClass, feedBindMethod(), 4, this::shouldHideFeedAds);
            if (shouldHideFeedAds()) {
                SelfCheckRegistry.markInstalled(FEATURE_FEED_AD, ZINSTANT_FEED_ADS_CLASS, hooked + 1);
            }
            log("Zinstant feed-ad suppression installed -> bindMethods=" + hooked);
        } catch (Throwable throwable) {
            if (shouldHideFeedAds()) {
                SelfCheckRegistry.markStale(FEATURE_FEED_AD, ZINSTANT_FEED_ADS_CLASS, throwable.getMessage());
            }
            log("Failed to hook FeedItemZInstantAds: " + throwable);
        }
        }
    }

    private int hookVoidViewMethods(Class<?> clazz, String methodName, int parameterCount, BooleanSupplier enabled) {
        String feature = ZINSTANT_AD_ITEM_VIEW_CLASS.equals(clazz.getName()) ? FEATURE_MESSAGE_AD : FEATURE_FEED_AD;
        int hooked = 0;
        for (Method method : clazz.getDeclaredMethods()) {
            if ((methodName != null && !methodName.equals(method.getName()))
                    || method.getReturnType() != Void.TYPE
                    || (parameterCount >= 0 && method.getParameterTypes().length != parameterCount)
                    || (parameterCount < 0 && method.getParameterTypes().length == 0)) {
                continue;
            }
            method.setAccessible(true);
            XpHooks.hookMethod(feature, method, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (enabled.getAsBoolean() && param.thisObject instanceof View) {
                        (FEATURE_MESSAGE_AD.equals(feature) ? messageOutcome : feedOutcome).afterBind(feature,
                                FEATURE_MESSAGE_AD.equals(feature) ? "message_ad" : "feed_ad", (View) param.thisObject, () -> true);
                        collapseView((View) param.thisObject);
                        param.setResult(null);
                        SelfCheckRegistry.markSuppressed(feature, clazz.getName() + "#" + method.getName(), "bind collapse");
                    }
                }
            });
            hooked++;
        }
        return hooked;
    }

    private void hookZinstantNetwork() {
        String communicatorName = communicatorClass();
        List<String> network = networkMethods();
        if (!zinstantNetworkCompatible) {
            if (shouldHidePromoServices()) SelfCheckRegistry.markStale(FEATURE_NETWORK, "structural preflight", zinstantNetworkError);
        } else if (communicatorName.isEmpty() || network.isEmpty()) {
            if (shouldHidePromoServices()) SelfCheckRegistry.markStale(FEATURE_NETWORK,
                    communicatorName.isEmpty() ? ZINSTANT_COMMUNICATOR_CLASS : communicatorName, "missing symbols.zinstant.network_methods");
        } else {
            try {
                Class<?> communicatorClass = XpReflect.findClass(communicatorName, classLoader);
                int hooked = 0;
                for (Method method : communicatorClass.getDeclaredMethods()) {
                    if (!network.contains(method.getName())) continue;
                    method.setAccessible(true);
                    XpHooks.hookMethod(FEATURE_NETWORK, method, new XpHooks.Before() {
                        @Override public void before(XpHooks.HookParam param) {
                            if (shouldHidePromoServices()) {
                                param.setResult(fallbackFor(method.getReturnType()));
                                SelfCheckRegistry.markSuppressed(FEATURE_NETWORK, communicatorName + "#" + method.getName(), firstStringArg(param));
                            }
                        }
                    });
                    hooked++;
                }
                if (shouldHidePromoServices()) {
                    if (hooked > 0) SelfCheckRegistry.markInstalled(FEATURE_NETWORK, communicatorName, hooked);
                    else SelfCheckRegistry.markStale(FEATURE_NETWORK, communicatorName, "no matching methods");
                }
                log("Zinstant network hooks installed -> " + hooked + " methods");
            } catch (Throwable throwable) {
                if (shouldHidePromoServices()) SelfCheckRegistry.markStale(FEATURE_NETWORK, communicatorName, throwable.getMessage());
                log("Failed to hook zinstant communicator: " + throwable);
            }
        }

        String scriptHelperName = scriptHelperClass();
        List<String> voidMethods = scriptVoidMethods();
        List<String> objectMethods = scriptObjectMethods();
        if (!zinstantScriptCompatible) {
            if (shouldHidePromoServices()) SelfCheckRegistry.markStale(FEATURE_SCRIPT, "structural preflight", zinstantScriptError);
        } else if (scriptHelperName.isEmpty() || voidMethods.isEmpty() || objectMethods.isEmpty()) {
            if (shouldHidePromoServices()) SelfCheckRegistry.markStale(FEATURE_SCRIPT,
                    scriptHelperName.isEmpty() ? ZINSTANT_SCRIPT_HELPER_CLASS : scriptHelperName, "missing symbols.zinstant.script method lists");
        } else {
            try {
                Class<?> scriptHelperClass = XpReflect.findClass(scriptHelperName, classLoader);
                java.util.List<String> missing = new java.util.ArrayList<>();
                int hooked = 0;
                for (String method : voidMethods) {
                    int count = hookZinstantVoidMethod(scriptHelperClass, method, "Zinstant script " + method);
                    hooked += count;
                    if (count == 0) missing.add(method);
                }
                for (String method : objectMethods) {
                    int count = hookZinstantObjectMethod(scriptHelperClass, method, null, "Zinstant script " + method);
                    hooked += count;
                    if (count == 0) missing.add(method);
                }
                if (shouldHidePromoServices()) {
                    if (missing.isEmpty() && hooked > 0) SelfCheckRegistry.markInstalled(FEATURE_SCRIPT, scriptHelperName, hooked);
                    else SelfCheckRegistry.markStale(FEATURE_SCRIPT, scriptHelperName, "missing methods " + missing);
                }
            } catch (Throwable throwable) {
                if (shouldHidePromoServices()) SelfCheckRegistry.markStale(FEATURE_SCRIPT, scriptHelperName, throwable.getMessage());
                log("Failed to hook ScriptHelperImpl: " + throwable);
            }
        }
    }

    private int hookZinstantVoidMethod(Class<?> clazz, String methodName, String label) {
        int hooked = 0;
        for (Method method : clazz.getDeclaredMethods()) {
            if (!methodName.equals(method.getName()) || method.getReturnType() != Void.TYPE) {
                continue;
            }
            method.setAccessible(true);
            XpHooks.hookMethod(FEATURE_SCRIPT, method, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (shouldHidePromoServices()) {
                        param.setResult(null);
                        SelfCheckRegistry.markSuppressed(FEATURE_SCRIPT, label, firstStringArg(param));
                    }
                }
            });
            hooked++;
        }
        log(label + " hooks installed -> " + hooked + " methods");
        return hooked;
    }

    private int hookZinstantObjectMethod(Class<?> clazz, String methodName,
                                         Object fallbackValue, String label) {
        int hooked = 0;
        for (Method method : clazz.getDeclaredMethods()) {
            if (!methodName.equals(method.getName()) || method.getReturnType() == Void.TYPE) {
                continue;
            }
            method.setAccessible(true);
            XpHooks.hookMethod(FEATURE_SCRIPT, method, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (shouldHidePromoServices()) {
                        param.setResult(fallbackValue);
                        SelfCheckRegistry.markSuppressed(FEATURE_SCRIPT, label, firstStringArg(param));
                    }
                }
            });
            hooked++;
        }
        log(label + " hooks installed -> " + hooked + " methods");
        return hooked;
    }

    private void hookActivityViewScan() {
        XpHooks.hookAllMethods("zinstant", Activity.class, "onResume", null, new XpHooks.After() {
            @Override
            public void after(XpHooks.HookParam param) {
                if (!(param.thisObject instanceof Activity)) {
                    return;
                }
                View root = ((Activity) param.thisObject).getWindow() == null
                        ? null
                        : ((Activity) param.thisObject).getWindow().getDecorView();
                scanAndCollapse(root);
            }
        });
        int count = 0;
        if (shouldHideMessageAds()) {
            count++;
        }
        if (shouldHideFeedAds()) {
            count++;
        }
        if (count > 0) {
            SelfCheckRegistry.markInstalled("zinstant.view_scan", "Activity#onResume", count);
        }
    }

    private void scanAndCollapse(View view) {
        if (view == null) {
            return;
        }
        String className = view.getClass().getName();
        if (shouldHideMessageAds() && ZINSTANT_AD_ITEM_VIEW_CLASS.equals(className)) {
            collapseView(view);
            SelfCheckRegistry.markSuppressed(FEATURE_MESSAGE_AD, className, "activity scan collapse");
        } else if (shouldHideFeedAds() && ZINSTANT_FEED_ADS_CLASS.equals(className)) {
            collapseView(view);
            SelfCheckRegistry.markSuppressed(FEATURE_FEED_AD, className, "activity scan collapse");
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                scanAndCollapse(group.getChildAt(i));
            }
        }
    }

    private static String firstStringArg(XpHooks.HookParam param) {
        if (param.args == null) {
            return "";
        }
        for (Object arg : param.args) {
            if (arg instanceof String) {
                return (String) arg;
            }
        }
        return "";
    }

    private static Object fallbackFor(Class<?> returnType) {
        if (returnType == Void.TYPE) {
            return null;
        }
        if (returnType == Boolean.TYPE) {
            return Boolean.FALSE;
        }
        if (returnType == Integer.TYPE) {
            return Integer.valueOf(0);
        }
        if (returnType == Long.TYPE) {
            return Long.valueOf(0L);
        }
        if (returnType == Float.TYPE) {
            return Float.valueOf(0f);
        }
        if (returnType == Double.TYPE) {
            return Double.valueOf(0d);
        }
        return null;
    }

    private static void collapseView(View view) {
        if (view == null) {
            return;
        }
        view.setVisibility(View.GONE);
        view.setMinimumHeight(0);
        ViewGroup.LayoutParams layoutParams = view.getLayoutParams();
        if (layoutParams != null) {
            layoutParams.height = 0;
            if (layoutParams.width <= 0) {
                layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT;
            }
            view.setLayoutParams(layoutParams);
        }
    }

    private String adBindMethod() {
        return adBindOverride.isEmpty()
                ? schemaString("symbols.zinstant.ad_bind_method", "")
                : adBindOverride;
    }

    private String feedBindMethod() {
        return feedBindOverride.isEmpty()
                ? schemaString("symbols.zinstant.feed_bind_method", "")
                : feedBindOverride;
    }

    private String communicatorClass() {
        return schemaString("symbols.zinstant.communicator_class", "");
    }

    private String scriptHelperClass() {
        return schemaString("symbols.zinstant.script_helper_class", "");
    }

    private static List<String> networkMethods() {
        return SymbolSchema.strings(HookConfig.resolveModuleContextForHooks(),
                "symbols.zinstant.network_methods");
    }

    private static List<String> scriptVoidMethods() {
        return SymbolSchema.strings(HookConfig.resolveModuleContextForHooks(),
                "symbols.zinstant.script_void_methods");
    }

    private static List<String> scriptObjectMethods() {
        return SymbolSchema.strings(HookConfig.resolveModuleContextForHooks(),
                "symbols.zinstant.script_object_methods");
    }

    private interface BooleanSupplier {
        boolean getAsBoolean();
    }
}
