package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.ez.zalopatch.BuildConfig;
import com.ez.zalopatch.EmbeddedConfig;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.ModuleIpcContract;
import com.ez.zalopatch.R;
import com.ez.zalopatch.RuntimeMode;
import com.ez.zalopatch.SystemProps;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpLog;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Adds a "Zalo Patch" option at the bottom of Zalo's Settings screen.
 *
 * <p>Tapping opens the external {@code com.ez.zalopatch} companion app when installed and
 * launchable; otherwise opens {@link InAppSettingsHost} directly inside Zalo's Activity so
 * standalone Integrated LSPatch installs have full configuration access.
 */
public final class SettingsEntranceFeature extends Feature {
    private static final String FEATURE_ENTRANCE = "settings_entrance";
    private static final String SETTING_V2_VIEW = "com.zing.zalo.ui.settings.SettingV2View";
    private static final String SETTING_LEGACY_VIEW = "com.zing.zalo.ui.settings.SettingView";
    private static final String LIST_ITEM_SETTING = "com.zing.zalo.ui.settings.widget.ListItemSetting";
    private static final String ROW_TAG = "zalopatch.settings_entrance_row";
    private static final String DEBUG_FORCE_EMBEDDED_PROP = "debug.zalopatch.embedded_ui";
    private static final int ZALO_ICON_BLUE = 0xFF0068FF;

    public SettingsEntranceFeature(ClassLoader classLoader) {
        super(classLoader);
    }

    @Override
    public String getFeatureName() {
        return "SettingsEntrance";
    }

    @Override
    public void doHook() throws Throwable {
        int hooked = 0;
        StringBuilder targets = new StringBuilder();
        hooked += hookSettingScreen(SETTING_V2_VIEW, targets);
        hooked += hookSettingScreen(SETTING_LEGACY_VIEW, targets);
        if (hooked > 0) {
            SelfCheckRegistry.markInstalled(FEATURE_ENTRANCE, targets.toString(), hooked);
            log("Installed Settings entrance hook (" + targets + ")");
        } else {
            SelfCheckRegistry.markStale(FEATURE_ENTRANCE, SETTING_V2_VIEW,
                    "No SettingV2View/SettingView (View, Bundle) lifecycle method found");
        }
    }

    private int hookSettingScreen(String className, StringBuilder targets) {
        try {
            Class<?> viewClass = Class.forName(className, false, classLoader);
            Method onViewCreated = findViewCreatedMethod(viewClass);
            if (onViewCreated == null) {
                return 0;
            }
            XpHooks.hookMethod(FEATURE_ENTRANCE, onViewCreated, null, param -> {
                if (param.args == null || param.args.length == 0
                        || !(param.args[0] instanceof View)) {
                    return;
                }
                View root = (View) param.args[0];
                root.post(() -> injectBottomEntrance(root, className));
            });
            if (targets.length() > 0) {
                targets.append(", ");
            }
            targets.append(className).append('#').append(onViewCreated.getName());
            return 1;
        } catch (Throwable throwable) {
            log("Settings screen hook skipped for " + className + ": "
                    + throwable.getClass().getSimpleName());
            return 0;
        }
    }

    static Method findViewCreatedMethod(Class<?> clazz) {
        Method match = null;
        for (Method method : clazz.getDeclaredMethods()) {
            if (method.getReturnType() != void.class) {
                continue;
            }
            Class<?>[] params = method.getParameterTypes();
            if (params.length == 2 && params[0] == View.class && params[1] == Bundle.class) {
                if (match != null) {
                    return null;
                }
                match = method;
            }
        }
        return match;
    }

    private void injectBottomEntrance(View root, String screenName) {
        try {
            LinearLayout container = findSettingsContainer(root);
            if (container == null) {
                return;
            }
            View existing = container.findViewWithTag(ROW_TAG);
            if (existing != null) {
                existing.setOnClickListener(this::onEntranceClicked);
                return;
            }
            Context context = container.getContext();
            View divider = buildSectionDivider(container);
            View row = buildEntranceRow(context, container);
            row.setTag(ROW_TAG);
            row.setOnClickListener(this::onEntranceClicked);
            container.addView(divider);
            container.addView(row);
            SelfCheckRegistry.incrementHit(FEATURE_ENTRANCE, screenName, "injected");
        } catch (Throwable throwable) {
            log("Failed to inject Settings entrance: "
                    + throwable.getClass().getSimpleName() + " " + throwable.getMessage());
        }
    }

    private LinearLayout findSettingsContainer(View root) {
        if (root == null) {
            return null;
        }
        Context context = root.getContext();
        try {
            int contentId = context.getResources().getIdentifier(
                    "ll_content_settings", "id", context.getPackageName());
            if (contentId != 0) {
                View found = root.findViewById(contentId);
                if (found instanceof LinearLayout) {
                    return (LinearLayout) found;
                }
            }
        } catch (Throwable ignored) {
        }
        return findFirstVerticalScrollChild(root);
    }

