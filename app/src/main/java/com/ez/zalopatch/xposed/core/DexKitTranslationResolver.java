package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitTranslationFingerprint;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Durable DexKit resolver for native translation slots, caption drawers, input view, and menu hooks. */
final class DexKitTranslationResolver {
    private static final String PREFIX = DexKitTranslationFingerprint.PREFIX;

    private DexKitTranslationResolver() {}

    static Map<String, String> resolve(DexKitScanTransport.HostIdentity host,
                                       Map<String, String> diagnostics) throws Exception {
        return resolve(host, null, diagnostics);
    }

    static Map<String, String> resolve(DexKitScanTransport.HostIdentity host,
                                       Map<String, DexKitBridgeRunner.QueryResult> precomputed,
                                       Map<String, String> diagnostics) throws Exception {
        ClassLoader loader = host.loader;
        Class<?> chatRow = Class.forName(DexKitTranslationFingerprint.CHAT_ROW, false, loader);
        Class<?> modelClass = chatRow.getDeclaredMethod("getMessage").getReturnType();
        if (modelClass == null || modelClass == Object.class || modelClass.isPrimitive()) {
            throw new IllegalArgumentException("no_model_class");
        }
        String modelName = modelClass.getName();
        Map<String, DexKitBridgeRunner.QueryResult> pre = precomputed == null ? Collections.emptyMap() : precomputed;

        Map<String, DexKitBridgeRunner.MethodSpec> fallbacks = new LinkedHashMap<>();
        fallbacks.put("trans.slot.init", new DexKitBridgeRunner.MethodSpec("trans.slot.init", null, "void", 1).strings(DexKitTranslationFingerprint.SLOT_STRINGS));
        fallbacks.put("trans.entry.toString", new DexKitBridgeRunner.MethodSpec("trans.entry.toString", null, "java.lang.String", 0).name("toString").strings(DexKitTranslationFingerprint.ENTRY_STRINGS));
        fallbacks.put("trans.hide", new DexKitBridgeRunner.MethodSpec("trans.hide", null, "void", 1).string(DexKitTranslationFingerprint.HIDE_LITERAL));
        fallbacks.put("trans.change_lang", new DexKitBridgeRunner.MethodSpec("trans.change_lang", null, "void", 1).strings(DexKitTranslationFingerprint.CHANGE_LANG_STRINGS));
        fallbacks.put("trans.ctrl_lang_key", new DexKitBridgeRunner.MethodSpec("trans.ctrl_lang_key", null, "boolean", 1).string(DexKitTranslationFingerprint.LANG_KEY_LITERAL));
        fallbacks.put("recall.compact", new DexKitBridgeRunner.MethodSpec("recall.compact", modelName, "java.lang.String", 0).details(false).string(DexKitTranslationFingerprint.COMPACT_LITERAL));

        List<DexKitBridgeRunner.MethodSpec> initialSpecs = fallbacks.entrySet().stream()
                .filter(e -> !pre.containsKey(e.getKey())).map(Map.Entry::getValue)
                .collect(Collectors.toCollection(ArrayList::new));
        initialSpecs.add(new DexKitBridgeRunner.MethodSpec("identity.json",
                DexKitTranslationFingerprint.MESSAGE_ID, "java.lang.String", 0)
                .strings(DexKitTranslationFingerprint.IDENTITY_STRINGS));
        Map<String, DexKitBridgeRunner.QueryResult> initial =
                DexKitBridgeRunner.scanMethods(host.sourceDir, initialSpecs);
        fallbacks.keySet().stream().filter(pre::containsKey).forEach(k -> initial.put(k, pre.get(k)));

        DexKitBridgeRunner.RawHit slotInit = only(hits(initial.get("trans.slot.init")).stream()
                .filter(h -> "<init>".equals(h.methodName) && h.paramTypeNames.size() == 1
                        && "org.json.JSONObject".equals(h.paramTypeNames.get(0)))
                .collect(Collectors.toList()), "slot_class");
        DexKitBridgeRunner.RawHit entryHit = only(hits(initial.get("trans.entry.toString")), "entry_class");
        Class<?> slotClass = Class.forName(slotInit.className, false, loader);
        Class<?> entryClass = Class.forName(entryHit.className, false, loader);

        Method slotGetter = only(Arrays.stream(slotClass.getDeclaredMethods())
                .filter(m -> !Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0
                        && m.getReturnType() == String.class && !"toString".equals(m.getName()))
                .collect(Collectors.toList()), "slot_getter");
        String slotSource = uniqueField(slotClass, String.class, Boolean.TRUE);
        String slotTarget = uniqueField(slotClass, String.class, Boolean.FALSE);
        String slotVisible = uniqueField(slotClass, Boolean.TYPE, null);
        String slotMap = uniqueField(slotClass, java.util.HashMap.class, null);

        String modelSlot = uniqueField(modelClass, slotClass, null);
        String modelIdentity = uniqueField(modelClass,
                Class.forName(DexKitTranslationFingerprint.MESSAGE_ID, false, loader), null);

        DexKitBridgeRunner.RawHit compactRef = only(hits(initial.get("recall.compact")).stream()
                .filter(h -> modelName.equals(h.className) && !h.isStatic && h.paramCount == 0
                        && "java.lang.String".equals(h.returnTypeName))
                .collect(Collectors.toList()), "model_compact");
        DexKitBridgeRunner.RawHit compact = pre.containsKey("recall.compact")
                ? only(nonStatic(hits(DexKitBridgeRunner.recallDetails(host.sourceDir, modelName, compactRef.methodName))), "model_compact")
                : compactRef;
        DexKitBridgeRunner.RawHit modelToString = only(nonStatic(hits(
                DexKitBridgeRunner.recallDetails(host.sourceDir, modelName, "toString"))), "model_to_string");
        Set<String> textOnly = new LinkedHashSet<>(modelToString.usedFields);
        textOnly.removeAll(compact.usedFields);
        String modelText = uniqueFieldFromUses(modelClass, textOnly, String.class);
        DexKitBridgeRunner.RawHit identityJson = only(nonStatic(hits(initial.get("identity.json"))), "identity_json");

        String slotGetterDesc = "L" + slotClass.getName().replace('.', '/') + ";->" + slotGetter.getName() + "()Ljava/lang/String;";
        DexKitBridgeRunner.QueryResult n0Query = DexKitBridgeRunner.scanMethods(host.sourceDir,
                Collections.singletonList(new DexKitBridgeRunner.MethodSpec("model.n0", modelName, "java.lang.String", 0)
                        .details(false).invoke(slotGetterDesc))).get("model.n0");
        String slotTargetRef = slotClass.getName() + "#" + slotTarget;
        DexKitBridgeRunner.RawHit modelTextGetter = only(nonStatic(hits(n0Query)).stream()
                .filter(h -> !h.usedFields.contains(slotTargetRef)).collect(Collectors.toList()), "model_text_getter");

        String n0Desc = "L" + modelName.replace('.', '/') + ";->" + modelTextGetter.methodName + "()Ljava/lang/String;";
        Map<String, DexKitBridgeRunner.QueryResult> captionQueries = DexKitBridgeRunner.scanMethods(
                host.sourceDir, Arrays.asList(
                        new DexKitBridgeRunner.MethodSpec("caption.prepare", DexKitTranslationFingerprint.CHAT_ROW_CAPTION, "void", 0).details(false).invoke(n0Desc),
                        new DexKitBridgeRunner.MethodSpec("caption.diff", DexKitTranslationFingerprint.CHAT_ROW_CAPTION, "boolean", 2).details(false).invoke(n0Desc),
                        new DexKitBridgeRunner.MethodSpec("caption.layout", DexKitTranslationFingerprint.CHAT_ROW_CAPTION, null, 4).details(false)));

        DexKitBridgeRunner.RawHit captionPrepare = only(nonStatic(hits(captionQueries.get("caption.prepare"))), "caption_prepare");
        DexKitBridgeRunner.RawHit captionDiff = only(nonStatic(hits(captionQueries.get("caption.diff"))), "caption_diff");
        DexKitBridgeRunner.RawHit captionDrawer = only(nonStatic(hits(DexKitBridgeRunner.recallDetails(
                host.sourceDir, DexKitTranslationFingerprint.CHAT_ROW_CAPTION,
                DexKitTranslationFingerprint.DRAWER_METHOD))), "caption_drawer");

        Class<?> captionClass = Class.forName(DexKitTranslationFingerprint.CHAT_ROW_CAPTION, false, loader);
        String drawerText = uniqueFieldFromUses(captionClass, captionDrawer.usedFields, String.class);
        String drawerSpans = uniqueFieldFromUses(captionClass, captionDrawer.usedFields, List.class);
        List<String> drawerCaches = fieldsFromUses(captionClass, captionDrawer.usedFields, CharSequence.class);
        if (drawerCaches.size() != 2) {
            throw new IllegalArgumentException(drawerCaches.size() < 2 ? "no_drawer_caches" : "ambiguous_drawer_caches");
        }
        Collections.sort(drawerCaches);

        Set<String> primaryUses = new LinkedHashSet<>(captionPrepare.usedFields);
        primaryUses.removeAll(captionDrawer.usedFields);
        primaryUses.removeAll(captionDiff.usedFields);
        String captionPrimary = uniqueFieldFromUses(captionClass, primaryUses, String.class);

        DexKitBridgeRunner.RawHit layoutHit = only(nonStatic(hits(captionQueries.get("caption.layout"))).stream()
                .filter(h -> !"void".equals(h.returnTypeName) && h.paramTypeNames.equals(
                        Arrays.asList(modelName, "java.lang.String", "int", "boolean")))
                .collect(Collectors.toList()), "caption_layout");
        String captionHasTranslation = uniqueFieldFromUses(captionClass, layoutHit.usedFields, Boolean.TYPE);

        DexKitBridgeRunner.RawHit presenterHideHit = only(filterSingleParam(nonStatic(hits(initial.get("trans.hide"))), modelName), "presenter_hide");
        DexKitBridgeRunner.RawHit rowChangeLangHit = only(filterSingleParam(nonStatic(hits(initial.get("trans.change_lang"))), modelName), "row_change_lang");
        DexKitBridgeRunner.RawHit controllerHit = only(filterSingleParam(nonStatic(hits(initial.get("trans.ctrl_lang_key"))), "android.content.Intent"), "controller_class");
        Class<?> controllerClass = Class.forName(controllerHit.className, false, loader);
        Method controllerTranslate = only(Arrays.stream(controllerClass.getDeclaredMethods())
                .filter(m -> !Modifier.isStatic(m.getModifiers()) && m.getReturnType() == Void.TYPE
                        && Arrays.equals(m.getParameterTypes(), new Class<?>[]{modelClass, String.class, String.class, Boolean.TYPE}))
                .collect(Collectors.toList()), "controller_translate");

        Map<String, String> out = new LinkedHashMap<>();
        String[] pairs = {
                "model_class", modelName, "slot_class", slotClass.getName(), "entry_class", entryClass.getName(),
                "controller_class", controllerClass.getName(), "presenter_class", presenterHideHit.className,
                "row_delegate_class", rowChangeLangHit.className, "slot_getter_method", slotGetter.getName(),
                "model_text_getter_method", modelTextGetter.methodName, "identity_json_method", identityJson.methodName,
                "caption_prepare_method", captionPrepare.methodName,
                "controller_translate_method", controllerTranslate.getName(),
                "presenter_hide_method", presenterHideHit.methodName, "row_change_lang_method", rowChangeLangHit.methodName,
                "slot_source_field", slotSource, "slot_target_field", slotTarget, "slot_visible_field", slotVisible,
                "slot_map_field", slotMap, "model_slot_field", modelSlot, "model_identity_field", modelIdentity,
                "model_text_field", modelText, "caption_primary_text_field", captionPrimary,
                "caption_drawer_text_field", drawerText, "caption_drawer_spans_field", drawerSpans,
                "caption_drawer_cache_a_field", drawerCaches.get(0), "caption_drawer_cache_b_field", drawerCaches.get(1),
                "caption_has_translation_field", captionHasTranslation};
        for (int i = 0; i < pairs.length; i += 2) out.put(PREFIX + pairs[i], pairs[i + 1]);

        DexKitTranslationFingerprint.bind(out, loader);
        diagnostics.put(PREFIX + "state", "resolved");
        return out;
    }

