package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexMatch;
import com.ez.zalopatch.DexMethod;
import com.ez.zalopatch.DexKitDeletedGroupFingerprint;
import com.ez.zalopatch.DexKitInboxFingerprint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class DexKitInboxResolver {
    private DexKitInboxResolver() {
    }

    private static void putStatus(Map<String, String> status, String key, String value) {
        if (status != null) status.put(key, value);
    }

    /** The unified scan already ran every string query; a missing entry falls back to one narrow scan. */
    private static DexKitBridgeRunner.QueryResult query(DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> precomputed, DexKitBridgeRunner.MethodSpec fallback) {
        DexKitBridgeRunner.QueryResult result = precomputed == null ? null : precomputed.get(fallback.id);
        return result != null ? result
                : DexKitBridgeRunner.scanMethods(host.sourceDir(), List.of(fallback)).get(fallback.id);
    }

    private static boolean failed(DexKitBridgeRunner.QueryResult result, String statusKey,
                                  Map<String, String> anchorStatus) {
        if (result != null && result.error.isEmpty()) return false;
        anchorStatus.put(statusKey, result == null ? "query_missing" : result.error);
        return true;
    }

    /**
     * Media Box and Business Box rows. The layout route collapses the inflated
     * {@code item_channel_media_box} root by resource name and needs no symbol; these anchors
     * keep the row-level sentinel UID check working when the item class rotates. The literal
     * is shared with nothing, but sibling box rows carry their own sentinels, so the owner
     * shape is the second gate.
     */
    private static void resolveBoxRow(DexKitScanTransport.HostIdentity host,
                                      Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
                                      String box, String queryId, String sentinel, String anchor,
                                      Class<?>[] extraConstructorParams,
                                      Map<String, String> anchorStatus, Map<String, String> resolved) {
        String statusKey = "symbols.inbox." + box;
        DexKitBridgeRunner.QueryResult result = query(host, precomputedStrings,
                new DexKitBridgeRunner.MethodSpec(queryId, null, "java.lang.String", 0).string(sentinel));
        if (failed(result, statusKey, anchorStatus)) return;
        List<DexKitInboxFingerprint.BoxRow> candidates = new ArrayList<>();
        for (DexMethod hit : result.hits) candidates.add(boxRow(host.loader(), hit, extraConstructorParams));
        DexMatch<DexKitInboxFingerprint.BoxRow> row = DexKitInboxFingerprint.resolveBoxRow(candidates, box);
        anchorStatus.put(statusKey, row.status() + " " + (row.resolved() ? row.get().method() : "")
                + " hits=" + result.hits.size());
        if (row.resolved()) resolved.put(anchor, row.get().owner());
    }

    private static void resolveDpnField(DexKitScanTransport.HostIdentity host,
                                        Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
                                        Map<String, String> anchorStatus,
                                        Map<String, String> resolved) {
        String uidField = resolved.get(DexKitInboxFingerprint.ANCHOR_UID_FIELD);
        if (uidField == null) return;
        DexKitBridgeRunner.QueryResult result = query(host, precomputedStrings,
                new DexKitBridgeRunner.MethodSpec(DexKitInboxFingerprint.QUERY_DPN_TOSTRING,
                        null, "java.lang.String", 0)
                        .name("toString").strings(DexKitInboxFingerprint.DPN_TOSTRING_STRINGS).details(false));
        if (failed(result, "symbols.inbox.dpn", anchorStatus)) return;
        DexMatch<String> dpn = DexKitInboxFingerprint.resolveDpnField(
                result.hits, uidField, conversationStringFields(host.loader()));
        anchorStatus.put("symbols.inbox.dpn", dpn.status());
        if (dpn.resolved()) resolved.put(DexKitInboxFingerprint.ANCHOR_DPN_FIELD, dpn.get());
    }

    /**
     * One Conversation-typed field count plus whether a {@code (Conversation, ...extra)}
     * constructor exists. An unloadable class reports zero fields and no constructor, so it
     * never qualifies.
     */
    private static DexKitInboxFingerprint.BoxRow boxRow(ClassLoader loader, DexMethod accessor,
                                                        Class<?>[] extraConstructorParams) {
        int conversationFields = 0;
        boolean constructor = false;
        try {
            Class<?> owner = Class.forName(accessor.owner(), false, loader);
            Class<?> conversation = Class.forName(DexKitInboxFingerprint.CONVERSATION_CLASS, false, loader);
            for (java.lang.reflect.Field field : owner.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())
                        && field.getType() == conversation) {
                    conversationFields++;
                }
            }
            List<Class<?>> expected = new ArrayList<>(List.of(conversation));
            expected.addAll(List.of(extraConstructorParams));
            for (java.lang.reflect.Constructor<?> candidate : owner.getDeclaredConstructors()) {
                constructor |= expected.equals(List.of(candidate.getParameterTypes()));
            }
        } catch (Throwable ignored) {
            constructor = false;
        }
        return new DexKitInboxFingerprint.BoxRow(
                accessor.owner(), accessor.name(), conversationFields, constructor);
    }

    /**
     * Row accessor resolution, anchored by class relation instead of a runtime
     * observation: the adapter declares its item type (the shared row base), and the
     * row classes are the Conversation-holding subclasses of that base. Their no-arg
     * String accessors reveal the Conversation uid field, which is the only signal
     * group detection needs (the stable {@code group_} UID convention). No invoke-graph
     * query runs here: it aborts the process for some methods, and the group-flag method
     * it would resolve is redundant with the UID convention.
     */
    private static void resolveRowAnchors(DexKitScanTransport.HostIdentity host,
                                          Map<String, String> anchorStatus,
                                          Map<String, String> resolved) {
        StringBuilder detail = new StringBuilder();
        Set<String> bases = inboxItemBaseClasses(host.loader(), detail);
        if (bases.isEmpty()) {
            anchorStatus.put("symbols.inbox.uid", "no_item_base_class " + detail);
            return;
        }
        List<DexKitBridgeRunner.SubclassSpec> subclassSpecs = new ArrayList<>();
        Map<String, String> baseOf = new LinkedHashMap<>();
        int baseIndex = 0;
        for (String base : bases) {
            String id = "inbox.rows." + baseIndex++;
            baseOf.put(id, base);
            subclassSpecs.add(new DexKitBridgeRunner.SubclassSpec(
                    id, base, DexKitInboxFingerprint.CONVERSATION_CLASS));
        }
        Map<String, DexKitBridgeRunner.ClassQueryResult> subclassResults =
                DexKitBridgeRunner.findSubclassesWithField(host.sourceDir(), subclassSpecs);
        Set<String> rowClasses = new LinkedHashSet<>();
        String chosenBase = "";
        for (Map.Entry<String, String> spec : baseOf.entrySet()) {
            DexKitBridgeRunner.ClassQueryResult result = subclassResults.get(spec.getKey());
            if (result == null || !result.error.isEmpty()) {
                anchorStatus.put("symbols.inbox.uid", "query_error");
                return;
            }
            if (result.classNames.isEmpty()) {
                continue;
            }
            if (!chosenBase.isEmpty()) {
                anchorStatus.put("symbols.inbox.uid", "ambiguous_item_base " + baseOf.keySet());
                return;
            }
            chosenBase = spec.getValue();
            rowClasses.addAll(result.classNames);
        }
        if (chosenBase.isEmpty()) {
            anchorStatus.put("symbols.inbox.uid", "no_row_classes " + detail);
            return;
        }
        List<DexKitBridgeRunner.MethodSpec> specs = new ArrayList<>();
        Map<String, String> ownerOf = new LinkedHashMap<>();
        int index = 0;
        for (String rowClass : rowClasses) {
            String id = DexKitInboxFingerprint.QUERY_ROW_UID_METHODS + "." + index++;
            ownerOf.put(id, rowClass);
            specs.add(new DexKitBridgeRunner.MethodSpec(
                    id, rowClass, "java.lang.String", 0).details(false));
        }
        Map<String, DexKitBridgeRunner.QueryResult> results = DexKitBridgeRunner.scanMethods(host.sourceDir(), specs);
        List<DexMethod> hits = new ArrayList<>();
        for (Map.Entry<String, String> spec : ownerOf.entrySet()) {
            DexKitBridgeRunner.QueryResult result = results.get(spec.getKey());
            if (result == null || !result.error.isEmpty()) {
                anchorStatus.put("symbols.inbox.uid", "query_error");
                return;
            }
            for (DexMethod hit : result.hits) {
                if (hit.paramCount() == 0 && spec.getValue().equals(hit.owner())) hits.add(hit);
            }
        }
        DexMatch<String> uid = DexKitInboxFingerprint.resolveUidField(
                hits, conversationStringFields(host.loader()));
        anchorStatus.put("symbols.inbox.uid",
                uid.status() + " (" + chosenBase + " -> " + rowClasses.size() + " rows)");
        if (uid.resolved()) resolved.put(DexKitInboxFingerprint.ANCHOR_UID_FIELD, uid.get());
    }

    /**
     * Deleted-group store, anchored on the table literal. The store is the unique table
     * user shaped as a singleton with a {@code (String)Z} membership check; the other
     * user is a database helper. Resolving by class name alone is what drifted
     * (260802903's {@code l90.c}, then a stale {@code n90.c}) and left the feature stale.
     */
    private static void resolveDeletedGroupStore(DexKitScanTransport.HostIdentity host,
                                                 Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
                                                 Map<String, String> anchorStatus,
                                                 Map<String, String> resolved) {
        DexKitBridgeRunner.QueryResult owners = precomputedStrings == null
                ? null : precomputedStrings.get(DexKitDeletedGroupFingerprint.QUERY_TABLE_OWNERS);
        if (owners == null) {
            owners = DexKitBridgeRunner.scanStrings(host.sourceDir(), List.of(new DexKitBridgeRunner.StringSpec(
                    DexKitDeletedGroupFingerprint.QUERY_TABLE_OWNERS,
                    DexKitDeletedGroupFingerprint.TABLE, false)))
                    .get(DexKitDeletedGroupFingerprint.QUERY_TABLE_OWNERS);
        }
        if (owners == null || !owners.error.isEmpty()) {
            anchorStatus.put("symbols.inbox.deleted_group", "query_error");
            return;
        }
        java.util.Set<String> ownerClasses = new java.util.LinkedHashSet<>();
        for (DexMethod hit : owners.hits) {
            if (!hit.owner().isEmpty()) {
                ownerClasses.add(hit.owner());
            }
        }
        List<DexKitDeletedGroupFingerprint.Candidate> candidates = new ArrayList<>();
        for (String owner : ownerClasses) {
            try {
                Class<?> type = Class.forName(owner, false, host.loader());
                candidates.add(new DexKitDeletedGroupFingerprint.Candidate(owner,
                        singletonFieldOf(type), membershipCheckOf(type)));
            } catch (Throwable ignored) {
            }
        }
        DexMatch<DexKitDeletedGroupFingerprint.Candidate> store =
                DexKitDeletedGroupFingerprint.evaluate(candidates);
        anchorStatus.put("symbols.inbox.deleted_group",
                store.status() + " (" + ownerClasses.size() + " table users)");
        if (!store.resolved()) {
            return;
        }
        resolved.put(DexKitDeletedGroupFingerprint.ANCHOR_CLASS, store.get().className());
        resolved.put(DexKitDeletedGroupFingerprint.ANCHOR_FIELD, store.get().singletonField());
        resolved.put(DexKitDeletedGroupFingerprint.ANCHOR_CHECK, store.get().checkMethod());
    }

    /** The single static field holding an instance of the owner's own type, or "". */
    private static String singletonFieldOf(Class<?> owner) {
        String found = "";
        for (java.lang.reflect.Field field : owner.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            if (field.getType() != owner) {
                continue;
            }
            if (!found.isEmpty()) {
                return "";
            }
            found = field.getName();
        }
        return found;
    }

    /** The single declared instance {@code (String)Z} method, or "". */
    private static String membershipCheckOf(Class<?> owner) {
        String found = "";
        for (java.lang.reflect.Method method : owner.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isStatic(method.getModifiers())) {
                continue;
            }
            Class<?>[] params = method.getParameterTypes();
            if (params.length != 1 || params[0] != String.class
                    || method.getReturnType() != Boolean.TYPE) {
                continue;
            }
            if (!found.isEmpty()) {
                return "";
            }
            found = method.getName();
        }
        return found;
    }

    /**
     * Candidate item base classes: for every non-static MessagesView field of an
     * application type, the return types of its single-int-parameter accessors. The
     * adapter base is then the one candidate whose subclasses hold a Conversation, which
     * the caller resolves. No androidx class name is assumed: Zalo's R8 pass obfuscates
     * the nested adapter type.
     */
    private static Set<String> inboxItemBaseClasses(ClassLoader loader, StringBuilder detail) {
        Set<String> bases = new LinkedHashSet<>();
        if (loader == null) {
            detail.append("no_loader");
            return bases;
        }
        try {
            Class<?> messagesView = Class.forName(
                    DexKitInboxFingerprint.MESSAGES_VIEW_CLASS, false, loader);
            int fields = 0;
            for (Class<?> type = messagesView;
                    type != null && type != Object.class; type = type.getSuperclass()) {
                for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    String fieldType = field.getType().getName();
                    if (field.getType().isPrimitive() || field.getType() == String.class
                            || fieldType.startsWith("java.")
                            || fieldType.startsWith("android.")) {
                        continue;
                    }
                    fields++;
                    bases.addAll(intIndexedReturnTypes(field.getType()));
                }
            }
            detail.append("viewFields=").append(fields).append(" candidates=").append(bases);
        } catch (Throwable throwable) {
            detail.append("error=").append(throwable.getClass().getSimpleName());
        }
        return bases;
    }

    /** Application return types of a class's single-int-parameter accessors. */
    private static Set<String> intIndexedReturnTypes(Class<?> owner) {
        Set<String> found = new LinkedHashSet<>();
        try {
            for (Class<?> type = owner;
                    type != null && type != Object.class; type = type.getSuperclass()) {
                for (java.lang.reflect.Method method : type.getDeclaredMethods()) {
                    Class<?>[] params = method.getParameterTypes();
                    if (params.length != 1 || params[0] != Integer.TYPE) {
                        continue;
                    }
                    Class<?> returned = method.getReturnType();
                    if (returned.isPrimitive() || returned == Void.TYPE
                            || returned == String.class) {
                        continue;
                    }
                    String name = returned.getName();
                    if (name.startsWith("java.") || name.startsWith("android.")) {
                        continue;
                    }
                    found.add(name);
                }
            }
        } catch (Throwable ignored) {
        }
        return found;
    }

    static Map<String, String> resolve(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        resolveRowAnchors(host, anchorStatus, resolved);
        resolveDpnField(host, precomputedStrings, anchorStatus, resolved);
        resolveBoxRow(host, precomputedStrings, "media_box", DexKitInboxFingerprint.QUERY_MEDIA_BOX_UID,
                DexKitInboxFingerprint.MEDIA_BOX_SENTINEL, DexKitInboxFingerprint.ANCHOR_MEDIA_BOX_ITEM,
                new Class<?>[0], anchorStatus, resolved);
        resolveBoxRow(host, precomputedStrings, "biz_box", DexKitInboxFingerprint.QUERY_BIZ_BOX_UID,
                DexKitInboxFingerprint.BIZ_BOX_SENTINEL, DexKitInboxFingerprint.ANCHOR_BIZ_BOX_ITEM,
                new Class<?>[]{String.class}, anchorStatus, resolved);
        resolveDeletedGroupStore(host, precomputedStrings, anchorStatus, resolved);
        // BIZ_BOX links the discriminator to OA semantics rather than a field letter.
        List<String> intFields = conversationIntFields(host.loader());
        if (intFields.isEmpty()) {
            putStatus(anchorStatus, "symbols.inbox.category", "no_conversation_fields");
            return resolved;
        }
        Set<String> oaOwners = null;
        DexKitBridgeRunner.QueryResult oaHint = precomputedStrings == null
                ? null : precomputedStrings.get("inbox.seen_oa_msg");
        if (oaHint != null && oaHint.error.isEmpty()) {
            oaOwners = new LinkedHashSet<>();
            for (DexMethod hit : oaHint.hits) {
                if (!hit.owner().isEmpty()) oaOwners.add(hit.owner());
            }
        }
        Map<String, Integer> matchCounts;
        try {
            matchCounts = DexKitBridgeRunner.tallyFieldReads(host.sourceDir(), oaOwners,
                    DexKitInboxFingerprint.CONVERSATION_CLASS, intFields, 4, "BIZ_BOX", "seen_oa_msg");
        } catch (Throwable throwable) {
            putStatus(anchorStatus, "symbols.inbox.category", "bridge_failed");
            return resolved;
        }
        for (Map.Entry<String, Integer> entry : matchCounts.entrySet()) {
            putStatus(anchorStatus, "symbols.inbox.field_" + entry.getKey(),
                    String.valueOf(entry.getValue()));
        }
        DexMatch<String> category = DexKitInboxFingerprint.resolveFieldMatches(matchCounts);
        putStatus(anchorStatus, "symbols.inbox.category", category.status());
        if (category.resolved()) {
            resolved.put(DexKitInboxFingerprint.ANCHOR_CATEGORY_FIELD, category.get());
        }
        return resolved;
    }

    private static List<String> conversationFieldsOfType(ClassLoader loader, Class<?> type) {
        List<String> names = new ArrayList<>();
        if (loader == null) return names;
        try {
            Class<?> conversation = Class.forName(
                    DexKitInboxFingerprint.CONVERSATION_CLASS, false, loader);
            for (java.lang.reflect.Field field : conversation.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())
                        && field.getType() == type) {
                    names.add(field.getName());
                }
            }
        } catch (Throwable ignored) {
        }
        return names;
    }

    private static List<String> conversationStringFields(ClassLoader loader) {
        return conversationFieldsOfType(loader, String.class);
    }

    private static List<String> conversationIntFields(ClassLoader loader) {
        return conversationFieldsOfType(loader, Integer.TYPE);
    }
}
