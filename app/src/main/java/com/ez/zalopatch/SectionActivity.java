package com.ez.zalopatch;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public final class SectionActivity {
    public static final String EXTRA_SECTION = "section";
    public static final String EXTRA_TITLE = "title";
    private SectionActivity() {
    }

    private static final String[] EMPTY_FEATURES = new String[0];
    /** Self-check features behind each setting row, for its tracking chip. */
    static final Map<String, String[]> RELATED_FEATURES = buildRelatedFeatures();

    private static Map<String, String[]> buildRelatedFeatures() {
        Map<String, String[]> m = new HashMap<>();
        put(m, Tweaks.KEY_NATIVE_MINI_CHAT, Tweaks.KEY_NATIVE_MINI_CHAT, Tweaks.KEY_NATIVE_MINI_CHAT + ".window");
        put(m, Tweaks.KEY_FORCE_MESSAGES_AS_HOME, "bottom_tabs.force_home");
        put(m, Tweaks.KEY_DISABLE_UPDATE_POPUPS, Tweaks.KEY_DISABLE_UPDATE_POPUPS);
        put(m, Tweaks.KEY_HIDE_UI_NAGS, Tweaks.KEY_HIDE_UI_NAGS);
        put(m, Tweaks.KEY_FILTER_POPOVER_CATEGORIES, "inbox.filter_bar", "inbox.filter");
        put(m, Tweaks.KEY_HIDE_REACTION_ROW, "messages.reaction_row");
        put(m, Tweaks.KEY_CUSTOM_REACTION, "messages.custom_reaction", "messages.custom_reaction.button");
        put(m, Tweaks.KEY_OPEN_LINKS_EXTERNALLY, Tweaks.KEY_OPEN_LINKS_EXTERNALLY);
        put(m, Tweaks.KEY_ASK_LINK_HANDLER, Tweaks.KEY_OPEN_LINKS_EXTERNALLY);
        put(m, Tweaks.KEY_BLOCK_SEEN_STATUS, Tweaks.KEY_BLOCK_SEEN_STATUS);
        put(m, Tweaks.KEY_BLOCK_DELIVERY_STATUS, Tweaks.KEY_BLOCK_DELIVERY_STATUS);
        put(m, Tweaks.KEY_MANUAL_MARK_READ_BUTTON, Tweaks.KEY_MANUAL_MARK_READ_BUTTON);
        put(m, Tweaks.KEY_BLOCK_TYPING_STATUS, Tweaks.KEY_BLOCK_TYPING_STATUS);
        put(m, Tweaks.KEY_VIEW_ONLINE_PRIVATELY, Tweaks.KEY_VIEW_ONLINE_PRIVATELY);
        put(m, Tweaks.KEY_VIEW_STORIES_ANONYMOUSLY, "messages.view_stories_anonymously.seen", "messages.view_stories_anonymously.suggested");
        put(m, Tweaks.KEY_PREFER_ORIGINAL_PHOTO, Tweaks.KEY_PREFER_ORIGINAL_PHOTO, Tweaks.KEY_PREFER_ORIGINAL_PHOTO + ".picker", Tweaks.KEY_PREFER_ORIGINAL_PHOTO + ".share");
        put(m, Tweaks.KEY_ENABLE_SAVE_MEDIA, Tweaks.KEY_ENABLE_SAVE_MEDIA + ".viewer", Tweaks.KEY_ENABLE_SAVE_MEDIA + ".menu", Tweaks.KEY_ENABLE_SAVE_MEDIA + ".story");
        put(m, Tweaks.KEY_HQ_VOICE_NOTES, Tweaks.KEY_HQ_VOICE_NOTES);
        put(m, Tweaks.KEY_KEEP_EXPIRED_MEDIA, Tweaks.KEY_KEEP_EXPIRED_MEDIA);
        put(m, Tweaks.KEY_AUTO_TRANSLATE, Tweaks.KEY_AUTO_TRANSLATE);
        put(m, Tweaks.KEY_CALL_RECORDING_PROBE, "calls.recording_probe.lifecycle", "calls.recording_probe.stream_registration", "calls.recording_probe.audio");
        put(m, Tweaks.KEY_AUTO_RECORD_CALLS, "calls.auto_record.hooks", "calls.auto_record.native", "calls.auto_record.transfer", "calls.auto_record.storage", "calls.auto_record.video_state", "calls.auto_record.metadata");
        put(m, Tweaks.KEY_CALL_RECORDING_NOTIFICATIONS, "calls.auto_record.notifications");
        put(m, Tweaks.KEY_BACKUP_FREQUENT_PUSH, "backup.scheduled");
        put(m, Tweaks.KEY_BACKUP_UNLIMITED_MEDIA_AGE, Tweaks.KEY_BACKUP_UNLIMITED_MEDIA_AGE);
        put(m, Tweaks.KEY_DISABLE_DOH, Tweaks.KEY_DISABLE_DOH);
        put(m, Tweaks.KEY_HIDE_MEDIA_BOX, "inbox.media_box");
        put(m, Tweaks.KEY_HIDE_BUSINESS_BOX, "inbox.business_box");
        put(m, Tweaks.KEY_HIDE_ZSTYLE_OA, "inbox.zstyle_oa");
        put(m, Tweaks.KEY_HIDE_OA_CHATS, "inbox.oa_chats");
        put(m, Tweaks.KEY_HIDE_ZCLOUD_BANNER, Tweaks.KEY_HIDE_ZCLOUD_BANNER);
        put(m, Tweaks.KEY_KEEP_RECALLED_TEXT, Tweaks.KEY_KEEP_RECALLED_TEXT, Tweaks.KEY_KEEP_RECALLED_TEXT + ".marker");
        put(m, Tweaks.KEY_KEEP_RECALLED_GROUPS, Tweaks.KEY_KEEP_RECALLED_TEXT);
        put(m, Tweaks.KEY_KEEP_RECALLED_MEDIA, Tweaks.KEY_KEEP_RECALLED_TEXT);
        put(m, Tweaks.KEY_PASSCODE_GRACE, Tweaks.KEY_PASSCODE_GRACE);
        put(m, Tweaks.KEY_HIDE_QR_WALLET, "me_cleanup.qr_wallet");
        put(m, Tweaks.KEY_HIDE_ZCLOUD, "me_cleanup.zcloud");
        put(m, Tweaks.KEY_HIDE_ZSTYLE, "me_cleanup.zstyle");
        put(m, Tweaks.KEY_HIDE_ZBUSINESS, "me_cleanup.zbusiness");
        put(m, Tweaks.KEY_HIDE_PROMO_NOTIFICATIONS, "notifications.promo", "notifications.listener");
        put(m, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY, "notifications.history");
        put(m, Tweaks.KEY_NOTIFICATION_MARK_READ_ACTION, "notifications.mark_read_action");
        put(m, Tweaks.KEY_NOTIFICATION_MUTE_GROUP_ALL, "notifications.mute_group_all");
        put(m, Tweaks.KEY_NOTIFICATION_COOLDOWN_ENABLED, "notifications.cooldown");
        put(m, Tweaks.KEY_NOTIFICATION_ENABLE_STRANGER_ALERTS, "notifications.enable_stranger_alerts");
        put(m, Tweaks.KEY_HIDE_MESSAGE_ADS, "zinstant.message_ad");
        put(m, Tweaks.KEY_HIDE_STORY_ADS, Tweaks.KEY_HIDE_STORY_ADS);
        put(m, Tweaks.KEY_HIDE_FEED_ADS, "zinstant.feed_ad");
        put(m, Tweaks.KEY_DISABLE_SPONSORED_PLACEMENTS, "ads.sponsored_placements");
        put(m, Tweaks.KEY_HIDE_VIDEO_ADS, "video_ads.outstream", "video_ads.template", "video_ads.native", "video_ads.photo_item", "video_ads.video_item");
        put(m, Tweaks.KEY_HIDE_PROMO_SERVICES, "zinstant.network", "zinstant.script");
        put(m, Tweaks.KEY_DISABLE_ADTIMA_OFFLINE_TRACKING, "adtima.offline_window", "adtima.tracking_gate");
        put(m, Tweaks.KEY_CONFIRM_BEFORE_CALL, Tweaks.KEY_CONFIRM_BEFORE_CALL);
        put(m, Tweaks.KEY_BYPASS_CONVERSATION_PROTECTION, Tweaks.KEY_BYPASS_CONVERSATION_PROTECTION);
        put(m, Tweaks.KEY_UNLIMITED_QUICK_MESSAGES, Tweaks.KEY_UNLIMITED_QUICK_MESSAGES);
        put(m, Tweaks.KEY_HIGHER_SELECT_LIMITS, Tweaks.KEY_HIGHER_SELECT_LIMITS);
        return m;
    }

    private static void put(Map<String, String[]> map, String key, String... features) {
        map.put(key, features);
    }

    public static final class SettingsFragment extends ZpPreferenceFragment {
        private static final String ARG_SECTION = "section";
        private static final String MASTER_TELEMETRY = "internal.telemetry_master";
        static final String DEVELOPER_REPORT = "internal.developer_report";
        static final String DEVELOPER_RUNTIME_ENVIRONMENT =
                "internal.developer_runtime_environment";
        private Map<String, SelfCheckData.Row> selfCheckRows = new HashMap<>();
        private final Map<String, ZpSwitchPreference> switches = new HashMap<>();
        private final Map<ZpRowPreference, String[]> pageStatuses = new HashMap<>();
        private final Map<Preference, String> dependentRows = new java.util.LinkedHashMap<>();
        private final java.util.List<ZpSection> trackedSections = new ArrayList<>();
        private ZpRowPreference developerRuntimeStatus;
        private ZpRowPreference developerRootAccess;
        private ZpRowPreference developerRuntimeEnvironment;
        private ZpRowPreference recordingsRow;
        private ZpRowPreference translateApiRow;
        private ZpListPreference translateOutgoingLang;
        private ZpMainSwitchPreference telemetryMaster;
        private boolean recordingCountLoading;
        private long recordingPermissionGeneration = -1L;
        private String recordingPermissionPackage;
        private final ActivityResultLauncher<String> recordingNotificationPermissionLauncher =
                registerForActivityResult(
                        new ActivityResultContracts.RequestPermission(), this::recordingPermissionResult);

        void recordingPermissionResult(boolean granted) {
            long requestedGeneration = recordingPermissionGeneration;
            String requestedPackage = recordingPermissionPackage;
            recordingPermissionGeneration = -1L;
            recordingPermissionPackage = null;
            if (!granted || requestedGeneration < 0L || !isAdded()) return;
            // Restoration may revoke the old selection before its permission result arrives.
            if (!settingsHost().selectedPackageName().equals(requestedPackage)) return;
            Context target = settingsHost().targetContext(requestedPackage);
            if (target == null || SettingsChanges.generation(target) != requestedGeneration) return;
            boolean saved = SettingsStore.confirmSaved(target, TweakStore.setEnabled(target,
                    Tweaks.KEY_CALL_RECORDING_NOTIFICATIONS, true));
            if (!saved) return;
            ZpSwitchPreference preference = switches.get(Tweaks.KEY_CALL_RECORDING_NOTIFICATIONS);
            if (preference != null) preference.setChecked(true);
        }

        static SettingsFragment forSection(String section) {
            SettingsFragment fragment = new SettingsFragment();
            Bundle args = new Bundle();
            args.putString(ARG_SECTION, section);
            fragment.setArguments(args);
            return fragment;
        }

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            if (savedInstanceState != null) {
                recordingPermissionGeneration = savedInstanceState.getLong(
                        "recording_permission_generation", -1L);
                recordingPermissionPackage = savedInstanceState.getString("recording_permission_package");
            }
            buildScreen();
        }

        @Override public void onSaveInstanceState(Bundle outState) {
            super.onSaveInstanceState(outState);
            outState.putLong("recording_permission_generation", recordingPermissionGeneration);
            outState.putString("recording_permission_package", recordingPermissionPackage);
        }

        @Override
        public void onResume() {
            super.onResume();
            Context target = targetContext();
            selfCheckRows = SelfCheckData.byFeature(SelfCheckData.load(target));
            // One computed pass over every row: only rows whose chips actually changed get a
            // notifyChanged(), since each call is an O(n) adapter scan plus its own
            // item-change notification.
            ArrayList<ZpSwitchPreference> dirtySwitches = new ArrayList<>();
            ArrayList<ZpRowPreference> dirtyStatuses = new ArrayList<>();
            for (Map.Entry<String, ZpSwitchPreference> entry : switches.entrySet()) {
                entry.getValue().setChecked(TweakStore.isEnabled(target, entry.getKey()));
                ZpRowStyle.Chip[] chips = trackingChips(entry.getKey());
                if (!entry.getValue().rowStyle().hasChips(chips)) {
                    entry.getValue().chips(chips);
                    dirtySwitches.add(entry.getValue());
                }
            }
            refreshReactionControls();
            refreshTranslationControls();
            refreshDependentVisibility();
            for (Map.Entry<ZpRowPreference, String[]> entry : pageStatuses.entrySet()) {
                ZpRowStyle.Chip[] chips = trackingChipsForFeatures(entry.getValue());
                if (!entry.getKey().rowStyle().hasChips(chips)) {
                    entry.getKey().chips(chips);
                    dirtyStatuses.add(entry.getKey());
                }
            }
            for (ZpSwitchPreference row : dirtySwitches) {
                row.refreshStyle();
            }
            for (ZpRowPreference row : dirtyStatuses) {
                row.refreshStyle();
            }
            if (telemetryMaster != null) {
                telemetryMaster.setChecked(allTelemetryDisabled(target));
            }
            refreshRecordingCount();
            refreshDeveloperRuntimeStatus();
            refreshDeveloperEnvironment();
        }

        private void buildScreen() {
            Context context = requireContext();
            Context target = targetContext();
            switches.clear();
            pageStatuses.clear();
            dependentRows.clear();
            trackedSections.clear();
            developerRuntimeStatus = null;
            developerRootAccess = null;
            developerRuntimeEnvironment = null;
            recordingsRow = null;
            translateApiRow = null;
            translateOutgoingLang = null;
            telemetryMaster = null;
            String section = requireArguments().getString(ARG_SECTION);
            SymbolProfile schema = SymbolSchema.active(target);
            selfCheckRows = SelfCheckData.byFeature(SelfCheckData.load(target));

            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
            setPreferenceScreen(screen);
            for (Tweaks.Group group : Tweaks.Group.in(section)) {
                PreferenceCategory category = PreferenceUi.category(screen, getString(group.titleRes));
                ZpSection zpSection = ZpSection.in(category);
                trackedSections.add(zpSection);
                if (group == Tweaks.Group.ALL_SINKS) zpSection.add(telemetryMasterPreference(context, target));
                if (!group.statusFeatures.isEmpty()) {
                    zpSection.add(pageStatusPreference(context, getString(R.string.zp_runtime_status_title),
                            group.statusFeatures.toArray(new String[0])));
                }
                if (group == Tweaks.Group.DEVELOPER_TOOLS) {
                    addDeveloperTools(zpSection, category, context, target);
                }
                for (Tweaks.SettingDef def : group.defs()) {
                    addRow(zpSection, schema, def);
                }
                if (group == Tweaks.Group.CALL_RECORDING) addRecordingsCard(category, context);
            }
            refreshReactionControls();
            refreshTranslationControls();
            refreshDependentVisibility();
        }

        private void refreshDependentVisibility() {
            Context target = targetContext();
            boolean translateOn = TweakStore.isEnabled(target, Tweaks.KEY_AUTO_TRANSLATE);
            int engine = SettingsStore.getInt(target, Tweaks.KEY_TRANSLATE_ENGINE_MODE);
            int outgoing = SettingsStore.getInt(target, Tweaks.KEY_TRANSLATE_OUTGOING_MODE);
            boolean changed = false;
            for (Map.Entry<Preference, String> entry : dependentRows.entrySet()) {
                Preference row = entry.getKey();
                String parent = entry.getValue();
                boolean visible = TweakStore.isEnabled(target, parent);
                if (visible && Tweaks.KEY_AUTO_TRANSLATE.equals(parent)) {
                    visible = Tweaks.isTranslationRowEnabled(row.getKey(), translateOn, engine, outgoing);
                }
                if (row.isVisible() != visible) {
                    row.setVisible(visible);
                    changed = true;
                }
            }
            if (changed) {
                for (ZpSection section : trackedSections) section.refreshShapes();
            }
        }

        private void refreshReactionControls() {
            Context target = targetContext();
            for (String key : new String[]{Tweaks.KEY_HIDE_REACTION_ROW, Tweaks.KEY_CUSTOM_REACTION}) {
                ZpSwitchPreference preference = switches.get(key);
                if (preference == null) continue;
                preference.setChecked(TweakStore.isEnabled(target, key));
                preference.setEnabled(Tweaks.isRowEnabled(key, k -> TweakStore.isEnabled(target, k)));
            }
        }

        private void refreshTranslationControls() {
            Context target = targetContext();
            if (translateApiRow != null) {
                int engine = SettingsStore.getInt(target, Tweaks.KEY_TRANSLATE_ENGINE_MODE);
                translateApiRow.setSummary(TranslationApiDialog.summary(target, requireContext()));
                translateApiRow.setEnabled(Tweaks.isTranslationRowEnabled(
                        Tweaks.ROW_TRANSLATE_API, true, engine, TranslationModes.OUTGOING_OFF));
            }
            if (translateOutgoingLang != null) {
                int outgoing = SettingsStore.getInt(target, Tweaks.KEY_TRANSLATE_OUTGOING_MODE);
                translateOutgoingLang.setEnabled(Tweaks.isTranslationRowEnabled(
                        Tweaks.KEY_TRANSLATE_OUTGOING_LANG, true,
                        TranslationModes.ENGINE_GOOGLE_FREE, outgoing));
                CharSequence[] entries = getResources().getTextArray(R.array.zp_translate_outgoing_lang_entries);
                entries[0] = TranslationModes.autoReplyLabel(getString(R.string.zp_translate_reply_auto),
                        SettingsStore.getInt(target, Tweaks.KEY_TRANSLATE_TARGET_LANG), java.util.Locale.getDefault());
                translateOutgoingLang.setEntries(entries);
                translateOutgoingLang.setSummaryProvider(androidx.preference.ListPreference.SimpleSummaryProvider.getInstance());
            }
        }

        private void addDeveloperTools(
                ZpSection section, PreferenceCategory category, Context context, Context target) {
            ZpRowPreference hosts = PreferenceUi.action(context,
                    getString(R.string.zp_host_packages_title), HostPackagesDialog.summary(context));
            hosts.setKey("internal.host_packages");
            hosts.setOnPreferenceClickListener(preference -> {
                HostPackagesDialog.show(context, hosts, settingsHost()::onRegistrationChanged);
                return true;
            });
            section.add(hosts);

            ZpSwitchPreference displayHookDetail = PreferenceUi.toggle(context,
                    UiSettings.KEY_DISPLAY_MODE,
                    getString(R.string.zp_display_hook_detail_title), null);
            displayHookDetail.setChecked(UiSettings.isDetailed(context));
            displayHookDetail.setOnPreferenceChangeListener((preference, value) -> {
                UiSettings.setDisplayMode(context, (Boolean) value
                        ? UiSettings.MODE_DETAILED
                        : UiSettings.MODE_SIMPLIFIED);
                return true;
            });
            section.add(displayHookDetail);

            developerRuntimeEnvironment = PreferenceUi.info(context,
                    getString(R.string.zp_runtime_environment_title), null);
            developerRuntimeEnvironment.setKey(DEVELOPER_RUNTIME_ENVIRONMENT);
            section.add(developerRuntimeEnvironment);

            section = nextCard(category);
            developerRootAccess = PreferenceUi.action(context,
                    getString(R.string.zp_root_access_title), null);
            developerRootAccess.setIcon(R.drawable.ic_zp_key_round);
            developerRootAccess.setKey(SettingsRoutes.INTERNAL_ROOT_ACCESS);
            developerRootAccess.setOnPreferenceClickListener(preference -> {
                settingsHost().recheckRootAccess();
                return true;
            });
            section.add(developerRootAccess);
            refreshDeveloperEnvironment();

            SelfCheckData.Counts counts = SelfCheckData.counts(SelfCheckData.load(target));
            developerRuntimeStatus = PreferenceUi.nav(context,
                    getString(R.string.zp_runtime_status_title), runtimeSummary(counts));
            developerRuntimeStatus.setIcon(R.drawable.ic_zp_heart_pulse);
            developerRuntimeStatus.setKey("internal.developer_runtime_status");
            developerRuntimeStatus.rowStyle().setIconTint(runtimeDotColor(counts));
            developerRuntimeStatus.setOnPreferenceClickListener(preference -> {
                settingsHost().openPage(
                        new SelfCheckActivity.SelfCheckFragment(),
                        getString(R.string.zp_self_check_page_title));
                return true;
            });
            section.add(developerRuntimeStatus);

            ZpRowPreference catalog = PreferenceUi.nav(context,
                    getString(R.string.zp_compatibility_catalog_title),
                    compatibilityCatalogSummary(target));
            catalog.setIcon(R.drawable.ic_zp_map);
            catalog.setKey("internal.developer_compatibility_catalog");
            catalog.setOnPreferenceClickListener(preference -> {
                settingsHost().openPage(
                        new CompatibilityCatalogActivity.CatalogFragment(),
                        getString(R.string.zp_compatibility_catalog_title));
                return true;
            });
            section.add(catalog);

            ZpRowPreference report = PreferenceUi.nav(context,
                    getString(R.string.zp_diagnostic_title),
                    SymbolSchema.active(target).valid
                            ? null
                            : getString(R.string.zp_diagnostic_remap_summary));
            report.setKey(DEVELOPER_REPORT);
            report.setIcon(R.drawable.ic_zp_bug);
            report.setOnPreferenceClickListener(preference -> {
                settingsHost().openPage(
                        new DiagnosticReportActivity.ReportFragment(),
                        getString(R.string.zp_diagnostic_title));
                return true;
            });
            section.add(report);
        }

        private void refreshDeveloperRuntimeStatus() {
            if (developerRuntimeStatus == null || !isAdded()) return;
            SelfCheckData.Counts counts = SelfCheckData.counts(SelfCheckData.load(targetContext()));
            developerRuntimeStatus.setSummary(runtimeSummary(counts));
            developerRuntimeStatus.rowStyle().setIconTint(runtimeDotColor(counts));
            developerRuntimeStatus.refreshStyle();
        }

        void refreshDeveloperEnvironment() {
            if (!isAdded()) return;
            Context context = requireContext();
            Context target = targetContext();
            if (developerRootAccess != null) {
                RootAccess.State state = RootAccess.cached(context);
                int summary = state == RootAccess.State.GRANTED
                        ? R.string.zp_root_access_granted
                        : state == RootAccess.State.DENIED
                        ? R.string.zp_root_access_denied
                        : R.string.zp_root_access_absent;
                developerRootAccess.value(getString(summary));
                developerRootAccess.refreshStyle();
            }
            if (developerRuntimeEnvironment != null) {
                developerRuntimeEnvironment.value(
                        SelfCheckActivity.runtimeEnvironmentLabel(context, target));
                developerRuntimeEnvironment.refreshStyle();
            }
        }

        private String runtimeSummary(SelfCheckData.Counts counts) {
            if (counts.total() == 0) return getString(R.string.zp_runtime_status_empty);
            return getString(R.string.zp_runtime_status_counts,
                    counts.active, counts.failed, counts.stale);
        }

        private int runtimeDotColor(SelfCheckData.Counts counts) {
            String status = SelfCheckData.representativeStatus(
                    counts.failed, counts.stale, counts.active,
                    counts.installedNoHits, counts.disabled);
            if ("failed".equals(status)) return R.color.zp_status_error;
            if ("stale".equals(status)) return R.color.zp_status_warn;
            if ("active".equals(status)) return R.color.zp_status_active;
            return R.color.zp_status_neutral;
        }

        private String compatibilityCatalogSummary(Context context) {
            SymbolProfile active = SymbolSchema.active(context);
            return active.valid
                    ? null
                    : getString(R.string.zp_compatibility_catalog_summary_unmapped,
                    active.installedVersionCode, active.profileCount);
        }

        private void addRow(ZpSection section, SymbolProfile schema, Tweaks.SettingDef def) {
            Context context = requireContext();
            Context target = targetContext();
            Preference row;
            if (def instanceof Tweaks.Toggle toggle) {
                row = toggle.requirement().isMet(RuntimeMode.ConfigOwner.COMPANION, Build.VERSION.SDK_INT)
                        ? implementedPreference(context, target, schema, toggle)
                        : unavailableRequirementPreference(context, toggle);
            } else if (def instanceof Tweaks.StringSetting str) {
                row = stringSettingPreference(context, target, str);
            } else {
                row = intChoicePreference(context, target, (Tweaks.IntChoice) def);
            }
            String dependency = def.dependsOn();
            if (dependency == null || Tweaks.KEY_PASSCODE_GRACE_MS.equals(def.key())) section.add(row);
            else section.addDependent(row, dependency);
            if (dependency != null) dependentRows.put(row, dependency);
            if (Tweaks.KEY_TRANSLATE_OUTGOING_LANG.equals(def.key())
                    && row instanceof ZpListPreference listPref) {
                translateOutgoingLang = listPref;
            }
            if (Tweaks.KEY_TRANSLATE_ENGINE_MODE.equals(def.key())) {
                translateApiRow = PreferenceUi.action(context,
                        getString(R.string.zp_translate_api_title)).chevron(true);
                translateApiRow.setKey(Tweaks.ROW_TRANSLATE_API);
                translateApiRow.setSummary(TranslationApiDialog.summary(target, context));
                translateApiRow.setOnPreferenceClickListener(preference -> {
                    TranslationApiDialog.show(requireActivity(), target, context,
                            this::refreshTranslationControls);
                    return true;
                });
                section.addDependent(translateApiRow, Tweaks.KEY_AUTO_TRANSLATE);
                dependentRows.put(translateApiRow, Tweaks.KEY_AUTO_TRANSLATE);
            }
        }

        /** Own card after the recording toggles, so the parent toggle stays next to its child. */
        private void addRecordingsCard(PreferenceCategory category, Context context) {
            recordingsRow = PreferenceUi.nav(context, getString(R.string.zp_call_recordings_title));
            recordingsRow.setIcon(R.drawable.ic_zp_mic);
            recordingsRow.value(getString(R.string.zp_loading));
            recordingsRow.setOnPreferenceClickListener(preference -> {
                settingsHost().openPage(new CallRecordingsActivity.RecordingsFragment(),
                        getString(R.string.zp_call_recordings_title));
                return true;
            });
            nextCard(category).add(recordingsRow);
            refreshRecordingCount();
        }

        private Preference stringSettingPreference(Context context, Context target, Tweaks.StringSetting str) {
            String key = str.key();
            ZpRowPreference row = PreferenceUi.action(context, getString(str.titleRes())).chevron(true);
            row.setKey(key);
            row.setSummary(TranslationModes.readLangsSummary(
                    SettingsStore.getString(target, key), getString(R.string.zp_translate_read_langs_none)));
            row.setOnPreferenceClickListener(p -> {
                TranslationReadLangsDialog.show(context, getString(str.titleRes()), SettingsStore.getString(target, key), next -> {
                    if (SettingsStore.confirmSaved(target, SettingsStore.putString(target, key, next))) {
                        row.setSummary(TranslationModes.readLangsSummary(
                                SettingsStore.getString(target, key), getString(R.string.zp_translate_read_langs_none)));
                    }
                });
                return true;
            });
            return row;
        }

        private Preference intChoicePreference(Context context, Context target, Tweaks.IntChoice choice) {
            String key = choice.key();
            ZpListPreference preference = new ZpListPreference(context);
            preference.setKey(key);
            preference.setTitle(choice.titleRes());
            if (choice.iconRes() != 0) preference.setIcon(choice.iconRes());
            preference.setEntries(choice.entriesRes());
            preference.setEntryValues(choice.valuesRes());
            preference.setValue(String.valueOf(SettingsStore.getInt(target, key)));
            preference.setSummaryProvider(androidx.preference.ListPreference
                    .SimpleSummaryProvider.getInstance());
            preference.setOnPreferenceChangeListener((changedPreference, newValue) -> {
                try {
                    boolean saved = SettingsStore.confirmSaved(target, SettingsStore.putInt(target, key,
                            Integer.parseInt(String.valueOf(newValue))));
                    if (saved && Tweaks.isLiveTranslationKey(key)) {
                        refreshTranslationControls();
                        refreshDependentVisibility();
                    }
                    return saved;
                } catch (NumberFormatException ignored) {
                    return false;
                }
            });
            return preference;
        }

        private void refreshRecordingCount() {
            if (recordingsRow == null) {
                return;
            }
            if (recordingCountLoading || !isAdded()) {
                return;
            }
            recordingCountLoading = true;
            Context context = targetContext().getApplicationContext();
            new Thread(() -> {
                int count = CallRecordingStore.list(context).size();
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    recordingCountLoading = false;
                    if (!isAdded() || recordingsRow == null) {
                        return;
                    }
                    recordingsRow.value(getString(R.string.zp_stored_count, count));
                    recordingsRow.refreshStyle();
                });
            }, "call-recording-count").start();
        }

        private Preference telemetryMasterPreference(Context context, Context target) {
            telemetryMaster = PreferenceUi.mainSwitch(context, MASTER_TELEMETRY,
                    getString(R.string.zp_telemetry_master_title),
                    null);
            telemetryMaster.setChecked(allTelemetryDisabled(target));
            telemetryMaster.setOnPreferenceChangeListener((changedPreference, newValue) -> {
                boolean disabled = (Boolean) newValue;
                Map<String, Object> updates = new HashMap<>();
                for (String key : Tweaks.TELEMETRY_KEYS) updates.put(key, disabled);
                if (!SettingsStore.confirmSaved(target, SettingsStore.save(target, updates))) return false;
                for (String key : Tweaks.TELEMETRY_KEYS) {
                    ZpSwitchPreference child = switches.get(key);
                    if (child != null) {
                        child.setChecked(disabled);
                    }
                }
                return true;
            });
            return telemetryMaster;
        }

        private ZpRowPreference pageStatusPreference(
                Context context, String title, String... features) {
            ZpRowPreference preference = PreferenceUi.info(context, title, null);
            preference.chips(trackingChipsForFeatures(features));
            pageStatuses.put(preference, features);
            return preference;
        }

        private boolean allTelemetryDisabled(Context context) {
            for (String key : Tweaks.TELEMETRY_KEYS) {
                if (!TweakStore.isEnabled(context, key)) {
                    return false;
                }
            }
            return true;
        }

        private Preference implementedPreference(Context context, Context target,
                                                 SymbolProfile schema, Tweaks.Toggle item) {
            Tweaks.HookPath hookInfo = item.hookPath(schema);
            String behaviorSummary = item.summaryRes() == 0 ? "" : getString(item.summaryRes());
            String hookSummary = hookInfo.driftProne() && !schema.valid
                    ? getString(R.string.zp_hook_path_unavailable)
                    : getString(R.string.zp_hook_path, hookInfo.path());
            CharSequence summary = behaviorSummary;
            if (UiSettings.isDetailed(context)) {
                String detailed = behaviorSummary.isEmpty()
                        ? hookSummary
                        : behaviorSummary + "\n" + hookSummary;
                summary = highlightDriftSymbols(context, detailed, hookInfo, schema.valid);
            }
            ZpSwitchPreference preference = PreferenceUi.toggle(context, item.key(),
                    getString(item.titleRes()),
                    summary);
            preference.setChecked(TweakStore.isEnabled(target, item.key()));
            preference.chips(trackingChips(item.key()));
            switches.put(item.key(), preference);
            Tweaks.SettingDef other = Tweaks.find(item.exclusiveWith());
            if (other != null) {
                CharSequence originalSummary = summary;
                int otherTitle = other.titleRes();
                preference.setSummaryProvider(ignored -> preference.isEnabled() ? originalSummary
                        : android.text.TextUtils.concat(getString(R.string.zp_reaction_setting_blocked,
                                getString(otherTitle)), "\n", originalSummary));
            }
            preference.setOnPreferenceChangeListener((changedPreference, newValue) -> {
                boolean enabled = (Boolean) newValue;
                if (Tweaks.KEY_CALL_RECORDING_NOTIFICATIONS.equals(item.key())
                        && enabled && !notificationPermissionGranted(context)) {
                    recordingPermissionGeneration = SettingsChanges.generation(target);
                    recordingPermissionPackage = HostPackages.target(target);
                    recordingNotificationPermissionLauncher.launch(
                            Manifest.permission.POST_NOTIFICATIONS);
                    return false;
                }
                if (Tweaks.KEY_HIDE_PROMO_SERVICES.equals(item.key()) && enabled) {
                    confirmPromoServices(target, preference);
                    return false;
                }
                if (!SettingsStore.confirmSaved(target,
                        TweakStore.setEnabled(target, item.key(), enabled))) return false;
                if (other != null) refreshReactionControls();
                if (telemetryMaster != null && item.key().startsWith("telemetry.")) {
                    telemetryMaster.setChecked(allTelemetryDisabled(target));
                }
                refreshDependentVisibility();
                return true;
            });
            return preference;
        }

        private void confirmPromoServices(Context target, ZpSwitchPreference preference) {
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.zp_tweak_hide_promo_services)
                    .setMessage(R.string.zp_tweak_hide_promo_services_summary)
                    .setNegativeButton(R.string.zp_cancel, null)
                    .setPositiveButton(R.string.zp_enable, (dialog, which) -> {
                        if (SettingsStore.confirmSaved(target, TweakStore.setEnabled(
                                target, Tweaks.KEY_HIDE_PROMO_SERVICES, true))) {
                            preference.setChecked(true);
                        }
                    })
                    .show();
        }

        private static CharSequence highlightDriftSymbols(
                Context context, String summary, Tweaks.HookPath hookInfo, boolean schemaValid) {
            if (!schemaValid || hookInfo.driftSymbols().isEmpty()) {
                return summary;
            }
            SpannableString styled = new SpannableString(summary);
            int hookStart = summary.indexOf(hookInfo.path());
            if (hookStart < 0) {
                return styled;
            }
            int color = ContextCompat.getColor(context, R.color.zp_status_warn);
            for (String symbol : hookInfo.driftSymbols()) {
                int start = summary.indexOf(symbol, hookStart);
                while (start >= 0) {
                    styled.setSpan(new ForegroundColorSpan(color), start, start + symbol.length(),
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    start = summary.indexOf(symbol, start + symbol.length());
                }
            }
            return styled;
        }

        private static boolean notificationPermissionGranted(Context context) {
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                    || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }

        private Preference unavailableRequirementPreference(Context context, Tweaks.Toggle item) {
            int requirementRes = item.requirement().messageRes;
            String behavior = item.summaryRes() == 0 ? "" : getString(item.summaryRes());
            String summary = behavior.isEmpty()
                    ? getString(requirementRes)
                    : getString(R.string.zp_requirement_with_summary,
                    getString(requirementRes), behavior);
            Preference preference = PreferenceUi.unavailable(context,
                    getString(item.titleRes()), summary);
            preference.setKey(item.key());
            if (item.requirement() == Tweaks.Requirement.SHARED_RECORDINGS) preference.setEnabled(false);
            return preference;
        }

        private ZpRowStyle.Chip[] trackingChips(String key) {
            if (key.startsWith("telemetry.") || Tweaks.KEY_HIDE_DISCOVERY_TAB.equals(key)
                    || Tweaks.KEY_HIDE_TIMELINE_TAB.equals(key) || Tweaks.KEY_KEEP_GROUP_TAB.equals(key)) {
                return new ZpRowStyle.Chip[0];
            }
            return trackingChipsForFeatures(RELATED_FEATURES.getOrDefault(key, EMPTY_FEATURES));
        }

        private ZpRowStyle.Chip[] trackingChipsForFeatures(String[] features) {
            if (features.length == 0) return new ZpRowStyle.Chip[0];
            TrackingCounts counts = trackingCounts(features);
            return counts.total() == 0 ? new ZpRowStyle.Chip[0]
                    : new ZpRowStyle.Chip[]{new ZpRowStyle.Chip(counts.status(requireContext()), counts.statusColorRes())};
        }

        private TrackingCounts trackingCounts(String[] features) {
            TrackingCounts counts = new TrackingCounts();
            for (String feature : features) {
                SelfCheckData.Row row = selfCheckRows.get(feature);
                if (row == null) continue;
                if ("failed".equals(row.status)) counts.failed++;
                else if ("stale".equals(row.status)) counts.stale++;
                else if ("active".equals(row.status)) counts.active++;
                else if ("installed_no_hits".equals(row.status)) counts.installed++;
                else if ("disabled".equals(row.status)) counts.disabled++;
            }
            return counts;
        }

        private static final class TrackingCounts {
            int failed, stale, active, installed, disabled;
            int total() { return failed + stale + active + installed + disabled; }

            String status(Context context) {
                String status = SelfCheckData.representativeStatus(failed, stale, active, installed, disabled);
                return "installed_no_hits".equals(status)
                        ? context.getString(R.string.zp_state_installed)
                        : SelfCheckData.statusTitle(context, status);
            }

            int statusColorRes() {
                String status = SelfCheckData.representativeStatus(failed, stale, active, installed, disabled);
                if ("failed".equals(status)) return R.color.zp_status_error;
                if ("stale".equals(status)) return R.color.zp_status_warn;
                if ("active".equals(status)) return R.color.zp_status_active;
                return R.color.zp_status_neutral;
            }
        }
    }
}
