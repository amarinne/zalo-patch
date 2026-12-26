package com.ez.zalopatch;

import android.content.Context;
import java.util.*;
import java.util.function.Consumer;

/** Multi-select searchable picker for languages the user reads without automatic prompts. */
public final class TranslationReadLangsDialog {
    private TranslationReadLangsDialog() {}

    public static void show(Context ctx, String title, String currentCsv, Consumer<String> onSave) {
        Set<String> selected = new LinkedHashSet<>(TranslationModes.parseReadLangs(currentCsv));
        List<String> bases = new ArrayList<>(), labels = new ArrayList<>();
        for (TranslationModes.Language lang : TranslationModes.LANGUAGES) {
            String base = TranslationModes.baseLang(lang.code());
            if (!bases.contains(base)) { bases.add(base); labels.add(TranslationModes.labelForCode(base)); }
        }
        TranslationLanguagePicker.showMulti(
                ctx, title, TranslationLanguagePicker.optionsForCodes(bases, labels), selected,
                next -> onSave.accept(String.join(",", next)),
                () -> onSave.accept(""));
    }
}
