package com.ez.zalopatch;

import android.content.Context;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.*;
import java.util.function.Consumer;

/** Multi-select picker for languages the user reads without automatic translation prompts. */
public final class TranslationReadLangsDialog {
    private TranslationReadLangsDialog() {}

    public static void show(Context ctx, String title, String currentCsv, Consumer<String> onSave) {
        Set<String> selected = new LinkedHashSet<>(TranslationModes.parseReadLangs(currentCsv));
        List<String> bases = new ArrayList<>(), labels = new ArrayList<>();
        for (TranslationModes.Language lang : TranslationModes.LANGUAGES) {
            String base = TranslationModes.baseLang(lang.code);
            if (!bases.contains(base)) { bases.add(base); labels.add(TranslationModes.labelForCode(base)); }
        }
        boolean[] checked = new boolean[bases.size()];
        for (int i = 0; i < bases.size(); i++) checked[i] = selected.contains(bases.get(i));
        new MaterialAlertDialogBuilder(ctx).setTitle(title)
                .setMultiChoiceItems(labels.toArray(new String[0]), checked, (d, which, isChecked) -> {
                    if (isChecked) selected.add(bases.get(which)); else selected.remove(bases.get(which));
                })
                .setNeutralButton(R.string.zp_clear, (d, w) -> onSave.accept(""))
                .setNegativeButton(R.string.zp_cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> onSave.accept(String.join(",", selected)))
                .show();
    }
}
