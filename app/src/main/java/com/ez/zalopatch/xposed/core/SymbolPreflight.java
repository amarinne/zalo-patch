package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.BottomTabsArrays;
import com.ez.zalopatch.DexKitCallFingerprint;
import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.DexKitCallConfirmFingerprint;
import com.ez.zalopatch.DexKitChatLimitsFingerprint;
import com.ez.zalopatch.DexKitConversationProtectionFingerprint;
import com.ez.zalopatch.DexKitMiniChatFingerprint;
import com.ez.zalopatch.DexKitNotificationFingerprint;
import com.ez.zalopatch.DexKitSaveMediaFingerprint;
import com.ez.zalopatch.DexKitTranslationFingerprint;
import com.ez.zalopatch.DexKitUpdatePopupsFingerprint;
import com.ez.zalopatch.DexKitAdtimaFingerprint;
import com.ez.zalopatch.DexKitInboxFingerprint;
import com.ez.zalopatch.DexKitStoryFingerprint;
import com.ez.zalopatch.DexKitOriginalPhotoFingerprint;
import com.ez.zalopatch.DexKitReactionSendFingerprint;
import com.ez.zalopatch.DexKitRecallFingerprint;
import com.ez.zalopatch.DexKitStoryAdFingerprint;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.CallRecordingLifecycle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

final class SymbolPreflight {
    /** Stable Zalo call screen; the audio lifecycle boundary hangs off it. */
    private static final String CALL_ACTIVITY_CLASS = "zm.voip.ui.incall.ZmInCallActivity";
    /** Stable ZRTC peer bridge; exact native entry names below. */
    private static final String STABLE_CALL_PEER_JNI_CLASS = "com.vng.zing.vn.zrtc.PeerJNI";
    /** Stable ZRTC call-callback base; replaces the per-release mapped letter. */
    private static final String STABLE_CALL_CALLBACK_CLASS = "com.vng.zing.vn.zrtc.CallCallback";

    private SymbolPreflight() {
    }

    @FunctionalInterface
    private interface PreflightCheck {
        boolean run() throws Throwable;
    }

    private static boolean guarded(String family, List<String> errors, PreflightCheck check) {
        try {
            return check.run();
        } catch (Throwable throwable) {
            errors.add(familyError(family, throwable));
            return false;
        }
    }

    static Result inspect(SymbolProfile schema, ClassLoader classLoader) {
        Result result = new Result();
        result.inboxMedia = guarded("inbox_media", result.inboxMediaErrors,
                () -> checkInboxMedia(schema, classLoader, result.inboxMediaErrors));
        result.inboxCategories = guarded("inbox_categories", result.inboxCategoryErrors,
                () -> checkInboxCategories(schema, classLoader, result.inboxCategoryErrors));
        result.me = guarded("me", result.meErrors,
                () -> checkMe(schema, classLoader, result.meErrors));
        result.bottomTabs = guarded("bottom_tabs", result.bottomErrors,
                () -> checkBottomTabs(schema, classLoader, result.bottomErrors));
        result.zinstantMessage = guarded("zinstant_message", result.zinstantMessageErrors,
                () -> checkZinstantMessage(schema, classLoader, result.zinstantMessageErrors));
        result.zinstantFeed = guarded("zinstant_feed", result.zinstantFeedErrors,
                () -> checkZinstantFeed(schema, classLoader, result.zinstantFeedErrors));
        result.statusPrivacySeen = guarded("status_privacy_seen", result.statusPrivacySeenErrors,
                () -> checkStatusPrivacySeen(schema, classLoader, result.statusPrivacySeenErrors));
        result.statusPrivacyTyping = guarded("status_privacy_typing", result.statusPrivacyTypingErrors,
                () -> checkStatusPrivacyTyping(schema, classLoader, result.statusPrivacyTypingErrors));
        result.statusPrivacyOnline = guarded("status_privacy_online", result.statusPrivacyOnlineErrors,
                () -> checkStatusPrivacyOnline(schema, classLoader, result.statusPrivacyOnlineErrors));
        result.storySeen = guarded("story_seen", result.storySeenErrors,
                () -> checkStoryRequest(schema, classLoader, false, result.storySeenErrors));
        result.storySuggested = guarded("story_suggested", result.storySuggestedErrors,
                () -> checkStoryRequest(schema, classLoader, true, result.storySuggestedErrors));
        result.passcodeGrace = guarded("passcode_grace", result.passcodeGraceErrors,
                () -> checkPasscodeGrace(schema, classLoader, result.passcodeGraceErrors));
        result.backupScheduled = guarded("backup_scheduled", result.backupScheduledErrors,
                () -> checkBackupScheduled(schema, classLoader, result.backupScheduledErrors));
        result.webviewExternalize = guarded("webview_externalize", result.webviewErrors,
                () -> checkWebviewExternalize(schema, classLoader, result.webviewErrors));
        result.telemetryDao = guarded("telemetry_dao", result.telemetryDaoErrors,
                () -> checkTelemetry(schema, classLoader, result.telemetryDaoErrors));
        result.remoteConfig = guarded("remote_config", result.remoteConfigErrors,
                () -> checkRemoteConfig(schema, classLoader, result.remoteConfigErrors));
        result.callRecording = guarded("call_recording", result.callRecordingErrors,
                () -> checkCallRecording(schema, classLoader, result.callRecordingErrors));
        result.inboxRows = guarded("inbox_rows", result.inboxRowsErrors,
                () -> checkInboxRows(schema, classLoader, result.inboxRowsErrors));
        result.bottomTabsSymbols = guarded("bottom_tabs_symbols", result.bottomTabsSymbolsErrors,
                () -> checkBottomTabsSymbols(schema, classLoader, result.bottomTabsSymbolsErrors));
        result.chatReaction = guarded("chat_reaction", result.chatReactionErrors,
                () -> checkChatReaction(schema, classLoader, result.chatReactionErrors));
        result.zinstantNetwork = guarded("zinstant_network", result.zinstantNetworkErrors,
                () -> checkZinstantNetwork(schema, classLoader, result.zinstantNetworkErrors));
        result.zinstantScript = guarded("zinstant_script", result.zinstantScriptErrors,
                () -> checkZinstantScript(schema, classLoader, result.zinstantScriptErrors));
        result.zinstantSymbolsErrors.addAll(result.zinstantNetworkErrors);
        result.zinstantSymbolsErrors.addAll(result.zinstantScriptErrors);
        result.originalPhoto = guarded("original_photo", result.originalPhotoErrors, () -> {
            java.util.Map<String, String> descriptors = new java.util.LinkedHashMap<>();
            for (String anchor : DexKitOriginalPhotoFingerprint.ANCHORS) {
                descriptors.put(anchor, schema.string(anchor, ""));
            }
            DexKitOriginalPhotoFingerprint.bind(descriptors, classLoader);
            return true;
        });
        result.adtima = guarded("adtima", result.adtimaErrors,
                () -> checkAdtimaGates(schema, classLoader, result.adtimaErrors));
        result.storyAds = guarded("story_ads", result.storyAdsErrors,
                () -> checkDexkitStoryAds(classLoader,
                        schema.string(DexKitStoryAdFingerprint.ANCHOR_CLASS, ""),
                        schema.string(DexKitStoryAdFingerprint.ANCHOR_BIND, ""),
                        result.storyAdsErrors));
        result.notifications = guarded("notifications", result.notificationsErrors,
                () -> checkDexkitNotifications(classLoader,
                        schema.string(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS, ""),
                        result.notificationsErrors));
        result.reactionSend = guarded("reaction_send", result.reactionSendErrors,
                () -> DexKitReactionSendFingerprint.check(classLoader,
                        schema.string(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS, ""),
                        schema.string(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD, ""),
                        schema.string(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS, ""),
                        schema.string(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD, ""),
                        result.reactionSendErrors));
        result.recall = guarded("recall", result.recallErrors,
                () -> checkRecall(schema, classLoader, result.recallErrors));
        result.miniChat = guarded("mini_chat", result.miniChatErrors, () -> {
            java.util.Map<String, String> descriptors = new java.util.LinkedHashMap<>();
            for (String path : DexKitMiniChatFingerprint.paths()) {
                descriptors.put(path, schema.string(path, ""));
            }
            DexKitMiniChatFingerprint.bind(descriptors, classLoader);
            return true;
        });
        result.translation = guarded("translation", result.translationErrors, () -> {
            java.util.Map<String, String> descriptors = new java.util.LinkedHashMap<>();
            for (String path : DexKitTranslationFingerprint.paths()) {
                descriptors.put(path, schema.string(path, ""));
            }
            DexKitTranslationFingerprint.bind(descriptors, classLoader);
            return true;
        });
        result.updatePopups = guarded("update_popups", result.updatePopupsErrors,
                () -> checkUpdatePopups(schema, classLoader, result.updatePopupsErrors));
        result.callConfirm = guarded("call_confirm", result.callConfirmErrors, () -> {
            java.util.Map<String, String> descriptors = new java.util.LinkedHashMap<>();
            for (String path : DexKitCallConfirmFingerprint.paths()) {
                descriptors.put(path, schema.string(path, ""));
            }
            DexKitCallConfirmFingerprint.bind(descriptors, classLoader);
            return true;
        });
        result.conversationProtection = guarded("conversation_protection",
                result.conversationProtectionErrors, () -> {
            java.util.Map<String, String> descriptors = new java.util.LinkedHashMap<>();
            for (String path : DexKitConversationProtectionFingerprint.paths()) {
                descriptors.put(path, schema.string(path, ""));
            }
            DexKitConversationProtectionFingerprint.bind(descriptors, classLoader);
            return true;
        });
        result.chatLimits = guarded("chat_limits", result.chatLimitsErrors, () -> {
            java.util.Map<String, String> descriptors = new java.util.LinkedHashMap<>();
            for (String path : DexKitChatLimitsFingerprint.paths()) {
                descriptors.put(path, schema.string(path, ""));
            }
            DexKitChatLimitsFingerprint.bind(descriptors, classLoader);
            return true;
        });
        result.saveMedia = guarded("save_media", result.saveMediaErrors, () -> {
            java.util.Map<String, String> descriptors = new java.util.LinkedHashMap<>();
            for (String path : DexKitSaveMediaFingerprint.paths()) {
                descriptors.put(path, schema.string(path, ""));
            }
            DexKitSaveMediaFingerprint.bind(descriptors, classLoader);
            return true;
        });
        for (com.ez.zalopatch.DexKitVideoAdsFingerprint.Route route
                : com.ez.zalopatch.DexKitVideoAdsFingerprint.Route.values()) {
            List<String> errors = result.videoAdsErrors.get(route);
            result.videoAds.put(route, VideoAdsTargets.check(classLoader, route,
                    VideoAdsTargets.bindings(schema, route), errors));
        }
        return result;
    }

