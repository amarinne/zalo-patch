package com.ez.zalopatch;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceFragmentCompat;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Shared settings list behavior. Rows draw their own connected-group dividers, so the framework
 * list divider is removed here.
 */
public abstract class ZpPreferenceFragment extends PreferenceFragmentCompat {
    static final String ARG_FOCUS_KEY = "focus_key";

    final SettingsHost settingsHost() {
        return (SettingsHost) requireActivity();
    }

    final Context targetContext() {
        return settingsHost().settingsContext();
    }

    @Override
    public void onDisplayPreferenceDialog(@NonNull Preference preference) {
        if (!(preference instanceof ZpListPreference)) {
            super.onDisplayPreferenceDialog(preference);
            return;
        }
        ZpListPreference list = (ZpListPreference) preference;
        CharSequence[] entries = list.getEntries();
        CharSequence[] values = list.getEntryValues();
        if (entries == null || values == null) {
            super.onDisplayPreferenceDialog(preference);
            return;
        }
        CharSequence title = list.getDialogTitle() == null
                ? list.getTitle() : list.getDialogTitle();
        if (Tweaks.KEY_TRANSLATE_TARGET_LANG.equals(list.getKey())
                || Tweaks.KEY_TRANSLATE_OUTGOING_LANG.equals(list.getKey())) {
            TranslationLanguagePicker.showSingle(requireContext(), String.valueOf(title),
                    TranslationLanguagePicker.optionsForChoicePref(
                            String.valueOf(entries[0]), java.util.Locale.getDefault()),
                    list.getValue(), newValue -> {
                        Preference.OnPreferenceChangeListener listener =
                                list.getOnPreferenceChangeListener();
                        if (listener == null || listener.onPreferenceChange(list, newValue)) {
                            list.setValue(newValue);
                        }
                    });
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setSingleChoiceItems(entries, list.findIndexOfValue(list.getValue()),
                        (dialog, which) -> {
                            String newValue = values[which].toString();
                            Preference.OnPreferenceChangeListener listener =
                                    list.getOnPreferenceChangeListener();
                            if (listener == null
                                    || listener.onPreferenceChange(list, newValue)) {
                                list.setValue(newValue);
                            }
                            dialog.dismiss();
                        })
                .setNegativeButton(R.string.zp_cancel, null)
                .show();
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // A page transition must move the page, not each row. Slide is a Visibility transition and
        // descends into a ViewGroup's children unless the root is marked a transition group, which
        // is what made rows animate individually instead of the page sliding as one surface.
        if (view instanceof ViewGroup) {
            ((ViewGroup) view).setTransitionGroup(true);
        }
        setDivider(null);
        setDividerHeight(0);
        RecyclerView list = getListView();
        if (list == null) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        list.setClipToPadding(false);
        list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        int horizontal = getResources().getDimensionPixelSize(R.dimen.zp_page_padding);
        list.setPadding(horizontal, Math.round(8 * density), horizontal, Math.round(16 * density));
        if (requireActivity() instanceof ZpSettingsActivity) {
            ((ZpSettingsActivity) requireActivity()).reserveApplyBarSpace(list);
        }
        list.setItemAnimator(new DefaultItemAnimator());

        Bundle arguments = getArguments();
        String focusKey = arguments == null ? null : arguments.getString(ARG_FOCUS_KEY);
        if (focusKey != null && !focusKey.isEmpty()) {
            // Search results consume the focus once. Returning to the page later must not keep
            // snapping the list back to the row the user originally arrived from.
            arguments.remove(ARG_FOCUS_KEY);
            list.post(() -> {
                if (!isAdded()) return;
                Preference target = findPreference(focusKey);
                if (target != null && target.isVisible()) {
                    scrollToPreference(focusKey);
                } else {
                    Tweaks.SettingDef def = Tweaks.find(focusKey);
                    if (def != null && def.dependsOn() != null) scrollToPreference(def.dependsOn());
                }
            });
        }
    }

    /**
     * Starts a new connected card in {@code group} after a small gap. Rows inside one card share
     * leading geometry, so rows with and without icons go in separate cards.
     */
    static ZpSection nextCard(PreferenceGroup group) {
        Preference spacer = new Preference(group.getContext());
        spacer.setLayoutResource(R.layout.zp_preference_spacer);
        spacer.setSelectable(false);
        spacer.setPersistent(false);
        spacer.setIconSpaceReserved(false);
        group.addPreference(spacer);
        return ZpSection.in(group);
    }
}
