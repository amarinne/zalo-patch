package com.ez.zalopatch;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Searchable Material 3 language picker supporting fuzzy name and language-code search
 * plus a pinned recents strip. Used by both companion settings and in-Zalo translation UIs.
 */
public final class TranslationLanguagePicker {
    private static final int MAX_RECENTS = 4;
    private static final List<String> RECENT_CODES = Collections.synchronizedList(new ArrayList<>());

    public record Option(String value, String code, String label, String aliases) {}

    private TranslationLanguagePicker() {}

    /** Pure-JVM filter + rank helper (exact code/name -> prefix -> substring -> fuzzy). */
    public static List<Option> filter(List<Option> options, String query) {
        String q = Objects.requireNonNullElse(query, "").trim();
        if (q.isEmpty()) return new ArrayList<>(options);
        List<int[]> scored = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            Option opt = options.get(i);
            int score = SearchMatcher.fuzzyScore(q, opt.code, opt.label, opt.aliases);
            if (score >= 0) scored.add(new int[]{score, i});
        }
        scored.sort(Comparator.comparingInt((int[] a) -> a[0]).thenComparingInt(a -> a[1]));
        List<Option> out = new ArrayList<>(scored.size());
        for (int[] pair : scored) out.add(options.get(pair[1]));
        return out;
    }

    public static List<Option> optionsForCodes(List<String> codes, List<String> labels) {
        List<Option> out = new ArrayList<>(codes.size());
        for (int i = 0; i < codes.size(); i++) {
            String code = codes.get(i);
            String label = i < labels.size() ? labels.get(i) : TranslationModes.labelForCode(code);
            String displayCode = "off".equalsIgnoreCase(code) ? "" : code;
            out.add(new Option(code, displayCode, label, TranslationModes.searchAliasesForCode(displayCode)));
        }
        return out;
    }

    public static List<Option> optionsForChoicePref(String autoLabel, Locale locale) {
        List<Option> out = new ArrayList<>(TranslationModes.LANGUAGES.size() + 1);
        out.add(new Option(String.valueOf(TranslationModes.LANG_AUTO), "", autoLabel, "auto default"));
        for (TranslationModes.Language lang : TranslationModes.LANGUAGES) {
            out.add(new Option(String.valueOf(lang.id()), lang.code(), lang.label(),
                    TranslationModes.searchAliasesForCode(lang.code())));
        }
        return out;
    }

    static void recordRecent(String code) {
        if (code == null || code.isEmpty() || "off".equalsIgnoreCase(code)) return;
        synchronized (RECENT_CODES) {
            RECENT_CODES.removeIf(c -> c.equalsIgnoreCase(code));
            RECENT_CODES.add(0, code);
            while (RECENT_CODES.size() > MAX_RECENTS) RECENT_CODES.remove(RECENT_CODES.size() - 1);
        }
    }

    static List<Option> pinnedRecents(List<Option> options, String currentValue) {
        LinkedHashSet<String> seeds = new LinkedHashSet<>();
        synchronized (RECENT_CODES) { seeds.addAll(RECENT_CODES); }
        String localeCode = TranslationModes.localeToCode(Locale.getDefault());
        seeds.add(localeCode);
        seeds.add("vi");
        seeds.add("en");
        seeds.add("zh-CN");
        List<Option> pinned = new ArrayList<>();
        for (Option opt : options) {
            if (!opt.code.isEmpty() && opt.value.equalsIgnoreCase(currentValue) && pinned.size() < MAX_RECENTS) {
                pinned.add(opt);
            }
        }
        for (String code : seeds) {
            if (pinned.size() >= MAX_RECENTS) break;
            for (Option opt : options) {
                if (!opt.code.isEmpty() && TranslationModes.sameLanguage(opt.code, code) && !pinned.contains(opt)) {
                    pinned.add(opt);
                    break;
                }
            }
        }
        return pinned;
    }

    public static void showSingle(Context ctx, String title, List<Option> options,
                                  String currentValue, Consumer<String> onPick) {
        show(ctx, title, options, false,
                currentValue == null ? Collections.emptySet() : Collections.singleton(currentValue),
                picked -> {
                    if (!picked.isEmpty()) onPick.accept(picked.iterator().next());
                }, null);
    }

    public static void showMulti(Context ctx, String title, List<Option> options,
                                 Set<String> initialSelected, Consumer<Set<String>> onSave,
                                 Runnable onClear) {
        show(ctx, title, options, true, initialSelected, onSave, onClear);
    }

    private static void show(Context ctx, String title, List<Option> allOptions, boolean multi,
                             Set<String> initial, Consumer<Set<String>> onConfirm, Runnable onClear) {
        Set<String> selected = new LinkedHashSet<>(initial);
        List<Option> visible = new ArrayList<>(allOptions);

        int screenHeight = ctx.getResources().getDisplayMetrics().heightPixels;
        boolean compactHeight = screenHeight < dp(ctx, 480);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(ctx, 20), padTop = dp(ctx, compactHeight ? 4 : 8);
        root.setPadding(padH, padTop, padH, 0);

        EditText search = new EditText(ctx);
        search.setHint(R.string.zp_lang_search_hint);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setTextColor(ContextCompat.getColor(ctx, R.color.zp_on_surface));
        search.setHintTextColor(ContextCompat.getColor(ctx, R.color.zp_text_secondary));
        int padV = dp(ctx, compactHeight ? 7 : 10);
        search.setPadding(dp(ctx, 12), padV, dp(ctx, 12), padV);
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(ContextCompat.getColor(ctx, R.color.zp_page_background));
        searchBg.setCornerRadius(dp(ctx, 12));
        searchBg.setStroke(Math.max(1, dp(ctx, 1)), ContextCompat.getColor(ctx, R.color.zp_row_divider));
        search.setBackground(searchBg);
        root.addView(search, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        String currentSingle = !multi && !selected.isEmpty() ? selected.iterator().next() : "";
        List<Option> pinned = pinnedRecents(allOptions, currentSingle);
        ZpFlowLayout chipRow = new ZpFlowLayout(ctx);
        LinearLayout.LayoutParams chipRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipRowLp.topMargin = dp(ctx, 8);
        root.addView(chipRow, chipRowLp);

        TextView emptyView = new TextView(ctx);
        emptyView.setText(R.string.zp_lang_no_results);
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        emptyView.setTextColor(ContextCompat.getColor(ctx, R.color.zp_text_secondary));
        emptyView.setPadding(dp(ctx, 4), dp(ctx, 16), dp(ctx, 4), dp(ctx, 16));
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView);

        ListView list = new ListView(ctx);
        list.setDivider(null);
        list.setDividerHeight(0);
        int listHeight = compactHeight
                ? Math.max(dp(ctx, 144), Math.round(screenHeight * 0.48f))
                : Math.min(dp(ctx, 320), Math.round(screenHeight * 0.42f));
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, listHeight);
        listLp.topMargin = dp(ctx, compactHeight ? 4 : 6);
        root.addView(list, listLp);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setView(root)
                .setNegativeButton(R.string.zp_cancel, null);
        if (compactHeight) {
            builder.setBackgroundInsetTop(dp(ctx, 8)).setBackgroundInsetBottom(dp(ctx, 8));
        }
        if (multi) {
            if (onClear != null) builder.setNeutralButton(R.string.zp_clear, (d, w) -> onClear.run());
            builder.setPositiveButton(android.R.string.ok, (d, w) -> {
                for (Option opt : allOptions) {
                    if (selected.contains(opt.value)) recordRecent(opt.code);
                }
                onConfirm.accept(selected);
            });
        }
        AlertDialog dialog = builder.create();

        ArrayAdapter<Option> adapter = new ArrayAdapter<>(ctx, 0, visible) {
            @NonNull
            @Override
            public View getView(int position, View convertView, @NonNull ViewGroup parent) {
                LinearLayout row = convertView instanceof LinearLayout l ? l : buildOptionRow(ctx, multi);
                Option opt = getItem(position);
                if (opt == null) return row;
                boolean checked = containsIgnoreCase(selected, opt.value);
                View check = row.getChildAt(0);
                if (check instanceof RadioButton rb) rb.setChecked(checked);
                else if (check instanceof CheckBox cb) cb.setChecked(checked);
                ((TextView) row.getChildAt(1)).setText(opt.label);
                TextView codeView = (TextView) row.getChildAt(2);
                codeView.setText(opt.code);
                codeView.setVisibility(opt.code.isEmpty() ? View.GONE : View.VISIBLE);
                return row;
            }
        };
        list.setAdapter(adapter);

        Runnable renderChips = () -> {
            chipRow.removeAllViews();
            chipRow.setVisibility(compactHeight || pinned.isEmpty() ? View.GONE : View.VISIBLE);
            for (Option opt : pinned) {
                boolean active = containsIgnoreCase(selected, opt.value);
                TextView chip = new TextView(ctx);
                chip.setText(opt.label);
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                chip.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
                chip.setTextColor(ContextCompat.getColor(ctx,
                        active ? R.color.zp_primary : R.color.zp_on_surface));
                chip.setPadding(dp(ctx, 10), dp(ctx, 5), dp(ctx, 10), dp(ctx, 5));
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(ctx, 14));
                bg.setColor(ContextCompat.getColor(ctx,
                        active ? R.color.zp_main_switch_surface : R.color.zp_chip_surface));
                chip.setBackground(bg);
                chip.setOnClickListener(v -> {
                    if (multi) {
                        toggleValue(selected, opt.value);
                        adapter.notifyDataSetChanged();
                        chipRow.post(() -> updateChipStyles(ctx, chipRow, pinned, selected));
                    } else {
                        recordRecent(opt.code);
                        dialog.dismiss();
                        onConfirm.accept(Collections.singleton(opt.value));
                    }
                });
                chipRow.addView(chip, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        };
        renderChips.run();

        list.setOnItemClickListener((parent, view, pos, id) -> {
            Option opt = adapter.getItem(pos);
            if (opt == null) return;
            if (multi) {
                toggleValue(selected, opt.value);
                adapter.notifyDataSetChanged();
                updateChipStyles(ctx, chipRow, pinned, selected);
            } else {
                recordRecent(opt.code);
                dialog.dismiss();
                onConfirm.accept(Collections.singleton(opt.value));
            }
        });

        search.addTextChangedListener(TranslationApiDialog.afterChange(() -> {
            String q = String.valueOf(search.getText());
            visible.clear();
            visible.addAll(filter(allOptions, q));
            adapter.notifyDataSetChanged();
            boolean searching = !q.trim().isEmpty();
            chipRow.setVisibility(compactHeight || searching || pinned.isEmpty() ? View.GONE : View.VISIBLE);
            emptyView.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
            list.setVisibility(visible.isEmpty() ? View.GONE : View.VISIBLE);
        }));

        dialog.show();
    }

    private static void updateChipStyles(
            Context ctx, ZpFlowLayout chipRow, List<Option> pinned, Set<String> selected) {
        int count = Math.min(chipRow.getChildCount(), pinned.size());
        for (int i = 0; i < count; i++) {
            if (!(chipRow.getChildAt(i) instanceof TextView chip)) continue;
            boolean active = containsIgnoreCase(selected, pinned.get(i).value);
            chip.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            chip.setTextColor(ContextCompat.getColor(ctx,
                    active ? R.color.zp_primary : R.color.zp_on_surface));
            if (chip.getBackground() instanceof GradientDrawable bg) {
                bg.setColor(ContextCompat.getColor(ctx,
                        active ? R.color.zp_main_switch_surface : R.color.zp_chip_surface));
            }
        }
    }

    private static LinearLayout buildOptionRow(Context ctx, boolean multi) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 2), dp(ctx, 8), dp(ctx, 2), dp(ctx, 8));
        row.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        View indicator = multi ? new CheckBox(ctx) : new RadioButton(ctx);
        indicator.setClickable(false);
        indicator.setFocusable(false);
        row.addView(indicator, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView label = new TextView(ctx);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        label.setTextColor(ContextCompat.getColor(ctx, R.color.zp_on_surface));
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelLp.setMarginStart(dp(ctx, 8));
        row.addView(label, labelLp);
        TextView code = new TextView(ctx);
        code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        code.setTextColor(ContextCompat.getColor(ctx, R.color.zp_text_secondary));
        code.setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2));
        GradientDrawable badge = new GradientDrawable();
        badge.setCornerRadius(dp(ctx, 6));
        badge.setColor(ContextCompat.getColor(ctx, R.color.zp_chip_surface));
        code.setBackground(badge);
        row.addView(code, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private static boolean containsIgnoreCase(Set<String> set, String value) {
        for (String item : set) {
            if (item.equalsIgnoreCase(value)) return true;
        }
        return false;
    }

    private static void toggleValue(Set<String> set, String value) {
        for (java.util.Iterator<String> it = set.iterator(); it.hasNext(); ) {
            if (it.next().equalsIgnoreCase(value)) {
                it.remove();
                return;
            }
        }
        set.add(value);
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
