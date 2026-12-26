package com.ez.zalopatch.xposed.features;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.ez.zalopatch.R;
import com.ez.zalopatch.TranslationApiDialog;
import com.ez.zalopatch.TranslationChatState;
import com.ez.zalopatch.TranslationEngine;
import com.ez.zalopatch.TranslationModes;
import com.ez.zalopatch.TranslationRequests;

import java.lang.ref.WeakReference;
import java.util.*;
import java.util.stream.*;

import static com.ez.zalopatch.xposed.features.TranslationChatBar.*;

/** Draft translation strip pinned above Zalo's input container; never edits {@code ChatInputBar} views or padding. */
final class TranslationComposeStrip {
    enum Mode { HIDDEN, BUTTON, PREVIEW, LOADING, ERROR, APPLIED }

    /** Chat state the strip reads, implemented by {@link TranslationFeature} without a back-reference. */
    interface Host {
        int outgoingMode();
        String resolveOutgoingTarget(ViewGroup frame);
        String outgoingChoice(ViewGroup frame);
        void setOutgoingChoice(ViewGroup frame, String choice);
        String incomingTarget(ViewGroup frame);
        TranslationChatState.Kind chatKind(ViewGroup frame);
        long frameGeneration(ViewGroup frame);
        long requestOutgoingTranslation(ViewGroup frame, String draft, boolean manual, Object anchor, TranslationRequests.Subscriber subscriber);
    }
    private static final String TAG = "zp_translation_compose_strip";
    private static final long PREVIEW_DEBOUNCE_MS = 600L;

    private final ViewGroup frame;
    private final Context res;
    private final Host host;
    private final Class<?> inputBarClass;
    private final int containerId;
    private final LinearLayout root;
    private final TextView chip, body, action;
    private final ProgressBar spinner;
    private final Runnable debounced = () -> translate(false, false);
    private final TextWatcher watcher = TranslationApiDialog.afterChange(this::onUserEdit);
    private WeakReference<EditText> editRef = new WeakReference<>(null);
    private WeakReference<View> containerRef = new WeakReference<>(null);
    private Mode mode = Mode.HIDDEN;
    private String preview = "", previewFor = "", original = "", applied = "";
    private TranslationEngine.Outcome error;
    private boolean loading, selfEdit;
    private int originalCursor, revision;

