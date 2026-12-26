package com.ez.zalopatch.xposed.core;

import static com.ez.zalopatch.xposed.core.PreflightFamily.*;

import android.content.Context;

import com.ez.zalopatch.BottomTabsArrays;
import com.ez.zalopatch.DexKitBottomTabsFingerprint;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitCallFingerprint;
import com.ez.zalopatch.DexKitCallPeerFingerprint;
import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.DexKitDeletedGroupFingerprint;
import com.ez.zalopatch.DexKitInboxFingerprint;
import com.ez.zalopatch.DexKitMeFingerprint;
import com.ez.zalopatch.DexKitMediaFingerprint;
import com.ez.zalopatch.DexKitNotificationFingerprint;
import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.DexKitPasscodeFingerprint;
import com.ez.zalopatch.DexKitReactionSendFingerprint;
import com.ez.zalopatch.DexKitStoryAdFingerprint;
import com.ez.zalopatch.DexKitStoryFingerprint;
import com.ez.zalopatch.HashUtils;
import com.ez.zalopatch.HostPackages;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

final class DexKitOverlayPreflight {
    private DexKitOverlayPreflight() {
    }

    /** Families whose neighbouring shape alone is never semantic proof. */
    private static final Set<PreflightFamily> QUALIFIED = videoAdsAnd(STATUS_PRIVACY_ONLINE, STORY_SEEN,
            STORY_SUGGESTED, ORIGINAL_PHOTO, REMOTE_CONFIG, ADTIMA, REACTION_SEND, RECALL, TRANSLATION,
            NOTIFICATIONS, UPDATE_POPUPS, CALL_CONFIRM, CONVERSATION_PROTECTION, CHAT_LIMITS, SAVE_MEDIA);
    /** Families whose scanned anchors are kept only as a complete set. */
    private static final Set<PreflightFamily> COHERENT = videoAdsAnd(MINI_CHAT, TRANSLATION, CALL_CONFIRM,
            CONVERSATION_PROTECTION, CHAT_LIMITS, SAVE_MEDIA, WEBVIEW_EXTERNALIZE, STORY_ADS, REACTION_SEND,
            RECALL, BACKUP_SCHEDULED, REMOTE_CONFIG, TELEMETRY_DAO, UPDATE_POPUPS, ADTIMA, ORIGINAL_PHOTO);
    /** Coherent families whose scanned anchors must bind before composition. */
    private static final Set<PreflightFamily> BOUND = EnumSet.of(MINI_CHAT, TRANSLATION, CALL_CONFIRM,
            CONVERSATION_PROTECTION, CHAT_LIMITS, SAVE_MEDIA);
    /** Bound on their own scanned anchors, so a composed-tree failure does not evict them. */
    private static final Set<PreflightFamily> KEPT_WHEN_UNARMED = EnumSet.of(MINI_CHAT, TRANSLATION);

    private static Set<PreflightFamily> videoAdsAnd(PreflightFamily first, PreflightFamily... rest) {
        Set<PreflightFamily> families = EnumSet.of(first, rest);
        for (PreflightFamily family : PreflightFamily.values()) {
            if (family.videoRoute != null) families.add(family);
        }
        return families;
    }

    /** Computes per-family arming for an inspected overlay; single source of truth. */
    static Set<PreflightFamily> armedFamilies(SymbolPreflight.Result checked, SymbolProfile overlay,
                                              ClassLoader loader, Map<String, String> extended,
                                              SymbolProfile exact) {
        Set<PreflightFamily> armed = EnumSet.noneOf(PreflightFamily.class);
        try {
            for (PreflightFamily family : PreflightFamily.values()) {
                if (checked.ok(family) && (!QUALIFIED.contains(family)
                        || anchorsQualified(exact, overlay, extended, family.anchors()))
                        && (family != BOTTOM_TABS || DexKitBottomTabsResolver.tabsLiveChecks(loader, extended))) {
                    armed.add(family);
                }
            }
            if (extended != null) {
                if (!armed.contains(ME) && SymbolPreflight.checkDexkitMeBuilder(loader,
                        extended.get(DexKitMeFingerprint.ANCHOR_BUILDER), new ArrayList<>())) {
                    armed.add(ME);
                }
                if (!armed.contains(INBOX_CATEGORIES) && SymbolPreflight.checkDexkitInboxCategory(loader,
                        extended.get(DexKitInboxFingerprint.ANCHOR_CATEGORY_FIELD), new ArrayList<>())) {
                    armed.add(INBOX_CATEGORIES);
                }
            }
        } catch (Throwable ignored) {
        }
        return armed;
    }

