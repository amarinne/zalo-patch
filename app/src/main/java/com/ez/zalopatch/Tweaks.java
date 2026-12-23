package com.ez.zalopatch;

import android.os.Build;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public final class Tweaks {
    public static final String PREFS_NAME = "tweaks";
    public static final String KEY_PREFS_SCHEMA_VERSION = "internal.prefs_schema_version";
    public static final int PREFS_SCHEMA_VERSION = 7;

    public static final String KEY_HIDE_DISCOVERY_TAB = "ui.hide_discovery_tab";
    public static final String KEY_HIDE_TIMELINE_TAB = "ui.hide_timeline_tab";
    public static final String KEY_HIDE_QR_WALLET = "me.hide_qr_wallet";
    public static final String KEY_HIDE_ZCLOUD = "me.hide_zcloud";
    public static final String KEY_HIDE_ZSTYLE = "me.hide_zstyle";
    public static final String KEY_HIDE_ZBUSINESS = "me.hide_zbusiness";
    public static final String KEY_DISABLE_EVENT_ANALYTICS = "telemetry.disable_event_analytics";
    public static final String KEY_DISABLE_SCREEN_ANALYTICS = "telemetry.disable_screen_analytics";
    public static final String KEY_DISABLE_SESSION_ANALYTICS = "telemetry.disable_session_analytics";
    public static final String KEY_DISABLE_VIEW_ANALYTICS = "telemetry.disable_view_analytics";
    public static final String KEY_DISABLE_CRASHLYTICS = "telemetry.disable_crashlytics";
    public static final String KEY_DISABLE_AD_ID = "telemetry.disable_ad_id";
    public static final String KEY_DISABLE_MEASUREMENT_BIND = "telemetry.disable_measurement_bind";
    public static final String KEY_HIDE_MEDIA_BOX = "inbox.hide_media_box";
    public static final String KEY_HIDE_BUSINESS_BOX = "inbox.hide_business_box";
    public static final String KEY_HIDE_ZSTYLE_OA = "inbox.hide_zstyle_oa";
    public static final String KEY_HIDE_OA_CHATS = "inbox.hide_oa_chats";
    public static final String KEY_HIDE_ZCLOUD_BANNER = "inbox.hide_zcloud_banner";
    public static final String KEY_FILTER_POPOVER_CATEGORIES = "inbox.filter_popover";
    public static final String KEY_HIDE_REACTION_ROW = "messages.hide_reaction_row";
    public static final String KEY_CUSTOM_REACTION = "messages.custom_reaction";
    public static final String KEY_NATIVE_MINI_CHAT = "messages.native_mini_chat";
    public static final String KEY_OPEN_LINKS_EXTERNALLY = "messages.open_links_externally";
    public static final String KEY_ASK_LINK_HANDLER = "messages.ask_link_handler";
    public static final String KEY_BLOCK_SEEN_STATUS = "messages.block_seen_status";
    public static final String KEY_BLOCK_DELIVERY_STATUS = "messages.block_delivery_status";
    public static final String KEY_MANUAL_MARK_READ_BUTTON = "messages.manual_mark_read_button";
    public static final String KEY_BLOCK_TYPING_STATUS = "messages.block_typing_status";
    public static final String KEY_VIEW_ONLINE_PRIVATELY = "messages.view_online_privately";
    public static final String KEY_VIEW_STORIES_ANONYMOUSLY = "messages.view_stories_anonymously";
    public static final String KEY_KEEP_GROUP_TAB = "ui.keep_group_tab";
    public static final String KEY_FORCE_MESSAGES_AS_HOME = "ui.force_messages_as_home";
    public static final String KEY_DISABLE_UPDATE_POPUPS = "ui.disable_update_popups";
    public static final String KEY_HIDE_UI_NAGS = "ui.hide_ui_nags";
    public static final String KEY_HIDE_MESSAGE_ADS = "ads.hide_message_ads";
    public static final String KEY_HIDE_STORY_ADS = "ads.hide_story_ads";
    public static final String KEY_HIDE_FEED_ADS = "ads.hide_feed_ads";
    public static final String KEY_DISABLE_SPONSORED_PLACEMENTS = "ads.disable_sponsored_placements";
    public static final String KEY_HIDE_VIDEO_ADS = "ads.hide_video_ads";
    public static final String KEY_HIDE_PROMO_SERVICES = "ads.hide_promo_services";
    public static final String KEY_DISABLE_ADTIMA_OFFLINE_TRACKING = "ads.disable_adtima_offline_tracking";
    public static final String KEY_HIDE_PROMO_NOTIFICATIONS = "ads.hide_promo_notifications";
    public static final String KEY_RECORD_NOTIFICATION_HISTORY = "notifications.record_history";
    public static final String KEY_NOTIFICATION_HISTORY_RETENTION = "notifications.history_retention";
    public static final String KEY_NOTIFICATION_MARK_READ_ACTION = "notifications.mark_read_action";
    public static final String KEY_NOTIFICATION_MUTE_GROUP_ALL = "notifications.mute_group_all";
    public static final String KEY_NOTIFICATION_COOLDOWN_ENABLED = "notifications.cooldown_enabled";
    public static final String KEY_NOTIFICATION_COOLDOWN_SECONDS = "notifications.cooldown_seconds";
    public static final String KEY_NOTIFICATION_ENABLE_STRANGER_ALERTS = "notifications.enable_stranger_alerts";
    public static final String KEY_CATEGORY_GROUPS = "inbox.category.groups";
    public static final String KEY_CATEGORY_STRANGERS = "inbox.category.strangers";
    public static final String KEY_CATEGORY_OA = "inbox.category.oa";
    public static final String KEY_DEFAULT_INBOX_FILTER = "inbox.default_filter";
    public static final String KEY_AUTO_RECORD_CALLS = "calls.auto_record";
    public static final String KEY_CALL_RECORDING_NOTIFICATIONS = "calls.recording_notifications";
    public static final String KEY_CALL_RECORDING_PROBE = "calls.recording_probe";
    public static final String KEY_BACKUP_FREQUENT_PUSH = "backup.frequent_push";
    public static final String KEY_BACKUP_PUSH_INTERVAL = "backup.push_interval";
    public static final String KEY_BACKUP_UNLIMITED_MEDIA_AGE = "backup.unlimited_media_age";
    public static final String KEY_PREFER_ORIGINAL_PHOTO = "media.prefer_original_photo";
    public static final String KEY_ENABLE_SAVE_MEDIA = "media.enable_save_media";
    public static final String KEY_HQ_VOICE_NOTES = "media.hq_voice_notes";
    public static final String KEY_DISABLE_DOH = "network.disable_doh";
    public static final String KEY_KEEP_EXPIRED_MEDIA = "messages.keep_expired_media";
    public static final String KEY_KEEP_RECALLED_TEXT = "messages.keep_recalled_text";
    public static final String KEY_KEEP_RECALLED_GROUPS = "messages.keep_recalled_groups";
    public static final String KEY_KEEP_RECALLED_MEDIA = "messages.keep_recalled_media";
    public static final String KEY_AUTO_TRANSLATE = "messages.auto_translate";
    public static final String KEY_TRANSLATE_TARGET_LANG = "messages.translate_target_lang";
    public static final String KEY_TRANSLATE_READ_LANGS = "messages.translate_read_langs";
    public static final String KEY_TRANSLATE_TRIGGER_MODE = "messages.translate_trigger_mode";
    public static final String KEY_TRANSLATE_DISPLAY_MODE = "messages.translate_display_mode";
    public static final String KEY_TRANSLATE_HIDE_ATTRIBUTION = "messages.translate_hide_attribution";
    public static final String KEY_TRANSLATE_ENGINE_MODE = "messages.translate_engine_mode";
    public static final String KEY_TRANSLATE_OUTGOING_MODE = "messages.translate_outgoing_mode";
    public static final String KEY_TRANSLATE_OUTGOING_LANG = "messages.translate_outgoing_lang";
    public static final String ROW_TRANSLATE_API = "messages.translate_api_row";
    public static final String KEY_PASSCODE_GRACE = "security.passcode_grace";
    public static final String KEY_PASSCODE_GRACE_MS = "security.passcode_grace_ms";
    public static final String KEY_CONFIRM_BEFORE_CALL = "chat.confirm_before_call";
    public static final String KEY_BYPASS_CONVERSATION_PROTECTION = "chat.bypass_protection";
    public static final String KEY_UNLIMITED_QUICK_MESSAGES = "chat.unlimited_quick_messages";
    public static final String KEY_HIGHER_SELECT_LIMITS = "chat.higher_select_limits";

    public enum Requirement {
        NONE(0),
        SHARED_RECORDINGS(R.string.zp_requirement_recording_storage),
        COMPANION(R.string.zp_embedded_companion_required);

        public final int messageRes;

        Requirement(int messageRes) {
            this.messageRes = messageRes;
        }

        public boolean isMet(RuntimeMode.ConfigOwner owner, int sdkInt) {
            return this == NONE || (owner == RuntimeMode.ConfigOwner.COMPANION
                    && (this == COMPANION || sdkInt >= Build.VERSION_CODES.Q));
        }
    }

    public enum Section {
        NAVIGATION(R.string.zp_tabs_title, R.drawable.ic_zp_panel_bottom),
        INBOX(R.string.zp_inbox_title, R.drawable.ic_zp_inbox),
        CHAT(R.string.zp_chats_title, R.drawable.ic_zp_messages_square),
        ME(R.string.zp_me_title, R.drawable.ic_zp_circle_user_round),
        ADS(R.string.zp_ads_title, R.drawable.ic_zp_ad),
        NOTIFICATIONS(R.string.zp_notification_filter_title, R.drawable.ic_zp_funnel),
        CALLS(R.string.zp_calls_title, R.drawable.ic_zp_phone),
        SYSTEM(R.string.zp_system_title, R.drawable.ic_zp_shield),
        DEVELOPER(R.string.zp_developer_tools_title, R.drawable.ic_zp_square_terminal);

        public final String id = name().toLowerCase(Locale.ROOT);
        public final int titleRes;
        public final int iconRes;

        Section(int titleRes, int iconRes) {
            this.titleRes = titleRes;
            this.iconRes = iconRes;
        }

        public static @Nullable Section of(@Nullable String id) {
            if ("telemetry".equals(id) || "backup".equals(id)
                    || "security".equals(id) || "network".equals(id)) {
                return SYSTEM;
            }
            for (Section section : values()) {
                if (section.id.equals(id)) return section;
            }
            return null;
        }
    }

    public enum Group {
        BOTTOM_TABS(Section.NAVIGATION, R.string.zp_group_bottom_tabs,
                "bottom_tabs.state", "bottom_tabs.consumers"),
        STARTUP(Section.NAVIGATION, R.string.zp_group_startup),
        UI_CLEANUP(Section.NAVIGATION, R.string.zp_group_ui_cleanup),
        INBOX_SECTIONS(Section.INBOX, R.string.zp_group_inbox_sections),
        CATEGORY_CONTROLS(Section.INBOX, R.string.zp_group_category_controls),
        MESSAGE_RENDERING(Section.CHAT, R.string.zp_group_message_rendering),
        EXTERNAL_LINKS(Section.CHAT, R.string.zp_group_external_links),
        STATUS_PRIVACY(Section.CHAT, R.string.zp_group_status_privacy),
        RECALL(Section.CHAT, R.string.zp_group_recall),
        TRANSLATION(Section.CHAT, R.string.zp_group_translation),
        MEDIA(Section.CHAT, R.string.zp_group_media),
        CHAT_SAFETY(Section.CHAT, R.string.zp_group_chat_safety),
        ME_SERVICES(Section.ME, R.string.zp_group_me_services),
        IN_APP_ADS(Section.ADS, R.string.zp_group_in_app_ads),
        NOTIFICATION_CONTROLS(Section.NOTIFICATIONS, R.string.zp_filter_controls),
        NOTIFICATION_BEHAVIOR(Section.NOTIFICATIONS, R.string.zp_group_notification_alerts),
        CALL_RECORDING(Section.CALLS, R.string.zp_group_call_recording),
        ALL_SINKS(Section.SYSTEM, R.string.zp_group_all_sinks, "telemetry.analytics_db",
                "telemetry.firebase", "telemetry.ad_id", "telemetry.measurement_bind"),
        ANALYTICS_DATABASE(Section.SYSTEM, R.string.zp_group_analytics_database),
        IDENTIFIERS_REPORTS(Section.SYSTEM, R.string.zp_group_identifiers_reports),
        BACKUP_SCHEDULE(Section.SYSTEM, R.string.zp_group_backup_schedule),
        PASSCODE(Section.SYSTEM, R.string.zp_group_security),
        NETWORK(Section.SYSTEM, R.string.zp_group_network),
        CALL_DIAGNOSTICS(Section.DEVELOPER, R.string.zp_group_call_diagnostics),
        DEVELOPER_TOOLS(Section.DEVELOPER, R.string.zp_group_developer_tools);

        public final Section section;
        public final int titleRes;
        public final List<String> statusFeatures;

        Group(Section section, int titleRes, String... statusFeatures) {
            this.section = section;
            this.titleRes = titleRes;
            this.statusFeatures = Collections.unmodifiableList(Arrays.asList(statusFeatures));
        }

        public static List<Group> in(@Nullable String sectionId) {
            Section resolved = Section.of(sectionId);
            List<Group> groups = new ArrayList<>();
            for (Group group : values()) {
                if (resolved != null ? group.section == resolved : group.section.id.equals(sectionId)) {
                    groups.add(group);
                }
            }
            return groups;
        }

        public List<SettingDef> defs() {
            List<SettingDef> defs = new ArrayList<>();
            for (SettingDef def : ALL) {
                if (def.group() == this) defs.add(def);
            }
            return defs;
        }
    }

    public sealed interface SettingDef permits Toggle, IntChoice, StringSetting {
        String key();

        @Nullable Group group();

        int titleRes();

        default int summaryRes() {
            return 0;
        }

        Requirement requirement();

        @Nullable String dependsOn();

        Object defaultValue();

        default boolean visible() {
            return group() != null;
        }

        default @Nullable Section section() {
            Group group = group();
            return group == null ? null : group.section;
        }

        default boolean requiresRestart() {
            return visible() && !KEY_NOTIFICATION_HISTORY_RETENTION.equals(key());
        }
    }

    public record Toggle(String key, Group group, int titleRes, int summaryRes,
                         Requirement requirement, @Nullable String dependsOn,
                         @Nullable String exclusiveWith, Hook hook) implements SettingDef {
        @Override
        public Boolean defaultValue() {
            return Boolean.FALSE;
        }

        public HookPath hookPath(SymbolProfile schema) {
            HookPath path = new HookPath(schema);
            hook.trace(path);
            return path;
        }
    }

    public record IntChoice(String key, @Nullable Group group, int titleRes, int iconRes,
                            int entriesRes, int valuesRes, Requirement requirement,
                            @Nullable String dependsOn, Integer defaultValue,
                            List<Integer> allowed) implements SettingDef {
        public int coerce(int value) {
            return allowed.isEmpty() || allowed.contains(value) ? value : defaultValue;
        }
    }

    public record StringSetting(String key, @Nullable Group group, int titleRes, int summaryRes,
                                Requirement requirement, @Nullable String dependsOn,
                                String defaultValue) implements SettingDef {
        public String normalize(@Nullable String value) {
            return KEY_TRANSLATE_READ_LANGS.equals(key)
                    ? TranslationModes.normalizeReadLangs(value)
                    : (value == null ? defaultValue : value);
        }
    }

    public interface Hook {
        void trace(HookPath path);
    }

    public static final class HookPath {
        private final SymbolProfile schema;
        private final StringBuilder text = new StringBuilder();
        private final List<String> drift = new ArrayList<>();

        HookPath(SymbolProfile schema) {
            this.schema = schema;
        }

        public String path() {
            return text.toString();
        }

        public List<String> driftSymbols() {
            return Collections.unmodifiableList(drift);
        }

        public boolean driftProne() {
            return !drift.isEmpty();
        }

        String s(String key, String fallback) {
            return schema.string(key, fallback);
        }

        HookPath t(String plain) {
            text.append(plain);
            return this;
        }

        HookPath d(String symbol) {
            drift.add(symbol);
            return t(symbol);
        }

        HookPath c(String key, String fallback) {
            return d(s(key, fallback));
        }

        HookPath m(String key, String fallback, String args) {
            return d("#" + s(key, fallback) + args);
        }
    }

    private static Toggle toggle(String key, Group group, int titleRes, int summaryRes, Hook hook) {
        return new Toggle(key, group, titleRes, summaryRes, Requirement.NONE, null, null, hook);
    }

    private static Toggle dependent(String key, Group group, int titleRes, int summaryRes,
                                    String dependsOn, Hook hook) {
        return new Toggle(key, group, titleRes, summaryRes, Requirement.NONE, dependsOn, null, hook);
    }

    private static IntChoice choice(String key, Group group, int titleRes, int iconRes,
                                    int entriesRes, int valuesRes, String dependsOn,
                                    Requirement requirement, int defaultValue, Integer... allowed) {
        return new IntChoice(key, group, titleRes, iconRes, entriesRes, valuesRes, requirement,
                dependsOn, defaultValue, Collections.unmodifiableList(Arrays.asList(allowed)));
    }

    public static final List<SettingDef> ALL = Collections.unmodifiableList(Arrays.asList(
            toggle(KEY_HIDE_DISCOVERY_TAB, Group.BOTTOM_TABS, R.string.zp_tweak_hide_discovery, 0,
                    p -> bottomTabs(p, "p()", "q()", "h()", "a()", "e()", "m()")),
            toggle(KEY_HIDE_TIMELINE_TAB, Group.BOTTOM_TABS, R.string.zp_tweak_hide_timeline, 0,
                    p -> bottomTabs(p, "p()", "q()", "h()", "n()", "m()")),
            toggle(KEY_KEEP_GROUP_TAB, Group.BOTTOM_TABS, R.string.zp_tweak_keep_group,
                    R.string.zp_tweak_keep_group_summary,
                    p -> bottomTabs(p, "p()", "q()", "h()", "b()", "f()", "m()")),
            toggle(KEY_FORCE_MESSAGES_AS_HOME, Group.STARTUP, R.string.zp_tweak_force_messages_home,
                    R.string.zp_tweak_force_messages_home_summary,
                    p -> p.t(p.s("symbols.bottom_tabs.main_tab_view_class",
                            "com.zing.zalo.ui.maintab.MainTabView")).d("#onPageSelected()")
                            .t(" -> ViewPager#setCurrentItem()")),
            toggle(KEY_DISABLE_UPDATE_POPUPS, Group.UI_CLEANUP,
                    R.string.zp_tweak_disable_update_popups,
                    R.string.zp_tweak_disable_update_popups_summary, Tweaks::updatePopups),
            toggle(KEY_HIDE_UI_NAGS, Group.UI_CLEANUP,
                    R.string.zp_tweak_hide_ui_nags,
                    R.string.zp_tweak_hide_ui_nags_summary, Tweaks::uiNags),

            toggle(KEY_HIDE_MEDIA_BOX, Group.INBOX_SECTIONS, R.string.zp_tweak_hide_media_box, 0,
                    Tweaks::inboxList),
            toggle(KEY_HIDE_BUSINESS_BOX, Group.INBOX_SECTIONS, R.string.zp_tweak_hide_business_box,
                    R.string.zp_tweak_hide_business_box_summary,
                    p -> inboxList(p).t(" + ")
                            .c(DexKitInboxFingerprint.ANCHOR_BIZ_BOX_ITEM, "<business box row>")),
            toggle(KEY_HIDE_ZSTYLE_OA, Group.INBOX_SECTIONS, R.string.zp_tweak_hide_zstyle_oa,
                    R.string.zp_tweak_hide_zstyle_oa_summary,
                    p -> inboxList(p).t(" + ")
                            .c(DexKitInboxFingerprint.ANCHOR_DPN_FIELD, "<display name>")),
            toggle(KEY_HIDE_OA_CHATS, Group.INBOX_SECTIONS, R.string.zp_tweak_hide_oa_chats,
                    R.string.zp_tweak_hide_oa_chats_summary,
                    p -> inboxList(p).t(" + ").d("topOut marker").t("/").d("native category")),
            toggle(KEY_HIDE_ZCLOUD_BANNER, Group.INBOX_SECTIONS, R.string.zp_tweak_hide_zcloud_banner,
                    0, p -> p.t("LayoutInflater#inflate(messageslist/fixed_banner_container)")),
            toggle(KEY_FILTER_POPOVER_CATEGORIES, Group.CATEGORY_CONTROLS,
                    R.string.zp_tweak_inbox_chip_bar, R.string.zp_tweak_inbox_chip_bar_summary,
                    p -> inboxList(p.t("RecyclerView#setAdapter() + "))),
            choice(KEY_DEFAULT_INBOX_FILTER, Group.CATEGORY_CONTROLS,
                    R.string.zp_default_inbox_filter, 0,
                    R.array.zp_inbox_filter_entries, R.array.zp_inbox_filter_values,
                    KEY_FILTER_POPOVER_CATEGORIES, Requirement.NONE, 0, 0, 1, 2, 3, 4),
            dependent(KEY_CATEGORY_GROUPS, Group.CATEGORY_CONTROLS, R.string.zp_tweak_groups_chip,
                    R.string.zp_tweak_groups_chip_summary, KEY_FILTER_POPOVER_CATEGORIES,
                    p -> inboxList(p).t(" + ")
                            .c("symbols.inbox.normal_item_class", "<conversation row>")
                            .m("symbols.inbox.row_uid_method", "<uid>", "()").t("/")
                            .d("group_ prefix")),
            dependent(KEY_CATEGORY_STRANGERS, Group.CATEGORY_CONTROLS,
                    R.string.zp_tweak_strangers_chip, R.string.zp_tweak_strangers_chip_summary,
                    KEY_FILTER_POPOVER_CATEGORIES, p -> p.d("StrangerMessagesView native route")),
            dependent(KEY_CATEGORY_OA, Group.CATEGORY_CONTROLS, R.string.zp_tweak_oa_chip,
                    R.string.zp_tweak_oa_chip_summary, KEY_FILTER_POPOVER_CATEGORIES,
                    p -> inboxList(p).t(" + ").d("topOut marker").t("/").d("native category")),

            new Toggle(KEY_HIDE_REACTION_ROW, Group.MESSAGE_RENDERING,
                    R.string.zp_tweak_hide_reaction_row, R.string.zp_tweak_hide_reaction_row_summary,
                    Requirement.NONE, null, KEY_CUSTOM_REACTION,
                    p -> p.t("View#performLongClick() + PopupWindow/Dialog#show()")),
            new Toggle(KEY_CUSTOM_REACTION, Group.MESSAGE_RENDERING, R.string.zp_tweak_custom_reaction,
                    R.string.zp_tweak_custom_reaction_summary, Requirement.NONE, null,
                    KEY_HIDE_REACTION_ROW, Tweaks::customReaction),
            toggle(KEY_NATIVE_MINI_CHAT, Group.MESSAGE_RENDERING, R.string.zp_tweak_native_mini_chat,
                    R.string.zp_tweak_native_mini_chat_summary,
                    p -> p.c(DexKitMiniChatFingerprint.PREFIX + "capability_class",
                                    "<native chat-head capabilities>").t(" + ")
                            .c(DexKitMiniChatFingerprint.PREFIX + "config_class",
                                    "<bubble configuration>").t(" + ")
                            .c(DexKitMiniChatFingerprint.PREFIX + "task_class", "<native launch>")
                            .t(" + " + DexKitMiniChatFingerprint.SERVICE)),
            toggle(KEY_OPEN_LINKS_EXTERNALLY, Group.EXTERNAL_LINKS,
                    R.string.zp_tweak_open_links_externally,
                    R.string.zp_tweak_open_links_externally_summary, Tweaks::webview),
            dependent(KEY_ASK_LINK_HANDLER, Group.EXTERNAL_LINKS, R.string.zp_tweak_ask_link_handler,
                    R.string.zp_tweak_ask_link_handler_summary, KEY_OPEN_LINKS_EXTERNALLY,
                    Tweaks::webview),
            toggle(KEY_BLOCK_SEEN_STATUS, Group.STATUS_PRIVACY, R.string.zp_tweak_block_seen_status,
                    R.string.zp_tweak_block_seen_status_summary, Tweaks::seenStatus),
            dependent(KEY_MANUAL_MARK_READ_BUTTON, Group.STATUS_PRIVACY,
                    R.string.zp_tweak_manual_mark_read_button,
                    R.string.zp_tweak_manual_mark_read_button_summary,
                    KEY_BLOCK_SEEN_STATUS, Tweaks::manualMarkRead),
            toggle(KEY_BLOCK_DELIVERY_STATUS, Group.STATUS_PRIVACY,
                    R.string.zp_tweak_block_delivery_status,
                    R.string.zp_tweak_block_delivery_status_summary, Tweaks::seenStatus),
            toggle(KEY_BLOCK_TYPING_STATUS, Group.STATUS_PRIVACY,
                    R.string.zp_tweak_block_typing_status,
                    R.string.zp_tweak_block_typing_status_summary,
                    p -> p.d(p.s("symbols.chat.send_typing_class", p.s(
                                    "symbols.chat.message_repository_class", "<message repository>")))
                            .m("symbols.chat.send_typing_method", "<send typing>", "()")),
            toggle(KEY_VIEW_ONLINE_PRIVATELY, Group.STATUS_PRIVACY,
                    R.string.zp_tweak_view_online_privately,
                    R.string.zp_tweak_view_online_privately_summary, Tweaks::onlinePrivacy),
            toggle(KEY_VIEW_STORIES_ANONYMOUSLY, Group.STATUS_PRIVACY,
                    R.string.zp_tweak_view_stories_anonymously,
                    R.string.zp_tweak_view_stories_anonymously_summary,
                    p -> p.c(DexKitStoryFingerprint.ANCHOR_SEEN_CLASS, "<story request>")
                            .m(DexKitStoryFingerprint.ANCHOR_SEEN_METHOD, "<seen>", "(int,String)")
                            .t(" + ").c(DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS,
                                    "<suggested story request>")
                            .m(DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD, "<suggested seen>",
                                    "(int,int,String)")),
            toggle(KEY_KEEP_RECALLED_TEXT, Group.RECALL, R.string.zp_tweak_keep_recalled_text,
                    R.string.zp_tweak_keep_recalled_text_summary, Tweaks::recall),
            dependent(KEY_KEEP_RECALLED_GROUPS, Group.RECALL,
                    R.string.zp_tweak_keep_recalled_groups,
                    R.string.zp_tweak_keep_recalled_groups_summary,
                    KEY_KEEP_RECALLED_TEXT, Tweaks::recall),
            dependent(KEY_KEEP_RECALLED_MEDIA, Group.RECALL,
                    R.string.zp_tweak_keep_recalled_media,
                    R.string.zp_tweak_keep_recalled_media_summary,
                    KEY_KEEP_RECALLED_TEXT, Tweaks::recall),
            toggle(KEY_AUTO_TRANSLATE, Group.TRANSLATION, R.string.zp_tweak_auto_translate,
                    R.string.zp_tweak_auto_translate_summary, Tweaks::translation),
            choice(KEY_TRANSLATE_TARGET_LANG, Group.TRANSLATION,
                    R.string.zp_translate_target_lang_title, 0,
                    R.array.zp_translate_target_lang_entries,
                    R.array.zp_translate_lang_values,
                    KEY_AUTO_TRANSLATE, Requirement.NONE, TranslationModes.LANG_AUTO,
                    TranslationModes.CHOICE_VALUES),
            new StringSetting(KEY_TRANSLATE_READ_LANGS, Group.TRANSLATION,
                    R.string.zp_translate_read_langs_title, 0,
                    Requirement.NONE, KEY_AUTO_TRANSLATE, ""),
            choice(KEY_TRANSLATE_TRIGGER_MODE, Group.TRANSLATION,
                    R.string.zp_translate_trigger_mode_title, 0,
                    R.array.zp_translate_trigger_entries,
                    R.array.zp_translate_trigger_values,
                    KEY_AUTO_TRANSLATE, Requirement.NONE, TranslationModes.TRIGGER_PER_CHAT_BAR,
                    0, 1, 3),
            choice(KEY_TRANSLATE_DISPLAY_MODE, Group.TRANSLATION,
                    R.string.zp_translate_display_mode_title, 0,
                    R.array.zp_translate_display_entries,
                    R.array.zp_translate_display_values,
                    KEY_AUTO_TRANSLATE, Requirement.NONE, TranslationModes.DISPLAY_TRANSLATED_FIRST,
                    0, 1, 2),
            dependent(KEY_TRANSLATE_HIDE_ATTRIBUTION, Group.TRANSLATION,
                    R.string.zp_translate_hide_attribution_title,
                    R.string.zp_translate_hide_attribution_summary,
                    KEY_AUTO_TRANSLATE, Tweaks::translation),
            choice(KEY_TRANSLATE_ENGINE_MODE, Group.TRANSLATION,
                    R.string.zp_translate_engine_mode_title, 0,
                    R.array.zp_translate_engine_entries,
                    R.array.zp_translate_engine_values,
                    KEY_AUTO_TRANSLATE, Requirement.NONE, TranslationModes.ENGINE_GOOGLE_FREE,
                    0, 1, 2),
            choice(KEY_TRANSLATE_OUTGOING_MODE, Group.TRANSLATION,
                    R.string.zp_translate_outgoing_mode_title, 0,
                    R.array.zp_translate_outgoing_entries,
                    R.array.zp_translate_outgoing_values,
                    KEY_AUTO_TRANSLATE, Requirement.NONE, TranslationModes.OUTGOING_BUTTON,
                    0, 1, 2),
            choice(KEY_TRANSLATE_OUTGOING_LANG, Group.TRANSLATION,
                    R.string.zp_translate_outgoing_lang_title, 0,
                    R.array.zp_translate_outgoing_lang_entries,
                    R.array.zp_translate_lang_values,
                    KEY_AUTO_TRANSLATE, Requirement.NONE, TranslationModes.LANG_AUTO,
                    TranslationModes.CHOICE_VALUES),
            toggle(KEY_KEEP_EXPIRED_MEDIA, Group.MEDIA, R.string.zp_tweak_keep_expired_media,
                    R.string.zp_tweak_keep_expired_media_summary,
                    p -> p.c("symbols.media.state_classifier_class", "<media classifier>")
                            .m("symbols.media.state_classifier_method", "<classify>", "()")),
            toggle(KEY_PREFER_ORIGINAL_PHOTO, Group.MEDIA, R.string.zp_tweak_prefer_original_photo,
                    R.string.zp_tweak_prefer_original_photo_summary, Tweaks::originalPhoto),
            toggle(KEY_ENABLE_SAVE_MEDIA, Group.MEDIA, R.string.zp_tweak_enable_save_media,
                    R.string.zp_tweak_enable_save_media_summary, Tweaks::saveMedia),
            toggle(KEY_HQ_VOICE_NOTES, Group.MEDIA, R.string.zp_tweak_hq_voice_notes,
                    R.string.zp_tweak_hq_voice_notes_summary,
                    p -> p.c("symbols.passcode.prefs_int_reader_class", "<Zalo int preference reader>")
                            .m("symbols.passcode.prefs_int_reader_method", "<int read>",
                                    "(I,String,Z)I")
                            .t(" (SAMPLING_RATE_VOICE_MSG / BIT_RATE_VOICE_MSG)")),
            toggle(KEY_CONFIRM_BEFORE_CALL, Group.CHAT_SAFETY, R.string.zp_tweak_confirm_before_call,
                    R.string.zp_tweak_confirm_before_call_summary, Tweaks::callConfirm),
            toggle(KEY_BYPASS_CONVERSATION_PROTECTION, Group.CHAT_SAFETY,
                    R.string.zp_tweak_bypass_protection,
                    R.string.zp_tweak_bypass_protection_summary, Tweaks::conversationProtection),
            toggle(KEY_UNLIMITED_QUICK_MESSAGES, Group.CHAT_SAFETY,
                    R.string.zp_tweak_unlimited_quick_messages,
                    R.string.zp_tweak_unlimited_quick_messages_summary, Tweaks::quickMessageLimits),
            toggle(KEY_HIGHER_SELECT_LIMITS, Group.CHAT_SAFETY,
                    R.string.zp_tweak_higher_select_limits,
                    R.string.zp_tweak_higher_select_limits_summary, Tweaks::sponsored),

            toggle(KEY_HIDE_QR_WALLET, Group.ME_SERVICES, R.string.zp_tweak_hide_qr_wallet, 0,
                    Tweaks::meServices),
            toggle(KEY_HIDE_ZCLOUD, Group.ME_SERVICES, R.string.zp_tweak_hide_zcloud, 0,
                    Tweaks::meServices),
            toggle(KEY_HIDE_ZSTYLE, Group.ME_SERVICES, R.string.zp_tweak_hide_zstyle, 0,
                    Tweaks::meServices),
            toggle(KEY_HIDE_ZBUSINESS, Group.ME_SERVICES, R.string.zp_tweak_hide_zbusiness,
                    R.string.zp_tweak_hide_zbusiness_summary, Tweaks::meServices),

            toggle(KEY_HIDE_MESSAGE_ADS, Group.IN_APP_ADS, R.string.zp_tweak_hide_message_ads, 0,
                    p -> p.t(p.s("symbols.zinstant.ad_item_view_class",
                                    "com.zing.zalo.ui.widget.ZinstantAdItemView"))
                            .m("symbols.zinstant.ad_bind_method", "<bind>", "()")
                            .t(" + Activity#onResume()")),
            toggle(KEY_HIDE_FEED_ADS, Group.IN_APP_ADS, R.string.zp_tweak_hide_feed_ads, 0,
                    p -> p.t(p.s("symbols.zinstant.feed_ads_class",
                                    "com.zing.zalo.social.presentation.timeline.components.ads.FeedItemZInstantAds"))
                            .m("symbols.zinstant.feed_bind_method", "<bind>", "()")
                            .t(" + Activity#onResume()")),
            toggle(KEY_HIDE_STORY_ADS, Group.IN_APP_ADS, R.string.zp_tweak_hide_story_ads, 0,
                    p -> p.c(DexKitStoryAdFingerprint.ANCHOR_CLASS, "<story ad view>")
                            .m(DexKitStoryAdFingerprint.ANCHOR_BIND, "<bind>", "()")
                            .t(" + constructors (after collapse)")),
            toggle(KEY_HIDE_VIDEO_ADS, Group.IN_APP_ADS, R.string.zp_tweak_hide_video_ads, 0,
                    Tweaks::videoAds),
            toggle(KEY_DISABLE_SPONSORED_PLACEMENTS, Group.IN_APP_ADS,
                    R.string.zp_tweak_disable_sponsored_placements,
                    R.string.zp_tweak_disable_sponsored_placements_summary, Tweaks::sponsored),
            toggle(KEY_HIDE_PROMO_SERVICES, Group.IN_APP_ADS, R.string.zp_tweak_hide_promo_services,
                    R.string.zp_tweak_hide_promo_services_summary,
                    p -> p.t("ZinstantCommunicatorHelper#sendHttpRequest()/get()/post()"
                            + " + ScriptHelperImpl#downloadScripts()")),
            toggle(KEY_DISABLE_ADTIMA_OFFLINE_TRACKING, Group.IN_APP_ADS,
                    R.string.zp_tweak_disable_adtima_offline_tracking, 0,
                    p -> p.c(DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS,
                                    "<Adtima offline-window owner>")
                            .m(DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD, "<offline window>",
                                    "()Z").t(" + ")
                            .c(DexKitAdtimaFingerprint.TRACKING_GATE_CLASS, "<Adtima tracking owner>")
                            .m(DexKitAdtimaFingerprint.TRACKING_GATE_METHOD, "<tracking gate>",
                                    "()Z")),

            toggle(KEY_HIDE_PROMO_NOTIFICATIONS, Group.NOTIFICATION_CONTROLS,
                    R.string.zp_tweak_hide_promo_notifications,
                    R.string.zp_tweak_hide_promo_notifications_summary,
                    p -> p.t("NotificationManager#notify*()")),
            new Toggle(KEY_RECORD_NOTIFICATION_HISTORY, Group.NOTIFICATION_CONTROLS,
                    R.string.zp_tweak_record_notification_history,
                    R.string.zp_tweak_record_notification_history_summary, Requirement.COMPANION,
                    null, null, p -> p.t("NotificationManager#notify*()")),
            choice(KEY_NOTIFICATION_HISTORY_RETENTION, Group.NOTIFICATION_CONTROLS,
                    R.string.zp_history_retention_title, 0,
                    R.array.zp_history_retention_entries, R.array.zp_history_retention_values,
                    KEY_RECORD_NOTIFICATION_HISTORY, Requirement.COMPANION, 500,
                    100, 250, 500, 1000, 5000, 0),
            toggle(KEY_NOTIFICATION_MARK_READ_ACTION, Group.NOTIFICATION_BEHAVIOR,
                    R.string.zp_tweak_notification_mark_read,
                    R.string.zp_tweak_notification_mark_read_summary,
                    p -> p.t("NotificationManager#notify*() + android.car.EXTENSIONS")),
            toggle(KEY_NOTIFICATION_MUTE_GROUP_ALL, Group.NOTIFICATION_BEHAVIOR,
                    R.string.zp_tweak_notification_mute_group_all,
                    R.string.zp_tweak_notification_mute_group_all_summary,
                    p -> p.c(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS,
                            "<notification input holder>").t("#<init>(boolean...)")),
            toggle(KEY_NOTIFICATION_COOLDOWN_ENABLED, Group.NOTIFICATION_BEHAVIOR,
                    R.string.zp_tweak_notification_cooldown,
                    R.string.zp_tweak_notification_cooldown_summary,
                    p -> p.t("NotificationManager#notify*()")),
            choice(KEY_NOTIFICATION_COOLDOWN_SECONDS, Group.NOTIFICATION_BEHAVIOR,
                    R.string.zp_notification_cooldown_window_title, 0,
                    R.array.zp_notification_cooldown_entries,
                    R.array.zp_notification_cooldown_values,
                    KEY_NOTIFICATION_COOLDOWN_ENABLED, Requirement.NONE, 15,
                    10, 15, 30, 60, 120),
            toggle(KEY_NOTIFICATION_ENABLE_STRANGER_ALERTS, Group.NOTIFICATION_BEHAVIOR,
                    R.string.zp_tweak_notification_enable_stranger_alerts,
                    R.string.zp_tweak_notification_enable_stranger_alerts_summary,
                    Tweaks::sponsored),

            new Toggle(KEY_AUTO_RECORD_CALLS, Group.CALL_RECORDING, R.string.zp_tweak_auto_record_calls,
                    R.string.zp_tweak_auto_record_calls_summary, Requirement.SHARED_RECORDINGS,
                    null, null,
                    p -> p.t("PeerJNI#zrtc_peer_start_record_audio() + CallCallback callbacks")),
            new Toggle(KEY_CALL_RECORDING_NOTIFICATIONS, Group.CALL_RECORDING,
                    R.string.zp_tweak_recording_notifications,
                    R.string.zp_tweak_recording_notifications_summary, Requirement.COMPANION,
                    KEY_AUTO_RECORD_CALLS, null,
                    p -> p.t("CallRecordingNotificationReceiver#onReceive()")),

            toggle(KEY_DISABLE_EVENT_ANALYTICS, Group.ANALYTICS_DATABASE,
                    R.string.zp_tweak_disable_event_analytics,
                    R.string.zp_tweak_disable_event_analytics_summary,
                    p -> analytics(p, "analytics_event_accessor")),
            toggle(KEY_DISABLE_SCREEN_ANALYTICS, Group.ANALYTICS_DATABASE,
                    R.string.zp_tweak_disable_screen_analytics,
                    R.string.zp_tweak_disable_screen_analytics_summary,
                    p -> analytics(p, "analytics_screen_accessor")),
            toggle(KEY_DISABLE_SESSION_ANALYTICS, Group.ANALYTICS_DATABASE,
                    R.string.zp_tweak_disable_session_analytics,
                    R.string.zp_tweak_disable_session_analytics_summary,
                    p -> analytics(p, "analytics_session_accessor")),
            toggle(KEY_DISABLE_VIEW_ANALYTICS, Group.ANALYTICS_DATABASE,
                    R.string.zp_tweak_disable_view_analytics,
                    R.string.zp_tweak_disable_view_analytics_summary,
                    p -> analytics(p, "analytics_view_accessor")),
            toggle(KEY_DISABLE_CRASHLYTICS, Group.IDENTIFIERS_REPORTS,
                    R.string.zp_tweak_disable_crashlytics, R.string.zp_tweak_disable_crashlytics_summary,
                    p -> p.t("FirebaseCrashlytics#recordException()/log()/setCustomKey()")),
            toggle(KEY_DISABLE_AD_ID, Group.IDENTIFIERS_REPORTS, R.string.zp_tweak_disable_ad_id,
                    R.string.zp_tweak_disable_ad_id_summary,
                    p -> p.t("AdvertisingIdClient#getAdvertisingIdInfo()/getInfo()")),
            toggle(KEY_DISABLE_MEASUREMENT_BIND, Group.IDENTIFIERS_REPORTS,
                    R.string.zp_tweak_disable_measurement_bind,
                    R.string.zp_tweak_disable_measurement_bind_summary,
                    p -> p.t("ContextImpl/ContextWrapper#*Service(Intent)")),

            toggle(KEY_BACKUP_FREQUENT_PUSH, Group.BACKUP_SCHEDULE, R.string.zp_tweak_backup_frequent,
                    R.string.zp_tweak_backup_frequent_summary,
                    p -> p.c("symbols.backup.interval_reader_class", "<Zalo preference helper>")
                            .m("symbols.backup.interval_reader_method", "<long read>", "()")),
            choice(KEY_BACKUP_PUSH_INTERVAL, Group.BACKUP_SCHEDULE, R.string.zp_backup_interval_title,
                    0, R.array.zp_backup_interval_entries, R.array.zp_backup_interval_values,
                    KEY_BACKUP_FREQUENT_PUSH, Requirement.NONE, 6, 1, 3, 6, 12),
            toggle(KEY_BACKUP_UNLIMITED_MEDIA_AGE, Group.BACKUP_SCHEDULE,
                    R.string.zp_tweak_backup_unlimited_media_age,
                    R.string.zp_tweak_backup_unlimited_media_age_summary,
                    p -> p.c("symbols.passcode.prefs_int_reader_class", "<Zalo int preference reader>")
                            .m("symbols.passcode.prefs_int_reader_method", "<int read>",
                                    "(I,String,Z)I")
                            .t(" (BACKUP_MEDIA_LIMIT_TIME_DAY / SETTING_BACKUP_MEDIA_EXIST_TIME_ON_DRIVE)")),

            toggle(KEY_PASSCODE_GRACE, Group.PASSCODE, R.string.zp_tweak_passcode_grace,
                    R.string.zp_tweak_passcode_grace_summary,
                    p -> p.c("symbols.passcode.prefs_int_reader_class", "<Zalo int preference reader>")
                            .m("symbols.passcode.prefs_int_reader_method", "<int read>",
                                    "(I,String,Z)I")),
            choice(KEY_PASSCODE_GRACE_MS, Group.PASSCODE, R.string.zp_passcode_grace_title, 0,
                    R.array.zp_passcode_grace_entries, R.array.zp_passcode_grace_values,
                    KEY_PASSCODE_GRACE, Requirement.NONE, 30000,
                    30000, 60000, 120000, 300000, 600000, 900000, 1800000, 3600000),

            toggle(KEY_DISABLE_DOH, Group.NETWORK, R.string.zp_tweak_disable_doh,
                    R.string.zp_tweak_disable_doh_summary,
                    p -> p.t("NativeSocket#nativeSetDohUrl(String)")),

            toggle(KEY_CALL_RECORDING_PROBE, Group.CALL_DIAGNOSTICS,
                    R.string.zp_tweak_call_recording_probe,
                    R.string.zp_tweak_call_recording_probe_summary,
                    p -> p.t("PeerJNI/CallCallback callbacks + ZmInCallActivity lifecycle")),

            new IntChoice(KEY_PREFS_SCHEMA_VERSION, null, 0, 0, 0, 0, Requirement.NONE, null,
                    PREFS_SCHEMA_VERSION, Collections.emptyList())
    ));

    public static final List<String> TELEMETRY_KEYS = telemetryKeys();

    private Tweaks() {
    }

    public static @Nullable SettingDef find(@Nullable String key) {
        for (SettingDef def : ALL) {
            if (def.key().equals(key)) return def;
        }
        return null;
    }

    public static int defaultInt(String key) {
        return find(key) instanceof IntChoice choice ? choice.defaultValue() : 0;
    }

    public static int coerceInt(String key, int value) {
        return find(key) instanceof IntChoice choice ? choice.coerce(value) : value;
    }

    public static String defaultString(String key) {
        return find(key) instanceof StringSetting s ? s.defaultValue() : "";
    }

    public static String normalizeString(String key, @Nullable String value) {
        return find(key) instanceof StringSetting s ? s.normalize(value) : (value == null ? "" : value);
    }

    public static boolean isLiveTranslationKey(@Nullable String key) {
        return KEY_TRANSLATE_TARGET_LANG.equals(key)
                || KEY_TRANSLATE_TRIGGER_MODE.equals(key)
                || KEY_TRANSLATE_DISPLAY_MODE.equals(key)
                || KEY_TRANSLATE_HIDE_ATTRIBUTION.equals(key)
                || KEY_TRANSLATE_ENGINE_MODE.equals(key)
                || KEY_TRANSLATE_OUTGOING_MODE.equals(key)
                || KEY_TRANSLATE_OUTGOING_LANG.equals(key)
                || KEY_TRANSLATE_READ_LANGS.equals(key)
                || "messages.translate_api_json".equals(key)
                || "messages.translate_api".equals(key);
    }

    public static boolean isRowEnabled(String key, Predicate<String> enabled) {
        SettingDef def = find(key);
        if (def == null) return true;
        String parent = def.dependsOn();
        String other = def instanceof Toggle toggle ? toggle.exclusiveWith() : null;
        return (parent == null || enabled.test(parent))
                && (other == null || enabled.test(key) || !enabled.test(other));
    }

    public static boolean isTranslationRowEnabled(
            String key, boolean translationOn, int engineMode, int outgoingMode) {
        return translationOn
                && (!ROW_TRANSLATE_API.equals(key) || engineMode != TranslationModes.ENGINE_GOOGLE_FREE)
                && (!KEY_TRANSLATE_OUTGOING_LANG.equals(key) || outgoingMode != TranslationModes.OUTGOING_OFF);
    }

    private static List<String> telemetryKeys() {
        List<String> keys = new ArrayList<>();
        for (SettingDef def : ALL) {
            if (def.key().startsWith("telemetry.")) keys.add(def.key());
        }
        return Collections.unmodifiableList(keys);
    }

    private static void bottomTabs(HookPath p, String... methods) {
        List<String> states = p.schema.strings("symbols.bottom_tabs.current_state_classes");
        p.d(states.isEmpty() ? "<bottom-tab state>" : states.get(0)).d("#" + methods[0]);
        for (int i = 1; i < methods.length; i++) p.t("/").d(methods[i]);
    }

    private static HookPath inboxList(HookPath p) {
        return p.c("symbols.inbox.message_adapter_class", "<message adapter>").t("#<List setter>(List)");
    }

    private static void meServices(HookPath p) {
        p.t(p.s("symbols.me.tab_me_class", "com.zing.zalo.ui.maintab.me.TabMeView"))
                .m("symbols.me.current_builder_method", "<builder>", "()").t(" + TextView#setText()");
    }

    private static void analytics(HookPath p, String accessor) {
        p.t(p.s("symbols.telemetry.analytics_db_class",
                        "com.zing.zalo.analytics.db.AnalyticsRoomDatabase_Impl"))
                .m("symbols.telemetry." + accessor, "<DAO accessor>", "()");
    }

    private static void webview(HookPath p) {
        p.c("symbols.webview.companion_class", "<webview dispatcher>")
                .m("symbols.webview.open_dispatch_method", "<open dispatch>", "()").t(" + ")
                .c("symbols.webview.zalo_web_view_class", "<webview>")
                .m("symbols.webview.redirect_transform_method", "<redirect>", "(Uri)");
    }

    private static void translation(HookPath p) {
        String pre = DexKitTranslationFingerprint.PREFIX;
        p.t("ChatRow#setMessage(").c(pre + "model_class", "<message>").t(") + ")
                .c(pre + "slot_class", "<translation slot>").t(" + ChatRowHasCaption")
                .m(pre + "caption_prepare_method", "<prepare>", "()");
    }

    private static void customReaction(HookPath p) {
        String reaction = p.s(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS, "<reaction>");
        p.d(DexKitReactionSendFingerprint.PICKER_CLASS)
                .t("#" + DexKitReactionSendFingerprint.LISTENER_GETTER + "() -> ")
                .c(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS, "<listener>")
                .m(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD, "<reaction callback>",
                        "(" + reaction + ",String)").t(" + ").d(reaction)
                .m(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD, "<factory>", "(int,String)");
    }

    private static void seenStatus(HookPath p) {
        if (!p.s("symbols.chat.seen_transport_class", "").isEmpty()) {
            p.c("symbols.chat.seen_transport_class", "<seen transport>")
                    .m("symbols.chat.seen_transport_seen_method", "<send seen>", "()");
            String marker = p.s("symbols.chat.seen_transport_marker_method", "");
            if (!marker.isEmpty()) {
                p.t("/").d(marker + "()");
            }
            return;
        }
        p.c("symbols.chat.send_seen_manager_class", "<seen manager>")
                .m("symbols.chat.send_seen_single_method", "<enqueue>", "()").t("/")
                .d(p.s("symbols.chat.send_seen_batch_method", "<enqueue batch>") + "()").t(" + ")
                .c("symbols.chat.message_repository_class", "<message repository>")
                .m("symbols.chat.send_ack_method", "<send ack>", "()");
    }

    private static void manualMarkRead(HookPath p) {
        p.t("ChatView#onCreateView() + ")
                .c(DexKitChatFingerprint.ANCHOR_MANAGER, "<seen manager>")
                .m(DexKitChatFingerprint.ANCHOR_SINGLE, "<enqueue>", "()");
    }

    private static void onlinePrivacy(HookPath p) {
        p.c(DexKitChatFingerprint.ANCHOR_ONLINE_FRIEND_MANAGER_CLASS, "<friend manager>")
                .m(DexKitChatFingerprint.ANCHOR_ONLINE_LAST_ACTIVE_METHOD, "<last active>", "(String)")
                .t("/").d(p.s(DexKitChatFingerprint.ANCHOR_ONLINE_FRIENDS_METHOD, "<online list>") + "()")
                .t(" -> ").c(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_CLASS, "<online pref>")
                .m(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_METHOD, "<show online>", "()");
    }

    private static void originalPhoto(HookPath p) {
        p.c(DexKitOriginalPhotoFingerprint.PICKER, "<photo picker>")
                .m(DexKitOriginalPhotoFingerprint.GET_QUALITY, "<quality>", "()")
                .t(" + " + DexKitOriginalPhotoFingerprint.MEDIA_ITEM)
                .m(DexKitOriginalPhotoFingerprint.APPLY, "<apply quality>", "(int)").t(" + ")
                .c(DexKitOriginalPhotoFingerprint.OUTGOING, "<photo conversion>")
                .m(DexKitOriginalPhotoFingerprint.OUTGOING_METHOD, "<convert>", "()")
                .t(" + " + DexKitOriginalPhotoFingerprint.SHARE_VIEW)
                .m(DexKitOriginalPhotoFingerprint.SHARE, "<photo share>", "(Bundle)");
    }

    private static void saveMedia(HookPath p) {
        p.t("BaseImageViewer/FeedImageViewer")
                .m(DexKitSaveMediaFingerprint.ANCHOR_BASE_VIEWER_ARGS, "<viewer args>", "(Bundle)")
                .t(" + BottomSheetMenuView")
                .m(DexKitSaveMediaFingerprint.ANCHOR_BOTTOM_SHEET_CREATE, "<menu>", "(Bundle)")
                .t(" + StoryDetailsView")
                .m(DexKitSaveMediaFingerprint.ANCHOR_STORY_DIALOG, "<dialog>", "(int)")
                .t(" -> ")
                .m(DexKitSaveMediaFingerprint.ANCHOR_STORY_SAVE, "<save>", "()");
    }

    private static void recall(HookPath p) {
        String prefix = DexKitRecallFingerprint.PREFIX;
        p.c(prefix + "undo_handler_class", "<undo handler>")
                .m(prefix + "undo_handler_method", "<undo>", "(message)").t(" -> ")
                .c(prefix + "coordinator_class", "<recall coordinator>")
                .m(prefix + "coordinator_method", "<recall>", "(Object)").t(" -> ")
                .c(prefix + "writer_class", "<message writer>")
                .m(prefix + "writer_method", "<writer>", "(message, boolean, undo)").t(" -> ")
                .m(prefix + "update_method", "<tombstone update>", "(record, id, boolean)");
    }

    private static void sponsored(HookPath p) {
        String reader = p.s("symbols.remote_config.int_reader_class", "");
        String method = p.s("symbols.remote_config.int_reader_method", "");
        if (reader.isEmpty()) p.t("DexKit keyed config reader");
        else p.d(reader);
        if (!method.isEmpty()) p.d("#" + method);
        p.t("(String,int)int");
    }

    private static void updatePopups(HookPath p) {
        p.t("Context#bindService*(Play Update/Review) + ")
                .c(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_CLASS, "<InAppReviewManager>")
                .m(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_METHOD, "<interval>", "(String)Z")
                .t(" + ").c(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_MANAGER_CLASS, "<update push>")
                .m(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_PUSH_METHOD, "<push>", "(JSONObject)V");
    }

    private static void uiNags(HookPath p) {
        p.t("Badge#setIdTracking(discovery_reddot_tabbar) + SuggestFriend* views + ");
        sponsored(p);
    }

    private static void videoAds(HookPath p) {
        String separator = "";
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            p.t(separator).c(route.anchor("view_class"), "<" + route.id + ">")
                    .m(route.anchor("marker_method"), "<marker>", "()");
            separator = " + ";
        }
        if (p.s(DexKitVideoAdsFingerprint.Route.OUTSTREAM.anchor("view_class"), "").isEmpty()) {
            p.text.setLength(0);
            p.t("Qualified Zalo Video ad roots: constructor and native bind after-hooks");
        }
    }

    private static void callConfirm(HookPath p) {
        String pre = DexKitCallConfirmFingerprint.PREFIX;
        p.c(pre + "presenter_class", "<chat presenter>")
                .m(pre + "make_call_method", "<make call>", "()").t("/")
                .d(p.s(pre + "group_call_method", "<group call>") + "()").t("/")
                .d(p.s(pre + "join_group_call_method", "<join group call>") + "()");
    }

    private static void conversationProtection(HookPath p) {
        p.t("Window#setFlags()/addFlags() + ")
                .c(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_CLASS, "<screenshot guard>")
                .m(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_METHOD, "<guard>", "(boolean)")
                .t(" + ");
        sponsored(p);
    }

    private static void quickMessageLimits(HookPath p) {
        p.c(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_CLASS, "<quick-message store>")
                .m(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_METHOD, "<cap check>", "()Z").t(" + ")
                .c(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_CLASS, "<quick-message limit>")
                .m(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_METHOD, "<limit>", "()I");
    }
}
