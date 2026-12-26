package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitAdtimaFingerprint;
import com.ez.zalopatch.DexKitCallConfirmFingerprint;
import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.DexKitChatLimitsFingerprint;
import com.ez.zalopatch.DexKitConversationProtectionFingerprint;
import com.ez.zalopatch.DexKitInboxFingerprint;
import com.ez.zalopatch.DexKitMeFingerprint;
import com.ez.zalopatch.DexKitMiniChatFingerprint;
import com.ez.zalopatch.DexKitNotificationFingerprint;
import com.ez.zalopatch.DexKitOriginalPhotoFingerprint;
import com.ez.zalopatch.DexKitPasscodeFingerprint;
import com.ez.zalopatch.DexKitReactionSendFingerprint;
import com.ez.zalopatch.DexKitRecallFingerprint;
import com.ez.zalopatch.DexKitRemoteConfigFingerprint;
import com.ez.zalopatch.DexKitSaveMediaFingerprint;
import com.ez.zalopatch.DexKitStoryAdFingerprint;
import com.ez.zalopatch.DexKitStoryFingerprint;
import com.ez.zalopatch.DexKitTelemetryFingerprint;
import com.ez.zalopatch.DexKitTranslationFingerprint;
import com.ez.zalopatch.DexKitUpdatePopupsFingerprint;
import com.ez.zalopatch.DexKitVideoAdsFingerprint;
import com.ez.zalopatch.DexKitWebviewFingerprint;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** Every symbol family the hooks arm on, in report order, with the DexKit anchors it owns. */
@NullMarked
@SuppressWarnings("ImmutableEnumChecker")
enum PreflightFamily {
    INBOX_MEDIA("inbox_media"),
    INBOX_CATEGORIES("inbox_categories", DexKitInboxFingerprint.ANCHOR_CATEGORY_FIELD),
    ME("me", DexKitMeFingerprint.ANCHOR_BUILDER, DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE),
    BOTTOM_TABS("bottom_tabs"),
    ZINSTANT_MESSAGE("zinstant_message"),
    ZINSTANT_FEED("zinstant_feed"),
    STATUS_PRIVACY_SEEN("status_privacy_seen"),
    STATUS_PRIVACY_TYPING("status_privacy_typing"),
    STATUS_PRIVACY_ONLINE("status_privacy_online", DexKitChatFingerprint.ONLINE_ANCHORS),
    STORY_SEEN("story_seen", DexKitStoryFingerprint.ANCHOR_SEEN_CLASS,
            DexKitStoryFingerprint.ANCHOR_SEEN_METHOD),
    STORY_SUGGESTED("story_suggested", DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS,
            DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD),
    PASSCODE_GRACE("passcode_grace", DexKitPasscodeFingerprint.ANCHOR_READER_CLASS,
            DexKitPasscodeFingerprint.ANCHOR_READER_METHOD,
            DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS,
            DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD),
    BACKUP_SCHEDULED("backup_scheduled", DexKitPasscodeFingerprint.ANCHOR_BACKUP_CLASS,
            DexKitPasscodeFingerprint.ANCHOR_BACKUP_METHOD),
    WEBVIEW_EXTERNALIZE("webview_externalize", DexKitWebviewFingerprint.ANCHOR_REDIRECT,
            DexKitWebviewFingerprint.ANCHOR_COMPANION, DexKitWebviewFingerprint.ANCHOR_DISPATCH),
    TELEMETRY_DAO("telemetry_dao", DexKitTelemetryFingerprint.ANCHOR_EVENT_ACCESSOR,
            DexKitTelemetryFingerprint.ANCHOR_SCREEN_ACCESSOR,
            DexKitTelemetryFingerprint.ANCHOR_SESSION_ACCESSOR,
            DexKitTelemetryFingerprint.ANCHOR_VIEW_ACCESSOR),
    REMOTE_CONFIG("remote_config", DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS,
            DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD),
    CALL_RECORDING("call_recording"),
    INBOX_ROWS("inbox_rows"),
    BOTTOM_TABS_SYMBOLS("bottom_tabs_symbols"),
    CHAT_REACTION("chat_reaction"),
    ZINSTANT_NETWORK("zinstant_network"),
    ZINSTANT_SCRIPT("zinstant_script"),
    ORIGINAL_PHOTO("original_photo", DexKitOriginalPhotoFingerprint::bind,
            DexKitOriginalPhotoFingerprint.ANCHORS),
    ADTIMA("adtima", DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS,
            DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD,
            DexKitAdtimaFingerprint.TRACKING_GATE_CLASS,
            DexKitAdtimaFingerprint.TRACKING_GATE_METHOD),
    STORY_ADS("story_ads", DexKitStoryAdFingerprint.ANCHOR_CLASS, DexKitStoryAdFingerprint.ANCHOR_BIND),
    REACTION_SEND("reaction_send", DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS,
            DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD,
            DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS,
            DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD),
    RECALL("recall", DexKitRecallFingerprint.paths()),
    MINI_CHAT("mini_chat", DexKitMiniChatFingerprint::bind, DexKitMiniChatFingerprint.paths()),
    TRANSLATION("translation", DexKitTranslationFingerprint::bind, DexKitTranslationFingerprint.paths()),
    NOTIFICATIONS("notifications", DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS),
    UPDATE_POPUPS("update_popups", DexKitUpdatePopupsFingerprint.ANCHORS),
    CALL_CONFIRM("call_confirm", DexKitCallConfirmFingerprint::bind, DexKitCallConfirmFingerprint.paths()),
    CONVERSATION_PROTECTION("conversation_protection", DexKitConversationProtectionFingerprint::bind,
            DexKitConversationProtectionFingerprint.paths()),
    CHAT_LIMITS("chat_limits", DexKitChatLimitsFingerprint::bind, DexKitChatLimitsFingerprint.paths()),
    SAVE_MEDIA("save_media", DexKitSaveMediaFingerprint::bind, DexKitSaveMediaFingerprint.paths()),
    VIDEO_ADS_OUTSTREAM(DexKitVideoAdsFingerprint.Route.OUTSTREAM),
    VIDEO_ADS_TEMPLATE(DexKitVideoAdsFingerprint.Route.TEMPLATE),
    VIDEO_ADS_NATIVE(DexKitVideoAdsFingerprint.Route.NATIVE),
    VIDEO_ADS_PHOTO_ITEM(DexKitVideoAdsFingerprint.Route.PHOTO_ITEM),
    VIDEO_ADS_VIDEO_ITEM(DexKitVideoAdsFingerprint.Route.VIDEO_ITEM);

