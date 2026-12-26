package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shared DexKit fingerprint definition for the inbox family.
 *
 * <p>Two anchors are resolved:
 *
 * <ul>
 *   <li>the category int field: the single {@code int} field on the stable Conversation
 *       class used by a method that also loads the number {@code 4}, reads
 *       {@code BIZ_BOX}, and logs {@code seen_oa_msg};</li>
 *   <li>the conversation uid field: the Conversation {@code String} field read by the
 *       no-arg {@code String} accessor of the row classes. Group detection is the stable
 *       {@code group_} UID convention, so this field alone decides it. No per-row
 *       group-flag method is resolved: that needed the DexKit invoke graph, which aborts
 *       the process for some methods, and it reintroduced a multi-way ambiguity the UID
 *       convention does not have.</li>
 *   <li>the Media Box row class: the {@code -8}-returning accessor's owner, which holds
 *       exactly one Conversation field and a {@code (Conversation)} constructor. The
 *       accessor name itself is re-read from the resolved class by the feature. The
 *       layout route needs no symbol; this anchor only keeps the row-level verification
 *       working when the class name rotates.</li>
 * </ul>
 *
 * <p>Everything else stays runtime-derived by the feature and is never resolved here:
 * normal items are recognized structurally (a Conversation-typed field), because several
 * unrelated classes hold Conversations; the item-to-Conversation field is read per
 * observed class by reflection; the adapter comes from the MessagesView adapter field.
 * Row classes are located as the Conversation-holding subclasses of the adapter's
 * declared item type, which is a static class relation, not a runtime observation.
 */
public final class DexKitInboxFingerprint {
    public static final String ANCHOR_CATEGORY_FIELD = "symbols.inbox.category_int_field";

    public static final String ANCHOR_UID_FIELD = "symbols.inbox.conversation_uid_field";

    /**
     * Media Box row: the adapter item that renders {@code item_channel_media_box}. Its
     * no-arg String accessor returns the {@code -8} synthetic sentinel, and the row is a
     * Conversation-holding item with a {@code (Conversation)} constructor. The two gates
     * are stable across every retained release (260602901 {@code d00.w} through 261102901
     * {@code hmf}); the boolean flags and extra payload fields are not, so they are not
     * part of the gate.
     */
    public static final String ANCHOR_MEDIA_BOX_ITEM = "symbols.inbox.media_box_item_class";
    public static final String ANCHOR_BIZ_BOX_ITEM = "symbols.inbox.biz_box_item_class";
    public static final String ANCHOR_DPN_FIELD = "symbols.inbox.conversation_dpn_field";

    public static final String QUERY_ROW_UID_METHODS = "inbox.row_uid_methods";

    public static final String QUERY_MEDIA_BOX_UID = "inbox.media_box_uid";
    public static final String QUERY_BIZ_BOX_UID = "inbox.biz_box_uid";
    public static final String QUERY_DPN_TOSTRING = "inbox.dpn_tostring";

    /** Synthetic UID the media-box row reports; it is not a real conversation id. */
    public static final String MEDIA_BOX_SENTINEL = "-8";
    /** Synthetic UID the business-box row reports; it is not a real conversation id. */
    public static final String BIZ_BOX_SENTINEL = "-20251126";
    public static final List<String> DPN_TOSTRING_STRINGS = java.util.Collections.unmodifiableList(
            java.util.Arrays.asList("{uid: ", ", dpn: "));

    public static final String CONVERSATION_CLASS =
            "com.zing.zalo.data.chat.model.tabmessage.Conversation";

    public static final String MESSAGES_VIEW_CLASS =
            "com.zing.zalo.ui.maintab.msg.MessagesView";

    private DexKitInboxFingerprint() {
    }