    private static LinearLayout findFirstVerticalScrollChild(View view) {
        if (view instanceof ScrollView) {
            ScrollView scroll = (ScrollView) view;
            if (scroll.getChildCount() > 0 && scroll.getChildAt(0) instanceof LinearLayout) {
                LinearLayout child = (LinearLayout) scroll.getChildAt(0);
                if (child.getOrientation() == LinearLayout.VERTICAL) {
                    return child;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                LinearLayout found = findFirstVerticalScrollChild(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private View buildSectionDivider(LinearLayout container) {
        Context context = container.getContext();
        int heightPx = dp(context, 8);
        View divider = new View(context);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heightPx));
        // Mirror an existing section divider's background so Light/Dark mode matches natively.
        Drawable existingBg = findExistingDividerBackground(container, heightPx);
        if (existingBg != null && existingBg.getConstantState() != null) {
            divider.setBackground(existingBg.getConstantState().newDrawable(context.getResources()));
        } else {
            divider.setBackgroundColor(isNightMode(context) ? 0xFF1A1A1A : 0xFFF2F3F5);
        }
        return divider;
    }

    private static Drawable findExistingDividerBackground(LinearLayout container, int targetHeightPx) {
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child.getClass() == View.class && child.getBackground() != null) {
                ViewGroup.LayoutParams lp = child.getLayoutParams();
                if (lp != null && lp.height > 0 && Math.abs(lp.height - targetHeightPx) <= 4) {
                    return child.getBackground();
                }
            }
        }
        return null;
    }

    private View buildEntranceRow(Context context, LinearLayout container) {
        String title = "Zalo Patch";
        String subtitle = entranceSubtitle(context);
        View nativeRow = tryBuildListItemSetting(context, container, title, subtitle);
        if (nativeRow != null) {
            return nativeRow;
        }
        return buildFallbackRow(context, title, subtitle);
    }

    private String entranceSubtitle(Context context) {
        String version = "v" + BuildConfig.VERSION_NAME;
        if (!RuntimeMode.current().isHostOwned()) {
            return version;
        }
        Resources res = loadLocalizedModuleResources(context);
        int pending = EmbeddedConfig.pendingCount(context, HookConfig.loadedSnapshotValues());
        if (pending > 0) {
            String tail = res != null ? res.getQuantityString(R.plurals.zp_pending_changes, pending, pending)
                    : pending + " pending · Close Zalo to apply";
            return version + " · " + tail;
        }
        String publishedId = EmbeddedConfig.publishedSnapshotId(context);
        if (!publishedId.isEmpty() && !publishedId.equals(HookConfig.snapshotId())) {
            String tail = res != null ? res.getString(R.string.zp_embedded_status_not_applied)
                    : "Not applied · Close and reopen Zalo";
            return version + " · " + tail;
        }
        String tail = res != null
                ? res.getString(R.string.zp_embedded_mode_label) + " · " + res.getString(R.string.zp_embedded_status_applied)
                : "Embedded · Applied";
        return version + " · " + tail;
    }

    private static Resources loadLocalizedModuleResources(Context context) {
        try {
            return ReactionEmojiResources.load(
                    context, EmbeddedConfig.localeForLanguage(EmbeddedConfig.language(context)));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private View tryBuildListItemSetting(
            Context context, LinearLayout container, String title, String subtitle) {
        try {
            Class<?> itemClass = Class.forName(LIST_ITEM_SETTING, false, classLoader);
            Constructor<?> ctor = itemClass.getConstructor(Context.class);
            View item = (View) ctor.newInstance(context);
            item.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            invokeIfPresent(item, "setTitle", new Class<?>[]{CharSequence.class}, title);
            invokeIfPresent(item, "setSubtitle", new Class<?>[]{CharSequence.class}, subtitle);
            invokeIfPresent(item, "setShowChevronRight", new Class<?>[]{boolean.class}, true);

            // Match existing row background so light/dark surface and ripple stay consistent.
            for (int i = 0; i < container.getChildCount(); i++) {
                View sibling = container.getChildAt(i);
                if (itemClass.isInstance(sibling) && sibling.getBackground() != null
                        && sibling.getBackground().getConstantState() != null) {
                    item.setBackground(sibling.getBackground().getConstantState()
                            .newDrawable(context.getResources()));
                    break;
                }
            }

            attachLeadingIconIfPossible(context, item);
            return item;
        } catch (Throwable throwable) {
            log("ListItemSetting creation fell back to standard row: "
                    + throwable.getClass().getSimpleName());
            return null;
        }
    }

    private void attachLeadingIconIfPossible(Context context, View listItem) {
        try {
            Drawable icon = loadModuleIcon(context);
            if (icon == null) {
                return;
            }
            Method getLeadingLayout = findMethodInHierarchy(listItem.getClass(), "getLeadingLayout");
            if (getLeadingLayout == null) {
                return;
            }
            getLeadingLayout.setAccessible(true);
            Object leadingObj = getLeadingLayout.invoke(listItem);
            if (!(leadingObj instanceof ViewGroup)) {
                return;
            }
            ViewGroup leading = (ViewGroup) leadingObj;
            ImageView imageView = new ImageView(context);
            int size = dp(context, 24);
            imageView.setLayoutParams(new ViewGroup.LayoutParams(size, size));
            imageView.setImageDrawable(icon);
            imageView.setImageTintList(ColorStateList.valueOf(ZALO_ICON_BLUE));
            imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            leading.removeAllViews();
            leading.addView(imageView);
            leading.setVisibility(View.VISIBLE);
        } catch (Throwable ignored) {
        }
    }

    private Drawable loadModuleIcon(Context context) {
        try {
            Resources moduleRes = ReactionEmojiResources.load(context);
            if (moduleRes == null) {
                return null;
            }
            return moduleRes.getDrawable(R.drawable.ic_zp_patch, null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private View buildFallbackRow(Context context, String title, String subtitle) {
        boolean night = isNightMode(context);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14));
        row.setMinimumHeight(dp(context, 56));
        row.setBackgroundColor(night ? 0xFF1F1F1F : Color.WHITE);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setClickable(true);
        row.setFocusable(true);

        Drawable icon = loadModuleIcon(context);
        if (icon != null) {
            ImageView iv = new ImageView(context);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    dp(context, 24), dp(context, 24));
            lp.setMarginEnd(dp(context, 16));
            iv.setLayoutParams(lp);
            iv.setImageDrawable(icon);
            iv.setImageTintList(ColorStateList.valueOf(ZALO_ICON_BLUE));
            row.addView(iv);
        }

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleView.setTextColor(night ? 0xFFF2F2F2 : 0xFF1A1C1E);
        textCol.addView(titleView);

        TextView subtitleView = new TextView(context);
        subtitleView.setText(subtitle);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subtitleView.setTextColor(night ? 0xFFAAAAAA : 0xFF6B7280);
        textCol.addView(subtitleView);

        row.addView(textCol);

        TextView chevron = new TextView(context);
        chevron.setText("›");
        chevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        chevron.setTextColor(night ? 0xFF888888 : 0xFF9CA3AF);
        row.addView(chevron);

        return row;
    }

    private void onEntranceClicked(View view) { openSettings(view.getContext()); }

    /** Embedded settings sheet when Zalo owns config, otherwise the companion app. */
    static void openSettings(Context context) {
        Activity activity = activityOf(context);
        if (RuntimeMode.current().isHostOwned()) {
            if (activity != null && InAppSettingsHost.show(activity)) {
                SelfCheckRegistry.incrementHit(FEATURE_ENTRANCE, "embedded_ui", "opened");
            }
            return;
        }
        if (SystemProps.getBooleanFlag(DEBUG_FORCE_EMBEDDED_PROP)) {
            if (activity != null && InAppSettingsHost.showCompanionStatusFallback(activity)) {
                SelfCheckRegistry.incrementHit(FEATURE_ENTRANCE, "companion_status_preview", "opened");
            }
            return;
        }
        if (tryOpenExternalCompanion(context)) {
            SelfCheckRegistry.incrementHit(FEATURE_ENTRANCE, "external_companion", "opened");
            return;
        }
        if (activity != null && InAppSettingsHost.showCompanionStatusFallback(activity)) {
            SelfCheckRegistry.incrementHit(FEATURE_ENTRANCE, "companion_status_fallback", "opened");
            return;
        }
        Resources res = loadLocalizedModuleResources(context);
        android.widget.Toast.makeText(context,
                res != null ? res.getString(R.string.zp_embedded_companion_open_failed) : "Could not open Zalo Patch app",
                android.widget.Toast.LENGTH_LONG).show();
    }

    private static boolean tryOpenExternalCompanion(Context context) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.setComponent(new ComponentName(
                    ModuleIpcContract.MODULE_PACKAGE, ModuleIpcContract.STATUS_ACTIVITY_CLASS));
            intent.putExtra(ModuleIpcContract.PARAM_HOST_PACKAGE, context.getPackageName());
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Throwable unavailable) {
            XpLog.i("ZaloPatch: External Zalo Patch app unavailable (" + unavailable.getClass().getSimpleName() + ")");
            return false;
        }
    }

    private static Activity activityOf(Context context) {
        Context current = context;
        int depth = 0;
        while (current instanceof ContextWrapper && depth < 16) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            current = ((ContextWrapper) current).getBaseContext();
            depth++;
        }
        return current instanceof Activity ? (Activity) current : null;
    }

    private static void invokeIfPresent(
            Object target, String name, Class<?>[] paramTypes, Object... args) {
        try {
            Method method = target.getClass().getMethod(name, paramTypes);
            method.invoke(target, args);
        } catch (Throwable ignored) {
        }
    }

    private static Method findMethodInHierarchy(Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredMethod(name);
            } catch (NoSuchMethodException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private static boolean isNightMode(Context context) {
        int uiMode = context.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
