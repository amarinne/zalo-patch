package com.ez.zalopatch.xposed.features;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** Pure-JVM policy for statically verified UI-nag suppression surfaces. */
final class UiNagsPolicy {
    static final String BADGE_CLASS = "com.zing.zalo.zdesign.component.Badge";
    static final String DISCOVERY_REDDOT_TRACKING_ID = "discovery_reddot_tabbar";

    static final String INBOX_SUGGEST_FRIEND_VIEW =
            "com.zing.zalo.ui.moduleview.message.SuggestFriendItemModuleView";
    static final String FEED_SUGGEST_FRIENDS_VIEW =
            "com.zing.zalo.social.presentation.timeline.components.suggest.FeedItemSuggestFriends";
    static final String FEED_SUGGEST_FRIEND_PAGE_VIEW =
            "com.zing.zalo.social.presentation.timeline.components.suggest.FeedItemSuggestFriendPage";

    static final String KEY_BIRTHDAY_BANNER_CHAT = "contacttab@birthdayhub@enable_banner_tab_chat";
    static final String KEY_BIRTHDAY_REDDOT = "contacttab@birthdayhub@enable_reddot_birthday";
    static final String KEY_BIRTHDAY_REDDOT_CONTACTS =
            "contacttab@birthdayhub@enable_reddot_tab_contacts";
    static final String KEY_CHAT_SELECT_TEXT_ONBOARDING = "features@chat@select_text_onboarding";
    static final String KEY_CHAT_VIDEO_HD_ONBOARDING = "chat@video@showHdOnboardEnable";
    static final String KEY_CONTACT_TAB_TOOLTIP_ONBOARD = "contacttab@show_tooltip_onboard";

    private static final Set<String> SUPPRESSED_REMOTE_CONFIG_KEYS =
            Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
                    KEY_BIRTHDAY_BANNER_CHAT,
                    KEY_BIRTHDAY_REDDOT,
                    KEY_BIRTHDAY_REDDOT_CONTACTS,
                    KEY_CHAT_SELECT_TEXT_ONBOARDING,
                    KEY_CHAT_VIDEO_HD_ONBOARDING,
                    KEY_CONTACT_TAB_TOOLTIP_ONBOARD)));

    private UiNagsPolicy() {
    }

    static boolean isSuppressedRemoteConfigKey(String key) {
        return key != null && SUPPRESSED_REMOTE_CONFIG_KEYS.contains(key);
    }

    static boolean isDiscoveryRedDotTrackingId(String trackingId) {
        return DISCOVERY_REDDOT_TRACKING_ID.equals(trackingId);
    }

    static String labelForRemoteConfigKey(String key) {
        if (KEY_BIRTHDAY_BANNER_CHAT.equals(key)) {
            return "Birthday Hub chat banner";
        }
        if (KEY_BIRTHDAY_REDDOT.equals(key) || KEY_BIRTHDAY_REDDOT_CONTACTS.equals(key)) {
            return "Birthday Hub red dot";
        }
        if (KEY_CHAT_SELECT_TEXT_ONBOARDING.equals(key)
                || KEY_CHAT_VIDEO_HD_ONBOARDING.equals(key)) {
            return "Chat onboarding tooltip";
        }
        if (KEY_CONTACT_TAB_TOOLTIP_ONBOARD.equals(key)) {
            return "Contacts onboarding tooltip";
        }
        return "";
    }
}
