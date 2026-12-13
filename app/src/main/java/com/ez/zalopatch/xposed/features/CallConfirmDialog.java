package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import com.ez.zalopatch.R;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/** Compact, Zalo-surface-matched confirmation dialog for {@link CallConfirmFeature}. */
@NullMarked
final class CallConfirmDialog {
    enum Kind { VOICE, VIDEO, GROUP_START, GROUP_JOIN }

    record Palette(int surface, int stroke, int title, int badgeFill, int badgeStroke, int accent,
                   int cancelFill, int cancelText, int cancelRipple,
                   int confirmFill, int confirmText, int confirmRipple, float dimAmount) {}

    static final Palette LIGHT = new Palette(
            0xFFFFFFFF, 0x12000000, 0xFF14181F, 0xFFEBF3FF, 0x1A0068FF, 0xFF0068FF,
            0xFFEFF2F6, 0xFF262D38, 0x1A14181F, 0xFF0068FF, 0xFFFFFFFF, 0x33FFFFFF, 0.44f);
    static final Palette DARK = new Palette(
            0xFF1E222A, 0x1FFFFFFF, 0xFFF0F3F8, 0xFF23354E, 0x2E5AA9FF, 0xFF5AA9FF,
            0xFF2B313D, 0xFFE2E7F0, 0x24FFFFFF, 0xFF1A6FE8, 0xFFFFFFFF, 0x33FFFFFF, 0.62f);

    private CallConfirmDialog() {}

    static Dialog show(Activity activity, @Nullable View anchorView, @Nullable Context themed,
                       Kind kind, String headline, Runnable onConfirm, Runnable onDismiss) {
        Palette p = palette(isDarkSurface(activity, anchorView));
        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        int cardWidth = cardWidthPx(dm.widthPixels, dm.density), shadowPad = dp(dm, 16);
        String cancelLabel = safeString(themed, R.string.zp_cancel, "Cancel");
        String confirmLabel = safeString(themed, confirmActionResFor(kind), fallbackConfirmAction(kind));
        Drawable icon = loadIcon(themed, iconResFor(kind));

        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(headline);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        AtomicBoolean confirmed = new AtomicBoolean(false);
        FrameLayout container = new FrameLayout(activity);
        container.setPadding(shadowPad, shadowPad, shadowPad, shadowPad);
        container.setClipToPadding(false); container.setClipChildren(false);
        container.setOnClickListener(v -> dialog.cancel());

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL); card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setClickable(true); card.setFocusable(false); card.setContentDescription(headline);
        card.setPadding(dp(dm, 24), dp(dm, 26), dp(dm, 24), dp(dm, 20));
        card.setBackground(roundedRect(p.surface, dp(dm, 24), Math.max(1, dp(dm, 1)), p.stroke));
        card.setElevation(dp(dm, 12)); card.setOutlineProvider(ViewOutlineProvider.BACKGROUND); card.setClipToOutline(true);
        if (icon != null) card.addView(buildIconBadge(activity, dm, p, icon));