    /**
     * Resolves the category field from per-field narrow-query match counts: methods
     * that read one Conversation int field, load {@code 4}, read {@code BIZ_BOX}, and
     * log {@code seen_oa_msg}. Exactly one
     * matching field resolves; zero or several stay unavailable. A field-name
     * preference is deliberately absent: an ambiguous match must not be resolved by an
     * old obfuscated letter, which can silently classify the wrong rows on a later
     * release (Decision 18 ambiguity-fails-closed).
     */
    public static DexMatch<String> resolveFieldMatches(Map<String, Integer> fieldMatchCounts) {
        List<String> matched = new ArrayList<>();
        fieldMatchCounts.forEach((field, count) -> {
            if (count > 0) matched.add(field);
        });
        return DexMatch.unique(matched, "no_category_field", "ambiguous_category_field");
    }

    /**
     * Resolves the Conversation uid field from the row classes' no-arg String accessors.
     *
     * <p>Each accessor that reads exactly one Conversation String field contributes that
     * field. Exactly one distinct field across all accessors resolves; zero or several stay
     * unavailable, and a historical obfuscated letter must not break the tie (Decision 18).
     *
     * <p>Row classes are the Conversation-holding subclasses of the adapter's declared item
     * type, so the box-row siblings whose accessors return literal sentinels simply
     * contribute nothing.
     *
     * @param hits accessor hits scoped to those row classes
     * @param conversationStringFields String field names on the Conversation class
     */
    public static DexMatch<String> resolveUidField(List<DexMethod> hits, List<String> conversationStringFields) {
        Set<String> fields = new LinkedHashSet<>();
        for (DexMethod hit : hits) {
            if (!"java.lang.String".equals(hit.returnType())) continue;
            Set<String> read = conversationFields(hit, conversationStringFields);
            if (read.size() == 1) fields.addAll(read);
        }
        return DexMatch.unique(fields, "no_uid_field", "ambiguous_uid_field");
    }

    /** One sentinel-returning accessor owner with its measured row shape. */
    public record BoxRow(String owner, String method, int conversationFields, boolean conversationConstructor) {
    }

    /**
     * Resolves a box row from its sentinel-returning no-arg String accessors.
     *
     * <p>The literal alone is not enough: sibling box rows carry their own older
     * sentinels (261102901 {@code h52#e} returns {@code -20251126}), so the owner shape
     * is the second gate. A qualifying row holds exactly one Conversation field and
     * declares the row's Conversation constructor. Exactly one qualifying owner
     * resolves; zero or several stay unavailable (Decision 18).
     */
    public static DexMatch<BoxRow> resolveBoxRow(List<BoxRow> candidates, String box) {
        Map<String, BoxRow> owners = new LinkedHashMap<>();
        for (BoxRow row : candidates) {
            if (row.conversationFields() == 1 && row.conversationConstructor()) {
                owners.putIfAbsent(row.owner(), row);
            }
        }
        return DexMatch.unique(owners.values(), candidates.isEmpty() ? "no_" + box + "_row" : "no_row_shape",
                "ambiguous_" + box + "_row");
    }

    /**
     * Resolves the Conversation display-name ({@code dpn}) String field from the
     * {@code "{uid: " + uid + ", dpn: " + dpn + "}"} {@code toString()} hit by subtracting
     * the already-resolved {@code uid} field.
     */
    public static DexMatch<String> resolveDpnField(List<DexMethod> hits, String uidField,
                                                   List<String> conversationStringFields) {
        if (hits.isEmpty()) return DexMatch.none("no_dpn_hits");
        Set<String> fields = new LinkedHashSet<>();
        for (DexMethod hit : hits) fields.addAll(conversationFields(hit, conversationStringFields));
        fields.remove(uidField);
        return DexMatch.unique(fields, "no_dpn_field", "ambiguous_dpn_field");
    }

    private static Set<String> conversationFields(DexMethod hit, List<String> known) {
        Set<String> fields = new LinkedHashSet<>();
        for (String field : known) {
            if (hit.usedFields().contains(CONVERSATION_CLASS + "#" + field)) fields.add(field);
        }
        return fields;
    }
}