    interface Binder {
        Object bind(Map<String, String> descriptors, ClassLoader loader) throws Exception;
    }

    final String id;
    final DexKitVideoAdsFingerprint.@Nullable Route videoRoute;
    final @Nullable Binder binder;
    private final String[] anchors;

    PreflightFamily(String id, String... anchors) {
        this(id, null, null, anchors);
    }

    PreflightFamily(String id, List<String> anchors) {
        this(id, null, null, anchors.toArray(new String[0]));
    }

    PreflightFamily(String id, Binder binder, List<String> anchors) {
        this(id, binder, null, anchors.toArray(new String[0]));
    }

    PreflightFamily(DexKitVideoAdsFingerprint.Route route) {
        this(route.family(), null, route, route.anchors());
    }

    PreflightFamily(String id, @Nullable Binder binder, DexKitVideoAdsFingerprint.@Nullable Route route,
                    String[] anchors) {
        this.id = id;
        this.binder = binder;
        this.videoRoute = route;
        this.anchors = anchors;
    }

    static PreflightFamily of(DexKitVideoAdsFingerprint.Route route) {
        for (PreflightFamily family : values()) if (family.videoRoute == route) return family;
        throw new IllegalArgumentException(route.id);
    }

    String[] anchors() {
        return anchors.clone();
    }
}
