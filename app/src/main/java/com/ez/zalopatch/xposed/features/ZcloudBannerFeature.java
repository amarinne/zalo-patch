package com.ez.zalopatch.xposed.features;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;

import java.util.List;

/**
 * Hides the ZCloud banner in the message list through the Android {@link LayoutInflater#inflate}
 * boundary: when {@code inbox.hide_zcloud_banner} is enabled, every inflated {@code messageslist}
 * root hides {@code fixed_banner_container}.
 */
public final class ZcloudBannerFeature extends Feature {
    private final com.ez.zalopatch.xposed.core.UiOutcomeObserver outcome = new com.ez.zalopatch.xposed.core.UiOutcomeObserver();
    private static final String FEATURE = Tweaks.KEY_HIDE_ZCLOUD_BANNER;
    private static final String TARGET_PACKAGE = "com.zing.zalo";
    private static final String MESSAGES_LIST_LAYOUT = "messageslist";
    private static final String BANNER_CONTAINER_ID = "fixed_banner_container";
    private static final Object IDS_LOCK = new Object();
    private static volatile boolean idsResolved;
    private static volatile int messagesListId;
    private static volatile int bannerContainerId;

    public ZcloudBannerFeature(ClassLoader classLoader) {
        super(classLoader);
    }

    @Override
    public String getFeatureName() {
        return "ZcloudBanner";
    }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(FEATURE)) {
            SelfCheckRegistry.markDisabled(FEATURE, "ZCloud banner hide");
            return;
        }
        XpHooks.After onInflated = new XpHooks.After() {
            @Override
            public void after(XpHooks.HookParam param) {
                if (!HookConfig.isEnabled(FEATURE)) {
                    return;
                }
                if (!(param.getResult() instanceof View)
                        || param.args == null || param.args.length == 0
                        || !(param.args[0] instanceof Integer)) {
                    return;
                }
                View root = (View) param.getResult();
                ensureIds(root);
                if (messagesListId == 0
                        || ((Integer) param.args[0]).intValue() != messagesListId
                        || bannerContainerId == 0) {
                    return;
                }
                View banner = root.findViewById(bannerContainerId);
                if (banner != null) outcome.afterBind(FEATURE, "inbox_banner", banner,
                        () -> root.findViewById(bannerContainerId) == banner
                                && banner instanceof ViewGroup && ((ViewGroup) banner).getChildCount() > 0);
                if (banner != null && banner.getVisibility() != View.GONE) {
                    hideView(banner);
                    SelfCheckRegistry.incrementHit(FEATURE,
                            "LayoutInflater#inflate(messageslist/fixed_banner_container)",
                            "banner hidden");
                }
            }
        };
        List<XpHooks.Handle> installed =
                XpHooks.hookAllMethods("banner", LayoutInflater.class, "inflate", onInflated);
        if (installed.isEmpty()) {
            SelfCheckRegistry.markStale(FEATURE,
                    "LayoutInflater#inflate(messageslist/fixed_banner_container)",
                    "no inflate overloads found");
            return;
        }
        SelfCheckRegistry.markInstalled(FEATURE,
                "LayoutInflater#inflate(messageslist/fixed_banner_container)",
                installed.size());
    }

    private static void ensureIds(View root) {
        if (idsResolved) {
            return;
        }
        synchronized (IDS_LOCK) {
            if (idsResolved) {
                return;
            }
            try {
                messagesListId = root.getResources().getIdentifier(
                        MESSAGES_LIST_LAYOUT, "layout", TARGET_PACKAGE);
                bannerContainerId = root.getResources().getIdentifier(
                        BANNER_CONTAINER_ID, "id", TARGET_PACKAGE);
            } catch (Throwable ignored) {
            }
            // Early framework layouts can use a Resources instance without Zalo's
            // asset path. Retry on later inflations instead of caching zero forever.
            idsResolved = messagesListId != 0 && bannerContainerId != 0;
        }
    }

    private static void hideView(View view) {
        view.setVisibility(View.GONE);
        ViewGroup.LayoutParams layoutParams = view.getLayoutParams();
        if (layoutParams != null) {
            layoutParams.height = 0;
            view.setLayoutParams(layoutParams);
        }
    }
}
