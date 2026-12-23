package com.ez.zalopatch;

import android.content.Context;
import android.os.Bundle;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

public final class SelfCheckActivity {
    private SelfCheckActivity() {
    }

    /** Runtime environment in the same words as the Module updates page. */
    static String runtimeEnvironmentLabel(Context context, Context target) {
        if (!RuntimeEnvironment.current(target).reported) {
            return context.getString(R.string.zp_runtime_environment_pending);
        }
        return ModuleUpdateUiCopy.modeLabel(context.getResources(),
                ModuleUpdateStore.resolveCompanionMode(target,
                        FrameworkConfig.serviceFrameworkName(context)));
    }

    public static final class SelfCheckFragment extends ZpPreferenceFragment {
        private ZpRowPreference metrics;
        private ZpRowPreference runtimeEnvironment;
        private PreferenceCategory failedCategory;
        private PreferenceCategory staleCategory;
        private PreferenceCategory activeCategory;

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            buildScreen();
        }

        @Override
        public void onResume() {
            super.onResume();
            refresh();
        }

        private void buildScreen() {
            Context context = requireContext();
            Context target = targetContext();
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);

            SymbolProfile schema = SymbolSchema.active(target);
            screen.addPreference(PreferenceUi.info(context,
                    getString(R.string.zp_about_version, BuildConfig.VERSION_NAME),
                    getString(R.string.zp_about_meta, BuildConfig.VERSION_CODE,
                            schema.schemaVersion, schema.schemaRevision, schema.source)));
            runtimeEnvironment = PreferenceUi.info(context,
                    getString(R.string.zp_runtime_environment_title), null);
            nextCard(screen).add(runtimeEnvironment);
            metrics = PreferenceUi.metrics(context,
                    getString(R.string.zp_self_check_heading), null);
            nextCard(screen).add(metrics);

            failedCategory = PreferenceUi.category(screen, "");
            staleCategory = PreferenceUi.category(screen, "");
            activeCategory = PreferenceUi.category(screen, "");

            setPreferenceScreen(screen);
            refresh();
        }

        private void refresh() {
            if (metrics == null) {
                return;
            }
            Context target = targetContext();
            runtimeEnvironment.value(runtimeEnvironmentLabel(requireContext(), target));
            runtimeEnvironment.refreshStyle();
            List<SelfCheckData.Row> rows = SelfCheckData.load(target);
            SelfCheckData.Counts counts = SelfCheckData.counts(rows);
            long latest = SelfCheckData.latestUpdatedAt(rows);
            String runtime = rows.isEmpty()
                    ? getString(R.string.zp_self_check_empty_summary)
                    : latest > 0L
                    ? headline(counts) + " · " + getString(
                            R.string.zp_updated_relative, SelfCheckData.formatRelativeTime(requireContext(), latest))
                    : headline(counts);
            metrics.setSummary(runtime);
            metrics.chips(rows.isEmpty() ? new ZpRowStyle.Chip[0] : countChips(counts));
            metrics.refreshStyle();
            refreshAttentionCategory(failedCategory, rows, "failed");
            refreshAttentionCategory(staleCategory, rows, "stale");
            refreshActiveCategory(activeCategory, rows);
        }

        private String headline(SelfCheckData.Counts counts) {
            int attention = counts.failed + counts.stale;
            if (attention == 0) {
                return getString(R.string.zp_self_check_no_attention);
            }
            return getResources().getQuantityString(
                    R.plurals.zp_self_check_attention, attention, attention);
        }

        private ZpRowStyle.Chip[] countChips(SelfCheckData.Counts counts) {
            List<ZpRowStyle.Chip> chips = new ArrayList<>();
            if (counts.failed > 0) {
                chips.add(new ZpRowStyle.Chip(getString(R.string.zp_status_failed, counts.failed),
                        R.color.zp_status_error));
            }
            if (counts.stale > 0) {
                chips.add(new ZpRowStyle.Chip(getString(R.string.zp_status_stale, counts.stale),
                        R.color.zp_status_warn));
            }
            chips.add(new ZpRowStyle.Chip(getString(R.string.zp_status_active, counts.active),
                    R.color.zp_status_active));
            chips.add(new ZpRowStyle.Chip(
                    getString(R.string.zp_status_installed, counts.installedNoHits),
                    R.color.zp_status_neutral));
            chips.add(new ZpRowStyle.Chip(getString(R.string.zp_status_disabled, counts.disabled),
                    R.color.zp_status_neutral));
            chips.add(new ZpRowStyle.Chip(getString(R.string.zp_status_total, counts.total()),
                    R.color.zp_status_neutral));
            return chips.toArray(new ZpRowStyle.Chip[0]);
        }

        private void refreshAttentionCategory(
                PreferenceCategory category, List<SelfCheckData.Row> rows, String status) {
            List<SelfCheckData.Row> statusRows = SelfCheckData.rowsForStatus(rows, status);
            category.removeAll();
            category.setVisible(!statusRows.isEmpty());
            category.setTitle(getString(R.string.zp_self_check_status_count,
                    SelfCheckData.statusTitle(requireContext(), status), statusRows.size()));
            ZpSection section = ZpSection.in(category);
            int color = "failed".equals(status) ? R.color.zp_status_error : R.color.zp_status_warn;
            for (SelfCheckData.Row row : statusRows) {
                ZpRowPreference preference = PreferenceUi.action(requireContext(), row.feature,
                        row.listSummary(requireContext()));
                preference.dot(color);
                preference.setOnPreferenceClickListener(clicked -> {
                    showDetails(row);
                    return true;
                });
                section.add(preference);
            }
        }

        private void refreshActiveCategory(
                PreferenceCategory category, List<SelfCheckData.Row> rows) {
            List<SelfCheckData.Row> activeRows = SelfCheckData.rowsForStatus(rows, "active");
            activeRows.sort((a, b) -> {
                int byHits = Integer.compare(b.hitCount, a.hitCount);
                return byHits != 0 ? byHits : Long.compare(b.updatedAt, a.updatedAt);
            });
            category.removeAll();
            category.setVisible(!activeRows.isEmpty());
            category.setTitle(getString(R.string.zp_self_check_status_count,
                    SelfCheckData.statusTitle(requireContext(), "active"), activeRows.size()));
            ZpSection section = ZpSection.in(category);
            for (SelfCheckData.Row row : activeRows) {
                String rel = row.updatedAt > 0L
                        ? SelfCheckData.formatRelativeTime(requireContext(), row.updatedAt) : null;
                ZpRowPreference preference = PreferenceUi.action(requireContext(), row.feature, rel);
                if (row.hitCount > 0) preference.value(getString(R.string.zp_hits_short, row.hitCount));
                preference.dot(R.color.zp_status_active);
                preference.setOnPreferenceClickListener(clicked -> {
                    showDetails(row);
                    return true;
                });
                section.add(preference);
            }
        }

        private void showDetails(SelfCheckData.Row row) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(row.feature)
                    .setMessage(row.debugDetails(requireContext()))
                    .setPositiveButton(R.string.zp_close, null)
                    .show();
        }
    }
}