    static boolean checkUpdatePopups(SymbolProfile schema, ClassLoader loader,
                                     List<String> errors) {
        Class<?> reviewOwner = load(schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_CLASS, ""),
                loader, errors);
        if (reviewOwner != null && DexKitUpdatePopupsFingerprint.reviewMethod(
                reviewOwner, schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_METHOD, "")) == null) {
            errors.add("inapp_review gate signature changed");
        }
        Class<?> mgrOwner = load(schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_MANAGER_CLASS, ""),
                loader, errors);
        if (mgrOwner != null && DexKitUpdatePopupsFingerprint.updatePushMethod(
                mgrOwner, schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_PUSH_METHOD, "")) == null) {
            errors.add("update_push signature changed");
        }
        Class<?> badgeOwner = load(schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_BADGE_CLASS, ""),
                loader, errors);
        if (badgeOwner != null && DexKitUpdatePopupsFingerprint.updateBadgeMethod(
                badgeOwner, schema.string(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_BADGE_METHOD, "")) == null) {
            errors.add("update_badge signature changed");
        }
        return errors.isEmpty();
    }

    static boolean checkDexkitStoryAds(ClassLoader loader, String ownerName,
                                       String bindName, List<String> errors) {
        if (ownerName == null || ownerName.isEmpty() || bindName == null || bindName.isEmpty()) {
            errors.add("story-ad binder is unavailable");
            return false;
        }
        try {
            Class<?> owner = Class.forName(ownerName, false, loader);
            Method binder = DexKitStoryAdFingerprint.binding(owner, bindName);
            if (android.view.View.class.isAssignableFrom(owner) && binder != null) return true;
            errors.add("story-ad owner, constructors, or binder signature changed");
        } catch (Throwable throwable) {
            errors.add(familyError("story_ads", throwable));
        }
        return false;
    }

    static boolean checkDexkitNotifications(ClassLoader loader, String ownerName,
                                            List<String> errors) {
        if (ownerName == null || ownerName.isEmpty()) {
            errors.add("notification input holder is unavailable");
            return false;
        }
        try {
            Class<?> owner = Class.forName(ownerName, false, loader);
            if (DexKitNotificationFingerprint.inputHolderConstructor(owner) != null) {
                return true;
            }
            errors.add("notification input holder constructor signature changed");
        } catch (Throwable throwable) {
            errors.add(familyError("notifications", throwable));
        }
        return false;
    }

    private static String familyError(String family, Throwable throwable) {
        return family + ": " + throwable.getClass().getSimpleName()
                + (throwable.getMessage() == null ? "" : " " + throwable.getMessage());
    }

    /**
     * The recall tombstone route. Every descriptor is mandatory: a partial route would
     * arm a hook that cannot distinguish a supported recall from an unrelated update or a
     * delete control that reaches the same coordinator.
     */
    static boolean checkRecall(SymbolProfile schema, ClassLoader loader,
                               List<String> errors) {
        String prefix = DexKitRecallFingerprint.PREFIX;
        Class<?> writer = loadClass(schema.string(prefix + "writer_class", ""), loader, errors);
        Class<?> model = loadClass(schema.string(prefix + "model_class", ""), loader, errors);
        Class<?> undo = loadClass(schema.string(prefix + "undo_class", ""), loader, errors);
        Class<?> record = loadClass(schema.string(prefix + "record_class", ""), loader, errors);
        Class<?> coordinator = loadClass(
                schema.string(prefix + "coordinator_class", ""), loader, errors);
        Class<?> undoHandler = loadClass(
                schema.string(prefix + "undo_handler_class", ""), loader, errors);
        Class<?> id = loadClass(DexKitRecallFingerprint.MESSAGE_ID, loader, errors);
        Class<?> api = loadClass(DexKitRecallFingerprint.API_CODE, loader, errors);
        if (!errors.isEmpty()) {
            return false;
        }
        recallMethod(writer, schema.string(prefix + "writer_method", ""), Void.TYPE, errors,
                model, Boolean.TYPE, undo);
        recallMethod(writer, schema.string(prefix + "update_method", ""), api, errors,
                record, id, Boolean.TYPE);
        recallMethod(coordinator, schema.string(prefix + "coordinator_method", ""), Void.TYPE,
                errors, Object.class);
        recallMethod(coordinator, schema.string(prefix + "preview_method", ""), Void.TYPE,
                errors, id, Boolean.TYPE, undo, Boolean.TYPE);
        recallMethod(undoHandler, schema.string(prefix + "undo_handler_method", ""), Void.TYPE,
                errors, model);
        recallMethod(id, schema.string(prefix + "identity_json_method", ""), String.class, errors);
        recallField(model, schema.string(prefix + "identity_field", ""), id, errors);
        recallField(model, schema.string(prefix + "text_field", ""), String.class, errors);
        recallField(model, schema.string(prefix + "type_field", ""), Integer.TYPE, errors);
        recallField(model, schema.string(prefix + "sender_field", ""), String.class, errors);
        recallField(id, schema.string(prefix + "owner_field", ""), String.class, errors);
        recallAccountField(loader, errors);
        return errors.isEmpty();
    }

    /**
     * The hook compares the message sender with Zalo's stable runtime account id. The
     * class is a kept engine boundary, not an obfuscated letter; the field is still
     * shape-checked and the feature fails closed when it is empty.
     */
    private static void recallAccountField(ClassLoader loader, List<String> errors) {
        try {
            Class<?> utility = Class.forName("com.zing.zalocore.CoreUtility", false, loader);
            Field field = utility.getDeclaredField("i");
            if (!Modifier.isStatic(field.getModifiers()) || field.getType() != String.class) {
                errors.add("recall account reader changed");
            }
        } catch (Throwable throwable) {
            errors.add("recall account reader missing");
        }
    }

    private static Class<?> loadClass(String name, ClassLoader loader, List<String> errors) {
        try {
            if (name == null || name.isEmpty()) {
                errors.add("recall class missing");
                return null;
            }
            return Class.forName(name, false, loader);
        } catch (Throwable throwable) {
            errors.add("recall class missing");
            return null;
        }
    }

    private static void recallField(Class<?> owner, String name, Class<?> type,
                                    List<String> errors) {
        try {
            Field field = owner.getDeclaredField(name);
            if (Modifier.isStatic(field.getModifiers()) || field.getType() != type) {
                errors.add("recall field shape changed");
            }
        } catch (Throwable throwable) {
            errors.add("recall field missing");
        }
    }

    private static void recallMethod(Class<?> owner, String name, Class<?> result,
                                     List<String> errors, Class<?>... params) {
        try {
            Method method = owner.getDeclaredMethod(name, params);
            if (Modifier.isStatic(method.getModifiers())
                    || method.getReturnType() != result) {
                errors.add("recall method shape changed");
            }
        } catch (Throwable throwable) {
            errors.add("recall method missing");
        }
    }

    /**
     * The inbox adapter. The pinned class is optional: the feature discovers the live
     * adapter from the MessagesView attach and already logs `inbox.filter` against it, so
     * a stale bundled name must not disable the family. When the pinned name does resolve,
     * its list-setter shape is still validated.
     */
    private static Class<?> checkInboxAdapter(SymbolProfile schema, ClassLoader loader,
                                              List<String> errors) {
        String name = schema.string("symbols.inbox.message_adapter_class", "");
        Class<?> adapter = null;
        if (name != null && !name.isEmpty()) {
            try {
                adapter = Class.forName(name, false, loader);
            } catch (Throwable ignored) {
                adapter = null; // runtime discovery is the tier that carries the family
            }
        }
        if (adapter != null) {
            int listSetters = 0;
            for (Method method : adapter.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                if (parameters.length > 0 && List.class.isAssignableFrom(parameters[0])) {
                    listSetters++;
                }
            }
            if (listSetters == 0) {
                errors.add("adapter has no List input method");
            }
        }
        return adapter;
    }

    /**
     * Media Box hiding. The layout route collapses the inflated
     * {@code item_channel_media_box} root by resource name and needs no symbols, so the
     * pinned row class is optional; only the adapter discovery tier matters.
     */
    private static boolean checkInboxMedia(SymbolProfile schema, ClassLoader loader,
                                           List<String> errors) {
        checkInboxAdapter(schema, loader, errors);
        return errors.isEmpty();
    }

    /**
     * Category discrimination. Normal rows are recognized structurally by the feature
     * (a Conversation-typed field) and the pinned row class was retired, so this requires
     * the Conversation anchors the classification actually reads: the conversation class,
     * its uid field, and the native category discriminator the overlay resolves.
     */
    private static boolean checkInboxCategories(SymbolProfile schema, ClassLoader loader,
                                                List<String> errors) {
        checkInboxAdapter(schema, loader, errors);
        Class<?> conversation = load(schema.string("symbols.inbox.conversation_class", ""),
                loader, errors);
        if (conversation != null) {
            field(conversation, schema.string("symbols.inbox.category_int_field", ""),
                    Integer.TYPE, errors);
            field(conversation, schema.string("symbols.inbox.conversation_uid_field", ""),
                    String.class, errors);
        }
        // Optional pinned-row validation: when the bundled row class still resolves, its
        // Conversation field and uid method must have the expected shape. A stale name is
        // not a family failure because structural recognition carries normal rows.
        String rowName = schema.string("symbols.inbox.normal_item_class", "");
        Class<?> row = null;
        if (rowName != null && !rowName.isEmpty()) {
            try {
                row = Class.forName(rowName, false, loader);
            } catch (Throwable ignored) {
                row = null;
            }
        }
        if (row != null && conversation != null) {
            field(row, schema.string("symbols.inbox.conversation_field", ""),
                    conversation, errors);
            method(row, schema.string("symbols.inbox.row_uid_method", ""),
                    String.class, 0, errors);
        }
        return errors.isEmpty();
    }

    private static boolean checkMe(SymbolProfile schema, ClassLoader loader,
                                   List<String> errors) {
        Class<?> tabMe = load(schema.string("symbols.me.tab_me_class", ""), loader, errors);
        if (tabMe != null) {
            String builder = schema.string("symbols.me.current_builder_method", "");
            if (builder.isEmpty()) {
                errors.add("me builder method name missing");
            } else {
                boolean matched = false;
                for (Method method : tabMe.getDeclaredMethods()) {
                    if (builder.equals(method.getName())
                            && method.getParameterTypes().length == 1
                            && List.class.isAssignableFrom(method.getReturnType())) {
                        matched = true;
                        break;
                    }
                }
                if (!matched) {
                    errors.add(tabMe.getName() + "#" + builder + " builder shape changed");
                }
            }
            String fullZinstant = schema.string("symbols.me.full_zinstant_predicate_method", "");
            if (!fullZinstant.isEmpty()) {
                method(tabMe, fullZinstant, Boolean.TYPE, 0, errors);
            }
        }
        // Item identity is runtime-derived (observed builder products / item shape);
        // the pinned item class is retired. The id/title/summary field names must
        // still be present for marker extraction; reads stay fail-soft per field.
        present(schema.string("symbols.me.setting_id_field", ""), "me id field", errors);
        present(schema.string("symbols.me.setting_title_field", ""), "me title field", errors);
        present(schema.string("symbols.me.setting_summary_field", ""), "me summary field", errors);
        return errors.isEmpty();
    }

    private static void present(String name, String label, List<String> errors) {
        if (name == null || name.isEmpty()) {
            errors.add(label + " name missing");
        }
    }

    private static boolean checkBottomTabs(SymbolProfile schema, ClassLoader loader,
                                           List<String> errors) {
        JSONObject bottom = schema.root.optJSONObject("symbols") == null ? null
                : schema.root.optJSONObject("symbols").optJSONObject("bottom_tabs");
        JSONArray definitions = bottom == null ? null : bottom.optJSONArray("current_tab_symbols");
        if (definitions == null || definitions.length() == 0) {
            errors.add("symbols.bottom_tabs.current_tab_symbols unavailable");
            return false;
        }
        boolean matched = false;
        for (int index = 0; index < definitions.length(); index++) {
            JSONObject definition = definitions.optJSONObject(index);
            if (definition == null) {
                continue;
            }
            ArrayList<String> candidateErrors = new ArrayList<>();
            Class<?> state = load(definition.optString("state_class", ""), loader, candidateErrors);
            load(definition.optString("enum_class", ""), loader, candidateErrors);
            if (state != null) {
                if (definition.optBoolean("preserve_icon_arrays", false)) {
                    field(state, definition.optString("tabs_field", ""), java.util.ArrayList.class,
                            candidateErrors);
                }
                JSONObject enabled = definition.optJSONObject("enabled_fields");
                if (enabled != null) {
                    java.util.Iterator<String> enabledKeys = enabled.keys();
                    while (enabledKeys.hasNext()) {
                        field(state, enabled.optString(enabledKeys.next(), ""), Boolean.TYPE,
                                candidateErrors);
                    }
                }
                JSONObject indexes = definition.optJSONObject("index_fields");
                if (indexes != null) {
                    java.util.Iterator<String> keys = indexes.keys();
                    while (keys.hasNext()) {
                        field(state, indexes.optString(keys.next(), ""), Integer.TYPE,
                                candidateErrors);
                    }
                }
                field(state, definition.optString("icons_field", ""), int[].class,
                        candidateErrors);
                field(state, definition.optString("preloaded_field", ""), boolean[].class,
                        candidateErrors);
                JSONObject methods = bottom.optJSONObject("current_methods");
                if (methods == null) {
                    candidateErrors.add("current state methods unavailable");
                } else {
                    java.util.Iterator<String> keys = methods.keys();
                    while (keys.hasNext()) {
                        methodNamed(state, methods.optString(keys.next(), ""), candidateErrors);
                    }
                }
            }
            if (candidateErrors.isEmpty()) {
                matched = true;
                break;
            }
            errors.addAll(candidateErrors);
        }
        return matched;
    }

    private static boolean checkZinstantMessage(SymbolProfile schema, ClassLoader loader,
                                                List<String> errors) {
        Class<?> message = load(schema.string("symbols.zinstant.ad_item_view_class", ""),
                loader, errors);
        if (message != null) {
            method(message, schema.string("symbols.zinstant.ad_bind_method", ""),
                    Void.TYPE, 3, errors);
        }
        return errors.isEmpty();
    }

    private static boolean checkZinstantFeed(SymbolProfile schema, ClassLoader loader,
                                             List<String> errors) {
        Class<?> feed = load(schema.string("symbols.zinstant.feed_ads_class", ""), loader, errors);
        if (feed != null) {
            method(feed, schema.string("symbols.zinstant.feed_bind_method", ""),
                    Void.TYPE, 4, errors);
        }
        return errors.isEmpty();
    }

    /**
     * Preflight for DexKit-resolved pilot descriptors. The owners are the stable public view
     * classes from the shared fingerprint definition (never an obfuscated name); each resolved
     * bind name must denote exactly one void method with the anchor's parameter count. This is
     * the second gate: the scan already evaluated the same predicates through DexKit, and this
     * revalidates them against the live class loader before any hook installs.
     */
    static boolean checkZinstantDescriptors(ClassLoader loader, String adBind, String feedBind,
                                            List<String> errors) {
        if ((adBind == null || adBind.isEmpty()) && (feedBind == null || feedBind.isEmpty())) {
            errors.add("no dexkit pilot descriptors");
            return false;
        }
        if (adBind != null && !adBind.isEmpty()) {
            checkZinstantDescriptor(loader,
                    com.ez.zalopatch.DexKitZinstantFingerprint.OWNER_AD_VIEW, adBind,
                    com.ez.zalopatch.DexKitZinstantFingerprint.AD_PARAM_COUNT, errors);
        }
        if (feedBind != null && !feedBind.isEmpty()) {
            checkZinstantDescriptor(loader,
                    com.ez.zalopatch.DexKitZinstantFingerprint.OWNER_FEED_ADS, feedBind,
                    com.ez.zalopatch.DexKitZinstantFingerprint.FEED_PARAM_COUNT, errors);
        }
        return errors.isEmpty();
    }

    private static void checkZinstantDescriptor(ClassLoader loader, String owner, String name,
                                                int parameterCount, List<String> errors) {
        Class<?> view = load(owner, loader, errors);
        if (view == null) {
            return;
        }
        if (!android.view.View.class.isAssignableFrom(view)) {
            errors.add(owner + " is not a View subtype");
        }
        if (view.getDeclaredConstructors().length == 0) {
            errors.add(owner + " has no constructor");
        }
        method(view, name, Void.TYPE, parameterCount, errors);
    }

    private static boolean checkStatusPrivacySeen(SymbolProfile schema, ClassLoader loader,
                                                  List<String> errors) {
        // Seen protection validates direct ACK on the message repository independently of typing.
        Class<?> repository = load(schema.string(
                "symbols.chat.message_repository_class", ""), loader, errors);
        if (repository != null) {
            checkChatAck(repository, schema.string("symbols.chat.send_ack_method", ""), errors);
        }
        // Seen-queue route is optional: validate only when its classes resolve and never
        // fail the family on it, so direct ack stays available when the ack type field
        // is unresolved (its semantics need separate evidence).
        Class<?> ack = tryLoad(schema.string("symbols.chat.seen_ack_class", ""), loader);
        Class<?> manager = tryLoad(schema.string(
                "symbols.chat.send_seen_manager_class", ""), loader);
        if (manager != null && ack != null) {
            methodExact(manager, schema.string("symbols.chat.send_seen_single_method", ""),
                    Void.TYPE, new ArrayList<>(), ack);
            methodExact(manager, schema.string("symbols.chat.send_seen_batch_method", ""),
                    Void.TYPE, new ArrayList<>(), ArrayList.class);
            field(ack, schema.string("symbols.chat.seen_ack_type_field", ""),
                    Integer.TYPE, new ArrayList<>());
        }
        return errors.isEmpty();
    }

    private static boolean checkStatusPrivacyTyping(SymbolProfile schema, ClassLoader loader,
                                                    List<String> errors) {
        String repositoryName = schema.string("symbols.chat.message_repository_class", "");
        String typingClassName = schema.string("symbols.chat.send_typing_class", "");
        boolean splitOwner = !typingClassName.isEmpty() && !typingClassName.equals(repositoryName);
        if (typingClassName.isEmpty()) {
            typingClassName = repositoryName;
        }
        Class<?> typingOwner = load(typingClassName, loader, errors);
        if (typingOwner != null) {
            checkChatTyping(typingOwner,
                    schema.string("symbols.chat.send_typing_method", ""), splitOwner, errors);
        }
        return errors.isEmpty();
    }

    static boolean checkStatusPrivacyOnline(SymbolProfile schema, ClassLoader loader,
                                            List<String> errors) {
        Class<?> prefClass = load(schema.string(
                DexKitChatFingerprint.ANCHOR_ONLINE_PREF_CLASS, ""), loader, errors);
        String prefMethod = schema.string(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_METHOD, "");
        if (prefClass != null
                && DexKitChatFingerprint.onlinePrefMethod(prefClass, prefMethod) == null) {
            errors.add(prefClass.getName() + "#" + prefMethod + " online pref signature changed");
        }
        Class<?> manager = load(schema.string(
                DexKitChatFingerprint.ANCHOR_ONLINE_FRIEND_MANAGER_CLASS, ""), loader, errors);
        String lastActive = schema.string(DexKitChatFingerprint.ANCHOR_ONLINE_LAST_ACTIVE_METHOD, "");
        String friends = schema.string(DexKitChatFingerprint.ANCHOR_ONLINE_FRIENDS_METHOD, "");
        if (manager != null) {
            if (DexKitChatFingerprint.onlineLastActiveMethod(manager, lastActive) == null) {
                errors.add(manager.getName() + "#" + lastActive + " last-active signature changed");
            }
            if (DexKitChatFingerprint.onlineFriendsMethod(manager, friends) == null) {
                errors.add(manager.getName() + "#" + friends + " online-friends signature changed");
            }
        }
        return errors.isEmpty();
    }

    private static boolean checkStoryRequest(SymbolProfile schema, ClassLoader loader,
                                              boolean suggested, List<String> errors) {
        String owner = schema.string(suggested ? DexKitStoryFingerprint.ANCHOR_SUGGESTED_CLASS
                : DexKitStoryFingerprint.ANCHOR_SEEN_CLASS, "");
        String name = schema.string(suggested ? DexKitStoryFingerprint.ANCHOR_SUGGESTED_METHOD
                : DexKitStoryFingerprint.ANCHOR_SEEN_METHOD, "");
        Class<?> type = load(owner, loader, errors);
        if (type != null && DexKitStoryFingerprint.requestMethod(type, name, suggested) == null) {
            errors.add(owner + "#" + name + " story request signature changed");
        }
        return errors.isEmpty();
    }

    /** Live check: resolved chat repository declares the direct seen-ack shape. */
    static void checkChatAck(Class<?> repository, String ackMethod, List<String> errors) {
        if (repository == null) {
            return;
        }
        methodExact(repository, ackMethod, Void.TYPE, errors,
                List.class, Boolean.TYPE, Boolean.TYPE, Boolean.TYPE);
    }

    /** Live check: typing owner declares the legacy or split-use-case typing shape. */
    static void checkChatTyping(Class<?> typingOwner, String typingMethod, boolean splitOwner,
                                List<String> errors) {
        if (typingOwner == null) {
            return;
        }
        if (DexKitChatFingerprint.typingMethod(typingOwner, typingMethod, splitOwner) == null) {
            errors.add(typingOwner.getName() + "#" + typingMethod + " typing signature changed");
        }
    }

    /** Live check: the resolved chat repository declares both send shapes. */
    static void checkChatRepository(Class<?> repository, String ackMethod, String typingMethod,
                                    List<String> errors) {
        checkChatRepository(repository, ackMethod, repository, typingMethod, errors);
    }

    /** Live check: direct seen-ack on repository plus legacy or use-case typing sender. */
    static void checkChatRepository(Class<?> repository, String ackMethod, Class<?> typingOwner,
                                    String typingMethod, List<String> errors) {
        checkChatAck(repository, ackMethod, errors);
        boolean splitOwner = typingOwner != null && repository != null && typingOwner != repository;
        checkChatTyping(typingOwner, typingMethod, splitOwner, errors);
    }

    /** Loads a class, returning null without recording an error when it is absent. */
    private static Class<?> tryLoad(String name, ClassLoader loader) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        try {
            return Class.forName(name, false, loader);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Call recording family. The neighbouring profile's symbols may be entirely
     * unrelated on an unmapped artifact: on 260901903 {@code zh.a} (the 260802903 peer
     * manager) is a date/TimeZone helper, so the peer-handle chain resolved to nothing
     * and the feature only discovered it when a real call fired a callback. Validate the
     * full chain up front so a stale family reports stale and never arms.
     */
    private static boolean checkCallRecording(SymbolProfile schema, ClassLoader loader,
                                              List<String> errors) {
        // T1a: only the stable ZRTC core gates this result. The obfuscated
        // activity/peer-manager/callback letters below are shape-checked into the
        // advisory channel; their drift is reported at use time inside the feature
        // (resolveCurrentSession) and never blocks the core here.
        List<String> coreErrors = new ArrayList<>();
        Class<?> peer = load(STABLE_CALL_PEER_JNI_CLASS, loader, coreErrors);
        if (peer != null) {
            methodExact(peer, "zrtc_peer_start_record_audio", Void.TYPE, coreErrors,
                    Long.TYPE, Boolean.TYPE, String.class);
            methodExact(peer, "zrtc_peer_is_in_call", Boolean.TYPE, coreErrors,
                    Long.TYPE);
            methodNamed(peer, "zrtc_peer_register_callback", coreErrors);
            methodNamed(peer, "zrtc_peer_make_call", coreErrors);
            methodNamed(peer, "zrtc_peer_incoming_call", coreErrors);
            methodNamed(peer, "zrtc_peer_register_in_audio_stream", coreErrors);
            methodNamed(peer, "zrtc_peer_register_out_audio_stream", coreErrors);
        }
        load(STABLE_CALL_CALLBACK_CLASS, loader, coreErrors);
        load(CALL_ACTIVITY_CLASS, loader, coreErrors);
        errors.addAll(coreErrors);
        Class<?> activity = tryLoad(CALL_ACTIVITY_CLASS, loader);
        if (activity != null) {
            String readyMethod = schema.string("symbols.call_recording.activity_ready_method", "");
            if (declaredMethodInHierarchy(activity, readyMethod) == null) {
                errors.add(CALL_ACTIVITY_CLASS + "#" + readyMethod + " missing");
            }
            String stateField = schema.string(
                    "symbols.call_recording.activity_call_state_field", "");
            Field state = declaredFieldInHierarchy(activity, stateField);
            if (state == null) {
                errors.add(CALL_ACTIVITY_CLASS + "#" + stateField + " field missing");
            } else {
                String connected = schema.string(
                        "symbols.call_recording.activity_connected_method", "");
                Method method = declaredMethodInHierarchy(state.getType(), connected);
                if (method == null || method.getParameterTypes().length != 0
                        || method.getReturnType() != Boolean.TYPE) {
                    errors.add(state.getType().getName() + "#" + connected
                            + " connected predicate missing");
                }
            }
        }
        load(schema.string("symbols.call_recording.callback_class", ""), loader, errors);
        Class<?> manager = load(schema.string("symbols.call_recording.peer_manager_class", ""),
                loader, errors);
        if (manager != null) {
            String instanceMethod = schema.string(
                    "symbols.call_recording.peer_manager_instance_method", "");
            Method instance = declaredMethodInHierarchy(manager, instanceMethod);
            if (instance == null || instance.getParameterTypes().length != 0
                    || !Modifier.isStatic(instance.getModifiers())) {
                errors.add(manager.getName() + "#" + instanceMethod
                        + " static accessor missing");
            }
            String containerName = schema.string(
                    "symbols.call_recording.peer_container_field", "");
            Field container = declaredFieldInHierarchy(manager, containerName);
            if (container == null) {
                errors.add(manager.getName() + "#" + containerName + " field missing");
            } else {
                String handleName = schema.string(
                        "symbols.call_recording.peer_handle_field", "");
                Field handle = declaredFieldInHierarchy(container.getType(), handleName);
                if (handle == null || handle.getType() != Long.TYPE) {
                    errors.add(container.getType().getName() + "#" + handleName
                            + " long handle missing");
                }
            }
        }
        return coreErrors.isEmpty();
    }

    /**
     * Live validation for a DexKit-resolved deleted-group store: the class must exist,
     * hold a static field of its own type, and declare an instance {@code (String)Z}
     * membership check. Used before the overlay arms the filter.
     */
    static boolean checkDexkitDeletedGroup(ClassLoader loader, String className,
                                           String fieldName, String methodName,
                                           List<String> errors) {
        if (className == null || className.isEmpty()
                || fieldName == null || fieldName.isEmpty()
                || methodName == null || methodName.isEmpty()) {
            errors.add("deleted-group anchors incomplete");
            return false;
        }
        try {
            Class<?> store = Class.forName(className, false, loader);
            Field field = declaredFieldInHierarchy(store, fieldName);
            if (field == null || !Modifier.isStatic(field.getModifiers())
                    || field.getType() != store) {
                errors.add(className + "#" + fieldName + " singleton missing");
                return false;
            }
            Method check = declaredMethodInHierarchy(store, methodName);
            if (check == null || Modifier.isStatic(check.getModifiers())
                    || check.getParameterTypes().length != 1
                    || check.getParameterTypes()[0] != String.class
                    || check.getReturnType() != Boolean.TYPE) {
                errors.add(className + "#" + methodName + " membership check missing");
                return false;
            }
            return true;
        } catch (Throwable throwable) {
            errors.add(familyError("inbox_deleted_group", throwable));
            return false;
        }
    }

    /**
     * Inbox row-behavior symbols: friend-manager follow chain, topOut marker chain, box
     * row classes, and the MessagesView adapter field. These feed OA detection, box
     * filtering, and native navigation; each is checked against the live host so a
     * drifted letter fails closed per sub-behavior instead of misclassifying rows.
     */
    private static boolean checkInboxRows(SymbolProfile schema, ClassLoader loader,
                                          List<String> errors) {
        Class<?> view = load(schema.string("symbols.inbox.message_view_class", ""),
                loader, errors);
        if (view != null) {
            String adapterField = schema.string(
                    "symbols.inbox.messages_view_adapter_field", "");
            if (declaredFieldInHierarchy(view, adapterField) == null) {
                errors.add("messages_view_adapter_field " + adapterField + " missing");
            }
        }
        // Optional: the OA follow chain is a secondary signal; topOut and the native
        // category already discriminate OA on device, so a stale manager name is advisory.
        Class<?> manager = tryLoad(schema.string("symbols.inbox.friend_manager_class", ""),
                loader);
        if (manager != null) {
            String instance = schema.string(
                    "symbols.inbox.friend_manager_instance_method", "");
            Method accessor = declaredMethodInHierarchy(manager, instance);
            if (accessor == null || accessor.getParameterTypes().length != 0
                    || !Modifier.isStatic(accessor.getModifiers())) {
                errors.add(manager.getName() + "#" + instance + " static accessor missing");
            }
            List<String> follows = schema.strings(
                    "symbols.inbox.friend_manager_follow_methods");
            if (follows.isEmpty()) {
                errors.add("friend_manager_follow_methods empty");
            }
            boolean anyFollow = false;
            for (String follow : follows) {
                Method check = declaredMethodInHierarchy(manager, follow);
                if (check != null && check.getParameterTypes().length == 1
                        && check.getParameterTypes()[0] == String.class
                        && check.getReturnType() == Boolean.TYPE) {
                    anyFollow = true;
                }
            }
            if (!follows.isEmpty() && !anyFollow) {
                errors.add(manager.getName() + " has none of " + follows + " (String)Z");
            }
        }
        Class<?> conversation = load(DexKitInboxFingerprint.CONVERSATION_CLASS, loader, errors);
        if (conversation != null) {
            String topOut = schema.string("symbols.inbox.top_out_field", "");
            Field marker = declaredFieldInHierarchy(conversation, topOut);
            if (marker == null) {
                errors.add("top_out_field " + topOut + " missing");
            } else {
                String valueField = schema.string("symbols.inbox.top_out_value_field", "");
                Field value = declaredFieldInHierarchy(marker.getType(), valueField);
                if (value == null || value.getType() != Integer.TYPE) {
                    errors.add(marker.getType().getName() + "#" + valueField
                            + " int value missing");
                }
            }
        }
        // Advisory only: no feature reads the biz-box item class (category filtering uses
        // the conversation marker), so a renamed item class must not mark rows stale.
        tryLoad(schema.string("symbols.inbox.biz_box_item_class", ""), loader);
        // Media Box is advisory. Its layout route needs no item class, and the
        // row-level sentinel guard rejects a reused class without failing inbox rows.
        // Optional: Strangers opens Zalo's native screen, so its box class is not required.
        tryLoad(schema.string("symbols.inbox.stranger_box_item_class", ""), loader);
        return errors.isEmpty();
    }

    /**
     * Bottom-tab auxiliary symbols, stable-shape only (T2a): the pager field by
     * type/setter shape and the home hook by the onPageSelected page callback.
     * The per-release letters are retired from code and schema. Advisory only —
     * the tab state and consumers arm from the DexKit overlay and runtime
     * discovery; a missing stable shape surfaces as a stale row, never disabling
     * working tabs.
     */
    private static boolean checkBottomTabsSymbols(SymbolProfile schema, ClassLoader loader,
                                                  List<String> errors) {
        Class<?> view = load(schema.string("symbols.bottom_tabs.main_tab_view_class", ""),
                loader, errors);
        if (view != null) {
            if (!hasPagerShapedField(view)) {
                errors.add("MainTabView has no pager-shaped field");
            }
            if (declaredMethodInHierarchy(view, "onPageSelected") == null) {
                errors.add("MainTabView#onPageSelected missing");
            }
        }
        List<String> consumers = schema.strings("symbols.bottom_tabs.consumer_adapter_classes");
        if (consumers.isEmpty()) {
            errors.add("consumer_adapter_classes empty");
        }
        for (String adapter : consumers) {
            Class<?> consumer = load(adapter, loader, errors);
            if (consumer != null && !BottomTabsArrays.hasTabArrayFields(consumer)) {
                errors.add("consumer adapter shape changed: " + adapter);
            }
        }
        List<String> states = schema.strings("symbols.bottom_tabs.current_state_classes");
        if (states.isEmpty()) {
            errors.add("current_state_classes empty");
        }
        for (String state : states) {
            load(state, loader, errors);
        }
        return errors.isEmpty();
    }

    /**
     * Chat reaction long-press symbols. The stable reaction surfaces need no schema, but
     * when a profile names a long-press method and armed field they must have the hooked
     * shape (void no-arg method, boolean field) on the stable chat row; otherwise the
     * hook silently matches nothing. Empty names mean the profile leaves this to the
     * stable surfaces and pass vacuously.
     */
    private static boolean checkChatReaction(SymbolProfile schema, ClassLoader loader,
                                             List<String> errors) {
        String methodName = schema.string("symbols.chat.reaction_long_press_method", "");
        String armedField = schema.string("symbols.chat.reaction_long_press_armed_field", "");
        if (methodName.isEmpty() && armedField.isEmpty()) {
            return true;
        }
        if (methodName.isEmpty() || armedField.isEmpty()) {
            errors.add("reaction long-press method/field half present");
            return false;
        }
        Class<?> row = load("com.zing.zalo.ui.chat.chatrow.ChatRow", loader, errors);
        if (row != null) {
            Method method = declaredMethodInHierarchy(row, methodName);
            if (method == null || method.getParameterTypes().length != 0
                    || method.getReturnType() != Void.TYPE) {
                errors.add("reaction_long_press_method " + methodName + " not void()");
            }
            Field field = declaredFieldInHierarchy(row, armedField);
            if (field == null || field.getType() != Boolean.TYPE) {
                errors.add("reaction_long_press_armed_field " + armedField + " not boolean");
            }
        }
        return errors.isEmpty();
    }

    private static boolean checkZinstantNetwork(SymbolProfile schema, ClassLoader loader, List<String> errors) {
        Class<?> communicator = load(schema.string("symbols.zinstant.communicator_class", ""), loader, errors);
        List<String> names = schema.strings("symbols.zinstant.network_methods");
        if (names.isEmpty()) { errors.add("symbols.zinstant.network_methods missing"); return false; }
        if (communicator != null && !hasAnyDeclaredMethod(communicator, names)) errors.add(communicator.getName() + " has none of " + names);
        return errors.isEmpty();
    }

    private static boolean checkZinstantScript(SymbolProfile schema, ClassLoader loader, List<String> errors) {
        Class<?> scriptHelper = load(schema.string("symbols.zinstant.script_helper_class", ""), loader, errors);
        List<String> voidNames = schema.strings("symbols.zinstant.script_void_methods");
        List<String> objNames = schema.strings("symbols.zinstant.script_object_methods");
        if (voidNames.isEmpty()) errors.add("symbols.zinstant.script_void_methods missing");
        if (objNames.isEmpty()) errors.add("symbols.zinstant.script_object_methods missing");
        if (scriptHelper != null) {
            checkDeclaredReturnKind(scriptHelper, voidNames, true, errors);
            checkDeclaredReturnKind(scriptHelper, objNames, false, errors);
        }
        return errors.isEmpty();
    }

    private static boolean hasAnyDeclaredMethod(Class<?> owner, List<String> names) {
        for (Method m : owner.getDeclaredMethods()) if (names.contains(m.getName())) return true;
        return false;
    }

    private static void checkDeclaredReturnKind(Class<?> owner, List<String> names, boolean expectVoid, List<String> errors) {
        for (String name : names) {
            if (name == null || name.isEmpty()) continue;
            boolean matched = false;
            for (Method m : owner.getDeclaredMethods()) {
                if (name.equals(m.getName()) && (m.getReturnType() == Void.TYPE) == expectVoid) { matched = true; break; }
            }
            if (!matched) errors.add(owner.getName() + " missing " + (expectVoid ? "void " : "non-void ") + name);
        }
    }

    /**
     * Live validation for a DexKit-resolved call callback: it must be a subclass of the
     * stable ZRTC base and declare at least one observed lifecycle callback. Without this
     * the overlay could arm the base class, whose hooks never fire because the registered
     * subclass overrides them.
     */
    static boolean checkDexkitCallCallback(ClassLoader loader, String className,
                                           List<String> errors) {
        if (className == null || className.isEmpty()) {
            errors.add("call callback class missing");
            return false;
        }
        try {
            Class<?> type = Class.forName(className, false, loader);
            Class<?> base = Class.forName(DexKitCallFingerprint.CALLBACK_BASE, false, loader);
            if (!base.isAssignableFrom(type) || type == base) {
                errors.add(className + " is not a CallCallback subclass");
                return false;
            }
            for (java.lang.reflect.Method method : type.getDeclaredMethods()) {
                if (!Modifier.isStatic(method.getModifiers())
                        && CallRecordingLifecycle.observes(method.getName())) {
                    return true;
                }
            }
            errors.add(className + " overrides no observed callback");
            return false;
        } catch (Throwable throwable) {
            errors.add(familyError("call_callback", throwable));
            return false;
        }
    }

    /**
     * Live validation for a DexKit-resolved chat expiry state: the enum declares both
     * states and the classifier is a static method returning the enum. Without this the
     * overlay could arm a rewrite on an unrelated state machine.
     */
    static boolean checkDexkitMediaState(ClassLoader loader, String stateClass,
                                        String classifierClass, String classifierMethod,
                                        List<String> errors) {
        if (stateClass == null || stateClass.isEmpty() || classifierClass == null
                || classifierClass.isEmpty() || classifierMethod == null
                || classifierMethod.isEmpty()) {
            errors.add("media state anchors incomplete");
            return false;
        }
        try {
            Class<?> state = Class.forName(stateClass, false, loader);
            if (!state.isEnum()) {
                errors.add(stateClass + " is not an enum");
                return false;
            }
            boolean expired = false;
            boolean fresh = false;
            for (java.lang.reflect.Field field : state.getDeclaredFields()) {
                if (!field.isEnumConstant()) {
                    continue;
                }
                if ("BIG_FILE_EXPIRED".equals(field.getName())) {
                    expired = true;
                } else if ("BIG_FILE_NOT_EXPIRED".equals(field.getName())) {
                    fresh = true;
                }
            }
            if (!expired || !fresh) {
                errors.add(stateClass + " declares no expiry states");
                return false;
            }
            Class<?> owner = Class.forName(classifierClass, false, loader);
            Method classifier = declaredMethodInHierarchy(owner, classifierMethod);
            if (classifier == null
                    || !Modifier.isStatic(classifier.getModifiers())
                    || classifier.getReturnType() != state) {
                errors.add(classifierClass + "#" + classifierMethod
                        + " static state classifier missing");
                return false;
            }
            return true;
        } catch (Throwable throwable) {
            errors.add(familyError("media_state", throwable));
            return false;
        }
    }

    /** Live signature check for both Adtima Boolean gates after semantic DexKit resolution. */
    static boolean checkDexkitAdtimaGates(ClassLoader loader,
            String windowClass, String windowMethod, String trackingClass, String trackingMethod,
            List<String> errors) {
        if (windowClass == null || windowClass.isEmpty() || windowMethod == null
                || windowMethod.isEmpty() || trackingClass == null || trackingClass.isEmpty()
                || trackingMethod == null || trackingMethod.isEmpty()) {
            errors.add("Adtima gate anchors incomplete");
            return false;
        }
        checkStaticBooleanNoArgs(loader, windowClass, windowMethod, errors);
        checkStaticBooleanNoArgs(loader, trackingClass, trackingMethod, errors);
        if ((windowClass + "#" + windowMethod).equals(trackingClass + "#" + trackingMethod)) {
            errors.add("offline-window and tracking gates are not distinct");
        }
        return errors.isEmpty();
    }

    private static void checkStaticBooleanNoArgs(ClassLoader loader, String className,
                                                  String methodName, List<String> errors) {
        try {
            Class<?> owner = Class.forName(className, false, loader);
            Method method = owner.getDeclaredMethod(methodName);
            if (!Modifier.isStatic(method.getModifiers())
                    || method.getReturnType() != Boolean.TYPE) {
                errors.add(className + "#" + methodName + " is not static boolean()");
            }
        } catch (Throwable throwable) {
            errors.add(className + "#" + methodName + " signature missing");
        }
    }

    private static boolean checkAdtimaGates(SymbolProfile schema, ClassLoader loader,
                                            List<String> errors) {
        return checkDexkitAdtimaGates(loader,
                schema.string(DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS, ""),
                schema.string(DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD, ""),
                schema.string(DexKitAdtimaFingerprint.TRACKING_GATE_CLASS, ""),
                schema.string(DexKitAdtimaFingerprint.TRACKING_GATE_METHOD, ""), errors);
    }
    static boolean checkDexkitCallPeer(ClassLoader loader, String className, String accessor,
                                       String containerField, String handleField,
                                       List<String> errors) {
        if (className == null || className.isEmpty() || accessor == null || accessor.isEmpty()
                || containerField == null || containerField.isEmpty()
                || handleField == null || handleField.isEmpty()) {
            errors.add("call peer anchors incomplete");
            return false;
        }
        try {
            Class<?> manager = Class.forName(className, false, loader);
            Method instance = declaredMethodInHierarchy(manager, accessor);
            if (instance == null || instance.getParameterTypes().length != 0
                    || !Modifier.isStatic(instance.getModifiers())
                    || instance.getReturnType() != manager) {
                errors.add(className + "#" + accessor + " static self accessor missing");
                return false;
            }
            Field container = declaredFieldInHierarchy(manager, containerField);
            if (container == null || Modifier.isStatic(container.getModifiers())) {
                errors.add(className + "#" + containerField + " container missing");
                return false;
            }
            Field handle = declaredFieldInHierarchy(container.getType(), handleField);
            if (handle == null || handle.getType() != Long.TYPE) {
                errors.add(container.getType().getName() + "#" + handleField
                        + " long handle missing");
                return false;
            }
            return true;
        } catch (Throwable throwable) {
            errors.add(familyError("call_peer", throwable));
            return false;
        }
    }

    private static Method declaredMethodInHierarchy(Class<?> owner, String name) {
        if (owner == null || name == null || name.isEmpty()) {
            return null;
        }
        for (Class<?> type = owner; type != null && type != Object.class;
                type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (name.equals(method.getName())) {
                    return method;
                }
            }
        }
        return null;
    }

    private static Field declaredFieldInHierarchy(Class<?> owner, String name) {
        if (owner == null || name == null || name.isEmpty()) {
            return null;
        }
        for (Class<?> type = owner; type != null && type != Object.class;
                type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (name.equals(field.getName())) {
                    return field;
                }
            }
        }
        return null;
    }

    /**
     * Pager field by stable shape: a MainTabView instance field typed as the
     * swipeable pager (ViewPagerCustomSwipeable), or whose type carries
     * setCurrentItem. The obfuscated field letter shuffles every release
     * (L0/K0/J0); the type and the setter are the stable substitutes the
     * force-home runtime already falls back to.
     */
    private static boolean hasPagerShapedField(Class<?> view) {
        if (view == null) {
            return false;
        }
        for (Class<?> type = view; type != null && type != Object.class;
                type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                Class<?> fieldType = field.getType();
                if (fieldType == null) {
                    continue;
                }
                if (fieldType.getName().endsWith("ViewPagerCustomSwipeable")) {
                    return true;
                }
                for (Method method : fieldType.getMethods()) {
                    if ("setCurrentItem".equals(method.getName())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean checkPasscodeGrace(SymbolProfile schema, ClassLoader loader,
                                              List<String> errors) {
        // Version drift rule: resolve the reader per profile as the static (I,String,Z)I invoked
        // immediately after const-string "SaveActiveTimePasscodeSetting", not by remembered name.
        // The setter is preflight-only and never hooked by any feature, so a missing setter
        // does not block the reader (reader-only arming); the setter anchors stay in the
        // DexKit vocabulary for future resolution.
        String prefKey = schema.string("symbols.passcode.active_time_pref_key", "");
        if (!"SaveActiveTimePasscodeSetting".equals(prefKey)) {
            errors.add("passcode preference key changed");
        }
        return checkDexkitPasscodeReader(loader,
                schema.string("symbols.passcode.prefs_int_reader_class", ""),
                schema.string("symbols.passcode.prefs_int_reader_method", ""), errors);
    }

    /** Shared keyed config reader: exact static {@code (String, int) -> int} shape. */
    private static boolean checkRemoteConfig(SymbolProfile schema, ClassLoader loader,
                                             List<String> errors) {
        String className = schema.string(
                "symbols.remote_config.int_reader_class", "");
        String methodName = schema.string(
                "symbols.remote_config.int_reader_method", "");
        if (className.isEmpty() || methodName.isEmpty()) {
            errors.add("remote config integer reader anchor missing");
            return false;
        }
        Class<?> reader = load(className, loader, errors);
        if (reader != null) {
            staticMethodExact(reader, methodName, Integer.TYPE, errors,
                    String.class, Integer.TYPE);
        }
        return errors.isEmpty();
    }

    /**
     * DexKit Me-builder gate: the resolved builder exists on the stable TabMeView
     * with one parameter and a List return. Item classes, fields, and ids are
     * runtime-derived by the feature, never resolved; the hook's list-product
     * observation plus marker matching are the remaining semantic checks.
     */
    static boolean checkDexkitMeBuilder(ClassLoader loader, String builderMethod,
                                        List<String> errors) {
        Class<?> tabMe;
        try {
            tabMe = load("com.zing.zalo.ui.maintab.me.TabMeView", loader, errors);
        } catch (Throwable throwable) {
            errors.add("TabMeView missing");
            return false;
        }
        if (tabMe == null) {
            return false;
        }
        if (builderMethod == null || builderMethod.isEmpty()) {
            errors.add("TabMeView builder name missing");
            return false;
        }
        int matches = 0;
        for (Method method : tabMe.getDeclaredMethods()) {
            if (!builderMethod.equals(method.getName())) {
                continue;
            }
            if (method.getParameterTypes().length == 1
                    && List.class.isAssignableFrom(method.getReturnType())) {
                matches++;
            }
        }
        if (matches == 0) {
            errors.add("TabMeView#" + builderMethod + " builder shape changed");
        }
        return errors.isEmpty();
    }

    /**
     * DexKit inbox-category gate: the resolved category field is an int on the
     * stable Conversation class. The normal item class, adapter, row methods, and
     * box classes are runtime-derived and validated at hook time, never here.
     */
    static boolean checkDexkitInboxCategory(ClassLoader loader, String categoryField,
                                            List<String> errors) {
        Class<?> conversation = load(
                "com.zing.zalo.data.chat.model.tabmessage.Conversation", loader, errors);
        if (conversation != null) {
            field(conversation, categoryField, Integer.TYPE, errors);
        }
        return errors.isEmpty();
    }

    /**
     * DexKit reader-only passcode gate: the exact static {@code (int, String, boolean)
     * -> int} shape on the resolved reader class. Used when the setter is not
     * resolvable on the installed artifact. The setter is preflight-only (never
     * hooked); hook safety rests on the reader's key-bound uniqueness plus the live
     * shape check here plus the hook's runtime key-equality guard.
     */
    static boolean checkDexkitPasscodeReader(ClassLoader loader, String readerClass,
                                             String readerMethod, List<String> errors) {
        Class<?> reader = load(readerClass, loader, errors);
        if (reader != null) {
            staticMethodExact(reader, readerMethod,
                    Integer.TYPE, errors, Integer.TYPE, String.class, Boolean.TYPE);
        }
        return errors.isEmpty();
    }

    /**
     * Telemetry analytics-DAO gate: the four zero-arg accessors exist on the Room
     * generated database with DAO-shaped (non-void, non-primitive, non-framework)
     * returns. The event/screen/session/view mapping itself is DexKit-resolved via
     * table linkage; this gate proves the accessors exist with hookable shapes.
     */
    static boolean checkTelemetry(SymbolProfile schema, ClassLoader loader,
                                  List<String> errors) {
        Class<?> database = load(schema.string("symbols.telemetry.analytics_db_class", ""),
                loader, errors);
        if (database == null) {
            return false;
        }
        String[] accessors = {
                schema.string("symbols.telemetry.analytics_event_accessor", ""),
                schema.string("symbols.telemetry.analytics_screen_accessor", ""),
                schema.string("symbols.telemetry.analytics_session_accessor", ""),
                schema.string("symbols.telemetry.analytics_view_accessor", "")};
        for (String name : accessors) {
            if (name == null || name.isEmpty()) {
                errors.add(database.getName() + " accessor name missing");
                continue;
            }
            try {
                Method method = database.getDeclaredMethod(name);
                Class<?> returns = method.getReturnType();
                if (returns == Void.TYPE || returns.isPrimitive()
                        || returns.getName().startsWith("java.")
                        || returns.getName().startsWith("android.")
                        || returns.getName().startsWith("androidx.")) {
                    errors.add(database.getName() + "#" + name + " accessor shape changed");
                }
            } catch (Throwable throwable) {
                errors.add(database.getName() + "#" + name + " accessor missing");
            }
        }
        return errors.isEmpty();
    }

    private static boolean checkBackupScheduled(SymbolProfile schema, ClassLoader loader,
                                                List<String> errors) {
        Class<?> owner = load(schema.string("symbols.backup.interval_reader_class", ""),
                loader, errors);
        if (owner != null) {
            String name = schema.string("symbols.backup.interval_reader_method", "");
            try {
                Method method = owner.getDeclaredMethod(name,
                        Long.TYPE, Boolean.TYPE, String.class);
                if (method.getReturnType() != Long.TYPE || !Modifier.isStatic(method.getModifiers())) {
                    errors.add(owner.getName() + "#" + name + " shape changed");
                }
            } catch (Throwable throwable) {
                errors.add(owner.getName() + "#" + name + " signature changed");
            }
        }
        return errors.isEmpty();
    }

    /**
     * The webview anchors have two different owners: the open dispatch lives on the extracted
     * Kotlin companion sibling, the redirect transform on {@code ZaloWebView} itself. Both
     * re-obfuscate per release; the first and last dispatch parameters are interfaces whose names
     * rotate, so only their positions are pinned and the middle four types carry the shape.
     */
    private static boolean checkWebviewExternalize(SymbolProfile schema, ClassLoader loader,
                                                   List<String> errors) {
        Class<?> webView = load(schema.string("symbols.webview.zalo_web_view_class", ""),
                loader, errors);
        Class<?> companion = load(schema.string("symbols.webview.companion_class", ""),
                loader, errors);
        if (webView != null) {
            String transform = schema.string("symbols.webview.redirect_transform_method", "");
            try {
                Method method = webView.getDeclaredMethod(transform, android.net.Uri.class);
                if (method.getReturnType() != android.net.Uri.class
                        || !Modifier.isStatic(method.getModifiers())) {
                    errors.add(webView.getName() + "#" + transform + " shape changed");
                }
            } catch (Throwable throwable) {
                errors.add(webView.getName() + "#" + transform + " signature changed");
            }
        }
        if (companion != null) {
            String dispatch = schema.string("symbols.webview.open_dispatch_method", "");
            int matches = 0;
            for (Method method : companion.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                if (dispatch.equals(method.getName())
                        && method.getReturnType() == Void.TYPE
                        && Modifier.isStatic(method.getModifiers())
                        && parameters.length == 6
                        && parameters[0].isInterface()
                        && parameters[1] == String.class
                        && parameters[2] == android.os.Bundle.class
                        && parameters[3] == Boolean.TYPE
                        && parameters[4] == Integer.TYPE
                        && parameters[5].isInterface()) {
                    matches++;
                }
            }
            if (matches != 1) {
                errors.add(companion.getName() + "#" + dispatch
                        + " expected one matching method, found " + matches);
            }
        }
        return errors.isEmpty();
    }

    private static Class<?> load(String name, ClassLoader loader, List<String> errors) {
        if (name == null || name.isEmpty()) {
            errors.add("class name missing");
            return null;
        }
        try {
            return Class.forName(name, false, loader);
        } catch (Throwable throwable) {
            errors.add("class missing: " + name);
            return null;
        }
    }

    private static void field(Class<?> owner, String name, Class<?> type, List<String> errors) {
        if (name == null || name.isEmpty()) {
            errors.add(owner.getName() + " field name missing");
            return;
        }
        try {
            Field field = owner.getDeclaredField(name);
            if (type != null && field.getType() != type) {
                errors.add(owner.getName() + "#" + name + " field type changed");
            }
        } catch (Throwable throwable) {
            errors.add(owner.getName() + "#" + name + " field missing");
        }
    }

    private static void method(Class<?> owner, String name, Class<?> returnType,
                               int parameterCount, List<String> errors) {
        if (name == null || name.isEmpty()) {
            errors.add(owner.getName() + " method name missing");
            return;
        }
        int matches = 0;
        for (Method method : owner.getDeclaredMethods()) {
            if (name.equals(method.getName())
                    && method.getParameterTypes().length == parameterCount
                    && (returnType == null || returnType.isAssignableFrom(method.getReturnType()))) {
                matches++;
            }
        }
        if (matches != 1) {
            errors.add(owner.getName() + "#" + name + " expected one matching method, found "
                    + matches);
        }
    }

    private static void methodNamed(Class<?> owner, String name, List<String> errors) {
        if (name == null || name.isEmpty()) {
            errors.add(owner.getName() + " method name missing");
            return;
        }
        for (Method method : owner.getDeclaredMethods()) {
            if (name.equals(method.getName())) {
                return;
            }
        }
        errors.add(owner.getName() + "#" + name + " method missing");
    }

    private static void methodExact(Class<?> owner, String name, Class<?> returnType,
                                    List<String> errors, Class<?>... parameterTypes) {
        if (name == null || name.isEmpty()) {
            errors.add(owner.getName() + " method name missing");
            return;
        }
        try {
            Method method = owner.getDeclaredMethod(name, parameterTypes);
            if (method.getReturnType() != returnType) {
                errors.add(owner.getName() + "#" + name + " return type changed");
            }
        } catch (Throwable throwable) {
            errors.add(owner.getName() + "#" + name + " signature changed");
        }
    }

    private static void staticMethodExact(Class<?> owner, String name, Class<?> returnType,
                                          List<String> errors, Class<?>... parameterTypes) {
        if (name == null || name.isEmpty()) {
            errors.add(owner.getName() + " method name missing");
            return;
        }
        try {
            Method method = owner.getDeclaredMethod(name, parameterTypes);
            if (method.getReturnType() != returnType
                    || !Modifier.isStatic(method.getModifiers())) {
                errors.add(owner.getName() + "#" + name + " static signature changed");
            }
        } catch (Throwable throwable) {
            errors.add(owner.getName() + "#" + name + " signature changed");
        }
    }

    static final class Result {
        final java.util.EnumMap<com.ez.zalopatch.DexKitVideoAdsFingerprint.Route, Boolean> videoAds =
                new java.util.EnumMap<>(com.ez.zalopatch.DexKitVideoAdsFingerprint.Route.class);
        final java.util.EnumMap<com.ez.zalopatch.DexKitVideoAdsFingerprint.Route, List<String>> videoAdsErrors =
                new java.util.EnumMap<>(com.ez.zalopatch.DexKitVideoAdsFingerprint.Route.class);

        Result() {
            for (com.ez.zalopatch.DexKitVideoAdsFingerprint.Route route
                    : com.ez.zalopatch.DexKitVideoAdsFingerprint.Route.values()) {
                videoAds.put(route, false);
                videoAdsErrors.put(route, new ArrayList<>());
            }
        }

        boolean inboxMedia;
        boolean inboxCategories;
        boolean me;
        boolean bottomTabs;
        boolean zinstantMessage;
        boolean zinstantFeed;
        boolean statusPrivacySeen;
        boolean statusPrivacyTyping;
        boolean statusPrivacyOnline;
        boolean storySeen;
        boolean storySuggested;
        boolean passcodeGrace;
        boolean backupScheduled;
        boolean webviewExternalize;
        boolean telemetryDao;
        boolean remoteConfig;
        boolean callRecording;
        boolean inboxRows;
        boolean bottomTabsSymbols;
        boolean chatReaction;
        boolean zinstantNetwork;
        boolean zinstantScript;
        boolean originalPhoto;
        boolean adtima;
        boolean storyAds;
        boolean reactionSend;
        boolean recall;
        boolean miniChat;
        boolean translation;
        boolean notifications;
        boolean updatePopups;
        boolean callConfirm;
        boolean conversationProtection;
        boolean chatLimits;
        boolean saveMedia;
        final List<String> inboxMediaErrors = new ArrayList<>();
        final List<String> inboxCategoryErrors = new ArrayList<>();
        final List<String> meErrors = new ArrayList<>();
        final List<String> bottomErrors = new ArrayList<>();
        final List<String> zinstantMessageErrors = new ArrayList<>();
        final List<String> zinstantFeedErrors = new ArrayList<>();
        final List<String> statusPrivacySeenErrors = new ArrayList<>();
        final List<String> statusPrivacyTypingErrors = new ArrayList<>();
        final List<String> statusPrivacyOnlineErrors = new ArrayList<>();
        final List<String> storySeenErrors = new ArrayList<>();
        final List<String> storySuggestedErrors = new ArrayList<>();
        final List<String> passcodeGraceErrors = new ArrayList<>();
        final List<String> backupScheduledErrors = new ArrayList<>();
        final List<String> webviewErrors = new ArrayList<>();
        final List<String> telemetryDaoErrors = new ArrayList<>();
        final List<String> remoteConfigErrors = new ArrayList<>();
        final List<String> inboxRowsErrors = new ArrayList<>();
        final List<String> bottomTabsSymbolsErrors = new ArrayList<>();
        final List<String> chatReactionErrors = new ArrayList<>();
        final List<String> zinstantNetworkErrors = new ArrayList<>();
        final List<String> zinstantScriptErrors = new ArrayList<>();
        final List<String> zinstantSymbolsErrors = new ArrayList<>();
        final List<String> callRecordingErrors = new ArrayList<>();
        final List<String> originalPhotoErrors = new ArrayList<>();
        final List<String> adtimaErrors = new ArrayList<>();
        final List<String> storyAdsErrors = new ArrayList<>();
        final List<String> reactionSendErrors = new ArrayList<>();
        final List<String> recallErrors = new ArrayList<>();
        final List<String> miniChatErrors = new ArrayList<>();
        final List<String> translationErrors = new ArrayList<>();
        final List<String> notificationsErrors = new ArrayList<>();
        final List<String> updatePopupsErrors = new ArrayList<>();
        final List<String> callConfirmErrors = new ArrayList<>();
        final List<String> conversationProtectionErrors = new ArrayList<>();
        final List<String> chatLimitsErrors = new ArrayList<>();
        final List<String> saveMediaErrors = new ArrayList<>();

        boolean zinstantSymbols() {
            return zinstantNetwork && zinstantScript;
        }

        String reason(List<String> errors) {
            return errors.isEmpty() ? "structural preflight failed" : String.join("; ", errors);
        }

        /** Number of anchor families whose structure resolved, out of {@link #total()}. */
        int resolved() {
            int count = 0;
            if (inboxMedia) count++;
            if (inboxCategories) count++;
            if (me) count++;
            if (bottomTabs) count++;
            if (zinstantMessage) count++;
            if (zinstantFeed) count++;
            if (statusPrivacySeen) count++;
            if (statusPrivacyTyping) count++;
            if (statusPrivacyOnline) count++;
            if (storySeen) count++;
            if (storySuggested) count++;
            if (passcodeGrace) count++;
            if (backupScheduled) count++;
            if (webviewExternalize) count++;
            if (telemetryDao) count++;
            if (remoteConfig) count++;
            if (callRecording) count++;
            if (inboxRows) count++;
            if (bottomTabsSymbols) count++;
            if (chatReaction) count++;
            if (zinstantNetwork) count++;
            if (zinstantScript) count++;
            if (originalPhoto) count++;
            if (adtima) count++;
            if (storyAds) count++;
            if (reactionSend) count++;
            if (recall) count++;
            if (miniChat) count++;
            if (translation) count++;
            if (notifications) count++;
            if (updatePopups) count++;
            if (callConfirm) count++;
            if (conversationProtection) count++;
            if (chatLimits) count++;
            if (saveMedia) count++;
            for (Boolean resolved : videoAds.values()) if (Boolean.TRUE.equals(resolved)) count++;
            return count;
        }

        int total() {
            return 35 + com.ez.zalopatch.DexKitVideoAdsFingerprint.Route.values().length;
        }

        /** Per-family outcome, for a probe row that has to be read without the source at hand. */
        String breakdown() {
            StringBuilder value = new StringBuilder();
            append(value, "inbox_media", inboxMedia);
            append(value, "inbox_categories", inboxCategories);
            append(value, "me", me);
            append(value, "bottom_tabs", bottomTabs);
            append(value, "zinstant_message", zinstantMessage);
            append(value, "zinstant_feed", zinstantFeed);
            append(value, "status_privacy_seen", statusPrivacySeen);
            append(value, "status_privacy_typing", statusPrivacyTyping);
            append(value, "status_privacy_online", statusPrivacyOnline);
            append(value, "story_seen", storySeen);
            append(value, "story_suggested", storySuggested);
            append(value, "passcode_grace", passcodeGrace);
            append(value, "backup_scheduled", backupScheduled);
            append(value, "webview_externalize", webviewExternalize);
            append(value, "telemetry_dao", telemetryDao);
            append(value, "remote_config", remoteConfig);
            append(value, "call_recording", callRecording);
            append(value, "inbox_rows", inboxRows);
            append(value, "bottom_tabs_symbols", bottomTabsSymbols);
            append(value, "chat_reaction", chatReaction);
            append(value, "zinstant_network", zinstantNetwork);
            append(value, "zinstant_script", zinstantScript);
            append(value, "original_photo", originalPhoto);
            append(value, "adtima", adtima);
            append(value, "story_ads", storyAds);
            append(value, "reaction_send", reactionSend);
            append(value, "recall", recall);
            append(value, "mini_chat", miniChat);
            append(value, "translation", translation);
            append(value, "notifications", notifications);
            append(value, "update_popups", updatePopups);
            append(value, "call_confirm", callConfirm);
            append(value, "conversation_protection", conversationProtection);
            append(value, "chat_limits", chatLimits);
            append(value, "save_media", saveMedia);
            for (com.ez.zalopatch.DexKitVideoAdsFingerprint.Route route
                    : com.ez.zalopatch.DexKitVideoAdsFingerprint.Route.values()) {
                append(value, route.family(), Boolean.TRUE.equals(videoAds.get(route)));
            }
            return value.toString();
        }

        private static void append(StringBuilder value, String name, boolean resolved) {
            if (value.length() > 0) value.append(' ');
            value.append(name).append('=').append(resolved ? "ok" : "no");
        }
    }
}
