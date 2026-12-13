package com.ez.zalopatch.xposed.core;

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

    /**
     * Media Box row resolution. The layout route collapses the inflated
     * {@code item_channel_media_box} root by resource name and needs no symbol; this anchor
     * keeps the row-level verification (the {@code -8} synthetic UID) working when the item
     * class rotates. The {@code -8} literal alone is shared with nothing, but sibling box
     * rows carry their own sentinels, so the owner shape is the second gate.
     */
    private static void resolveMediaBoxRow(DexKitScanTransport.HostIdentity host,
                                           Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
                                           Map<String, String> anchorStatus,
                                           Map<String, String> resolved) {
        DexKitBridgeRunner.QueryResult result = precomputedStrings == null
                ? null : precomputedStrings.get(DexKitInboxFingerprint.QUERY_MEDIA_BOX_UID);
        if (result == null) {
            try {
                result = DexKitBridgeRunner.scanMethods(host.sourceDir,
                        java.util.Collections.singletonList(
                                new DexKitBridgeRunner.MethodSpec(
                                        DexKitInboxFingerprint.QUERY_MEDIA_BOX_UID,
                                        null, "java.lang.String", 0)
                                        .string(DexKitInboxFingerprint.MEDIA_BOX_SENTINEL)))
                        .get(DexKitInboxFingerprint.QUERY_MEDIA_BOX_UID);
            } catch (Throwable throwable) {
                anchorStatus.put("symbols.inbox.media_box", "bridge_failed");
                return;
            }
        }
        if (result == null || !result.error.isEmpty()) {
            anchorStatus.put("symbols.inbox.media_box",
                    result == null ? "query_missing" : result.error);
            return;
        }
        List<DexKitInboxFingerprint.MediaBoxCandidate> candidates = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit hit : result.hits) {
            if (hit == null || hit.className.isEmpty() || hit.methodName.isEmpty()) {
                continue;
            }
            MediaBoxShape shape = mediaBoxShape(host.loader, hit.className);
            candidates.add(new DexKitInboxFingerprint.MediaBoxCandidate(
                    hit.className, hit.methodName, shape.conversationFields,
                    shape.conversationConstructor));
        }
        DexKitInboxFingerprint.MediaBoxResolution resolution =
                DexKitInboxFingerprint.resolveMediaBoxUid(candidates);
        anchorStatus.put("symbols.inbox.media_box",
                resolution.status + " " + resolution.uidMethod + " hits="
                        + result.hits.size());
        if (!resolution.resolved()) {
            return;
        }
        resolved.put(DexKitInboxFingerprint.ANCHOR_MEDIA_BOX_ITEM, resolution.itemClass);
    }

    private static void resolveBizBoxRow(DexKitScanTransport.HostIdentity host,
                                         Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
                                         Map<String, String> anchorStatus,
                                         Map<String, String> resolved) {
        DexKitBridgeRunner.QueryResult result = precomputedStrings == null
                ? null : precomputedStrings.get(DexKitInboxFingerprint.QUERY_BIZ_BOX_UID);
        if (result == null) {
            try {
                result = DexKitBridgeRunner.scanMethods(host.sourceDir,
                        java.util.Collections.singletonList(
                                new DexKitBridgeRunner.MethodSpec(
                                        DexKitInboxFingerprint.QUERY_BIZ_BOX_UID,
                                        null, "java.lang.String", 0)
                                        .string(DexKitInboxFingerprint.BIZ_BOX_SENTINEL)))
                        .get(DexKitInboxFingerprint.QUERY_BIZ_BOX_UID);
            } catch (Throwable throwable) {
                anchorStatus.put("symbols.inbox.biz_box", "bridge_failed");
                return;
            }
        }
        if (result == null || !result.error.isEmpty()) {
            anchorStatus.put("symbols.inbox.biz_box",
                    result == null ? "query_missing" : result.error);
            return;
        }
        List<DexKitInboxFingerprint.MediaBoxCandidate> candidates = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit hit : result.hits) {
            if (hit == null || hit.className.isEmpty() || hit.methodName.isEmpty()) {
                continue;
            }
            MediaBoxShape shape = boxRowShape(host.loader, hit.className, true);
            candidates.add(new DexKitInboxFingerprint.MediaBoxCandidate(
                    hit.className, hit.methodName, shape.conversationFields,
                    shape.conversationConstructor));
        }
        DexKitInboxFingerprint.MediaBoxResolution resolution =
                DexKitInboxFingerprint.resolveBizBoxUid(candidates);
        anchorStatus.put("symbols.inbox.biz_box",
                resolution.status + " " + resolution.uidMethod + " hits=" + result.hits.size());
        if (resolution.resolved()) {
            resolved.put(DexKitInboxFingerprint.ANCHOR_BIZ_BOX_ITEM, resolution.itemClass);
        }
    }

    private static void resolveDpnField(DexKitScanTransport.HostIdentity host,
                                        Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
                                        Map<String, String> anchorStatus,
                                        Map<String, String> resolved) {
        String uidField = resolved.get(DexKitInboxFingerprint.ANCHOR_UID_FIELD);
        if (uidField == null || uidField.isEmpty()) {
            return;
        }
        DexKitBridgeRunner.QueryResult result = precomputedStrings == null
                ? null : precomputedStrings.get(DexKitInboxFingerprint.QUERY_DPN_TOSTRING);
        if (result == null) {
            try {
                result = DexKitBridgeRunner.scanMethods(host.sourceDir,
                        java.util.Collections.singletonList(
                                new DexKitBridgeRunner.MethodSpec(
                                        DexKitInboxFingerprint.QUERY_DPN_TOSTRING,
                                        null, "java.lang.String", 0)
                                        .name("toString")
                                        .strings(DexKitInboxFingerprint.DPN_TOSTRING_STRINGS)
                                        .details(false)))
                        .get(DexKitInboxFingerprint.QUERY_DPN_TOSTRING);
            } catch (Throwable throwable) {
                anchorStatus.put("symbols.inbox.dpn", "bridge_failed");
                return;
            }
        }
        if (result == null || !result.error.isEmpty()) {
            anchorStatus.put("symbols.inbox.dpn",
                    result == null ? "query_missing" : result.error);
            return;
        }
        List<DexKitInboxFingerprint.MethodHit> hits = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : result.hits) {
            if (raw != null && !raw.className.isEmpty() && !raw.methodName.isEmpty()) {
                hits.add(new DexKitInboxFingerprint.MethodHit(
                        raw.className, raw.methodName, raw.usedFields));
            }
        }
        DexKitInboxFingerprint.Resolution resolution = DexKitInboxFingerprint.resolveDpnField(
                hits, uidField, conversationStringFields(host.loader));
        anchorStatus.put("symbols.inbox.dpn", resolution.status);
        if (resolution.resolved()) {
            resolved.put(DexKitInboxFingerprint.ANCHOR_DPN_FIELD, resolution.field);
        }
    }

    /** Measured row shape of one candidate class. */
    private static final class MediaBoxShape {
        final int conversationFields;
        final boolean conversationConstructor;

        MediaBoxShape(int conversationFields, boolean conversationConstructor) {
            this.conversationFields = conversationFields;
            this.conversationConstructor = conversationConstructor;
        }
    }

    /**
     * One Conversation-typed field count plus whether a {@code (Conversation)} constructor
     * exists. An unloadable class reports zero fields and no constructor, so it never
     * qualifies.
     */
    private static MediaBoxShape mediaBoxShape(ClassLoader loader, String className) {
        return boxRowShape(loader, className, false);
    }

    private static MediaBoxShape boxRowShape(ClassLoader loader, String className,
                                             boolean requireStringSecondParam) {
        if (loader == null || className == null || className.isEmpty()) {
            return new MediaBoxShape(0, false);
        }
        try {
            Class<?> owner = Class.forName(className, false, loader);
            int conversationFields = 0;
            for (java.lang.reflect.Field field : owner.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                if (DexKitInboxFingerprint.CONVERSATION_CLASS
                        .equals(field.getType().getName())) {
                    conversationFields++;
                }
            }
            Class<?> conversation = Class.forName(
                    DexKitInboxFingerprint.CONVERSATION_CLASS, false, loader);
            boolean constructor = false;
            for (java.lang.reflect.Constructor<?> candidate : owner.getDeclaredConstructors()) {
                Class<?>[] parameters = candidate.getParameterTypes();
                if (!requireStringSecondParam && parameters.length == 1
                        && parameters[0] == conversation) {
                    constructor = true;
                    break;
                }
                if (requireStringSecondParam && parameters.length == 2
                        && parameters[0] == conversation && parameters[1] == String.class) {
                    constructor = true;
                    break;
                }
            }
            return new MediaBoxShape(conversationFields, constructor);
        } catch (Throwable ignored) {
            return new MediaBoxShape(0, false);
        }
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
        Set<String> bases = inboxItemBaseClasses(host.loader, detail);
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
                DexKitBridgeRunner.findSubclassesWithField(host.sourceDir, subclassSpecs);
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
        Map<String, DexKitBridgeRunner.QueryResult> results;
        try {
            results = DexKitBridgeRunner.scanMethods(host.sourceDir, specs);
        } catch (Throwable throwable) {
            anchorStatus.put("symbols.inbox.uid", "query_error");
            return;
        }
        List<DexKitInboxFingerprint.RowMethodHit> hits = new ArrayList<>();
        for (Map.Entry<String, String> spec : ownerOf.entrySet()) {
            DexKitBridgeRunner.QueryResult result = results.get(spec.getKey());
            if (result == null || !result.error.isEmpty()) {
                anchorStatus.put("symbols.inbox.uid", "query_error");
                return;
            }
            for (DexKitBridgeRunner.RawHit hit : result.hits) {
                if (hit == null || hit.paramCount != 0 || hit.methodName.isEmpty()
                        || !spec.getValue().equals(hit.className)) {
                    continue;
                }
                hits.add(new DexKitInboxFingerprint.RowMethodHit(
                        hit.methodName, hit.returnTypeName, hit.usedFields));
            }
        }
        DexKitInboxFingerprint.RowResolution resolution =
                DexKitInboxFingerprint.resolveUidField(hits,
                        conversationStringFields(host.loader));
        anchorStatus.put("symbols.inbox.uid",
                resolution.status + " (" + chosenBase + " -> " + rowClasses.size() + " rows)");
        if (!resolution.resolved()) {
            return;
        }
        try {
            Class<?> conversation = Class.forName(
                    DexKitInboxFingerprint.CONVERSATION_CLASS, false, host.loader);
            java.lang.reflect.Field uidField =
                    conversation.getDeclaredField(resolution.uidField);
            if (uidField.getType() != String.class
                    || java.lang.reflect.Modifier.isStatic(uidField.getModifiers())) {
                anchorStatus.put("symbols.inbox.uid", "validation_failed");
                return;
            }
        } catch (Throwable ignored) {
            anchorStatus.put("symbols.inbox.uid", "validation_failed");
            return;
        }
        resolved.put(DexKitInboxFingerprint.ANCHOR_UID_FIELD, resolution.uidField);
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
            try {
                List<DexKitBridgeRunner.StringSpec> specs = new ArrayList<>();
                specs.add(new DexKitBridgeRunner.StringSpec(
                        DexKitDeletedGroupFingerprint.QUERY_TABLE_OWNERS,
                        DexKitDeletedGroupFingerprint.TABLE, false));
                owners = DexKitBridgeRunner.scanStrings(host.sourceDir, specs)
                        .get(DexKitDeletedGroupFingerprint.QUERY_TABLE_OWNERS);
            } catch (Throwable throwable) {
                anchorStatus.put("symbols.inbox.deleted_group", "query_error");
                return;
            }
        }
        if (owners == null || !owners.error.isEmpty()) {
            anchorStatus.put("symbols.inbox.deleted_group", "query_error");
            return;
        }
        java.util.Set<String> ownerClasses = new java.util.LinkedHashSet<>();
        for (DexKitBridgeRunner.RawHit hit : owners.hits) {
            if (hit != null && !hit.className.isEmpty()) {
                ownerClasses.add(hit.className);
            }
        }
        List<DexKitDeletedGroupFingerprint.Candidate> candidates = new ArrayList<>();
        for (String owner : ownerClasses) {
            try {
                Class<?> type = Class.forName(owner, false, host.loader);
                candidates.add(new DexKitDeletedGroupFingerprint.Candidate(owner,
                        singletonFieldOf(type), membershipCheckOf(type)));
            } catch (Throwable ignored) {
            }
        }
        DexKitDeletedGroupFingerprint.Resolution resolution =
                DexKitDeletedGroupFingerprint.evaluate(candidates);
        anchorStatus.put("symbols.inbox.deleted_group",
                resolution.status + " (" + ownerClasses.size() + " table users)");
        if (!resolution.resolved()) {
            return;
        }
        resolved.put(DexKitDeletedGroupFingerprint.ANCHOR_CLASS, resolution.className);
        resolved.put(DexKitDeletedGroupFingerprint.ANCHOR_FIELD, resolution.singletonField);
        resolved.put(DexKitDeletedGroupFingerprint.ANCHOR_CHECK, resolution.checkMethod);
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

    /**
     * Resolves the inbox category int field: the single Conversation int field
     * used by number-4 methods. Normal items, the adapter, and row methods are
     * runtime-derived by the feature and never resolved here.
     */
    static Map<String, String> resolve(
            DexKitScanTransport.HostIdentity host,
            Map<String, String> anchorStatus) {
        return resolve(host, null, anchorStatus);
    }

    static Map<String, String> resolve(
            DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
            Map<String, String> anchorStatus) {
        Map<String, String> resolved = new LinkedHashMap<>();
        resolveRowAnchors(host, anchorStatus, resolved);
        resolveDpnField(host, precomputedStrings, anchorStatus, resolved);
        resolveMediaBoxRow(host, precomputedStrings, anchorStatus, resolved);
        resolveBizBoxRow(host, precomputedStrings, anchorStatus, resolved);
        resolveDeletedGroupStore(host, precomputedStrings, anchorStatus, resolved);
        // BIZ_BOX links the discriminator to OA semantics rather than a field letter.
        List<String> intFields = conversationIntFields(host.loader);
        if (intFields.isEmpty()) {
            putStatus(anchorStatus, "symbols.inbox.category", "no_conversation_fields");
            return resolved;
        }
        Set<String> oaOwners = null;
        DexKitBridgeRunner.QueryResult oaHint = precomputedStrings == null
                ? null : precomputedStrings.get("inbox.seen_oa_msg");
        if (oaHint != null && oaHint.error.isEmpty()) {
            oaOwners = new LinkedHashSet<>();
            for (DexKitBridgeRunner.RawHit hit : oaHint.hits) {
                if (hit != null && !hit.className.isEmpty()) oaOwners.add(hit.className);
            }
        }
        Map<String, Integer> matchCounts;
        try {
            matchCounts = DexKitBridgeRunner.tallyFieldReads(host.sourceDir, oaOwners,
                    DexKitInboxFingerprint.CONVERSATION_CLASS, intFields, 4, "BIZ_BOX", "seen_oa_msg");
        } catch (Throwable throwable) {
            putStatus(anchorStatus, "symbols.inbox.category", "bridge_failed");
            return resolved;
        }
        for (Map.Entry<String, Integer> entry : matchCounts.entrySet()) {
            putStatus(anchorStatus, "symbols.inbox.field_" + entry.getKey(),
                    String.valueOf(entry.getValue()));
        }
        DexKitInboxFingerprint.Resolution resolution =
                DexKitInboxFingerprint.resolveFieldMatches(matchCounts, intFields);
        putStatus(anchorStatus, "symbols.inbox.category", resolution.status);
        if (resolution.resolved()) {
            resolved.put(DexKitInboxFingerprint.ANCHOR_CATEGORY_FIELD, resolution.field);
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
