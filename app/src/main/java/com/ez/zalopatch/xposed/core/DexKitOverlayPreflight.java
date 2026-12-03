package com.ez.zalopatch.xposed.core;

import android.content.Context;

import com.ez.zalopatch.DexKitAdtimaFingerprint;
import com.ez.zalopatch.DexKitBottomTabsFingerprint;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitCallFingerprint;
import com.ez.zalopatch.DexKitCallPeerFingerprint;
import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.DexKitDeletedGroupFingerprint;
import com.ez.zalopatch.DexKitInboxFingerprint;
import com.ez.zalopatch.DexKitMeFingerprint;
import com.ez.zalopatch.DexKitMediaFingerprint;
import com.ez.zalopatch.DexKitMiniChatFingerprint;
import com.ez.zalopatch.DexKitOriginalPhotoFingerprint;
import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.DexKitPasscodeFingerprint;
import com.ez.zalopatch.DexKitReactionSendFingerprint;
import com.ez.zalopatch.DexKitRecallFingerprint;
import com.ez.zalopatch.DexKitRemoteConfigFingerprint;
import com.ez.zalopatch.DexKitStoryAdFingerprint;
import com.ez.zalopatch.DexKitStoryFingerprint;
import com.ez.zalopatch.DexKitTelemetryFingerprint;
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
        boolean storySeen;
        boolean storySuggested;
        boolean zinstantMessage;
        boolean zinstantFeed;
        boolean adtima;
        boolean storyAds;
        boolean reactionSend;
        boolean recall;
    }

    /**
     * Computes per-family arming for an overlay. Passcode arms on the full setter
     * check, or on the reader alone when no setter resolved. Sponsored placements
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
            if (checked.passcodeGrace) {
                states.passcode = true;
            } else if (extended != null
                    && (!extended.containsKey(
                            DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS)
                    || !extended.containsKey(
                            DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD))) {
                // Reader-only arming: the reader was validated by shape at scan time
                // (preflightFilter) and the cache binds to the exact APK, so re-checking
                // the live class here adds no signal; the hook's runtime key guard plus
                // runGuarded are the remaining safety. A missing reader still fails.
                String readerClass = extended.get(
                        DexKitPasscodeFingerprint.ANCHOR_READER_CLASS);
                String readerMethod = extended.get(
                        DexKitPasscodeFingerprint.ANCHOR_READER_METHOD);
                XpLog.i("ZaloPatch: DexKit passcode branch checked=" + checked.passcodeGrace
                        + " readerClass=" + readerClass + " readerMethod=" + readerMethod);
                states.passcode = readerClass != null && !readerClass.isEmpty()
                        && readerMethod != null && !readerMethod.isEmpty();
            }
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
        Map<String, String> kept = new LinkedHashMap<>(entry.extended);
        dropIncompleteFamily(kept, DexKitMiniChatFingerprint.paths().toArray(new String[0]));
        if (kept.containsKey(DexKitMiniChatFingerprint.PREFIX + "task_class")) {
            try {
                DexKitMiniChatFingerprint.bind(kept, loader);
            } catch (Throwable rejected) {
                for (String path : DexKitMiniChatFingerprint.paths()) kept.remove(path);
            }
        }
        dropIncompleteFamily(kept,
                DexKitWebviewFingerprint.ANCHOR_REDIRECT,
                DexKitWebviewFingerprint.ANCHOR_COMPANION,
                DexKitWebviewFingerprint.ANCHOR_DISPATCH);
        dropIncompleteFamily(kept, DexKitStoryAdFingerprint.ANCHOR_CLASS,
                DexKitStoryAdFingerprint.ANCHOR_BIND);
        if (kept.containsKey(DexKitStoryAdFingerprint.ANCHOR_CLASS)
                && !SymbolPreflight.checkDexkitStoryAds(loader,
                        kept.get(DexKitStoryAdFingerprint.ANCHOR_CLASS),
                        kept.get(DexKitStoryAdFingerprint.ANCHOR_BIND), new ArrayList<>())) {
            kept.remove(DexKitStoryAdFingerprint.ANCHOR_CLASS);
            kept.remove(DexKitStoryAdFingerprint.ANCHOR_BIND);
        }
        dropIncompleteFamily(kept,
                DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS,
                DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD,
                DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS,
                DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD);
        dropIncompleteFamily(kept, DexKitRecallFingerprint.paths().toArray(new String[0]));
        if (DexKitReactionSendFingerprint.complete(kept)
                && !DexKitReactionSendFingerprint.checkShape(loader,
                        kept.get(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS),
                        kept.get(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD),
                        kept.get(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS),
                        kept.get(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD),
                        new ArrayList<>())) {
            kept.remove(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS);
            kept.remove(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD);
            kept.remove(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS);
            kept.remove(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD);
        }
        // Passcode arms on the reader alone when the setter is unresolvable; the
        // setter pair is kept only when fully resolved.
        dropIncompleteFamily(kept,
                DexKitPasscodeFingerprint.ANCHOR_READER_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_READER_METHOD);
        if (!kept.containsKey(DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS)
                || !kept.containsKey(DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD)) {
            kept.remove(DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS);
            kept.remove(DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD);
        }
        dropIncompleteFamily(kept,
                DexKitPasscodeFingerprint.ANCHOR_BACKUP_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_BACKUP_METHOD);
        dropIncompleteFamily(kept,
                DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS,
                DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD);
        dropIncompleteFamily(kept,
                DexKitTelemetryFingerprint.ANCHOR_EVENT_ACCESSOR,
                DexKitTelemetryFingerprint.ANCHOR_SCREEN_ACCESSOR,
                DexKitTelemetryFingerprint.ANCHOR_SESSION_ACCESSOR,
                DexKitTelemetryFingerprint.ANCHOR_VIEW_ACCESSOR);
        if (!tabsLeavesComplete(kept)) {
            dropBottomTabsLeaves(kept);
        }
        dropIncompleteFamily(kept,
                DexKitInboxFingerprint.ANCHOR_CATEGORY_FIELD);
        if (kept.containsKey(DexKitInboxFingerprint.ANCHOR_UID_FIELD)) {
            try {
                java.lang.reflect.Field uid = Class.forName(
                        DexKitInboxFingerprint.CONVERSATION_CLASS, false, loader)
                        .getDeclaredField(kept.get(DexKitInboxFingerprint.ANCHOR_UID_FIELD));
                if (uid.getType() != String.class
                        || java.lang.reflect.Modifier.isStatic(uid.getModifiers())) {
                    kept.remove(DexKitInboxFingerprint.ANCHOR_UID_FIELD);
                }
            } catch (Throwable ignored) {
                kept.remove(DexKitInboxFingerprint.ANCHOR_UID_FIELD);
            }
        }
        if (kept.containsKey(DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS)
                && !SymbolPreflight.checkDexkitCallPeer(loader,
                        kept.get(DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS),
                        kept.get(DexKitCallPeerFingerprint.ANCHOR_ACCESSOR),
                        kept.get(DexKitCallPeerFingerprint.ANCHOR_CONTAINER),
                        kept.get(DexKitCallPeerFingerprint.ANCHOR_HANDLE),
                        new java.util.ArrayList<String>())) {
            kept.remove(DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS);
            kept.remove(DexKitCallPeerFingerprint.ANCHOR_ACCESSOR);
            kept.remove(DexKitCallPeerFingerprint.ANCHOR_CONTAINER);
            kept.remove(DexKitCallPeerFingerprint.ANCHOR_HANDLE);
        }
        if (kept.containsKey(DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS)
                && !SymbolPreflight.checkDexkitCallCallback(loader,
                        kept.get(DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS),
                        new java.util.ArrayList<String>())) {
            kept.remove(DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS);
        }
        dropIncompleteFamily(kept,
                DexKitMediaFingerprint.ANCHOR_STATE_CLASS,
                DexKitMediaFingerprint.ANCHOR_CLASSIFIER_CLASS,
                DexKitMediaFingerprint.ANCHOR_CLASSIFIER_METHOD);
        if (kept.containsKey(DexKitMediaFingerprint.ANCHOR_STATE_CLASS)
                && !SymbolPreflight.checkDexkitMediaState(loader,
                        kept.get(DexKitMediaFingerprint.ANCHOR_STATE_CLASS),
                        kept.get(DexKitMediaFingerprint.ANCHOR_CLASSIFIER_CLASS),
                        kept.get(DexKitMediaFingerprint.ANCHOR_CLASSIFIER_METHOD),
                        new java.util.ArrayList<String>())) {
            kept.remove(DexKitMediaFingerprint.ANCHOR_STATE_CLASS);
            kept.remove(DexKitMediaFingerprint.ANCHOR_CLASSIFIER_CLASS);
            kept.remove(DexKitMediaFingerprint.ANCHOR_CLASSIFIER_METHOD);
        }
        dropIncompleteFamily(kept,
                DexKitDeletedGroupFingerprint.ANCHOR_CLASS,
                DexKitDeletedGroupFingerprint.ANCHOR_FIELD,
                DexKitDeletedGroupFingerprint.ANCHOR_CHECK);
        if (kept.containsKey(DexKitDeletedGroupFingerprint.ANCHOR_CLASS)
                && !SymbolPreflight.checkDexkitDeletedGroup(loader,
                        kept.get(DexKitDeletedGroupFingerprint.ANCHOR_CLASS),
                        kept.get(DexKitDeletedGroupFingerprint.ANCHOR_FIELD),
                        kept.get(DexKitDeletedGroupFingerprint.ANCHOR_CHECK),
                        new java.util.ArrayList<String>())) {
            kept.remove(DexKitDeletedGroupFingerprint.ANCHOR_CLASS);
            kept.remove(DexKitDeletedGroupFingerprint.ANCHOR_FIELD);
            kept.remove(DexKitDeletedGroupFingerprint.ANCHOR_CHECK);
        }
        dropIncompleteFamily(kept,
                DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS,
                DexKitChatFingerprint.ANCHOR_ACK_METHOD);
        if (!kept.containsKey(DexKitChatFingerprint.ANCHOR_TYPING_METHOD)) {
            kept.remove(DexKitChatFingerprint.ANCHOR_TYPING_CLASS);
        }
        if (kept.containsKey(DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE)
                && !meFullZinstantPredicateOk(loader,
                        kept.get(DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE))) {
            kept.remove(DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE);
        }
        dropIncompleteFamily(kept,
                DexKitChatFingerprint.ANCHOR_MANAGER, DexKitChatFingerprint.ANCHOR_ACK_CLASS,
                DexKitChatFingerprint.ANCHOR_ACK_TYPE, DexKitChatFingerprint.ANCHOR_SINGLE,
                DexKitChatFingerprint.ANCHOR_BATCH);
        dropIncompleteFamily(kept,
                DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS,
                DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD,
                DexKitAdtimaFingerprint.TRACKING_GATE_CLASS,
                DexKitAdtimaFingerprint.TRACKING_GATE_METHOD);
        if (!chatQueueOk(loader, kept)) {
            kept.remove(DexKitChatFingerprint.ANCHOR_MANAGER);
            kept.remove(DexKitChatFingerprint.ANCHOR_ACK_CLASS);
            kept.remove(DexKitChatFingerprint.ANCHOR_ACK_TYPE);
            kept.remove(DexKitChatFingerprint.ANCHOR_SINGLE);
            kept.remove(DexKitChatFingerprint.ANCHOR_BATCH);
        }
        filterStoryRequest(loader, kept, false);
        filterStoryRequest(loader, kept, true);
        dropIncompleteFamily(kept, DexKitOriginalPhotoFingerprint.ANCHORS.toArray(new String[0]));
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            dropIncompleteFamily(kept, route.anchors());
            if (kept.containsKey(route.anchor("view_class"))
                    && !VideoAdsTargets.check(loader, route, kept, new ArrayList<>())) {
                for (String anchor : route.anchors()) kept.remove(anchor);
            }
        }
        if (kept.isEmpty()) {
            return kept;
        }
        // Scan-time and warm activation must validate the same precedence tree.
        JSONObject merged = composeSymbols(exact, fallback, kept,
                entry.adBind, entry.feedBind);
        SymbolProfile overlay = SymbolSchema.dexkitOverlayForHooks(
                DexKitOverlay.buildProfile(host.versionCode, entry.codeDigest,
                        signerSha256(context), merged, "static-verified"),
                host.versionCode);
        boolean originalPhotoOk = false;
        boolean webviewOk = false;
        boolean passcodeOk = false;
        boolean backupOk = false;
        boolean telemetryOk = false;
        boolean remoteConfigOk = false;
        boolean bottomTabsOk = false;
        boolean meOk = false;
        boolean inboxCategoriesOk = false;
        boolean storySeenOk = false;
        boolean storySuggestedOk = false;
        boolean adtimaOk = false;
        boolean storyAdsOk = false;
        boolean reactionSendOk = false;
        boolean recallOk = false;
        if (overlay != null) {
            FamilyStates states = familyStates(overlay, loader, kept, exact);
            originalPhotoOk = states.originalPhoto;
            for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
                if (!Boolean.TRUE.equals(states.videoAds.get(route))
                        || !anchorsQualified(exact, overlay, kept, route.anchors())) {
                    for (String anchor : route.anchors()) kept.remove(anchor);
                }
            }
            webviewOk = states.webview;
            passcodeOk = states.passcode;
            backupOk = states.backup;
            telemetryOk = states.telemetry;
            remoteConfigOk = states.remoteConfig;
            bottomTabsOk = states.bottomTabs;
            meOk = states.me;
            inboxCategoriesOk = states.inboxCategories;
            storySeenOk = states.storySeen;
            storySuggestedOk = states.storySuggested;
            adtimaOk = states.adtima;
            storyAdsOk = states.storyAds;
            reactionSendOk = states.reactionSend;
            recallOk = states.recall;
        }
        if (!originalPhotoOk) {
            for (String anchor : DexKitOriginalPhotoFingerprint.ANCHORS) kept.remove(anchor);
        }
        if (!webviewOk) {
            dropIncompleteFamily(kept,
                    DexKitWebviewFingerprint.ANCHOR_REDIRECT,
                    DexKitWebviewFingerprint.ANCHOR_COMPANION,
                    DexKitWebviewFingerprint.ANCHOR_DISPATCH);
            // Dropping one anchor of a coherent family drops all of them.
            kept.remove(DexKitWebviewFingerprint.ANCHOR_REDIRECT);
            kept.remove(DexKitWebviewFingerprint.ANCHOR_COMPANION);
            kept.remove(DexKitWebviewFingerprint.ANCHOR_DISPATCH);
        }
        if (!passcodeOk) {
            kept.remove(DexKitPasscodeFingerprint.ANCHOR_READER_CLASS);
            kept.remove(DexKitPasscodeFingerprint.ANCHOR_READER_METHOD);
            kept.remove(DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS);
            kept.remove(DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD);
        }
        if (!backupOk) {
            kept.remove(DexKitPasscodeFingerprint.ANCHOR_BACKUP_CLASS);
            kept.remove(DexKitPasscodeFingerprint.ANCHOR_BACKUP_METHOD);
        }
        if (!remoteConfigOk) {
            kept.remove(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS);
            kept.remove(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD);
        }
        if (!telemetryOk) {
            kept.remove(DexKitTelemetryFingerprint.ANCHOR_EVENT_ACCESSOR);
            kept.remove(DexKitTelemetryFingerprint.ANCHOR_SCREEN_ACCESSOR);
            kept.remove(DexKitTelemetryFingerprint.ANCHOR_SESSION_ACCESSOR);
            kept.remove(DexKitTelemetryFingerprint.ANCHOR_VIEW_ACCESSOR);
        }
        if (!bottomTabsOk) {
            dropBottomTabsLeaves(kept);
        }
        if (!meOk) {
            kept.remove(DexKitMeFingerprint.ANCHOR_BUILDER);
            kept.remove(DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE);
        }
        if (!inboxCategoriesOk) {
            kept.remove(DexKitInboxFingerprint.ANCHOR_CATEGORY_FIELD);
        }
        if (!storySeenOk) {
            kept.remove(DexKitStoryFingerprint.ANCHOR_SEEN_CLASS);
            kept.remove(DexKitStoryFingerprint.ANCHOR_SEEN_METHOD);
        }
        if (!storySuggestedOk) {
            kept.remove(DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS);
            kept.remove(DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD);
        }
        if (!adtimaOk) {
            kept.remove(DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS);
            kept.remove(DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD);
            kept.remove(DexKitAdtimaFingerprint.TRACKING_GATE_CLASS);
            kept.remove(DexKitAdtimaFingerprint.TRACKING_GATE_METHOD);
        }
        if (!storyAdsOk) {
            kept.remove(DexKitStoryAdFingerprint.ANCHOR_CLASS);
            kept.remove(DexKitStoryAdFingerprint.ANCHOR_BIND);
        }
        if (!reactionSendOk) {
            kept.remove(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS);
            kept.remove(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD);
            kept.remove(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS);
            kept.remove(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD);
        }
        if (!recallOk) {
            for (String anchor : DexKitRecallFingerprint.paths()) kept.remove(anchor);
        }
        boolean ackOk = chatAckOk(loaderOf(host), kept);
        boolean typingOk = chatTypingOk(loaderOf(host), kept);
        if (!ackOk) {
            kept.remove(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS);
            kept.remove(DexKitChatFingerprint.ANCHOR_ACK_METHOD);
        }
        if (!typingOk) {
            kept.remove(DexKitChatFingerprint.ANCHOR_TYPING_CLASS);
            kept.remove(DexKitChatFingerprint.ANCHOR_TYPING_METHOD);
        }
        return kept;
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

    /** True when every bottom-tabs leaf the overlay synthesis requires is present. */
    private static boolean tabsLeavesComplete(Map<String, String> kept) {
        if (kept == null) {
            return false;
        }
        return DexKitBottomTabsFingerprint.complete(kept);
    }

    private static void dropBottomTabsLeaves(Map<String, String> kept) {
        if (kept == null) {
            return;
        }
        List<String> doomed = new ArrayList<>();
        for (String key : kept.keySet()) {
            if (key.startsWith("symbols.bottom_tabs.")) {
                doomed.add(key);
            }
        }
        for (String key : doomed) {
            kept.remove(key);
        }
    }

    private static void dropIncompleteFamily(Map<String, String> kept, String... anchors) {
        boolean complete = true;
        for (String anchor : anchors) {
            if (!kept.containsKey(anchor)) {
                complete = false;
                break;
            }
        }
        if (!complete) {
            for (String anchor : anchors) {
                kept.remove(anchor);
            }
        }
    }

    static ClassLoader loaderOf(DexKitScanTransport.HostIdentity host) {
        return host == null ? null : host.loader;
    }

    static String signerSha256(Context context) {
        try {
            android.content.pm.PackageManager manager = context.getPackageManager();
            android.content.pm.PackageInfo info;
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                info = manager.getPackageInfo(HostPackages.target(context),
                        android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
                if (info.signingInfo == null) {
                    return "";
                }
                android.content.pm.Signature[] signatures =
                        info.signingInfo.getApkContentsSigners();
                if (signatures == null || signatures.length == 0) {
                    return "";
                }
                return HashUtils.sha256(signatures[0].toByteArray());
            }
            info = manager.getPackageInfo(HostPackages.target(context),
                    android.content.pm.PackageManager.GET_SIGNATURES);
            if (info.signatures == null || info.signatures.length == 0) {
                return "";
            }
            return HashUtils.sha256(info.signatures[0].toByteArray());
        } catch (Throwable ignored) {
            return "";
        }
    }
}