        TextView titleView = new TextView(activity);
        titleView.setText(headline); titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleView.setTypeface(medium); titleView.setTextColor(p.title); titleView.setGravity(Gravity.CENTER_HORIZONTAL);
        titleView.setMaxLines(2); titleView.setEllipsize(TextUtils.TruncateAt.END); titleView.setLineSpacing(dp(dm, 2), 1f);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = icon != null ? dp(dm, 16) : 0;
        card.addView(titleView, titleLp);

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL); actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(dm, 22);

        TextView cancelBtn = buildPillButton(activity, dm, medium, cancelLabel, p.cancelFill, p.cancelText, p.cancelRipple);
        cancelBtn.setOnClickListener(v -> dialog.cancel());
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, dp(dm, 48), 1f);
        cancelLp.setMarginEnd(dp(dm, 10));
        actions.addView(cancelBtn, cancelLp);

        TextView confirmBtn = buildPillButton(activity, dm, medium, confirmLabel, p.confirmFill, p.confirmText, p.confirmRipple);
        confirmBtn.setOnClickListener(v -> { if (confirmed.compareAndSet(false, true)) { dialog.dismiss(); onConfirm.run(); } });
        actions.addView(confirmBtn, new LinearLayout.LayoutParams(0, dp(dm, 48), 1f));
        card.addView(actions, actionsLp);
        container.addView(card, new FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        dialog.setOnDismissListener(d -> onDismiss.run());
        dialog.setContentView(container);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(Math.min(dm.widthPixels, cardWidth + 2 * shadowPad), ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(p.dimAmount);
        }
        dialog.show();
        return dialog;
    }

    private static View buildIconBadge(Activity activity, DisplayMetrics dm, Palette p, Drawable icon) {
        FrameLayout badge = new FrameLayout(activity);
        badge.setLayoutParams(new LinearLayout.LayoutParams(dp(dm, 52), dp(dm, 52)));
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL); circle.setColor(p.badgeFill);
        circle.setStroke(Math.max(1, dp(dm, 1)), p.badgeStroke);
        badge.setBackground(circle);
        ImageView image = new ImageView(activity);
        image.setImageDrawable(icon.mutate()); image.setImageTintList(ColorStateList.valueOf(p.accent));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        badge.addView(image, new FrameLayout.LayoutParams(dp(dm, 24), dp(dm, 24), Gravity.CENTER));
        return badge;
    }

    private static TextView buildPillButton(Activity activity, DisplayMetrics dm, Typeface typeface,
                                            String label, int fill, int text, int ripple) {
        TextView btn = new TextView(activity);
        btn.setText(label); btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15); btn.setTypeface(typeface);
        btn.setTextColor(text); btn.setGravity(Gravity.CENTER); btn.setSingleLine(true);
        btn.setEllipsize(TextUtils.TruncateAt.END); btn.setAllCaps(false); btn.setClickable(true); btn.setFocusable(true);
        int padH = dp(dm, 12); btn.setPadding(padH, 0, padH, 0);
        float radius = dp(dm, 24);
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),
                roundedRect(fill, radius, 0, Color.TRANSPARENT), roundedRect(Color.WHITE, radius, 0, Color.TRANSPARENT)));
        return btn;
    }

    private static GradientDrawable roundedRect(int fill, float radius, int strokeWidth, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE); d.setColor(fill); d.setCornerRadius(radius);
        if (strokeWidth > 0) d.setStroke(strokeWidth, stroke);
        return d;
    }

    private static @Nullable Drawable loadIcon(@Nullable Context themed, int resId) {
        if (themed == null) return null;
        try { return themed.getDrawable(resId); } catch (Throwable ignored) { return null; }
    }

    private static String safeString(@Nullable Context themed, int resId, String fallback) {
        if (themed == null) return fallback;
        try { return themed.getString(resId); } catch (Throwable ignored) { return fallback; }
    }

    private static boolean isDarkSurface(Activity activity, @Nullable View anchorView) {
        Integer anchorBg = findVisibleBackgroundColor(anchorView);
        Integer contentBg = anchorBg != null ? null : findVisibleBackgroundColor(activity.findViewById(android.R.id.content));
        Window window = activity.getWindow();
        Integer decorBg = window != null && window.getDecorView() != null
                ? extractVisibleColor(window.getDecorView().getBackground()) : null;
        TypedValue tv = new TypedValue();
        Integer themeBg = activity.getTheme().resolveAttribute(android.R.attr.colorBackground, tv, true)
                && tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT ? tv.data : null;
        return resolveDarkMode(anchorBg, contentBg, decorBg, themeBg);
    }

    private static @Nullable Integer findVisibleBackgroundColor(@Nullable View view) {
        for (View cur = view; cur != null; ) {
            Integer color = extractVisibleColor(cur.getBackground());
            if (color != null) return color;
            ViewParent parent = cur.getParent();
            cur = parent instanceof View v ? v : null;
        }
        return null;
    }

    private static @Nullable Integer extractVisibleColor(@Nullable Drawable drawable) {
        return drawable instanceof ColorDrawable cd && (cd.getColor() >>> 24) > 0 ? cd.getColor() : null;
    }

    static boolean resolveDarkMode(@Nullable Integer anchorBg, @Nullable Integer contentBg,
                                   @Nullable Integer decorBg, @Nullable Integer themeBg) {
        for (Integer color : new @Nullable Integer[] {anchorBg, contentBg, decorBg, themeBg}) {
            if (color != null && (color >>> 24) > 0) return TranslationChatBar.isDarkColor(color);
        }
        return false;
    }

    static Palette palette(boolean dark) { return dark ? DARK : LIGHT; }

    static int cardWidthPx(int screenWidthPx, float density) {
        if (screenWidthPx <= 0 || density <= 0f) return Math.max(0, screenWidthPx);
        int available = Math.max(0, screenWidthPx - 2 * Math.round(28 * density));
        return Math.min(screenWidthPx, Math.min(Math.round(312 * density), Math.max(Math.round(240 * density), available)));
    }

    static int iconResFor(Kind kind) {
        return switch (kind) { case VOICE -> R.drawable.ic_zp_phone; case VIDEO -> R.drawable.ic_zp_video; case GROUP_START, GROUP_JOIN -> R.drawable.ic_zp_users; };
    }

    static int confirmActionResFor(Kind kind) {
        return kind == Kind.GROUP_JOIN ? R.string.zp_call_confirm_join_action : R.string.zp_call_confirm_action;
    }

    static String fallbackConfirmAction(Kind kind) { return kind == Kind.GROUP_JOIN ? "Join" : "Call"; }
    private static int dp(DisplayMetrics dm, int value) { return Math.round(value * dm.density); }
}
