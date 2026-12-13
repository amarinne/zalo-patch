package com.ez.zalopatch.xposed.core;

import android.content.Context;

import com.ez.zalopatch.BottomTabsArrays;
import com.ez.zalopatch.DexKitAdtimaFingerprint;
import com.ez.zalopatch.DexKitBottomTabsFingerprint;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitCallConfirmFingerprint;
import com.ez.zalopatch.DexKitCallFingerprint;
import com.ez.zalopatch.DexKitCallPeerFingerprint;
import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.DexKitChatLimitsFingerprint;
import com.ez.zalopatch.DexKitConversationProtectionFingerprint;
import com.ez.zalopatch.DexKitDeletedGroupFingerprint;
import com.ez.zalopatch.DexKitInboxFingerprint;
import com.ez.zalopatch.DexKitMeFingerprint;
import com.ez.zalopatch.DexKitMediaFingerprint;
import com.ez.zalopatch.DexKitMiniChatFingerprint;
import com.ez.zalopatch.DexKitNotificationFingerprint;
import com.ez.zalopatch.DexKitOriginalPhotoFingerprint;
import com.ez.zalopatch.DexKitOverlay;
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
import com.ez.zalopatch.HashUtils;
import com.ez.zalopatch.HostPackages;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class DexKitOverlayPreflight {
    private DexKitOverlayPreflight() {
    }

    /** Per-family arming computed from one overlay; single source of truth. */
    static final class FamilyStates {
        final java.util.EnumMap<DexKitVideoAdsFingerprint.Route, Boolean> videoAds =
                new java.util.EnumMap<>(DexKitVideoAdsFingerprint.Route.class);
        boolean webview;
        boolean originalPhoto;
        boolean passcode;
        boolean backup;
        boolean telemetry;
        boolean remoteConfig;
        boolean bottomTabs;
        boolean me;
        boolean inboxCategories;
        boolean statusPrivacySeen;
        boolean statusPrivacyTyping;
        boolean statusPrivacyOnline;
        boolean storySeen;
        boolean storySuggested;
        boolean zinstantMessage;
        boolean zinstantFeed;
        boolean adtima;
        boolean storyAds;
        boolean reactionSend;
        boolean recall;
        boolean translation;
        boolean notifications;
        boolean updatePopups;
        boolean callConfirm;
        boolean conversationProtection;
        boolean chatLimits;
        boolean saveMedia;
    }

    /**
     * Computes per-family arming for an overlay. Sponsored placements
     * additionally require an exact-profile reader or the current host's unique
     * two-key DexKit match; a neighbouring shape alone is never semantic proof.
     */
    static FamilyStates familyStates(SymbolProfile overlay, ClassLoader loader,
                                      Map<String, String> extended,
                                      SymbolProfile exact) {
        FamilyStates states = new FamilyStates();
        if (overlay == null) {
            return states;
        }
        try {
            SymbolPreflight.Result checked = SymbolPreflight.inspect(overlay, loader);
            states.videoAds.putAll(checked.videoAds);
            states.webview = checked.webviewExternalize;
            states.statusPrivacySeen = checked.statusPrivacySeen;
            states.statusPrivacyTyping = checked.statusPrivacyTyping;
            states.statusPrivacyOnline = checked.statusPrivacyOnline
                    && anchorsQualified(exact, overlay, extended,
                    DexKitChatFingerprint.ONLINE_ANCHORS.toArray(new String[0]));
            states.storySeen = checked.storySeen && anchorsQualified(exact, overlay, extended,
                    DexKitStoryFingerprint.ANCHOR_SEEN_CLASS, DexKitStoryFingerprint.ANCHOR_SEEN_METHOD);
            states.storySuggested = checked.storySuggested && anchorsQualified(exact, overlay, extended,
                    DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS,
                    DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD);
            states.backup = checked.backupScheduled;
            states.originalPhoto = checked.originalPhoto && anchorsQualified(exact, overlay, extended,
                    DexKitOriginalPhotoFingerprint.ANCHORS.toArray(new String[0]));
            states.telemetry = checked.telemetryDao;
            states.remoteConfig = checked.remoteConfig
                    && anchorsQualified(exact, overlay, extended,
                    DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS,
                    DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD);
            states.bottomTabs = checked.bottomTabs && DexKitBottomTabsResolver.tabsLiveChecks(loader, extended);
            states.zinstantMessage = checked.zinstantMessage;
            states.zinstantFeed = checked.zinstantFeed;
            states.adtima = checked.adtima && anchorsQualified(exact, overlay, extended,
                    DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS,
                    DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD,
                    DexKitAdtimaFingerprint.TRACKING_GATE_CLASS,
                    DexKitAdtimaFingerprint.TRACKING_GATE_METHOD);
            states.storyAds = checked.storyAds;
            states.reactionSend = checked.reactionSend
                    && anchorsQualified(exact, overlay, extended,
                    DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS,
                    DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD,
                    DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS,
                    DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD);
            states.recall = checked.recall
                    && anchorsQualified(exact, overlay, extended,
                    DexKitRecallFingerprint.paths().toArray(new String[0]));
            states.translation = checked.translation
                    && anchorsQualified(exact, overlay, extended,
                    DexKitTranslationFingerprint.paths().toArray(new String[0]));
            states.notifications = checked.notifications
                    && anchorsQualified(exact, overlay, extended,
                    DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS);
            states.updatePopups = checked.updatePopups
                    && anchorsQualified(exact, overlay, extended,
                    DexKitUpdatePopupsFingerprint.ANCHORS.toArray(new String[0]));
            states.callConfirm = checked.callConfirm
                    && anchorsQualified(exact, overlay, extended,
                    DexKitCallConfirmFingerprint.paths().toArray(new String[0]));
            states.conversationProtection = checked.conversationProtection
                    && anchorsQualified(exact, overlay, extended,
                    DexKitConversationProtectionFingerprint.paths().toArray(new String[0]));
            states.chatLimits = checked.chatLimits
                    && anchorsQualified(exact, overlay, extended,
                    DexKitChatLimitsFingerprint.paths().toArray(new String[0]));
            states.saveMedia = checked.saveMedia
                    && anchorsQualified(exact, overlay, extended,
                    DexKitSaveMediaFingerprint.paths().toArray(new String[0]));
            if (checked.me) {
                states.me = true;
            } else if (extended != null) {
                java.util.List<String> builderErrors = new java.util.ArrayList<>();
                states.me = SymbolPreflight.checkDexkitMeBuilder(loader,
                        extended.get(DexKitMeFingerprint.ANCHOR_BUILDER), builderErrors);
            }
            if (checked.inboxCategories) {
                states.inboxCategories = true;
            } else if (extended != null) {
                java.util.List<String> categoryErrors = new java.util.ArrayList<>();
                states.inboxCategories = SymbolPreflight.checkDexkitInboxCategory(loader,
                        extended.get(DexKitInboxFingerprint.ANCHOR_CATEGORY_FIELD),
                        categoryErrors);
            }
            states.passcode = checked.passcodeGrace;
        } catch (Throwable ignored) {
        }
        return states;
    }

    /** New routes require exact bindings or discovery tied to this host, beyond neighbour shape. */
    static boolean anchorsQualified(SymbolProfile exact,
            SymbolProfile overlay, Map<String, String> extended, String... anchors) {
        JSONObject exactSymbols = exact != null && exact.valid && exact.root != null
                ? exact.root.optJSONObject("symbols") : null;
        JSONObject composedSymbols = overlay != null && overlay.valid && overlay.root != null
                ? overlay.root.optJSONObject("symbols") : null;
        return DexKitOverlay.qualifiesBindings(exactSymbols, composedSymbols, extended, anchors);
    }

    static JSONObject composeSymbols(SymbolProfile exact,
            SymbolProfile fallback, Map<String, String> descriptors,
            String adBind, String feedBind) {
        JSONObject exactSymbols = exact != null && exact.valid && exact.root != null
                ? exact.root.optJSONObject("symbols") : null;
        JSONObject neighborSymbols = fallback != null && fallback.valid && fallback.root != null
                ? fallback.root.optJSONObject("symbols") : null;
        return DexKitOverlay.compose(exactSymbols, neighborSymbols, descriptors, adBind, feedBind);
    }

    /**
     * Drops candidate descriptors whose family fails structural preflight on the
     * merged overlay. Family coherence: each family arms together or not at all.
     */
    static Map<String, String> preflightFilter(Context context,
            DexKitScanTransport.HostIdentity host, ClassLoader loader, DexKitCache.Entry entry,
            SymbolProfile exact, SymbolProfile fallback) {
        return preflightFilter(context, null, host, loader, entry, exact, fallback);
    }

    static Map<String, String> preflightFilter(Context context, String signerOverride,
            DexKitScanTransport.HostIdentity host, ClassLoader loader, DexKitCache.Entry entry,
            SymbolProfile exact, SymbolProfile fallback) {
        Map<String, String> kept = new LinkedHashMap<>(entry.extended);
        dropIncompleteFamily(kept, DexKitMiniChatFingerprint.paths().toArray(new String[0]));
        if (kept.containsKey(DexKitMiniChatFingerprint.PREFIX + "task_class")) {
            try {
                DexKitMiniChatFingerprint.bind(kept, loader);
            } catch (Throwable rejected) {
                for (String path : DexKitMiniChatFingerprint.paths()) kept.remove(path);
            }
        }
        dropIncompleteFamily(kept, DexKitTranslationFingerprint.paths().toArray(new String[0]));
        if (kept.containsKey(DexKitTranslationFingerprint.PREFIX + "slot_class")) {
            try {
                DexKitTranslationFingerprint.bind(kept, loader);
            } catch (Throwable rejected) {
                for (String path : DexKitTranslationFingerprint.paths()) kept.remove(path);
            }
        }
        dropIncompleteFamily(kept, DexKitCallConfirmFingerprint.paths().toArray(new String[0]));
        if (kept.containsKey(DexKitCallConfirmFingerprint.PREFIX + "presenter_class")) {
            try {
                DexKitCallConfirmFingerprint.bind(kept, loader);
            } catch (Throwable rejected) {
                for (String path : DexKitCallConfirmFingerprint.paths()) kept.remove(path);
            }
        }
        dropIncompleteFamily(kept, DexKitConversationProtectionFingerprint.paths().toArray(new String[0]));
        if (kept.containsKey(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_CLASS)) {
            try {
                DexKitConversationProtectionFingerprint.bind(kept, loader);
            } catch (Throwable rejected) {
                for (String path : DexKitConversationProtectionFingerprint.paths()) kept.remove(path);
            }
        }
        dropIncompleteFamily(kept, DexKitChatLimitsFingerprint.paths().toArray(new String[0]));
        if (kept.containsKey(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_CLASS)) {
            try {
                DexKitChatLimitsFingerprint.bind(kept, loader);
            } catch (Throwable rejected) {
                for (String path : DexKitChatLimitsFingerprint.paths()) kept.remove(path);
            }
        }
        dropIncompleteFamily(kept, DexKitSaveMediaFingerprint.paths().toArray(new String[0]));
        if (kept.containsKey(DexKitSaveMediaFingerprint.ANCHOR_MENU_ITEM_FACTORY_CLASS)) {
            try {
                DexKitSaveMediaFingerprint.bind(kept, loader);
            } catch (Throwable rejected) {
                for (String path : DexKitSaveMediaFingerprint.paths()) kept.remove(path);
            }
        }
        dropIncompleteFamily(kept, DexKitWebviewFingerprint.ANCHOR_REDIRECT,
                DexKitWebviewFingerprint.ANCHOR_COMPANION, DexKitWebviewFingerprint.ANCHOR_DISPATCH);
        dropIncompleteFamily(kept, DexKitStoryAdFingerprint.ANCHOR_CLASS, DexKitStoryAdFingerprint.ANCHOR_BIND);
        dropIf(kept.containsKey(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS)
                && !SymbolPreflight.checkDexkitNotifications(loader,
                        kept.get(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS),
                        new ArrayList<>()),
                kept, DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS);
        dropIf(kept.containsKey(DexKitStoryAdFingerprint.ANCHOR_CLASS)
                && !SymbolPreflight.checkDexkitStoryAds(loader,
                        kept.get(DexKitStoryAdFingerprint.ANCHOR_CLASS),
                        kept.get(DexKitStoryAdFingerprint.ANCHOR_BIND), new ArrayList<>()),
                kept, DexKitStoryAdFingerprint.ANCHOR_CLASS, DexKitStoryAdFingerprint.ANCHOR_BIND);
        dropIncompleteFamily(kept, DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS,
                DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD,
                DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS,
                DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD);
        dropIncompleteFamily(kept, DexKitRecallFingerprint.paths().toArray(new String[0]));
        dropIf(DexKitReactionSendFingerprint.complete(kept)
                && !DexKitReactionSendFingerprint.checkShape(loader,
                        kept.get(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS),
                        kept.get(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD),
                        kept.get(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS),
                        kept.get(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD),
                        new ArrayList<>()),
                kept, DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS,
                DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD,
                DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS,
                DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD);
        dropIncompleteFamily(kept, DexKitPasscodeFingerprint.ANCHOR_READER_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_READER_METHOD);
        dropIncompleteFamily(kept, DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD);
        dropIncompleteFamily(kept, DexKitPasscodeFingerprint.ANCHOR_BACKUP_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_BACKUP_METHOD);
        dropIncompleteFamily(kept, DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS,
                DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD);
        dropIncompleteFamily(kept, DexKitTelemetryFingerprint.ANCHOR_EVENT_ACCESSOR,
                DexKitTelemetryFingerprint.ANCHOR_SCREEN_ACCESSOR,
                DexKitTelemetryFingerprint.ANCHOR_SESSION_ACCESSOR,
                DexKitTelemetryFingerprint.ANCHOR_VIEW_ACCESSOR);
        if (!tabsLeavesComplete(kept)) {
            dropBottomTabsLeaves(kept);
        } else if (kept.containsKey(DexKitBottomTabsFingerprint.ANCHOR_CONSUMER_ADAPTERS)
                && !consumerAdaptersOk(loader, kept.get(DexKitBottomTabsFingerprint.ANCHOR_CONSUMER_ADAPTERS))) {
            kept.remove(DexKitBottomTabsFingerprint.ANCHOR_CONSUMER_ADAPTERS);
        }
        dropIncompleteFamily(kept, DexKitInboxFingerprint.ANCHOR_CATEGORY_FIELD);
        dropIncompleteFamily(kept, DexKitUpdatePopupsFingerprint.ANCHORS.toArray(new String[0]));
        if (kept.containsKey(DexKitInboxFingerprint.ANCHOR_UID_FIELD)) {
            try {
                java.lang.reflect.Field uid = Class.forName(DexKitInboxFingerprint.CONVERSATION_CLASS, false, loader)
                        .getDeclaredField(kept.get(DexKitInboxFingerprint.ANCHOR_UID_FIELD));
                if (uid.getType() != String.class || java.lang.reflect.Modifier.isStatic(uid.getModifiers())) {
                    kept.remove(DexKitInboxFingerprint.ANCHOR_UID_FIELD);
                }
            } catch (Throwable ignored) {
                kept.remove(DexKitInboxFingerprint.ANCHOR_UID_FIELD);
            }
        }
        if (kept.containsKey(DexKitInboxFingerprint.ANCHOR_DPN_FIELD)) {
            try {
                java.lang.reflect.Field dpn = Class.forName(DexKitInboxFingerprint.CONVERSATION_CLASS, false, loader)
                        .getDeclaredField(kept.get(DexKitInboxFingerprint.ANCHOR_DPN_FIELD));
                if (dpn.getType() != String.class || java.lang.reflect.Modifier.isStatic(dpn.getModifiers())) {
                    kept.remove(DexKitInboxFingerprint.ANCHOR_DPN_FIELD);
                }
            } catch (Throwable ignored) {
                kept.remove(DexKitInboxFingerprint.ANCHOR_DPN_FIELD);
            }
        }
        dropIf(kept.containsKey(DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS)
                && !SymbolPreflight.checkDexkitCallPeer(loader,
                        kept.get(DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS),
                        kept.get(DexKitCallPeerFingerprint.ANCHOR_ACCESSOR),
                        kept.get(DexKitCallPeerFingerprint.ANCHOR_CONTAINER),
                        kept.get(DexKitCallPeerFingerprint.ANCHOR_HANDLE), new ArrayList<>()),
                kept, DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS,
                DexKitCallPeerFingerprint.ANCHOR_ACCESSOR,
                DexKitCallPeerFingerprint.ANCHOR_CONTAINER, DexKitCallPeerFingerprint.ANCHOR_HANDLE);
        dropIf(kept.containsKey(DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS)
                && !SymbolPreflight.checkDexkitCallCallback(loader,
                        kept.get(DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS), new ArrayList<>()),
                kept, DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS);
        dropIncompleteFamily(kept, DexKitMediaFingerprint.ANCHOR_STATE_CLASS,
                DexKitMediaFingerprint.ANCHOR_CLASSIFIER_CLASS, DexKitMediaFingerprint.ANCHOR_CLASSIFIER_METHOD);
        dropIf(kept.containsKey(DexKitMediaFingerprint.ANCHOR_STATE_CLASS)
                && !SymbolPreflight.checkDexkitMediaState(loader,
                        kept.get(DexKitMediaFingerprint.ANCHOR_STATE_CLASS),
                        kept.get(DexKitMediaFingerprint.ANCHOR_CLASSIFIER_CLASS),
                        kept.get(DexKitMediaFingerprint.ANCHOR_CLASSIFIER_METHOD), new ArrayList<>()),
                kept, DexKitMediaFingerprint.ANCHOR_STATE_CLASS,
                DexKitMediaFingerprint.ANCHOR_CLASSIFIER_CLASS, DexKitMediaFingerprint.ANCHOR_CLASSIFIER_METHOD);
        dropIncompleteFamily(kept, DexKitDeletedGroupFingerprint.ANCHOR_CLASS,
                DexKitDeletedGroupFingerprint.ANCHOR_FIELD, DexKitDeletedGroupFingerprint.ANCHOR_CHECK);
        dropIf(kept.containsKey(DexKitDeletedGroupFingerprint.ANCHOR_CLASS)
                && !SymbolPreflight.checkDexkitDeletedGroup(loader,
                        kept.get(DexKitDeletedGroupFingerprint.ANCHOR_CLASS),
                        kept.get(DexKitDeletedGroupFingerprint.ANCHOR_FIELD),
                        kept.get(DexKitDeletedGroupFingerprint.ANCHOR_CHECK), new ArrayList<>()),
                kept, DexKitDeletedGroupFingerprint.ANCHOR_CLASS,
                DexKitDeletedGroupFingerprint.ANCHOR_FIELD, DexKitDeletedGroupFingerprint.ANCHOR_CHECK);
        dropIncompleteFamily(kept, DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS,
                DexKitChatFingerprint.ANCHOR_ACK_METHOD);
        dropIf(!kept.containsKey(DexKitChatFingerprint.ANCHOR_TYPING_METHOD),
                kept, DexKitChatFingerprint.ANCHOR_TYPING_CLASS);
        dropIf(kept.containsKey(DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE)
                && !meFullZinstantPredicateOk(loader, kept.get(DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE)),
                kept, DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE);
        dropIncompleteFamily(kept, DexKitChatFingerprint.ANCHOR_MANAGER, DexKitChatFingerprint.ANCHOR_ACK_CLASS,
                DexKitChatFingerprint.ANCHOR_ACK_TYPE, DexKitChatFingerprint.ANCHOR_SINGLE,
                DexKitChatFingerprint.ANCHOR_BATCH);
        dropIncompleteFamily(kept, DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS,
                DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD,
                DexKitAdtimaFingerprint.TRACKING_GATE_CLASS, DexKitAdtimaFingerprint.TRACKING_GATE_METHOD);
        dropIf(!chatQueueOk(loader, kept), kept, DexKitChatFingerprint.ANCHOR_MANAGER,
                DexKitChatFingerprint.ANCHOR_ACK_CLASS, DexKitChatFingerprint.ANCHOR_ACK_TYPE,
                DexKitChatFingerprint.ANCHOR_SINGLE, DexKitChatFingerprint.ANCHOR_BATCH);
        filterStoryRequest(loader, kept, false);
        filterStoryRequest(loader, kept, true);
        dropIncompleteFamily(kept, DexKitOriginalPhotoFingerprint.ANCHORS.toArray(new String[0]));
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            dropIncompleteFamily(kept, route.anchors());
            dropIf(kept.containsKey(route.anchor("view_class"))
                    && !VideoAdsTargets.check(loader, route, kept, new ArrayList<>()),
                    kept, route.anchors());
        }
        if (kept.isEmpty()) {
            return kept;
        }
        // Scan-time and warm activation must validate the same precedence tree.
        JSONObject merged = composeSymbols(exact, fallback, kept,
                entry.adBind, entry.feedBind);
        SymbolProfile overlay = SymbolSchema.dexkitOverlayForHooks(
                DexKitOverlay.buildProfile(host.versionCode, entry.codeDigest,
                        signerOverride != null && !signerOverride.isEmpty() ? signerOverride : signerSha256(context),
                        merged, "static-verified"),
                host.versionCode);
        FamilyStates states = overlay == null
                ? new FamilyStates() : familyStates(overlay, loader, kept, exact);
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            boolean ok = overlay != null && Boolean.TRUE.equals(states.videoAds.get(route))
                    && anchorsQualified(exact, overlay, kept, route.anchors());
            dropIf(!ok, kept, route.anchors());
        }
        dropIf(!states.originalPhoto, kept, DexKitOriginalPhotoFingerprint.ANCHORS);
        dropIf(!states.webview, kept, DexKitWebviewFingerprint.ANCHOR_REDIRECT,
                DexKitWebviewFingerprint.ANCHOR_COMPANION, DexKitWebviewFingerprint.ANCHOR_DISPATCH);
        dropIf(!states.passcode, kept, DexKitPasscodeFingerprint.ANCHOR_READER_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_READER_METHOD,
                DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD);
        dropIf(!states.backup, kept, DexKitPasscodeFingerprint.ANCHOR_BACKUP_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_BACKUP_METHOD);
        dropIf(!states.remoteConfig, kept, DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS,
                DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD);
        dropIf(!states.telemetry, kept, DexKitTelemetryFingerprint.ANCHOR_EVENT_ACCESSOR,
                DexKitTelemetryFingerprint.ANCHOR_SCREEN_ACCESSOR,
                DexKitTelemetryFingerprint.ANCHOR_SESSION_ACCESSOR,
                DexKitTelemetryFingerprint.ANCHOR_VIEW_ACCESSOR);
        if (!states.bottomTabs) dropBottomTabsLeaves(kept);
        dropIf(!states.me, kept, DexKitMeFingerprint.ANCHOR_BUILDER,
                DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE);
        dropIf(!states.inboxCategories, kept, DexKitInboxFingerprint.ANCHOR_CATEGORY_FIELD);
        dropIf(!states.storySeen, kept, DexKitStoryFingerprint.ANCHOR_SEEN_CLASS,
                DexKitStoryFingerprint.ANCHOR_SEEN_METHOD);
        dropIf(!states.storySuggested, kept, DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS,
                DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD);
        dropIf(!states.adtima, kept, DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS,
                DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD,
                DexKitAdtimaFingerprint.TRACKING_GATE_CLASS,
                DexKitAdtimaFingerprint.TRACKING_GATE_METHOD);
        dropIf(!states.storyAds, kept, DexKitStoryAdFingerprint.ANCHOR_CLASS,
                DexKitStoryAdFingerprint.ANCHOR_BIND);
        dropIf(!states.notifications, kept,
                DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS);
        dropIf(!states.reactionSend, kept, DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS,
                DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD,
                DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS,
                DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD);
        dropIf(!states.recall, kept, DexKitRecallFingerprint.paths());
        dropIf(!states.updatePopups, kept, DexKitUpdatePopupsFingerprint.ANCHORS);
        dropIf(!states.callConfirm, kept, DexKitCallConfirmFingerprint.paths());
        dropIf(!states.conversationProtection, kept, DexKitConversationProtectionFingerprint.paths());
        dropIf(!states.chatLimits, kept, DexKitChatLimitsFingerprint.paths());
        dropIf(!states.saveMedia, kept, DexKitSaveMediaFingerprint.paths());
        boolean chatAckOk = chatAckOk(loaderOf(host), kept);
        boolean chatTypingOk = chatTypingOk(loaderOf(host), kept);
        dropIf(!chatAckOk, kept,
                DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS,
                DexKitChatFingerprint.ANCHOR_ACK_METHOD);
        dropIf(!chatTypingOk, kept,
                DexKitChatFingerprint.ANCHOR_TYPING_CLASS,
                DexKitChatFingerprint.ANCHOR_TYPING_METHOD);
        dropIncompleteFamily(kept,
                DexKitChatFingerprint.ONLINE_ANCHORS.toArray(new String[0]));
        dropIf(!states.statusPrivacyOnline, kept, DexKitChatFingerprint.ONLINE_ANCHORS);
        return kept;
    }

    private static void dropIf(boolean drop, Map<String, String> kept, String... anchors) {
        if (drop) {
            for (String anchor : anchors) kept.remove(anchor);
        }
    }

    private static void dropIf(boolean drop, Map<String, String> kept, Iterable<String> anchors) {
        if (drop) {
            for (String anchor : anchors) kept.remove(anchor);
        }
    }

    private static void filterStoryRequest(ClassLoader loader, Map<String, String> kept,
                                            boolean suggested) {
        String owner = suggested ? DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS
                : DexKitStoryFingerprint.ANCHOR_SEEN_CLASS;
        String method = suggested ? DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD
                : DexKitStoryFingerprint.ANCHOR_SEEN_METHOD;
        try {
            if (DexKitStoryFingerprint.requestMethod(
                    Class.forName(kept.get(owner), false, loader), kept.get(method), suggested) != null) {
                return;
            }
        } catch (Throwable ignored) {
        }
        kept.remove(owner);
        kept.remove(method);
    }

    private static boolean chatQueueOk(ClassLoader loader, Map<String, String> descriptors) {
        try {
            Class<?> manager = Class.forName(descriptors.get(
                    DexKitChatFingerprint.ANCHOR_MANAGER), false, loader);
            Class<?> repository = Class.forName(descriptors.get(
                    DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS), false, loader);
            Map<String, String> shape = DexKitChatFingerprint.queueShape(manager, repository);
            for (String key : new String[]{DexKitChatFingerprint.ANCHOR_MANAGER,
                    DexKitChatFingerprint.ANCHOR_ACK_CLASS, DexKitChatFingerprint.ANCHOR_SINGLE,
                    DexKitChatFingerprint.ANCHOR_BATCH}) {
                if (!descriptors.containsKey(key) || !descriptors.get(key).equals(shape.get(key))) {
                    return false;
                }
            }
            java.lang.reflect.Field field = Class.forName(
                    descriptors.get(DexKitChatFingerprint.ANCHOR_ACK_CLASS), false, loader)
                    .getDeclaredField(descriptors.get(DexKitChatFingerprint.ANCHOR_ACK_TYPE));
            return field.getType() == Integer.TYPE
                    && !java.lang.reflect.Modifier.isStatic(field.getModifiers());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Live check: resolved repository declares direct seen-ack shape. */
    private static boolean chatAckOk(ClassLoader loader, Map<String, String> kept) {
        if (kept == null
                || !kept.containsKey(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS)
                || !kept.containsKey(DexKitChatFingerprint.ANCHOR_ACK_METHOD)) {
            return false;
        }
        try {
            Class<?> repository = Class.forName(
                    kept.get(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS), false, loader);
            List<String> errors = new ArrayList<>();
            SymbolPreflight.checkChatAck(repository,
                    kept.get(DexKitChatFingerprint.ANCHOR_ACK_METHOD), errors);
            return errors.isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Live check: typing owner declares the legacy or split-use-case typing shape. */
    private static boolean chatTypingOk(ClassLoader loader, Map<String, String> kept) {
        if (kept == null || !kept.containsKey(DexKitChatFingerprint.ANCHOR_TYPING_METHOD)) {
            return false;
        }
        try {
            String repositoryName = kept.get(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS);
            String typingClassName = kept.get(DexKitChatFingerprint.ANCHOR_TYPING_CLASS);
            boolean hasExplicitTypingClass = typingClassName != null && !typingClassName.isEmpty();
            if (!hasExplicitTypingClass) {
                typingClassName = repositoryName;
            }
            if (typingClassName == null || typingClassName.isEmpty()) {
                return false;
            }
            boolean splitOwner = hasExplicitTypingClass
                    && (repositoryName == null || !typingClassName.equals(repositoryName));
            Class<?> typingOwner = Class.forName(typingClassName, false, loader);
            List<String> errors = new ArrayList<>();
            SymbolPreflight.checkChatTyping(typingOwner,
                    kept.get(DexKitChatFingerprint.ANCHOR_TYPING_METHOD), splitOwner, errors);
            return errors.isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean meFullZinstantPredicateOk(ClassLoader loader, String methodName) {
        if (loader == null || methodName == null || methodName.isEmpty()) {
            return false;
        }
        try {
            Class<?> tabMe = Class.forName(DexKitMeFingerprint.OWNER_TAB_ME, false, loader);
            java.lang.reflect.Method method = tabMe.getDeclaredMethod(methodName);
            return method.getReturnType() == Boolean.TYPE
                    && !java.lang.reflect.Modifier.isStatic(method.getModifiers());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean consumerAdaptersOk(ClassLoader loader, String adapters) {
        if (loader == null || adapters == null || adapters.isEmpty()) return false;
        try {
            for (String name : adapters.split(",")) {
                if (name.isEmpty() || !BottomTabsArrays.hasTabArrayFields(
                        Class.forName(name, false, loader))) {
                    return false;
                }
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean tabsLeavesComplete(Map<String, String> kept) {
        return kept != null && DexKitBottomTabsFingerprint.complete(kept);
    }

    private static void dropBottomTabsLeaves(Map<String, String> kept) {
        if (kept != null) kept.keySet().removeIf(key -> key.startsWith("symbols.bottom_tabs."));
    }

    private static void dropIncompleteFamily(Map<String, String> kept, String... anchors) {
        for (String anchor : anchors) {
            if (!kept.containsKey(anchor)) {
                for (String a : anchors) kept.remove(a);
                return;
            }
        }
    }

    static ClassLoader loaderOf(DexKitScanTransport.HostIdentity host) {
        return host == null ? null : host.loader;
    }

    static String signerSha256(Context context) {
        try {
            android.content.pm.PackageManager manager = context.getPackageManager();
            android.content.pm.Signature[] signatures;
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                android.content.pm.PackageInfo info = manager.getPackageInfo(
                        HostPackages.target(context),
                        android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
                signatures = info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
            } else {
                signatures = manager.getPackageInfo(HostPackages.target(context),
                        android.content.pm.PackageManager.GET_SIGNATURES).signatures;
            }
            return signatures == null || signatures.length == 0
                    ? "" : HashUtils.sha256(signatures[0].toByteArray());
        } catch (Throwable ignored) {
            return "";
        }
    }
}