    private TranslationComposeStrip(ViewGroup frame, Context res, Host host, Class<?> inputBarClass) {
        this.frame = frame; this.res = res; this.host = host; this.inputBarClass = inputBarClass;
        Context ctx = frame.getContext();
        containerId = ctx.getResources().getIdentifier("chat_input_bar_container", "id", ctx.getPackageName());
        root = new LinearLayout(ctx); root.setTag(TAG); frame.setTag(STRIP_TAG, this); root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(dp(ctx, 12), 0, 0, 0); root.setElevation(dp(ctx, 2)); root.setClickable(true); root.setVisibility(View.GONE);
        chip = text(ctx, 13, true); chip.setPadding(dp(ctx, 10), 0, dp(ctx, 10), 0);
        body = text(ctx, 13, false); body.setPadding(dp(ctx, 8), 0, dp(ctx, 8), 0);
        spinner = new ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall); spinner.setIndeterminate(true);
        action = text(ctx, 13, true); action.setGravity(Gravity.CENTER); action.setMinWidth(dp(ctx, 56)); action.setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0);
        root.addView(chip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 26)));
        root.addView(body, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(spinner, new LinearLayout.LayoutParams(dp(ctx, 16), dp(ctx, 16)));
        root.addView(action, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        chip.setOnClickListener(v -> pickReplyLanguage(false));
        body.setOnClickListener(v -> Optional.of(preview).filter(p -> mode == Mode.PREVIEW).ifPresent(this::apply));
        action.setOnClickListener(v -> onAction());
        frame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 36), Gravity.BOTTOM));
        frame.getViewTreeObserver().addOnGlobalLayoutListener(this::anchor);
    }

    static void attach(ViewGroup frame, Host host, Class<?> inputBarClass) {
        TranslationComposeStrip strip = Optional.ofNullable(of(frame)).orElseGet(() -> Optional.ofNullable(frame)
                .map(f -> ReactionEmojiDialog.themedContext(f.getContext())).map(r -> new TranslationComposeStrip(frame, r, host, inputBarClass)).orElse(null));
        Optional.ofNullable(strip).ifPresent(TranslationComposeStrip::bindEditText);
    }

    static void reset(ViewGroup frame) { Optional.ofNullable(of(frame)).ifPresent(TranslationComposeStrip::clear); }
    static void refresh(ViewGroup frame) { Optional.ofNullable(of(frame)).ifPresent(TranslationComposeStrip::render); }

    private static TranslationComposeStrip of(ViewGroup frame) {
        return frame != null && frame.getTag(STRIP_TAG) instanceof TranslationComposeStrip s && s.root.getParent() == frame ? s : null;
    }

    /** Hidden for empty or native-language drafts, Off modes, and drafts already in the reply language. */
    static boolean shouldShow(int outgoingMode, String perChat, TranslationChatState.Kind kind, String draft, String target) {
        String d = Objects.requireNonNullElse(draft, "").trim(), choice = Objects.requireNonNullElse(perChat, "");
        return outgoingMode != TranslationModes.OUTGOING_OFF && !"off".equalsIgnoreCase(choice) && !d.isEmpty()
                && (kind != TranslationChatState.Kind.READABLE || !choice.isEmpty())
                && !TranslationModes.shouldSkipText(d) && !TranslationModes.clearlyMatchesTarget(d, target);
    }

    static boolean previewEligible(String draft) {
        String d = Objects.requireNonNullElse(draft, "").trim();
        return d.length() >= 6 || d.split("\\s+").length >= 2;
    }

    /** {@code Off}, the suggested reply language, then every language. */
    static List<String> replyChoices(String incomingTarget) {
        return Stream.concat(Stream.of("off", TranslationModes.suggestedEmptyChatOutgoingCode(incomingTarget)),
                TranslationModes.LANGUAGES.stream().map(l -> l.code())).distinct().collect(Collectors.toList());
    }

    private void bindEditText() {
        View container = inputContainer();
        EditText edit = (EditText) Optional.ofNullable(container).map(c -> findDescendant(c, EditText.class)).orElse(null);
        if (edit == null || edit == editRef.get()) return;
        Optional.ofNullable(editRef.get()).ifPresent(old -> old.removeTextChangedListener(watcher));
        editRef = new WeakReference<>(edit);
        edit.addTextChangedListener(watcher);
        render();
    }

    /** Direct frame child holding the input bar, cached until Zalo detaches it. */
    private View inputContainer() {
        View cached = containerRef.get();
        if (cached != null && cached.getParent() == frame) return cached;
        View bar = Optional.ofNullable(frame.<View>findViewById(containerId)).orElseGet(() -> findDescendant(frame, inputBarClass));
        while (bar != null && bar.getParent() != frame && bar.getParent() instanceof View parent) bar = parent;
        containerRef = new WeakReference<>(bar);
        return bar;
    }

    private void anchor() {
        View container = inputContainer();
        int margin = container == null ? 0 : Math.max(0, frame.getHeight() - rectIn(frame, container).top);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) root.getLayoutParams();
        if (container == null || lp.bottomMargin == margin) return;
        lp.bottomMargin = margin; root.setLayoutParams(lp);
    }

    private String draft() { return Optional.ofNullable(editRef.get()).map(e -> String.valueOf(e.getText())).orElse(""); }
    private boolean live() { return host.outgoingMode() == TranslationModes.OUTGOING_NATIVE_PREVIEW; }

    private void onUserEdit() {
        if (selfEdit) return;
        revision++; loading = false; error = null;
        String draft = draft();
        applied = draft.equals(applied) ? applied : "";
        frame.removeCallbacks(debounced);
        if (live() && applied.isEmpty() && previewEligible(draft)) frame.postDelayed(debounced, PREVIEW_DEBOUNCE_MS);
        render();
    }

    private void clear() {
        frame.removeCallbacks(debounced); revision++;
        loading = false; error = null; preview = previewFor = original = applied = "";
        bindEditText(); render();
    }

    void render() {
        String draft = draft(), target = host.resolveOutgoingTarget(frame);
        boolean isApplied = !applied.isEmpty() && draft.equals(applied);
        boolean show = isApplied || shouldShow(host.outgoingMode(), host.outgoingChoice(frame), host.chatKind(frame), draft, target);
        mode = !show ? Mode.HIDDEN : isApplied ? Mode.APPLIED : loading ? Mode.LOADING : error != null ? Mode.ERROR
                : live() && !preview.isEmpty() && previewFor.equals(draft.trim()) ? Mode.PREVIEW : Mode.BUTTON;
        int[] palette = isDarkSurface(frame) ? DARK : LIGHT;
        root.setBackgroundColor(palette[SURFACE]);
        chip.setText("→ " + (target.isEmpty() ? res.getString(R.string.zp_tr_reply_in) : TranslationModes.labelForCode(target)) + " ▾");
        chip.setTextColor(palette[ACCENT]); chip.setBackground(rounded(palette[ACCENT] & 0x1FFFFFFF, dp(frame.getContext(), 13)));
        body.setText(switch (mode) {
            case APPLIED -> original;
            case ERROR -> res.getString(TranslationApiDialog.failureLabel(error.failureKind));
            case PREVIEW -> preview;
            default -> "";
        });
        body.setTextColor(palette[mode == Mode.ERROR ? RED : mode == Mode.APPLIED ? SECONDARY : TEXT]);
        action.setText(res.getString(mode == Mode.APPLIED ? R.string.zp_tr_undo : mode == Mode.ERROR ? R.string.zp_tr_retry : R.string.zp_tr_translate));
        action.setTextColor(palette[ACCENT]); spinner.setIndeterminateTintList(ColorStateList.valueOf(palette[ACCENT]));
        showIf(spinner, mode == Mode.LOADING); showIf(action, mode != Mode.LOADING);
        if (show != (root.getVisibility() == View.VISIBLE)) { showIf(root, show); root.bringToFront(); }
    }

    private void onAction() {
        switch (mode) {
            case APPLIED -> undo();
            case PREVIEW -> apply(preview);
            case ERROR -> translate(true, !live());
            default -> translate(true, true);
        }
    }

    private void translate(boolean manual, boolean applyResult) {
        String draft = draft().trim(), target = host.resolveOutgoingTarget(frame);
        if (target.isEmpty()) {
            if (manual) pickReplyLanguage(applyResult);
            return;
        }
        if (draft.isEmpty() || (!manual && (mode == Mode.HIDDEN || !previewEligible(draft)))) return;
        int rev = revision; long gen = host.frameGeneration(frame);
        error = null;
        long id = host.requestOutgoingTranslation(frame, draft, manual, root, new TranslationRequests.Subscriber() {
            @Override public boolean isAlive() { return rev == revision && gen == host.frameGeneration(frame) && root.isAttachedToWindow(); }
            @Override public void onResult(TranslationRequests.Result result) {
                TranslationEngine.Outcome out = result.outcome();
                loading = false; error = out.ok() ? null : out;
                preview = out.translatedText; previewFor = draft;
                if (out.ok() && applyResult) apply(out.translatedText); else render();
            }
        });
        loading = id >= 0; render();
    }

    private void apply(String text) {
        EditText edit = editRef.get();
        if (edit == null || text.isEmpty()) return;
        original = String.valueOf(edit.getText()); originalCursor = edit.getSelectionEnd();
        setDraft(edit, text, text.length());
        applied = String.valueOf(edit.getText()); preview = "";
        render();
    }

    private void undo() {
        Optional.ofNullable(editRef.get()).ifPresent(edit -> setDraft(edit, original, originalCursor));
        applied = original = ""; revision++;
        render();
    }

    private void setDraft(EditText edit, String text, int cursor) {
        selfEdit = true;
        try { edit.setText(text); edit.setSelection(Math.max(0, Math.min(cursor, edit.length()))); } finally { selfEdit = false; }
    }

    private void pickReplyLanguage(boolean thenTranslate) {
        List<String> codes = replyChoices(host.incomingTarget(frame));
        List<String> labels = codes.stream().map(c -> "off".equals(c) ? res.getString(R.string.zp_tr_off) : TranslationModes.labelForCode(c)).collect(Collectors.toList());
        pick(frame.getContext(), R.string.zp_tr_reply_in, codes, labels, nonEmpty(host.outgoingChoice(frame), host.resolveOutgoingTarget(frame)), code -> {
            host.setOutgoingChoice(frame, code);
            preview = ""; render();
            if (!"off".equals(code) && (thenTranslate || live())) translate(thenTranslate, thenTranslate);
        });
    }

    private static View findDescendant(View root, Class<?> type) {
        if (type.isInstance(root)) return root;
        return root instanceof ViewGroup vg ? IntStream.range(0, vg.getChildCount()).mapToObj(i -> findDescendant(vg.getChildAt(i), type))
                .filter(Objects::nonNull).findFirst().orElse(null) : null;
    }
}