    private static List<DexKitBridgeRunner.RawHit> hits(DexKitBridgeRunner.QueryResult result) {
        if (result == null || !result.error.isEmpty() || result.matchCount != result.hits.size()) {
            throw new IllegalStateException("translation_query_error");
        }
        if (result.matchCount > 32) throw new IllegalArgumentException("ambiguous_translation_query");
        return result.hits;
    }

    private static List<DexKitBridgeRunner.RawHit> nonStatic(List<DexKitBridgeRunner.RawHit> list) {
        return list.stream().filter(h -> !h.isStatic).collect(Collectors.toList());
    }

    private static List<DexKitBridgeRunner.RawHit> filterSingleParam(List<DexKitBridgeRunner.RawHit> list, String p) {
        return list.stream().filter(h -> h.paramTypeNames.equals(Collections.singletonList(p))).collect(Collectors.toList());
    }

    private static String uniqueField(Class<?> owner, Class<?> type, Boolean requireFinal) {
        return only(Arrays.stream(owner.getDeclaredFields())
                .filter(f -> !Modifier.isStatic(f.getModifiers()) && f.getType() == type
                        && (requireFinal == null || Modifier.isFinal(f.getModifiers()) == requireFinal))
                .map(Field::getName).collect(Collectors.toList()), "field_" + owner.getSimpleName());
    }

    private static String uniqueFieldFromUses(Class<?> owner, Iterable<String> uses, Class<?> type) {
        return only(fieldsFromUses(owner, uses, type), "field_" + owner.getSimpleName() + "_" + type.getSimpleName());
    }

    private static List<String> fieldsFromUses(Class<?> owner, Iterable<String> uses, Class<?> type) {
        String prefix = owner.getName() + "#";
        Map<String, Field> declared = Arrays.stream(owner.getDeclaredFields())
                .filter(f -> !Modifier.isStatic(f.getModifiers()) && f.getType() == type)
                .collect(Collectors.toMap(Field::getName, f -> f, (a, b) -> a));
        Set<String> unique = new LinkedHashSet<>();
        uses.forEach(use -> {
            if (use != null && use.startsWith(prefix)) {
                String name = use.substring(prefix.length());
                if (declared.containsKey(name)) unique.add(name);
            }
        });
        return new ArrayList<>(unique);
    }

    private static <T> T only(List<T> values, String reason) {
        if (values.size() != 1) {
            throw new IllegalArgumentException((values.isEmpty() ? "no_" : "ambiguous_") + reason);
        }
        return values.get(0);
    }
}
