package com.ez.zalopatch.xposed.features;

import android.view.View;
import android.view.ViewGroup;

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

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Suppresses statically verified Zalo UI nags when {@code ui.hide_ui_nags} is enabled:
 * Discovery red notification dot, Inbox/Feed friend suggestion cards, Birthday Hub banners
 * and red dots, and chat/contact onboarding tooltips.
 */
public final class UiNagsFeature extends Feature {
    private static final String FEATURE = Tweaks.KEY_HIDE_UI_NAGS;
    private static final String FEED_CALLBACK_CLASS =
            "com.zing.zalo.social.presentation.common_components.other.FeedCallbackZaloView";
    private final boolean remoteConfigReady;
    private final CopyOnWriteArrayList<WeakReference<View>> discoveryBadges =
            new CopyOnWriteArrayList<>();

    public UiNagsFeature(ClassLoader classLoader, boolean remoteConfigReady) {
        super(classLoader);
        this.remoteConfigReady = remoteConfigReady;
    }

    @Override
    public String getFeatureName() {
        return "UiNags";
    }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(FEATURE)) {
            SelfCheckRegistry.markDisabled(FEATURE, "UI nags");
            return;
        }
        try {
            int hooked = 0;
            hooked += hookDiscoveryRedDot();
            hooked += hookSuggestFriendViews();
            if (remoteConfigReady) {
                hooked += hookRemoteConfigNagKeys();
            }
            if (hooked == 0) {
                SelfCheckRegistry.markStale(FEATURE, "UI nags", "no UI-nag anchors resolved");
                return;
            }
            SelfCheckRegistry.markInstalled(FEATURE,
                    remoteConfigReady ? "badges + suggestions + config nags" : "badges + suggestions",
                    hooked);
        } catch (Throwable throwable) {
            SelfCheckRegistry.markFailed(FEATURE, "UI nags", throwable);
            XpLog.e("ZaloPatch: UI nags feature failed", throwable);
        }
    }

    private int hookDiscoveryRedDot() {
        Class<?> badgeClass = XpReflect.findClassIfExists(UiNagsPolicy.BADGE_CLASS, classLoader);
        if (badgeClass == null) {
            return 0;
        }
        int hooked = 0;
        try {
            Method setTracking = badgeClass.getDeclaredMethod("setIdTracking", String.class);
            setTracking.setAccessible(true);
            XpHooks.hookMethod(FEATURE, setTracking, null, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE)
                            || !(param.thisObject instanceof View view)
                            || param.args == null || param.args.length != 1
                            || !(param.args[0] instanceof String trackingId)
                            || !UiNagsPolicy.isDiscoveryRedDotTrackingId(trackingId)) {
                        return;
                    }
                    trackBadge(view);
                    if (view.getVisibility() != View.GONE) {
                        view.setVisibility(View.GONE);
                        SelfCheckRegistry.incrementHit(FEATURE, "Badge#setIdTracking",
                                "Discovery red dot hidden");
                    }
                }
            });
            hooked++;
            Method setVisibility = View.class.getDeclaredMethod("setVisibility", Integer.TYPE);
            XpHooks.hookMethod(FEATURE, setVisibility, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (discoveryBadges.isEmpty()
                            || !badgeClass.isInstance(param.thisObject)
                            || !HookConfig.isEnabled(FEATURE)
                            || param.args == null || param.args.length != 1
                            || !(param.args[0] instanceof Integer vis)
                            || vis == View.GONE) {
                        return;
                    }
                    if (isTrackedBadge((View) param.thisObject)) {
                        param.args[0] = View.GONE;
                        SelfCheckRegistry.incrementHit(FEATURE, "Badge#setVisibility",
                                "Discovery red dot hidden");
                    }
                }
            });
            hooked++;
        } catch (Throwable throwable) {
            log("Discovery red-dot hook skipped: " + throwable.getClass().getSimpleName());
        }
        return hooked;
    }

    private int hookSuggestFriendViews() {
        int hooked = 0;
        hooked += hookCollapsibleView(UiNagsPolicy.INBOX_SUGGEST_FRIEND_VIEW,
                "Inbox friend suggestion", false);
        hooked += hookCollapsibleView(UiNagsPolicy.FEED_SUGGEST_FRIENDS_VIEW,
                "Feed friend suggestions", true);
        hooked += hookCollapsibleView(UiNagsPolicy.FEED_SUGGEST_FRIEND_PAGE_VIEW,
                "Feed friend suggestion card", true);
        return hooked;
    }

    private int hookCollapsibleView(String className, String detail, boolean feedBind) {
        Class<?> viewClass = XpReflect.findClassIfExists(className, classLoader);
        if (viewClass == null || !View.class.isAssignableFrom(viewClass)) {
            return 0;
        }
        XpHooks.After collapseAfter = new XpHooks.After() {
            @Override
            public void after(XpHooks.HookParam param) {
                if (!HookConfig.isEnabled(FEATURE) || param.hasThrowable()
                        || !(param.thisObject instanceof View view)
                        || !viewClass.isInstance(view)) {
                    return;
                }
                if (collapse(view)) {
                    SelfCheckRegistry.incrementHit(FEATURE, viewClass.getSimpleName(), detail);
                }
            }
        };
        int hooked = XpHooks.hookAllConstructors(FEATURE, viewClass, null, collapseAfter).size();
        for (Method method : viewClass.getDeclaredMethods()) {
            if (!isSuggestBindMethod(method, feedBind)) {
                continue;
            }
            method.setAccessible(true);
            XpHooks.hookMethod(FEATURE, method, null, collapseAfter);
            hooked++;
        }
        return hooked;
    }

    private int hookRemoteConfigNagKeys() {
        SymbolProfile schema = SymbolSchema.activeForHooks(
                HookConfig.resolveModuleContextForHooks());
        String ownerName = schema.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, "");
        String methodName = schema.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD, "");
        if (ownerName.isEmpty() || methodName.isEmpty()) {
            return 0;
        }
        Class<?> owner = XpReflect.findClassIfExists(ownerName, classLoader);
        if (owner == null) {
            return 0;
        }
        try {
            Method reader = owner.getDeclaredMethod(methodName, String.class, Integer.TYPE);
            if (reader.getReturnType() != Integer.TYPE
                    || !Modifier.isStatic(reader.getModifiers())) {
                return 0;
            }
            reader.setAccessible(true);
            String target = ownerName + "#" + methodName + "(String,int)int";
            XpHooks.hookMethod(FEATURE, reader, null, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(FEATURE) || param.hasThrowable()
                            || param.args == null || param.args.length != 2
                            || !(param.args[0] instanceof String key)
                            || !UiNagsPolicy.isSuppressedRemoteConfigKey(key)) {
                        return;
                    }
                    param.setResult(0);
                    SelfCheckRegistry.incrementHit(FEATURE, target,
                            UiNagsPolicy.labelForRemoteConfigKey(key));
                }
            });
            return 1;
        } catch (Throwable throwable) {
            log("UI-nag remote-config hook skipped: " + throwable.getClass().getSimpleName());
            return 0;
        }
    }

    private void trackBadge(View badge) {
        for (WeakReference<View> ref : discoveryBadges) {
            View existing = ref.get();
            if (existing == null) {
                discoveryBadges.remove(ref);
            } else if (existing == badge) {
                return;
            }
        }
        discoveryBadges.add(new WeakReference<>(badge));
    }

    private boolean isTrackedBadge(View badge) {
        for (WeakReference<View> ref : discoveryBadges) {
            View existing = ref.get();
            if (existing == null) {
                discoveryBadges.remove(ref);
            } else if (existing == badge) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSuggestBindMethod(Method method, boolean feedBind) {
        if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() != Void.TYPE) {
            return false;
        }
        Class<?>[] params = method.getParameterTypes();
        if (!feedBind) {
            return params.length == 2 && params[1] == Integer.TYPE
                    && !params[0].isPrimitive();
        }
        for (Class<?> param : params) {
            if (FEED_CALLBACK_CLASS.equals(param.getName()) || List.class.isAssignableFrom(param)) {
                return true;
            }
        }
        return false;
    }

    private static boolean collapse(View view) {
        ViewGroup.LayoutParams layout = view.getLayoutParams();
        boolean changed = view.getVisibility() != View.GONE || view.getMinimumHeight() != 0
                || (layout != null && layout.height != 0);
        if (!changed) {
            return false;
        }
        view.setVisibility(View.GONE);
        view.setMinimumHeight(0);
        if (layout != null && layout.height != 0) {
            layout.height = 0;
            view.setLayoutParams(layout);
        }
        return true;
    }
}
