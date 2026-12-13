package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fixed DexKit anchor vocabulary for the extended pilot.
 *
 * <p>Each anchor names one obfuscated symbol by its schema path (the same path the
 * hook reads through {@code SymbolSchema}), plus the symbol kind for validation.
 * The order is fixed so serialized descriptor maps are deterministic. Anchors are
 * appended, never renamed or removed: the cache format revision already binds old
 * entries out.
 *
 * <p>Stable (non-obfuscated) companion classes live beside each family fingerprint
 * definition, not here; this catalog carries only the resolvable paths.
 */
public final class DexKitAnchors {
    /** Symbol kinds a resolved descriptor may take. */
    public enum Kind {
        CLASS,
        CLASS_LIST,
        METHOD,
        FIELD
    }

    /** One resolvable anchor: schema path plus expected symbol kind. */
    public static final class Anchor {
        public final String path;
        public final Kind kind;

        Anchor(String path, Kind kind) {
            this.path = path;
            this.kind = kind;
        }
    }

    private static final List<Anchor> ANCHORS = new ArrayList<>();

    static {
        // WebView externalize family.
        ANCHORS.add(new Anchor("symbols.webview.redirect_transform_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.webview.companion_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.webview.open_dispatch_method", Kind.METHOD));
        // Passcode grace family.
        ANCHORS.add(new Anchor("symbols.passcode.prefs_int_reader_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.passcode.prefs_int_reader_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.passcode.active_time_setter_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.passcode.active_time_setter_method", Kind.METHOD));
        // Scheduled backup family.
        ANCHORS.add(new Anchor("symbols.backup.interval_reader_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.backup.interval_reader_method", Kind.METHOD));
        // Telemetry analytics-DAO family.
        ANCHORS.add(new Anchor("symbols.telemetry.analytics_event_accessor", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.telemetry.analytics_screen_accessor", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.telemetry.analytics_session_accessor", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.telemetry.analytics_view_accessor", Kind.METHOD));
        // Call recording: the registered CallCallback implementation and the active-peer manager.
        ANCHORS.add(new Anchor("symbols.call_recording.callback_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.call_recording.peer_manager_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.call_recording.peer_manager_instance_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.call_recording.peer_container_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.call_recording.peer_handle_field", Kind.FIELD));
        // Chat big-file expiry state.
        ANCHORS.add(new Anchor("symbols.media.state_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.media.state_classifier_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.media.state_classifier_method", Kind.METHOD));
        // Inbox deleted-group store.
        ANCHORS.add(new Anchor("symbols.inbox.deleted_group_repository_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.inbox.deleted_group_repository_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.inbox.deleted_group_check_method", Kind.METHOD));
        // Bottom-tabs state family (flat leaves; the overlay synthesizes
        // current_tab_symbols/current_methods from exactly this set).
        ANCHORS.add(new Anchor("symbols.bottom_tabs.tabs_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.state_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.enum_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.singleton_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.icon_resolver_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.rebuild_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.refresh_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.hide_discovery_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.group_flag_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.message_index_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.phonebook_index_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.group_index_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.discovery_index_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.timeline_index_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.more_index_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.me_index_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.size_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.message_index_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.phonebook_index_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.group_index_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.discovery_index_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.timeline_index_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.more_index_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.me_index_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.size_index_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.group_enabled_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.timeline_enabled_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.discovery_enabled_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.more_enabled_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.me_enabled_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.icons_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.bottom_tabs.preloaded_field", Kind.FIELD));
        ANCHORS.add(new Anchor(DexKitBottomTabsFingerprint.ANCHOR_CONSUMER_ADAPTERS,
                Kind.CLASS_LIST));
        // Me TabMe-builder family (item layer derived at runtime, not resolved).
        ANCHORS.add(new Anchor("symbols.me.current_builder_method", Kind.METHOD));
        // Inbox category field (normal items and adapter runtime-derived).
        ANCHORS.add(new Anchor("symbols.inbox.category_int_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.inbox.conversation_uid_field", Kind.FIELD));
        // Inbox Media Box row: the sentinel accessor's owner. The accessor name is
        // re-read from the resolved class, so it is not an anchor of its own.
        ANCHORS.add(new Anchor("symbols.inbox.media_box_item_class", Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitInboxFingerprint.ANCHOR_BIZ_BOX_ITEM, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitInboxFingerprint.ANCHOR_DPN_FIELD, Kind.FIELD));
        // Update & in-app review popup gates.
        ANCHORS.add(new Anchor(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitUpdatePopupsFingerprint.ANCHOR_REVIEW_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_MANAGER_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_PUSH_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_BADGE_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitUpdatePopupsFingerprint.ANCHOR_UPDATE_BADGE_METHOD, Kind.METHOD));
        // Chat seen/typing repository family: the message repository that owns the
        // distinctive seen-ack and typing send shapes.
        ANCHORS.add(new Anchor("symbols.chat.message_repository_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.chat.send_ack_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.chat.send_typing_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.chat.send_seen_manager_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.chat.seen_ack_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.chat.seen_ack_type_field", Kind.FIELD));
        ANCHORS.add(new Anchor("symbols.chat.send_seen_single_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.chat.send_seen_batch_method", Kind.METHOD));
        // Native emoji reaction send chain: stable ReactionPickerView#getListener ->
        // listener reaction callback -> reaction data class -> companion factory.
        ANCHORS.add(new Anchor(DexKitReactionSendFingerprint.ANCHOR_LISTENER_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitReactionSendFingerprint.ANCHOR_CALLBACK_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitReactionSendFingerprint.ANCHOR_REACTION_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitReactionSendFingerprint.ANCHOR_FACTORY_METHOD, Kind.METHOD));
        // Story/community sponsored placements share one keyed integer config reader.
        ANCHORS.add(new Anchor(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitRemoteConfigFingerprint.ANCHOR_READER_METHOD, Kind.METHOD));
        // Outbound story-view serializers are independent request routes.
        ANCHORS.add(new Anchor("symbols.stories.seen_request_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.stories.seen_request_method", Kind.METHOD));
        ANCHORS.add(new Anchor("symbols.stories.suggested_seen_request_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.stories.suggested_seen_request_method", Kind.METHOD));
        // Original photo quality: every binding is discovered and independently preflighted.
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.ENUM, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.CODE, Kind.FIELD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.APPLY, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.FLAG_ONE, Kind.FIELD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.FLAG_TWO, Kind.FIELD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.POLICY, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.GATE, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.ELIGIBLE, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.ENTITLEMENT, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.PICKER, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.GET_QUALITY, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.CAMERA, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.METADATA, Kind.FIELD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.PROPERTY_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.PROPERTY_READ, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.SELECTION, Kind.FIELD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.OUTGOING, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.OUTGOING_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitOriginalPhotoFingerprint.SHARE, Kind.METHOD));

        for (String name : DexKitMiniChatFingerprint.CLASSES) {
            ANCHORS.add(new Anchor(DexKitMiniChatFingerprint.PREFIX + name, Kind.CLASS));
        }
        for (String name : DexKitMiniChatFingerprint.FIELDS) {
            ANCHORS.add(new Anchor(DexKitMiniChatFingerprint.PREFIX + name, Kind.FIELD));
        }
        for (String name : DexKitMiniChatFingerprint.METHODS) {
            ANCHORS.add(new Anchor(DexKitMiniChatFingerprint.PREFIX + name, Kind.METHOD));
        }

        // Local recall tombstone route: coordinator -> writer -> native update, plus the
        // cached preview. Every leaf is mandatory; a partial route never arms.
        for (String name : DexKitRecallFingerprint.CLASSES) {
            ANCHORS.add(new Anchor(DexKitRecallFingerprint.PREFIX + name, Kind.CLASS));
        }
        for (String name : DexKitRecallFingerprint.METHODS) {
            ANCHORS.add(new Anchor(DexKitRecallFingerprint.PREFIX + name, Kind.METHOD));
        }
        for (String name : DexKitRecallFingerprint.FIELDS) {
            ANCHORS.add(new Anchor(DexKitRecallFingerprint.PREFIX + name, Kind.FIELD));
        }
        ANCHORS.add(new Anchor(DexKitRecallFingerprint.TIME_CONFIG, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitRecallFingerprint.TIME_VISIBILITY, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitRecallFingerprint.TIME_REFRESH, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitRecallFingerprint.TEXT_DRAW, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitRecallFingerprint.TEXT_RECALLED, Kind.FIELD));

        // Adtima offline-ad and active-view gate family.
        ANCHORS.add(new Anchor(DexKitAdtimaFingerprint.OFFLINE_WINDOW_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitAdtimaFingerprint.OFFLINE_WINDOW_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitAdtimaFingerprint.TRACKING_GATE_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitAdtimaFingerprint.TRACKING_GATE_METHOD, Kind.METHOD));
        // Dedicated story-ad view family.
        ANCHORS.add(new Anchor(DexKitStoryAdFingerprint.ANCHOR_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitStoryAdFingerprint.ANCHOR_BIND, Kind.METHOD));
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            for (String anchor : route.anchors()) {
                ANCHORS.add(new Anchor(anchor, anchor.endsWith("implementation_classes") ? Kind.CLASS_LIST
                        : anchor.endsWith("view_class") ? Kind.CLASS : Kind.METHOD));
            }
        }
        // Split typing use-case owner (26.12+) and TabMe full-Zinstant predicate.
        ANCHORS.add(new Anchor("symbols.chat.send_typing_class", Kind.CLASS));
        ANCHORS.add(new Anchor("symbols.me.full_zinstant_predicate_method", Kind.METHOD));
        // Native message and input translation family.
        for (String name : DexKitTranslationFingerprint.CLASSES) {
            ANCHORS.add(new Anchor(DexKitTranslationFingerprint.PREFIX + name, Kind.CLASS));
        }
        for (String name : DexKitTranslationFingerprint.METHODS) {
            ANCHORS.add(new Anchor(DexKitTranslationFingerprint.PREFIX + name, Kind.METHOD));
        }
        for (String name : DexKitTranslationFingerprint.FIELDS) {
            ANCHORS.add(new Anchor(DexKitTranslationFingerprint.PREFIX + name, Kind.FIELD));
        }
        // Notification InputDataHolder for muting @All in already-muted groups.
        ANCHORS.add(new Anchor(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS, Kind.CLASS));
        // Privacy & anti-recall upgrades: ACK transport, manual mark-read, online privacy, deferred undo.
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_SEEN_TRANSPORT_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_SEEN_TRANSPORT_SEEN_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_ACK_OWNER, Kind.FIELD));
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_SINGLETON, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_BY_UID, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_ONLINE_FRIEND_MANAGER_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_ONLINE_LAST_ACTIVE_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitChatFingerprint.ANCHOR_ONLINE_FRIENDS_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitRecallFingerprint.PENDING_REPO_CLASS, Kind.CLASS));
        ANCHORS.add(new Anchor(DexKitRecallFingerprint.PENDING_METHOD, Kind.METHOD));
        ANCHORS.add(new Anchor(DexKitRecallFingerprint.PENDING_ENTRY_CLASS, Kind.CLASS));
        // Chat safety & ergonomics families: call confirmation, protection guard, quick-message caps.
        for (String name : DexKitCallConfirmFingerprint.CLASSES) {
            ANCHORS.add(new Anchor(DexKitCallConfirmFingerprint.PREFIX + name, Kind.CLASS));
        }
        for (String name : DexKitCallConfirmFingerprint.METHODS) {
            ANCHORS.add(new Anchor(DexKitCallConfirmFingerprint.PREFIX + name, Kind.METHOD));
        }
        for (String name : DexKitConversationProtectionFingerprint.CLASSES) {
            ANCHORS.add(new Anchor(DexKitConversationProtectionFingerprint.PREFIX + name, Kind.CLASS));
        }
        for (String name : DexKitConversationProtectionFingerprint.METHODS) {
            ANCHORS.add(new Anchor(DexKitConversationProtectionFingerprint.PREFIX + name, Kind.METHOD));
        }
        for (String name : DexKitChatLimitsFingerprint.CLASSES) {
            ANCHORS.add(new Anchor(DexKitChatLimitsFingerprint.PREFIX + name, Kind.CLASS));
        }
        for (String name : DexKitChatLimitsFingerprint.METHODS) {
            ANCHORS.add(new Anchor(DexKitChatLimitsFingerprint.PREFIX + name, Kind.METHOD));
        }
        // Native save-media surfaces (avatar/cover viewers, feed menus, story viewer).
        for (String name : DexKitSaveMediaFingerprint.CLASSES) {
            ANCHORS.add(new Anchor(DexKitSaveMediaFingerprint.PREFIX + name, Kind.CLASS));
        }
        for (String name : DexKitSaveMediaFingerprint.METHODS) {
            ANCHORS.add(new Anchor(DexKitSaveMediaFingerprint.PREFIX + name, Kind.METHOD));
        }
        for (String name : DexKitSaveMediaFingerprint.FIELDS) {
            ANCHORS.add(new Anchor(DexKitSaveMediaFingerprint.PREFIX + name, Kind.FIELD));
        }
    }

    private DexKitAnchors() {
    }

    /** Fixed anchor order; the returned list is unmodifiable. */
    public static List<Anchor> all() {
        return Collections.unmodifiableList(ANCHORS);
    }

    /** Anchor paths in fixed order. */
    public static List<String> paths() {
        ArrayList<String> paths = new ArrayList<>(ANCHORS.size());
        for (Anchor anchor : ANCHORS) {
            paths.add(anchor.path);
        }
        return paths;
    }

    /** Looks up one anchor by schema path, or null when unknown. */
    public static Anchor find(String path) {
        if (path == null) {
            return null;
        }
        for (Anchor anchor : ANCHORS) {
            if (anchor.path.equals(path)) {
                return anchor;
            }
        }
        return null;
    }

    /** True when the descriptor matches the anchor kind's name shape. */
    public static boolean validDescriptor(Anchor anchor, String symbol) {
        if (anchor == null) {
            return false;
        }
        switch (anchor.kind) {
            case CLASS_LIST:
                return DexKitDescriptorValidator.isValidClassList(symbol);
            case CLASS:
                return DexKitDescriptorValidator.isValidClass(symbol);
            case METHOD:
            case FIELD:
                return DexKitDescriptorValidator.isValidMember(symbol);
            default:
                return false;
        }
    }

    /**
     * Serializes a descriptor map in fixed anchor order: {@code path=symbol;...}.
     * Unknown paths are dropped; invalid descriptors are dropped.
     */
    public static String serialize(Map<String, String> descriptors) {
        StringBuilder output = new StringBuilder();
        if (descriptors == null) {
            return "";
        }
        for (Anchor anchor : ANCHORS) {
            String symbol = descriptors.get(anchor.path);
            if (!validDescriptor(anchor, symbol)) {
                continue;
            }
            if (output.length() > 0) {
                output.append(';');
            }
            output.append(anchor.path).append('=').append(symbol);
        }
        return output.toString();
    }

    /**
     * Parses {@link #serialize} output. Unknown paths and invalid descriptors are
     * dropped; the result preserves fixed anchor order.
     */
    public static Map<String, String> parse(String value) {
        LinkedHashMap<String, String> descriptors = new LinkedHashMap<>();
        if (value == null || value.isEmpty()) {
            return descriptors;
        }
        for (String part : value.split(";", -1)) {
            int separator = part.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String path = part.substring(0, separator);
            String symbol = part.substring(separator + 1);
            Anchor anchor = find(path);
            if (anchor == null || descriptors.containsKey(path)) {
                continue;
            }
            if (validDescriptor(anchor, symbol)) {
                descriptors.put(path, symbol);
            }
        }
        return descriptors;
    }
}
