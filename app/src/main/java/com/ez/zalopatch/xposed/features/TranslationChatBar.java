package com.ez.zalopatch.xposed.features;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.ez.zalopatch.DexKitTranslationFingerprint;
import com.ez.zalopatch.R;
import com.ez.zalopatch.TranslationApiDialog;
import com.ez.zalopatch.TranslationEngine;
import com.ez.zalopatch.TranslationModes;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.*;

/** Sticky per-chat translation bar anchored below Zalo's action bar and any pinned banner. */
final class TranslationChatBar {
    enum State { OFFER, ON, WORKING, DEGRADED, ERROR, EXCLUDED_UNDO, RECOVER }

    /** One chat's bar inputs, computed by {@link TranslationFeature}. */
    record Model(String threadId, String source, String target, boolean translating, boolean working,
                 boolean visible, boolean skipping, boolean bilingual, TranslationEngine.Outcome status) {}

    interface Callbacks {
        void onToggleTranslate(String threadId, boolean enable);
        void onChangeTargetLanguage(String threadId, String code);
        void onExcludeLanguage(String threadId, String code, boolean exclude);
        void onBilingual(String threadId, boolean on);
        void onReadLanguages(Context themed);
        void onHide(String threadId);
        void refresh(String threadId);
    }

    static final int[] LIGHT = {0xFFF5F7FB, 0xFF1A1F29, 0xFF5A6577, 0xFF0068FF, 0xFFB26A00, 0xFFD93025};
    static final int[] DARK = {0xFF1E222A, 0xFFE6EAF0, 0xFFAAB4C4, 0xFF4DA3FF, 0xFFFFB74D, 0xFFFF6B6B};
    static final int SURFACE = 0, TEXT = 1, SECONDARY = 2, ACCENT = 3, AMBER = 4, RED = 5;
    static final String PIN_BANNER = "com.zing.zalo.pinboard.PinTopicBanner";
    private static final String BAR_TAG = "zp_translation_chat_bar";
    static final int HOLDER_TAG = 0x7E200001, STRIP_TAG = 0x7E200002;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final Map<State, Integer> PRIMARY = new EnumMap<>(Map.of(
            State.OFFER, R.string.zp_tr_translate, State.ON, R.string.zp_tr_show_original, State.WORKING, R.string.zp_tr_show_original,
            State.DEGRADED, R.string.zp_tr_show_original, State.ERROR, R.string.zp_tr_retry,
            State.EXCLUDED_UNDO, R.string.zp_tr_undo, State.RECOVER, R.string.zp_tr_translate));

    private final ViewGroup frame;
    private final Context res;
    private final Callbacks callbacks;
    private final LinearLayout root, row, detailRow;
    private final ImageView icon;
    private final ProgressBar spinner;
    private final TextView status, pill, primary, more, detail, settingsLink;
    private final Runnable tick, undoExpiry;
    private Model model = new Model("", "", "en", false, false, false, false, false, null);
    private State state = State.OFFER;
    private String undoLang = "";
    private final Set<Integer> skipIds = new HashSet<>();
    private final int actionBarId;
    private boolean expanded, dark;
    private int[] palette = LIGHT;

