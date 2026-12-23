package com.ez.zalopatch;

import android.content.Context;
import android.os.Bundle;

import androidx.preference.ListPreference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

public final class NotificationFilterActivity {
    private NotificationFilterActivity() {
    }

    public static final class FilterFragment extends ZpPreferenceFragment {
        private ZpRowPreference suppressed;
        private ZpRowPreference historyPage;
        private ListPreference retentionRow;
        private ListPreference cooldownRow;
        private ZpSection controlSection;
        private ZpSection behaviorSection;
        private final java.util.EnumMap<NotificationRuleStore.Type, ZpRowPreference> listRows =
                new java.util.EnumMap<>(NotificationRuleStore.Type.class);
        private final java.util.Map<String, ZpSwitchPreference> toggles = new java.util.HashMap<>();

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            buildScreen();
        }

        private void buildScreen() {
            Context context = requireContext();
            Context target = targetContext();
            NotificationHistoryStore history = new NotificationHistoryStore(target);
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
            setPreferenceScreen(screen);

            screen.addPreference(PreferenceUi.notice(context,
                    getString(R.string.zp_filter_scope_notice)));

            PreferenceCategory controls = PreferenceUi.category(screen,
                    getString(R.string.zp_filter_controls));
            controlSection = ZpSection.in(controls);
            controlSection.add(toggle(context, target, Tweaks.KEY_HIDE_PROMO_NOTIFICATIONS,
                    getString(R.string.zp_tweak_hide_promo_notifications),
                    getString(R.string.zp_tweak_hide_promo_notifications_summary)));
            controlSection.add(toggle(context, target, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY,
                    getString(R.string.zp_tweak_record_notification_history),
                    getString(R.string.zp_tweak_record_notification_history_summary)));
            retentionRow = retentionPreference(context, target, history);
            controlSection.addDependent(retentionRow, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY);
            historyPage = PreferenceUi.nav(context,
                    getString(R.string.zp_notification_history_title));
            historyPage.setIcon(R.drawable.ic_zp_archive);
            historyPage.setKey("notifications.history_page");
            historyPage.value(getString(R.string.zp_loading));
            historyPage.setOnPreferenceClickListener(preference -> {
                settingsHost().openPage(
                        NotificationHistoryActivity.HistoryFragment.forBucket(null),
                        getString(R.string.zp_notification_history_title));
                return true;
            });
            nextCard(controls).add(historyPage);

            PreferenceCategory behavior = PreferenceUi.category(screen,
                    getString(R.string.zp_group_notification_alerts));
            behaviorSection = ZpSection.in(behavior);
            behaviorSection.add(toggle(context, target, Tweaks.KEY_NOTIFICATION_MARK_READ_ACTION,
                    getString(R.string.zp_tweak_notification_mark_read),
                    getString(R.string.zp_tweak_notification_mark_read_summary)));
            behaviorSection.add(toggle(context, target, Tweaks.KEY_NOTIFICATION_MUTE_GROUP_ALL,
                    getString(R.string.zp_tweak_notification_mute_group_all),
                    getString(R.string.zp_tweak_notification_mute_group_all_summary)));
            behaviorSection.add(toggle(context, target, Tweaks.KEY_NOTIFICATION_COOLDOWN_ENABLED,
                    getString(R.string.zp_tweak_notification_cooldown),
                    getString(R.string.zp_tweak_notification_cooldown_summary)));
            cooldownRow = cooldownPreference(context, target);
            behaviorSection.addDependent(cooldownRow, Tweaks.KEY_NOTIFICATION_COOLDOWN_ENABLED);
            behaviorSection.add(toggle(context, target,
                    Tweaks.KEY_NOTIFICATION_ENABLE_STRANGER_ALERTS,
                    getString(R.string.zp_tweak_notification_enable_stranger_alerts),
                    getString(R.string.zp_tweak_notification_enable_stranger_alerts_summary)));

            PreferenceCategory lists = PreferenceUi.category(screen,
                    getString(R.string.zp_filter_custom_lists));
            ZpSection listSection = ZpSection.in(lists);
            addList(listSection, NotificationRuleStore.Type.KEYWORD_BLOCKLIST);
            addList(listSection, NotificationRuleStore.Type.KEYWORD_EXCEPTIONS);
            addList(listSection, NotificationRuleStore.Type.ACCOUNT_BLOCKLIST);
            addList(listSection, NotificationRuleStore.Type.ACCOUNT_EXCEPTIONS);

            PreferenceCategory builtIn = PreferenceUi.category(screen,
                    getString(R.string.zp_filter_built_in));
            ZpSection builtInSection = ZpSection.in(builtIn);
            builtInSection.add(PreferenceUi.info(context,
                    getString(R.string.zp_filter_built_in_title),
                    getString(R.string.zp_filter_built_in_summary)));

            PreferenceCategory review = PreferenceUi.category(screen,
                    getString(R.string.zp_filter_review));
            ZpSection reviewSection = ZpSection.in(review);
            suppressed = PreferenceUi.nav(context,
                    getString(R.string.zp_filter_suppressed_title));
            suppressed.setIcon(R.drawable.ic_zp_bell_minus);
            suppressed.value(getString(R.string.zp_loading));
            suppressed.setOnPreferenceClickListener(preference -> {
                settingsHost().openPage(
                        NotificationHistoryActivity.HistoryFragment.forBucket(
                                NotificationHistoryStore.Bucket.SUPPRESSED.name()),
                        getString(R.string.zp_notification_history_title));
                return true;
            });
            reviewSection.add(suppressed);

            refreshDependentVisibility();
            refreshSnapshotAsync();
        }

