package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitAnchors;
import com.ez.zalopatch.DexKitRecallFingerprint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class DexKitRecallResolver {
    private DexKitRecallResolver() {
    }

    /**
     * The local recall tombstone transition. Every edge is a narrowed query over an
     * already qualified node; a single coherent route is required, otherwise nothing is
     * published. Literal presence only generates candidates.
     */
    static Map<String, String> resolve(DexKitScanTransport.HostIdentity host,
            Map<String, String> status) throws Exception {
        return resolve(host, null, status);
    }

    static Map<String, String> resolve(DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
            Map<String, String> status) throws Exception {
        Map<String, DexKitBridgeRunner.QueryResult> strings;
        if (precomputedStrings != null && precomputedStrings.containsKey("recall.writer")
                && precomputedStrings.containsKey("recall.preview")) {
            strings = precomputedStrings;
        } else {
            strings = DexKitBridgeRunner.scanStrings(host.sourceDir, java.util.Arrays.asList(
                    new DexKitBridgeRunner.StringSpec("recall.writer",
                            DexKitRecallFingerprint.WRITER_LITERAL, false),
                    new DexKitBridgeRunner.StringSpec("recall.preview",
                            DexKitRecallFingerprint.PREVIEW_LITERAL, false)));
        }
        Map<String, Set<String>> fieldCache = new LinkedHashMap<>();
        List<DexKitBridgeRunner.RawHit> previewHits = recallHits(strings.get("recall.preview"));
        Map<String, List<DexKitBridgeRunner.RawHit>> previewCallersByKey = new LinkedHashMap<>();
        List<DexKitRecallFingerprint.Route> routes = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit writer : recallHits(strings.get("recall.writer"))) {
            if (!DexKitRecallFingerprint.writerShape(recallShape(writer))) continue;
            String identityField = "";
            Class<?> model = Class.forName(writer.paramTypeNames.get(0), false, host.loader);
            for (java.lang.reflect.Field field : model.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())
                        && DexKitRecallFingerprint.MESSAGE_ID.equals(field.getType().getName())) {
                    if (!identityField.isEmpty()) {
                        identityField = "";
                        break;
                    }
                    identityField = field.getName();
                }
            }
            List<DexKitBridgeRunner.RawHit> nativeCallers = recallInvokers(host,
                    new DexKitBridgeRunner.RawHit(DexKitRecallFingerprint.ZADB, "updateChatMessage",
                            "int", 8, java.util.Arrays.asList("int", "boolean", "int", "byte[]",
                            "byte[]", "byte[]", "boolean", DexKitRecallFingerprint.API_CODE), true),
                    writer.className);
            List<DexKitBridgeRunner.RawHit> coordinators = recallInvokers(host, writer, null,
                    "void", java.util.Collections.singletonList("java.lang.Object"));
            Map<String, DexKitBridgeRunner.RawHit> undoHandlers = new LinkedHashMap<>();
            for (DexKitBridgeRunner.RawHit coordinator : coordinators) {
                if (coordinator.isStatic || coordinator.paramCount != 1
                        || !"java.lang.Object".equals(coordinator.paramTypeNames.get(0))
                        || !"void".equals(coordinator.returnTypeName)) {
                    continue;
                }
                DexKitBridgeRunner.RawHit undo = recallUndoHandler(host, coordinator,
                        model.getName(), fieldCache, status);
                if (undo != null) {
                    undoHandlers.put(
                            coordinator.className + "#" + coordinator.methodName, undo);
                }
            }
            for (DexKitBridgeRunner.RawHit update : nativeCallers) {
                if (update.paramCount != 3 || !DexKitRecallFingerprint.API_CODE.equals(
                        update.returnTypeName)) {
                    continue;
                }
                boolean writerCallsUpdate = recallContains(recallInvokers(host,
                        update, writer.className), writer);
                for (DexKitBridgeRunner.RawHit preview : previewHits) {
                    if (preview.paramCount != 4) continue;
                    String previewKey = preview.className + "#" + preview.methodName;
                    List<DexKitBridgeRunner.RawHit> previewCallers =
                            previewCallersByKey.get(previewKey);
                    if (previewCallers == null) {
                        previewCallers = recallInvokers(host, preview, preview.className);
                        previewCallersByKey.put(previewKey, previewCallers);
                    }
                    for (DexKitBridgeRunner.RawHit coordinator : coordinators) {
                        DexKitBridgeRunner.RawHit undo = undoHandlers.get(
                                coordinator.className + "#" + coordinator.methodName);
                        if (undo == null) continue;
                        routes.add(new DexKitRecallFingerprint.Route(recallShape(writer),
                                recallShape(update), recallShape(coordinator), recallShape(preview),
                                recallShape(undo), identityField, writerCallsUpdate, true, true,
                                recallContains(previewCallers, coordinator)));
                    }
                }
            }
        }
        DexKitRecallFingerprint.Resolution result = DexKitRecallFingerprint.evaluate(routes);
        status.put("symbols.recall.route", result.status);
        if (!"resolved".equals(result.status)) return result.descriptors;
        Map<String, String> output = new LinkedHashMap<>(result.descriptors);
        String prefix = DexKitRecallFingerprint.PREFIX;
        String model = output.get(prefix + "model_class");
        String handler = output.get(prefix + "coordinator_class");
        DexKitBridgeRunner.QueryResult compactQuery = precomputedStrings == null
                ? null : precomputedStrings.get("recall.compact");
        if (compactQuery == null) {
            compactQuery = DexKitBridgeRunner.scanStrings(host.sourceDir,
                    java.util.Collections.singletonList(new DexKitBridgeRunner.StringSpec(
                            "recall.compact", "ChatContent{msgID=", false))).get("recall.compact");
        }
        List<DexKitBridgeRunner.RawHit> compact = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit hit : recallHits(compactQuery)) {
            if (hit.className.equals(model) && hit.paramCount == 0
                    && hit.returnTypeName.equals("java.lang.String") && !hit.isStatic) {
                compact.add(hit);
            }
        }
        if (compact.size() != 1) {
            status.put("symbols.recall.route", compact.isEmpty()
                    ? "no_model_diagnostic" : "ambiguous_model_diagnostic");
            return new LinkedHashMap<>();
        }
        Set<String> summary = recallFields(host, model, "toString", fieldCache);
        Set<String> identitySummary = recallFields(host, model, compact.get(0).methodName, fieldCache);
        Set<String> textOnly = new LinkedHashSet<>(summary);
        textOnly.removeAll(identitySummary);
        Set<String> sender = new LinkedHashSet<>(summary);
        sender.retainAll(recallFields(host, handler, output.get(prefix + "coordinator_method"), fieldCache));
        output.put(prefix + "text_field", recallUniqueField(host, model, textOnly, String.class));
        output.put(prefix + "type_field",
                recallUniqueField(host, model, identitySummary, Integer.TYPE));
        output.put(prefix + "sender_field",
                recallUniqueField(host, model, sender, String.class));
        output.put(prefix + "owner_field", recallUniqueField(host,
                DexKitRecallFingerprint.MESSAGE_ID,
                recallFields(host, handler, output.get(prefix + "preview_method"), fieldCache), String.class));
        List<DexKitBridgeRunner.RawHit> identityJson = recallHits(
                DexKitBridgeRunner.recallSemanticMethods(host.sourceDir,
                        DexKitRecallFingerprint.MESSAGE_ID, "java.lang.String",
                        java.util.Collections.emptyList(),
                        "clientMsgId", "globalMsgId", "ownerId", "senderId"));
        if (identityJson.size() != 1 || identityJson.get(0).isStatic) {
            status.put("symbols.recall.route", "no_unique_identity_serialization");
            return new LinkedHashMap<>();
        }
        DexKitBridgeRunner.RawHit supplier = identityJson.get(0);
        Set<String> rawIdentity = recallFields(host, supplier.className, supplier.methodName, fieldCache);
        int rawStrings = 0;
        Class<?> identityOwner = Class.forName(supplier.className, false, host.loader);
        for (String use : rawIdentity) {
            if (!use.startsWith(supplier.className + "#")) continue;
            java.lang.reflect.Field field = identityOwner.getDeclaredField(
                    use.substring(supplier.className.length() + 1));
            int flags = field.getModifiers();
            if (!java.lang.reflect.Modifier.isStatic(flags)
                    && java.lang.reflect.Modifier.isFinal(flags)
                    && field.getType() == String.class) {
                rawStrings++;
            }
        }
        DexKitBridgeRunner.RawHit jsonPut = new DexKitBridgeRunner.RawHit("org.json.JSONObject",
                "put", "org.json.JSONObject", 2,
                java.util.Arrays.asList("java.lang.String", "java.lang.Object"), false);
        if (rawStrings != 4 || !recallContains(recallInvokers(host, jsonPut,
                supplier.className), supplier)) {
            status.put("symbols.recall.route", "no_identity_serialization");
            return new LinkedHashMap<>();
        }
        output.put(prefix + "identity_json_method", supplier.methodName);
        for (String path : DexKitRecallFingerprint.paths()) {
            if (!DexKitAnchors.validDescriptor(DexKitAnchors.find(path), output.get(path))) {
                status.put("symbols.recall.route", "no_model_field_route");
                return new LinkedHashMap<>();
            }
        }
        try {
            resolveRecallTime(host, output);
        } catch (Exception unavailable) {
            // Display discovery must not discard a qualified recall-suppression route.
        }
        try {
            Class<?> undoHandler = Class.forName(
                    output.get(prefix + "undo_handler_class"), false, host.loader);
            Class<?> messageId = Class.forName(
                    DexKitRecallFingerprint.MESSAGE_ID, false, host.loader);
            output.putAll(DexKitRecallFingerprint.pendingUndoShape(undoHandler, messageId));
        } catch (Throwable unavailable) {
            // Deferred-undo discovery must not discard a qualified live recall route.
        }
        return output;
    }

    /** Follow the kept time getter to its binder and that binder's one-argument visibility gate. */
    private static void resolveRecallTime(DexKitScanTransport.HostIdentity host,
            Map<String, String> output) throws Exception {
        String row = DexKitRecallFingerprint.CHAT_ROW;
        DexKitBridgeRunner.RawHit getter = new DexKitBridgeRunner.RawHit(row,
                "getCurrentTimeText", "java.lang.String", 0,
                java.util.Collections.emptyList(), false);
        DexKitBridgeRunner.RawHit binder = null;
        String model = output.get(DexKitRecallFingerprint.PREFIX + "model_class");
        for (DexKitBridgeRunner.RawHit caller : recallInvokers(host, getter, row)) {
            if (!caller.isStatic && "void".equals(caller.returnTypeName)
                    && caller.paramCount == 2 && model.equals(caller.paramTypeNames.get(0))) {
                if (binder != null) return;
                binder = caller;
            }
        }
        if (binder == null) return;
        Class<?> owner = Class.forName(row, false, host.loader);
        String config = binder.paramTypeNames.get(1);
        List<String> gateCandidates = new ArrayList<>();
        for (java.lang.reflect.Method method : owner.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    && method.getReturnType() == Boolean.TYPE && method.getParameterCount() == 1
                    && method.getParameterTypes()[0].getName().equals(config)) {
                gateCandidates.add(method.getName());
            }
        }
        List<String> called = null;
        try {
            called = DexKitBridgeRunner.findCalledCandidates(host.sourceDir, row,
                    binder.methodName, binder.paramTypeNames, gateCandidates,
                    "boolean", java.util.Collections.singletonList(config));
        } catch (Throwable ignored) {
            return;
        }
        if (called.size() == 1) {
            output.put(DexKitRecallFingerprint.TIME_CONFIG, config);
            output.put(DexKitRecallFingerprint.TIME_VISIBILITY, called.get(0));
            Class<?> recycler = Class.forName("androidx.recyclerview.widget.RecyclerView", false,
                    host.loader);
            java.lang.reflect.Method refresh = DexKitRecallFingerprint.adapterRefresh(
                    recycler.getMethod("getAdapter").getReturnType());
            if (refresh != null) output.put(DexKitRecallFingerprint.TIME_REFRESH, refresh.getName());
        } else if (called.size() > 1) {
            return;
        }
        resolveRecallTextStyle(host, output);
    }

    /** The caption draw operation reads its native recall style flag around StaticLayout.draw. */
    private static void resolveRecallTextStyle(DexKitScanTransport.HostIdentity host,
            Map<String, String> output) throws Exception {
        String caption = DexKitRecallFingerprint.CAPTION_ROW;
        java.util.Map<String, DexKitBridgeRunner.RawHit> draws = new java.util.LinkedHashMap<>();
        for (String owner : new String[]{"android.text.StaticLayout", "android.text.Layout"}) {
            DexKitBridgeRunner.RawHit draw = new DexKitBridgeRunner.RawHit(owner, "draw", "void", 1,
                    java.util.Collections.singletonList("android.graphics.Canvas"), false);
            for (DexKitBridgeRunner.RawHit hit : recallInvokers(host, draw, caption)) {
                if (!hit.isStatic && "void".equals(hit.returnTypeName) && hit.paramCount == 1
                        && hit.paramTypeNames.get(0).equals("android.graphics.Canvas")) {
                    draws.put(hit.methodName, hit);
                }
            }
        }
        if (draws.size() != 1) return;
        DexKitBridgeRunner.RawHit draw = draws.values().iterator().next();
        Set<String> uses = recallFields(host, caption, draw.methodName, null);
        String flag = recallUniqueField(host, caption, uses, Boolean.TYPE);
        if (flag.isEmpty()) return;
        output.put(DexKitRecallFingerprint.TEXT_DRAW, draw.methodName);
        output.put(DexKitRecallFingerprint.TEXT_RECALLED, flag);
    }

    private static Set<String> recallFields(DexKitScanTransport.HostIdentity host,
            String owner, String method, Map<String, Set<String>> cache) {
        String key = owner + "#" + method;
        if (cache != null && cache.containsKey(key)) {
            return cache.get(key);
        }
        List<DexKitBridgeRunner.RawHit> hits = recallHits(
                DexKitBridgeRunner.recallDetails(host.sourceDir, owner, method));
        if (hits.size() != 1) throw new IllegalArgumentException("recall detail ambiguity");
        Set<String> fields = new LinkedHashSet<>(hits.get(0).usedFields);
        if (cache != null) cache.put(key, fields);
        return fields;
    }

    private static String recallUniqueField(DexKitScanTransport.HostIdentity host,
            String owner, Set<String> uses, Class<?> type) throws Exception {
        Class<?> model = Class.forName(owner, false, host.loader);
        String selected = "";
        for (String use : uses) {
            if (!use.startsWith(owner + "#")) continue;
            java.lang.reflect.Field field = model.getDeclaredField(
                    use.substring(owner.length() + 1));
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                    || field.getType() != type) {
                continue;
            }
            if (!selected.isEmpty()) return "";
            selected = field.getName();
        }
        return selected;
    }

    private static List<DexKitBridgeRunner.RawHit> recallHits(
            DexKitBridgeRunner.QueryResult result) {
        if (result == null || !result.error.isEmpty()) {
            throw new IllegalStateException("recall query_error");
        }
        // Query count is checked before any candidate details or reflection.
        if (result.matchCount > 8) throw new IllegalArgumentException("recall ambiguous candidates");
        return result.hits;
    }

    private static List<DexKitBridgeRunner.RawHit> recallInvokers(
            DexKitScanTransport.HostIdentity host, DexKitBridgeRunner.RawHit target,
            String caller) {
        return recallInvokers(host, target, caller, null, null);
    }

    private static List<DexKitBridgeRunner.RawHit> recallInvokers(
            DexKitScanTransport.HostIdentity host, DexKitBridgeRunner.RawHit target,
            String caller, String callerReturn, List<String> callerParams) {
        return recallHits(DexKitBridgeRunner.findInvokers(host.sourceDir,
                java.util.Collections.singletonList(new DexKitBridgeRunner.InvokerSpec(
                        "recall.edge", target.className, target.methodName, caller,
                        target.returnTypeName, target.paramTypeNames,
                        callerReturn, callerParams))).get("recall.edge"));
    }

    private static DexKitRecallFingerprint.MethodShape recallShape(
            DexKitBridgeRunner.RawHit hit) {
        return new DexKitRecallFingerprint.MethodShape(hit.className, hit.methodName,
                hit.returnTypeName, hit.paramTypeNames, hit.isStatic);
    }

    private static boolean recallContains(List<DexKitBridgeRunner.RawHit> hits,
            DexKitBridgeRunner.RawHit target) {
        for (DexKitBridgeRunner.RawHit hit : hits) {
            if (hit.className.equals(target.className)
                    && hit.methodName.equals(target.methodName)) return true;
        }
        return false;
    }

    /**
     * The undo handler is the one coordinator caller that consumes the host's undo payload.
     * A delete control reaches the same coordinator through a different method, so the route
     * must name the undo source before the gate can distinguish a recall from a delete.
     */
    private static DexKitBridgeRunner.RawHit recallUndoHandler(
            DexKitScanTransport.HostIdentity host, DexKitBridgeRunner.RawHit coordinator,
            String model, Map<String, Set<String>> fieldCache, Map<String, String> status) {
        List<DexKitBridgeRunner.RawHit> callers;
        try {
            callers = recallInvokers(host, coordinator, null,
                    "void", java.util.Collections.singletonList(model));
        } catch (Throwable failure) {
            status.put("symbols.recall.undo_handler", "query_error");
            return null;
        }
        DexKitBridgeRunner.RawHit selected = null;
        for (DexKitBridgeRunner.RawHit caller : callers) {
            if (caller.isStatic || caller.paramCount != 1
                    || !"void".equals(caller.returnTypeName)
                    || !model.equals(caller.paramTypeNames.get(0))) {
                continue;
            }
            if (!recallReadsUndoPayload(host, caller, model, fieldCache)) continue;
            if (selected != null) {
                status.put("symbols.recall.undo_handler", "ambiguous");
                return null;
            }
            selected = caller;
        }
        if (selected != null) {
            status.put("symbols.recall.undo_handler", "resolved");
        } else if (!"resolved".equals(status.get("symbols.recall.undo_handler"))) {
            status.put("symbols.recall.undo_handler", "no_match");
        }
        return selected;
    }

    /**
     * The undo payload is the only model field of a host class type the handler reads that
     * is not the message identity, text, type, sender, or a collection.
     */
    private static boolean recallReadsUndoPayload(DexKitScanTransport.HostIdentity host,
            DexKitBridgeRunner.RawHit handler, String model, Map<String, Set<String>> fieldCache) {
        try {
            Class<?> owner = Class.forName(model, false, host.loader);
            for (String use : recallFields(host, handler.className, handler.methodName, fieldCache)) {
                if (!use.startsWith(model + "#")) continue;
                java.lang.reflect.Field field = owner.getDeclaredField(
                        use.substring(model.length() + 1));
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
                Class<?> type = field.getType();
                if (type.isPrimitive() || type.isArray() || type == String.class
                        || type.getName().equals(DexKitRecallFingerprint.MESSAGE_ID)
                        || java.util.Collection.class.isAssignableFrom(type)
                        || java.util.Map.class.isAssignableFrom(type)) {
                    continue;
                }
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