    /** New routes require exact bindings or discovery tied to this host, beyond neighbour shape. */
    static boolean anchorsQualified(SymbolProfile exact,
            SymbolProfile overlay, Map<String, String> extended, String... anchors) {
        JSONObject exactSymbols = exact != null && exact.valid() && exact.root() != null
                ? exact.root().optJSONObject("symbols") : null;
        JSONObject composedSymbols = overlay != null && overlay.valid() && overlay.root() != null
                ? overlay.root().optJSONObject("symbols") : null;
        return DexKitOverlay.qualifiesBindings(exactSymbols, composedSymbols, extended, anchors);
    }

    static JSONObject composeSymbols(SymbolProfile exact,
            SymbolProfile fallback, Map<String, String> descriptors,
            String adBind, String feedBind) {
        JSONObject exactSymbols = exact != null && exact.valid() && exact.root() != null
                ? exact.root().optJSONObject("symbols") : null;
        JSONObject neighborSymbols = fallback != null && fallback.valid() && fallback.root() != null
                ? fallback.root().optJSONObject("symbols") : null;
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
        Map<String, String> kept = new LinkedHashMap<>(entry.extended());
        for (PreflightFamily family : COHERENT) dropIncompleteFamily(kept, family.anchors());
        for (PreflightFamily family : BOUND) {
            keepIf(kept, () -> family.binder.bind(kept, loader) != null, family.anchors());
        }
        keepIf(kept, () -> SymbolPreflight.checkDexkitNotifications(loader,
                kept.get(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS), new ArrayList<>()),
                NOTIFICATIONS.anchors());
        keepIf(kept, () -> SymbolPreflight.checkDexkitStoryAds(loader,
                kept.get(DexKitStoryAdFingerprint.ANCHOR_CLASS),
                kept.get(DexKitStoryAdFingerprint.ANCHOR_BIND), new ArrayList<>()), STORY_ADS.anchors());
        keepIf(kept, () -> DexKitReactionSendFingerprint.checkShape(loader,
                kept.get(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS),
                kept.get(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD),
                kept.get(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS),
                kept.get(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD), new ArrayList<>()),
                REACTION_SEND.anchors());
        dropIncompleteFamily(kept, DexKitPasscodeFingerprint.ANCHOR_READER_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_READER_METHOD);
        dropIncompleteFamily(kept, DexKitPasscodeFingerprint.ANCHOR_SETTER_CLASS,
                DexKitPasscodeFingerprint.ANCHOR_SETTER_METHOD);
        if (!DexKitBottomTabsFingerprint.complete(kept)) dropBottomTabsLeaves(kept);
        keepIf(kept, () -> consumerAdaptersOk(loader,
                kept.get(DexKitBottomTabsFingerprint.ANCHOR_CONSUMER_ADAPTERS)),
                DexKitBottomTabsFingerprint.ANCHOR_CONSUMER_ADAPTERS);
        for (String anchor : new String[]{
                DexKitInboxFingerprint.ANCHOR_UID_FIELD, DexKitInboxFingerprint.ANCHOR_DPN_FIELD}) {
            keepIf(kept, () -> {
                java.lang.reflect.Field field = Class.forName(
                        DexKitInboxFingerprint.CONVERSATION_CLASS, false, loader)
                        .getDeclaredField(kept.get(anchor));
                return field.getType() == String.class
                        && !java.lang.reflect.Modifier.isStatic(field.getModifiers());
            }, anchor);
        }
        keepIf(kept, () -> SymbolPreflight.checkDexkitCallPeer(loader,
                kept.get(DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS),
                kept.get(DexKitCallPeerFingerprint.ANCHOR_ACCESSOR),
                kept.get(DexKitCallPeerFingerprint.ANCHOR_CONTAINER),
                kept.get(DexKitCallPeerFingerprint.ANCHOR_HANDLE), new ArrayList<>()),
                DexKitCallPeerFingerprint.ANCHOR_MANAGER_CLASS, DexKitCallPeerFingerprint.ANCHOR_ACCESSOR,
                DexKitCallPeerFingerprint.ANCHOR_CONTAINER, DexKitCallPeerFingerprint.ANCHOR_HANDLE);
        keepIf(kept, () -> SymbolPreflight.checkDexkitCallCallback(loader,
                kept.get(DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS), new ArrayList<>()),
                DexKitCallFingerprint.ANCHOR_CALLBACK_CLASS);
        String[] media = {DexKitMediaFingerprint.ANCHOR_STATE_CLASS,
                DexKitMediaFingerprint.ANCHOR_CLASSIFIER_CLASS,
                DexKitMediaFingerprint.ANCHOR_CLASSIFIER_METHOD};
        dropIncompleteFamily(kept, media);
        keepIf(kept, () -> SymbolPreflight.checkDexkitMediaState(loader,
                kept.get(media[0]), kept.get(media[1]), kept.get(media[2]), new ArrayList<>()), media);
        String[] deletedGroup = {DexKitDeletedGroupFingerprint.ANCHOR_CLASS,
                DexKitDeletedGroupFingerprint.ANCHOR_FIELD, DexKitDeletedGroupFingerprint.ANCHOR_CHECK};
        dropIncompleteFamily(kept, deletedGroup);
        keepIf(kept, () -> SymbolPreflight.checkDexkitDeletedGroup(loader, kept.get(deletedGroup[0]),
                kept.get(deletedGroup[1]), kept.get(deletedGroup[2]), new ArrayList<>()), deletedGroup);
        keepIf(kept, () -> meFullZinstantPredicateOk(loader,
                kept.get(DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE)),
                DexKitMeFingerprint.ANCHOR_FULL_ZINSTANT_PREDICATE);
        dropIncompleteFamily(kept, DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS,
                DexKitChatFingerprint.ANCHOR_ACK_METHOD);
        if (!kept.containsKey(DexKitChatFingerprint.ANCHOR_TYPING_METHOD)) {
            kept.remove(DexKitChatFingerprint.ANCHOR_TYPING_CLASS);
        }
        String[] chatQueue = {DexKitChatFingerprint.ANCHOR_MANAGER, DexKitChatFingerprint.ANCHOR_ACK_CLASS,
                DexKitChatFingerprint.ANCHOR_ACK_TYPE, DexKitChatFingerprint.ANCHOR_SINGLE,
                DexKitChatFingerprint.ANCHOR_BATCH};
        dropIncompleteFamily(kept, chatQueue);
        keepIf(kept, () -> chatQueueOk(loader, kept), chatQueue);
        filterStoryRequest(loader, kept, false);
        filterStoryRequest(loader, kept, true);
        for (PreflightFamily family : PreflightFamily.values()) {
            if (family.videoRoute != null) {
                keepIf(kept, () -> VideoAdsTargets.check(loader, family.videoRoute, kept, new ArrayList<>()),
                        family.anchors());
            }
        }
        if (kept.isEmpty()) {
            return kept;
        }
        // Scan-time and warm activation must validate the same precedence tree.
        JSONObject merged = composeSymbols(exact, fallback, kept,
                entry.adBind(), entry.feedBind());
        SymbolProfile overlay = SymbolSchema.dexkitOverlayForHooks(
                DexKitOverlay.buildProfile(host.versionCode(), entry.codeDigest(),
                        signerOverride != null && !signerOverride.isEmpty() ? signerOverride : signerSha256(context),
                        merged, "static-verified"),
                host.versionCode());
        Set<PreflightFamily> armed = overlay == null ? EnumSet.noneOf(PreflightFamily.class)
                : armedFamilies(SymbolPreflight.inspect(overlay, loader), overlay, loader, kept, exact);
        for (PreflightFamily family : PreflightFamily.values()) {
            if (!armed.contains(family) && !KEPT_WHEN_UNARMED.contains(family)) drop(kept, family.anchors());
        }
        if (!armed.contains(BOTTOM_TABS)) dropBottomTabsLeaves(kept);
        boolean chatAckOk = chatAckOk(loaderOf(host), kept);
        boolean chatTypingOk = chatTypingOk(loaderOf(host), kept);
        if (!chatAckOk) {
            drop(kept, DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS, DexKitChatFingerprint.ANCHOR_ACK_METHOD);
        }
        if (!chatTypingOk) {
            drop(kept, DexKitChatFingerprint.ANCHOR_TYPING_CLASS, DexKitChatFingerprint.ANCHOR_TYPING_METHOD);
        }
        dropIncompleteFamily(kept, STATUS_PRIVACY_ONLINE.anchors());
        return kept;
    }

    private static void drop(Map<String, String> kept, String... anchors) {
        for (String anchor : anchors) kept.remove(anchor);
    }

    /** Drops an anchor group whose first member is present but whose live shape check fails. */
    private static void keepIf(Map<String, String> kept, Callable<Boolean> check, String... anchors) {
        if (!kept.containsKey(anchors[0])) return;
        try {
            if (check.call()) return;
        } catch (Throwable ignored) {
        }
        drop(kept, anchors);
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
        drop(kept, owner, method);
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

    private static void dropBottomTabsLeaves(Map<String, String> kept) {
        kept.keySet().removeIf(key -> key.startsWith("symbols.bottom_tabs."));
    }

    private static void dropIncompleteFamily(Map<String, String> kept, String... anchors) {
        for (String anchor : anchors) {
            if (!kept.containsKey(anchor)) {
                drop(kept, anchors);
                return;
            }
        }
    }

    static ClassLoader loaderOf(DexKitScanTransport.HostIdentity host) {
        return host == null ? null : host.loader();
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