        private void refreshDependentVisibility() {
            Context target = targetContext();
            if (retentionRow != null && controlSection != null) {
                boolean show = TweakStore.isEnabled(target, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY);
                if (retentionRow.isVisible() != show) {
                    retentionRow.setVisible(show);
                    controlSection.refreshShapes();
                }
            }
            if (cooldownRow != null && behaviorSection != null) {
                boolean show = TweakStore.isEnabled(target, Tweaks.KEY_NOTIFICATION_COOLDOWN_ENABLED);
                if (cooldownRow.isVisible() != show) {
                    cooldownRow.setVisible(show);
                    behaviorSection.refreshShapes();
                }
            }
        }

        @Override
        public void onResume() {
            super.onResume();
            if (getPreferenceScreen() == null) {
                return;
            }
            refreshSnapshotAsync();
            Context target = targetContext();
            for (java.util.Map.Entry<String, ZpSwitchPreference> entry : toggles.entrySet()) {
                entry.getValue().chips(notificationTrackingChips(target, entry.getKey()));
                entry.getValue().refreshStyle();
            }
        }

        /**
         * Counts come from SQLite and a rules JSON parse; load them off the main thread in one
         * snapshot (same idiom as NotificationHistoryActivity.refreshAsync) and post the values
         * back to the rows.
         */
        private void refreshSnapshotAsync() {
            if (!isAdded()) {
                return;
            }
            android.content.Context appContext = targetContext().getApplicationContext();
            new Thread(() -> {
                NotificationRuleStore.RuleSet rules = NotificationRuleStore.load(appContext);
                int[] listCounts = new int[NotificationRuleStore.Type.values().length];
                for (NotificationRuleStore.Type type : NotificationRuleStore.Type.values()) {
                    listCounts[type.ordinal()] = rules.list(type).size();
                }
                NotificationHistoryStore history = new NotificationHistoryStore(appContext);
                int totalHistory = history.count();
                int suppressedCount = history.count(NotificationHistoryStore.Bucket.SUPPRESSED);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    if (!isAdded()) {
                        return;
                    }
                    for (NotificationRuleStore.Type type : NotificationRuleStore.Type.values()) {
                        ZpRowPreference row = listRows.get(type);
                        if (row != null) {
                            int count = listCounts[type.ordinal()];
                            row.value(count == 1
                                    ? getString(R.string.zp_filter_item_count_one)
                                    : getString(R.string.zp_filter_item_count, count));
                            row.refreshStyle();
                        }
                    }
                    if (suppressed != null) {
                        suppressed.value(getString(R.string.zp_stored_count, suppressedCount));
                        suppressed.refreshStyle();
                    }
                    if (historyPage != null) {
                        historyPage.value(getString(R.string.zp_stored_count, totalHistory));
                        historyPage.refreshStyle();
                    }
                });
            }, "notification-filter-snapshot").start();
        }

        private ZpSwitchPreference toggle(
                Context context, Context target, String key, String title, String summary) {
            ZpSwitchPreference preference = PreferenceUi.toggle(context, key, title, summary);
            preference.setChecked(TweakStore.isEnabled(target, key));
            preference.chips(notificationTrackingChips(target, key));
            toggles.put(key, preference);
            preference.setOnPreferenceChangeListener((changed, newValue) -> {
                boolean saved = SettingsStore.confirmSaved(target,
                        TweakStore.setEnabled(target, key, (Boolean) newValue));
                if (saved) refreshDependentVisibility();
                return saved;
            });
            return preference;
        }

        private ZpRowStyle.Chip[] notificationTrackingChips(Context context, String key) {
            java.util.Map<String, SelfCheckData.Row> rows =
                    SelfCheckData.byFeature(SelfCheckData.load(context));
            String[] features = SectionActivity.RELATED_FEATURES.get(key);
            if (features == null || features.length == 0) {
                return new ZpRowStyle.Chip[0];
            }
            SelfCheckData.Counts counts = new SelfCheckData.Counts();
            for (String feature : features) {
                SelfCheckData.Row row = rows.get(feature);
                if (row == null) {
                    continue;
                }
                if ("failed".equals(row.status)) counts.failed++;
                else if ("stale".equals(row.status)) counts.stale++;
                else if ("active".equals(row.status)) counts.active++;
                else if ("installed_no_hits".equals(row.status)) counts.installedNoHits++;
                else if ("disabled".equals(row.status)) counts.disabled++;
                else counts.other++;
            }
            if (counts.total() == 0) {
                return new ZpRowStyle.Chip[0];
            }
            String status = SelfCheckData.representativeStatus(
                    counts.failed, counts.stale, counts.active,
                    counts.installedNoHits, counts.disabled);
            return new ZpRowStyle.Chip[]{new ZpRowStyle.Chip(
                    SelfCheckData.statusTitle(context, status), statusColor(status))};
        }

        private int statusColor(String status) {
            if ("failed".equals(status)) return R.color.zp_status_error;
            if ("stale".equals(status)) return R.color.zp_status_warn;
            if ("active".equals(status)) return R.color.zp_status_active;
            return R.color.zp_status_neutral;
        }

        private ListPreference cooldownPreference(Context context, Context target) {
            ZpListPreference cooldown = new ZpListPreference(context);
            cooldown.setKey(Tweaks.KEY_NOTIFICATION_COOLDOWN_SECONDS);
            cooldown.setTitle(R.string.zp_notification_cooldown_window_title);
            cooldown.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
            cooldown.setEntries(R.array.zp_notification_cooldown_entries);
            cooldown.setEntryValues(R.array.zp_notification_cooldown_values);
            cooldown.setValue(String.valueOf(
                    SettingsStore.getInt(target, Tweaks.KEY_NOTIFICATION_COOLDOWN_SECONDS)));
            cooldown.setOnPreferenceChangeListener((preference, newValue) -> {
                try {
                    int value = Integer.parseInt(String.valueOf(newValue));
                    return SettingsStore.confirmSaved(target, SettingsStore.putInt(
                            target, Tweaks.KEY_NOTIFICATION_COOLDOWN_SECONDS, value));
                } catch (NumberFormatException ignored) {
                    return false;
                }
            });
            return cooldown;
        }

        private ListPreference retentionPreference(
                Context context, Context target, NotificationHistoryStore store) {
            ZpListPreference retention = new ZpListPreference(context);
            retention.setKey(Tweaks.KEY_NOTIFICATION_HISTORY_RETENTION);
            retention.setTitle(R.string.zp_history_retention_title);
            retention.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
            retention.setEntries(R.array.zp_history_retention_entries);
            retention.setEntryValues(R.array.zp_history_retention_values);
            retention.setValue(String.valueOf(store.retentionLimit()));
            retention.setOnPreferenceChangeListener((preference, newValue) -> {
                int value = Integer.parseInt(String.valueOf(newValue));
                if (!SettingsStore.confirmSaved(target, SettingsStore.putInt(target,
                        Tweaks.KEY_NOTIFICATION_HISTORY_RETENTION, value))) return false;
                store.enforceRetention();
                return true;
            });
            return retention;
        }

        private int iconForType(NotificationRuleStore.Type type) {
            switch (type) {
                case KEYWORD_BLOCKLIST:
                case ACCOUNT_BLOCKLIST:
                    // Both blocklists deliberately share the ban glyph.
                    return R.drawable.ic_zp_ban;
                case KEYWORD_EXCEPTIONS:
                    return R.drawable.ic_zp_type;
                case ACCOUNT_EXCEPTIONS:
                    return R.drawable.ic_zp_at_sign;
                default:
                    return 0;
            }
        }

        private void addList(ZpSection section, NotificationRuleStore.Type type) {
            ZpRowPreference preference = PreferenceUi.nav(requireContext(), type.title(requireContext()));
            preference.setIcon(iconForType(type));
            preference.value(getString(R.string.zp_loading));
            preference.setOnPreferenceClickListener(clicked -> {
                settingsHost().openPage(
                        NotificationRuleListActivity.RuleFragment.forType(type),
                        type.title(requireContext()));
                return true;
            });
            listRows.put(type, preference);
            section.add(preference);
        }
    }
}