    private TranslationChatBar(ViewGroup frame, Context res, Callbacks callbacks) {
        this.frame = frame; this.res = res; this.callbacks = callbacks;
        Context ctx = frame.getContext();
        actionBarId = ctx.getResources().getIdentifier("zds_action_bar", "id", ctx.getPackageName());
        Stream.of("chatlinelist", "csc_embedded_media_store_layout", "chat_compose_panel", "chat_input_bar_container")
                .forEach(n -> skipIds.add(ctx.getResources().getIdentifier(n, "id", ctx.getPackageName())));
        root = new LinearLayout(ctx); root.setOrientation(LinearLayout.VERTICAL); root.setTag(BAR_TAG); frame.setTag(HOLDER_TAG, this);
        root.setElevation(dp(ctx, 2)); root.setClickable(true); root.setVisibility(View.GONE);
        row = new LinearLayout(ctx); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(dp(ctx, 12), 0, 0, 0);
        icon = new ImageView(ctx); icon.setImageDrawable(res.getDrawable(R.drawable.ic_zp_languages));
        spinner = new ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall); spinner.setIndeterminate(true);
        status = text(ctx, 13, false); status.setPadding(dp(ctx, 8), 0, dp(ctx, 8), 0);
        pill = text(ctx, 11, false); pill.setPadding(dp(ctx, 8), 0, dp(ctx, 8), 0); pill.setGravity(Gravity.CENTER);
        primary = text(ctx, 13, true); primary.setPadding(dp(ctx, 12), 0, dp(ctx, 4), 0); primary.setGravity(Gravity.CENTER); primary.setMinWidth(dp(ctx, 56));
        more = text(ctx, 18, false); more.setText("⋯"); more.setGravity(Gravity.CENTER);
        row.addView(icon, new LinearLayout.LayoutParams(dp(ctx, 16), dp(ctx, 16)));
        row.addView(spinner, new LinearLayout.LayoutParams(dp(ctx, 16), dp(ctx, 16)));
        row.addView(status, new LinearLayout.LayoutParams(0, MATCH, 1f));
        row.addView(pill, new LinearLayout.LayoutParams(WRAP, dp(ctx, 20)));
        row.addView(primary, new LinearLayout.LayoutParams(WRAP, MATCH));
        row.addView(more, new LinearLayout.LayoutParams(dp(ctx, 40), MATCH));
        detailRow = new LinearLayout(ctx); detailRow.setPadding(dp(ctx, 36), 0, dp(ctx, 12), dp(ctx, 6));
        detail = text(ctx, 12, false); detail.setSingleLine(false); detail.setMaxLines(3); detail.setTextIsSelectable(true);
        settingsLink = text(ctx, 12, true); settingsLink.setText(res.getString(R.string.zp_tr_settings)); settingsLink.setPadding(dp(ctx, 8), 0, 0, 0);
        detailRow.addView(detail, new LinearLayout.LayoutParams(0, WRAP, 1f)); detailRow.addView(settingsLink);
        root.addView(row, new LinearLayout.LayoutParams(MATCH, dp(ctx, 36))); root.addView(detailRow);
        tick = () -> callbacks.refresh(model.threadId);
        undoExpiry = () -> { undoLang = ""; render(); };
        status.setOnClickListener(v -> pickTarget());
        pill.setOnClickListener(v -> { expanded = !expanded; render(); });
        primary.setOnClickListener(v -> onPrimary());
        more.setOnClickListener(this::showMenu);
        settingsLink.setOnClickListener(v -> SettingsEntranceFeature.openSettings(v.getContext()));
        frame.addView(root, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP));
        frame.getViewTreeObserver().addOnGlobalLayoutListener(this::anchor);
    }

    static TranslationChatBar attachOrGet(ViewGroup frame, Callbacks callbacks) {
        if (frame != null && frame.getTag(HOLDER_TAG) instanceof TranslationChatBar held && held.root.getParent() == frame) return held;
        Context res = Optional.ofNullable(frame).map(f -> ReactionEmojiDialog.themedContext(f.getContext())).orElse(null);
        return res == null ? null : new TranslationChatBar(frame, res, callbacks);
    }

    void reset(String threadId) {
        undoLang = ""; expanded = false; root.removeCallbacks(undoExpiry);
        model = new Model(Objects.requireNonNullElse(threadId, ""), "", model.target, false, false, false, false, false, null);
        render();
    }

    /** Skips identical updates unless the spinner needs its next tick or Zalo switched theme. */
    void update(Model next) {
        if (next.equals(model) && !next.working() && isDarkSurface(frame) == dark) return;
        model = next; render();
    }

    static State stateOf(Model m, String undoLang) {
        if (!undoLang.isEmpty()) return State.EXCLUDED_UNDO;
        if (m.skipping) return State.RECOVER;
        if (!m.translating) return State.OFFER;
        if (m.status != null && !m.status.ok()) return State.ERROR;
        return m.working ? State.WORKING : m.status != null && m.status.degraded() ? State.DEGRADED : State.ON;
    }

    private void render() {
        State next = stateOf(model, undoLang);
        expanded &= next == state;
        state = next;
        dark = isDarkSurface(frame);
        palette = dark ? DARK : LIGHT;
        root.setBackgroundColor(palette[SURFACE]);
        icon.setImageTintList(ColorStateList.valueOf(palette[SECONDARY])); spinner.setIndeterminateTintList(ColorStateList.valueOf(palette[ACCENT]));
        Stream.of(status, detail).forEach(t -> t.setTextColor(palette[TEXT])); more.setTextColor(palette[SECONDARY]);
        Stream.of(primary, settingsLink).forEach(t -> t.setTextColor(palette[ACCENT]));
        String lang = TranslationModes.labelForCode(nonEmpty(undoLang, model.source));
        status.setText(switch (state) {
            case EXCLUDED_UNDO -> res.getString(R.string.zp_tr_stopped, lang);
            case RECOVER -> res.getString(R.string.zp_tr_skipping, lang);
            default -> pairLabel(model.source, model.target);
        });
        primary.setText(res.getString(PRIMARY.get(state)));
        boolean hasPill = state == State.ERROR || state == State.DEGRADED;
        int pillColor = palette[state == State.ERROR ? RED : AMBER];
        pill.setText(hasPill ? pillLabel(res, state, model.status) : "");
        pill.setTextColor(pillColor); pill.setBackground(rounded(pillColor & 0x26FFFFFF, dp(frame.getContext(), 10)));
        detail.setText(hasPill ? detailText(res, state, model.status) : "");
        showIf(pill, hasPill); showIf(detailRow, hasPill && expanded);
        showIf(spinner, state == State.WORKING); showIf(icon, state != State.WORKING);
        root.removeCallbacks(tick);
        if (state == State.WORKING) root.postDelayed(tick, 700L);
        boolean show = state == State.EXCLUDED_UNDO || (model.visible && !model.threadId.isEmpty());
        if (show != (root.getVisibility() == View.VISIBLE)) { showIf(root, show); root.bringToFront(); }
    }

    private void onPrimary() {
        String tid = model.threadId;
        switch (state) {
            case OFFER, ERROR -> callbacks.onToggleTranslate(tid, true);
            case EXCLUDED_UNDO -> { String code = undoLang; undoExpiry.run(); root.removeCallbacks(undoExpiry); callbacks.onExcludeLanguage(tid, code, false); }
            case RECOVER -> callbacks.onExcludeLanguage(tid, model.source, false);
            default -> callbacks.onToggleTranslate(tid, false);
        }
    }

    private void showMenu(View anchor) {
        PopupMenu popup = new PopupMenu(new ContextThemeWrapper(frame.getContext(), fallbackMenuTheme(dark)), anchor);
        String src = model.source;
        boolean canExclude = !src.isEmpty() && !TranslationModes.sameLanguage(src, model.target);
        popup.getMenu().add(0, 1, 0, res.getString(R.string.zp_tr_bilingual)).setCheckable(true).setChecked(model.bilingual);
        popup.getMenu().add(0, 2, 1, res.getString(R.string.zp_translate_target_lang_title));
        popup.getMenu().add(0, 3, 2, res.getString(R.string.zp_tr_dont_translate, TranslationModes.labelForCode(src))).setVisible(canExclude);
        popup.getMenu().add(0, 4, 3, res.getString(R.string.zp_translate_read_langs_title));
        popup.getMenu().add(0, 5, 4, res.getString(R.string.zp_tr_hide_in_chat));
        popup.getMenu().add(0, 6, 5, res.getString(R.string.zp_tr_settings));
        popup.setOnMenuItemClickListener(item -> {
            String tid = model.threadId;
            switch (item.getItemId()) {
                case 1 -> callbacks.onBilingual(tid, !model.bilingual);
                case 2 -> pickTarget();
                case 3 -> { undoLang = src; root.removeCallbacks(undoExpiry); root.postDelayed(undoExpiry, 6000L); callbacks.onExcludeLanguage(tid, src, true); }
                case 4 -> callbacks.onReadLanguages(res);
                case 5 -> callbacks.onHide(tid);
                default -> SettingsEntranceFeature.openSettings(anchor.getContext());
            }
            return true;
        });
        popup.show();
    }

    private void pickTarget() {
        showLanguagePickerDialog(frame.getContext(), model.target, code -> callbacks.onChangeTargetLanguage(model.threadId, code));
    }

    static void showLanguagePickerDialog(Context ctx, String current, Consumer<String> onPick) {
        List<String> codes = TranslationModes.LANGUAGES.stream().map(l -> l.code).collect(Collectors.toList());
        pick(ctx, R.string.zp_translate_target_lang_title, codes, codes.stream().map(TranslationModes::labelForCode).collect(Collectors.toList()), current, onPick);
    }

    /** Single-choice picker themed after Zalo's surface, titled and buttoned from module resources. */
    static void pick(Context ctx, int titleRes, List<String> codes, List<String> labels, String current, Consumer<String> onPick) {
        Context res = ReactionEmojiDialog.themedContext(ctx);
        if (res == null) return;
        int checked = IntStream.range(0, codes.size()).filter(i -> codes.get(i).equalsIgnoreCase(Objects.requireNonNullElse(current, ""))).findFirst().orElse(-1);
        new AlertDialog.Builder(ctx, fallbackDialogTheme(isDarkSurface(Optional.ofNullable(ReactionEmojiDialog.activityOf(ctx)).map(a -> a.getWindow().getDecorView()).orElse(null))))
                .setTitle(res.getString(titleRes)).setNegativeButton(res.getString(R.string.zp_cancel), null)
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (d, which) -> { d.dismiss(); onPick.accept(codes.get(which)); }).show();
    }

    private void anchor() {
        Context ctx = frame.getContext();
        View ab = Optional.ofNullable(frame.<View>findViewById(actionBarId)).orElseGet(() -> findByClass(frame, DexKitTranslationFingerprint.ZDS_ACTION_BAR, 3));
        int abBottom = ab == null || ab.getVisibility() == View.GONE ? 0 : rectIn(frame, ab).bottom;
        Rect banner = findBanner(frame, Stream.of(Optional.ofNullable(ab).map(View::getParent).orElse(frame), frame)
                .filter(ViewGroup.class::isInstance).map(ViewGroup.class::cast).distinct().collect(Collectors.toList()), skipIds, abBottom);
        int top = banner == null ? abBottom : banner.bottom, height = dp(ctx, banner == null ? 36 : 32);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) root.getLayoutParams();
        if (lp.topMargin == top && row.getLayoutParams().height == height) return;
        lp.topMargin = top; row.getLayoutParams().height = height; root.setLayoutParams(lp);
    }

    /** Full-width visible child starting at the action bar's bottom (pinned message, call banner). */
    static Rect findBanner(ViewGroup frame, List<ViewGroup> parents, Set<Integer> skipIds, int abBottom) {
        int slop = dp(frame.getContext(), 2);
        return parents.stream().flatMap(p -> IntStream.range(0, p.getChildCount()).mapToObj(p::getChildAt))
                .filter(c -> c.getVisibility() == View.VISIBLE && c.getHeight() > 0 && !skipIds.contains(c.getId()) && !(c.getTag() instanceof String s && s.startsWith("zp_")))
                .filter(c -> c.getWidth() >= frame.getWidth() - slop && c.getHeight() < frame.getHeight() / 3)
                .filter(c -> isBannerTop(rectIn(frame, c).top, abBottom, slop, PIN_BANNER.equals(c.getClass().getName())))
                .map(c -> rectIn(frame, c)).max(Comparator.comparingInt(r -> r.bottom)).orElse(null);
    }

    static boolean isBannerTop(int top, int abBottom, int slop, boolean pinBanner) {
        return Math.abs(top - abBottom) <= slop || (pinBanner && top >= abBottom - slop);
    }

    static Rect rectIn(ViewGroup ancestor, View child) {
        Rect r = new Rect(0, 0, child.getWidth(), child.getHeight());
        try { ancestor.offsetDescendantRectToMyCoords(child, r); } catch (IllegalArgumentException ignored) {}
        return r;
    }

    private static View findByClass(View view, String className, int depth) {
        if (view == null || className.equals(view.getClass().getName())) return view;
        return depth > 0 && view instanceof ViewGroup vg ? IntStream.range(0, vg.getChildCount())
                .mapToObj(i -> findByClass(vg.getChildAt(i), className, depth - 1)).filter(Objects::nonNull).findFirst().orElse(null) : null;
    }

    /** Zalo has its own dark mode, so read the real window surface instead of {@code uiMode}. */
    static boolean isDarkSurface(View view) {
        if (view == null) return false;
        Drawable decor = Optional.ofNullable(ReactionEmojiDialog.activityOf(view.getContext())).map(a -> a.getWindow().getDecorView().getBackground()).orElse(null);
        TypedValue tv = new TypedValue();
        boolean themed = view.getContext().getTheme().resolveAttribute(android.R.attr.colorBackground, tv, true) && tv.type >= TypedValue.TYPE_FIRST_COLOR_INT;
        return Stream.of(view.getBackground(), decor).filter(ColorDrawable.class::isInstance).map(d -> ((ColorDrawable) d).getColor())
                .filter(c -> (c >>> 24) > 0).findFirst().map(TranslationChatBar::isDarkColor).orElse(themed && isDarkColor(tv.data));
    }

    static boolean isDarkColor(int argb) {
        return 0.2126 * ((argb >> 16) & 0xFF) + 0.7152 * ((argb >> 8) & 0xFF) + 0.0722 * (argb & 0xFF) < 128;
    }

    static String pairLabel(String source, String target) {
        String to = TranslationModes.labelForCode(target) + " ▾";
        return Objects.requireNonNullElse(source, "").isEmpty() ? "→ " + to : TranslationModes.labelForCode(source) + " → " + to;
    }

    static String pillLabel(Context res, State state, TranslationEngine.Outcome out) {
        return state == State.DEGRADED ? res.getString(R.string.zp_tr_google) : res.getString(TranslationApiDialog.failureLabel(out.failureKind));
    }

    static String detailText(Context res, State state, TranslationEngine.Outcome out) {
        String base = state == State.DEGRADED ? res.getString(R.string.zp_tr_fallback_detail, res.getString(TranslationApiDialog.failureLabel(out.fallbackKind))) : res.getString(TranslationApiDialog.failureLabel(out.failureKind));
        String raw = state == State.DEGRADED ? out.fallbackError : out.error;
        return raw.isEmpty() ? base : base + " · " + raw;
    }

    static int fallbackDialogTheme(boolean dark) { return dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert; }
    static int fallbackMenuTheme(boolean dark) { return dark ? android.R.style.Theme_DeviceDefault : android.R.style.Theme_DeviceDefault_Light; }
    static void showIf(View v, boolean show) { v.setVisibility(show ? View.VISIBLE : View.GONE); }
    static String nonEmpty(String s, String fallback) { return Optional.ofNullable(s).filter(v -> !v.isEmpty()).orElse(fallback); }

    static GradientDrawable rounded(int color, float radius) {
        GradientDrawable bg = new GradientDrawable(); bg.setColor(color); bg.setCornerRadius(radius); return bg;
    }

    static TextView text(Context ctx, int sp, boolean bold) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL); t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return t;
    }

    static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
