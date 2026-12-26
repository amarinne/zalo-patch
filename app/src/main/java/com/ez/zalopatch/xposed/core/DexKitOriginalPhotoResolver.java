package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexMethod;
import com.ez.zalopatch.DexKitOriginalPhotoFingerprint;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One additional family in the existing artifact-bound DexKit scan. */
final class DexKitOriginalPhotoResolver {
    private DexKitOriginalPhotoResolver() { }

    static Map<String, String> resolve(DexKitScanTransport.HostIdentity host,
            Map<String, DexKitBridgeRunner.QueryResult> precomputedStrings,
            Map<String, DexKitBridgeRunner.ClassQueryResult> precomputedEnums,
            Map<String, String> diagnostics) throws Exception {
        Map<String, String> result = new LinkedHashMap<>();
        Map<String, DexKitBridgeRunner.QueryResult> strings;
        if (precomputedStrings != null && precomputedStrings.containsKey("orig.quality")) {
            strings = new LinkedHashMap<>();
            strings.put("quality", precomputedStrings.get("orig.quality"));
            strings.put("remembered", precomputedStrings.get("orig.remembered"));
            strings.put("outgoing", precomputedStrings.get("orig.outgoing"));
            strings.put("share", precomputedStrings.get("orig.share"));
            strings.put("camera_state", precomputedStrings.get("orig.camera_state"));
        } else {
            strings = DexKitBridgeRunner.scanStrings(host.sourceDir(),
                    Arrays.asList(new DexKitBridgeRunner.StringSpec("quality", DexKitOriginalPhotoFingerprint.QUALITY_PROPERTY, false),
                            new DexKitBridgeRunner.StringSpec("remembered", DexKitOriginalPhotoFingerprint.REMEMBERED_QUALITY, false),
                            new DexKitBridgeRunner.StringSpec("outgoing", DexKitOriginalPhotoFingerprint.PHOTO_PROVIDER, false),
                            new DexKitBridgeRunner.StringSpec("share", DexKitOriginalPhotoFingerprint.SHARE_PHOTOS, true),
                            new DexKitBridgeRunner.StringSpec("camera_state", DexKitOriginalPhotoFingerprint.CAMERA_STATE, false)));
        }
        DexKitBridgeRunner.ClassQueryResult enumQuery = precomputedEnums == null
                ? null : precomputedEnums.get("orig.quality");
        if (enumQuery == null) {
            Map<String, DexKitBridgeRunner.ClassQueryResult> enums = DexKitBridgeRunner.findEnumsUsingStrings(host.sourceDir(),
                    Collections.singletonList(new DexKitBridgeRunner.EnumSpec("quality", "STANDARD", "HD", "ORIGINAL")));
            enumQuery = enums.get("quality");
        }
        if (enumQuery == null || !enumQuery.error.isEmpty()
                || enumQuery.matchCount != enumQuery.classNames.size()) {
            throw new IllegalStateException("quality enum query incomplete");
        }
        List<DexMethod> applies = new ArrayList<>();
        Map<String, DexKitBridgeRunner.QueryResult> applyQuery = DexKitBridgeRunner.scanMethods(host.sourceDir(),
                Collections.singletonList(new DexKitBridgeRunner.MethodSpec("apply", DexKitOriginalPhotoFingerprint.MEDIA_ITEM,
                        "void", 1).details(true)));
        for (DexMethod hit : hits(applyQuery, "apply")) {
            for (String enumClass : enumQuery.classNames) {
                if (DexKitOriginalPhotoFingerprint.isApply(hit, enumClass)) applies.add(hit);
            }
        }
        DexMethod apply = unique(applies, "native apply-quality method");
        Set<String> qualityClasses = new LinkedHashSet<>();
        for (String reference : apply.usedFields()) if (reference.endsWith("#ORIGINAL")) {
            qualityClasses.add(reference.substring(0, reference.indexOf('#')));
        }
        String quality = one(qualityClasses, "photo quality enum");
        Class<?> qualityClass = Class.forName(quality, false, host.loader());
        Set<String> codes = fieldsOfType(apply.usedFields(), qualityClass, int.class);
        Set<String> flags = fieldsOfType(apply.usedFields(),
                Class.forName(DexKitOriginalPhotoFingerprint.MEDIA_ITEM, false, host.loader()), boolean.class);
        if (flags.size() != 2) throw new IllegalArgumentException("no_unique_photo_flags");
        List<String> orderedFlags = new ArrayList<>(flags); Collections.sort(orderedFlags);
        result.put(DexKitOriginalPhotoFingerprint.ENUM, quality);
        result.put(DexKitOriginalPhotoFingerprint.CODE, one(codes, "quality code field"));
        result.put(DexKitOriginalPhotoFingerprint.APPLY, apply.name());
        result.put(DexKitOriginalPhotoFingerprint.FLAG_ONE, orderedFlags.get(0));
        result.put(DexKitOriginalPhotoFingerprint.FLAG_TWO, orderedFlags.get(1));

        List<DexMethod> gateCandidates = new ArrayList<>();
        for (DexMethod raw : hits(applyQuery, "apply")) if (apply.identity().equals(raw.identity())) {
            for (DexMethod call : raw.invoked()) {
                if (call.isStatic() && "boolean".equals(call.returnType()) && call.paramCount() == 0) gateCandidates.add(call);
            }
        }
        DexMethod gate = unique(gateCandidates, "photo quality gate");
        List<DexMethod> remembered = new ArrayList<>();
        for (DexMethod raw : hits(strings, "remembered")) {
            if (gate.owner().equals(raw.owner()) && raw.isStatic() && raw.paramCount() == 0 && "int".equals(raw.returnType())) remembered.add(raw);
        }
        unique(remembered, "photo policy linkage");
        Map<String, DexKitBridgeRunner.QueryResult> policy = DexKitBridgeRunner.scanMethods(host.sourceDir(),
                Collections.singletonList(new DexKitBridgeRunner.MethodSpec("policy", gate.owner(),
                        "boolean", 0).details(true)));
        List<DexMethod> eligibility = new ArrayList<>();
        for (DexMethod raw : hits(policy, "policy")) {
            if (DexKitOriginalPhotoFingerprint.isEligibility(raw, gate.owner(), gate.name())) eligibility.add(raw);
        }
        DexMethod eligible = unique(eligibility, "photo eligibility");
        Set<String> entitlement = new LinkedHashSet<>();
        for (DexMethod call : eligible.invoked()) entitlement.add(call.identity());
        entitlement.remove(gate.identity());
        String entitled = one(entitlement, "photo entitlement");
        result.put(DexKitOriginalPhotoFingerprint.POLICY, gate.owner());
        result.put(DexKitOriginalPhotoFingerprint.GATE, gate.name());
        result.put(DexKitOriginalPhotoFingerprint.ELIGIBLE, eligible.name());
        result.put(DexKitOriginalPhotoFingerprint.ENTITLEMENT, entitled.substring(entitled.indexOf('#') + 1));

        List<DexMethod> metadataOwners = new ArrayList<>();
        for (DexMethod raw : hits(strings, "quality")) {
            if ("<clinit>".equals(raw.name())) metadataOwners.add(raw);
        }
        DexMethod metadataOwner = unique(metadataOwners, "picker quality property");
        Class<?> pickerClass = Class.forName(metadataOwner.owner(), false, host.loader());
        Field metadata = null;
        int qualityIndex = -1, cameraIndex = -1;
        for (Field field : pickerClass.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) || !field.getType().isArray()
                    || field.getType().getComponentType().isPrimitive()) continue;
            int index = DexKitOriginalPhotoFingerprint.propertyIndex(field, DexKitOriginalPhotoFingerprint.QUALITY_PROPERTY);
            if (index < 0) continue;
            if (metadata != null) throw new IllegalArgumentException("ambiguous_picker_metadata");
            metadata = field; qualityIndex = index;
            cameraIndex = DexKitOriginalPhotoFingerprint.propertyIndex(field, DexKitOriginalPhotoFingerprint.CAMERA_PROPERTY);
        }
        if (metadata == null || cameraIndex < 0) throw new IllegalArgumentException("no_picker_quality_metadata");
        Map<String, DexKitBridgeRunner.QueryResult> getters = DexKitBridgeRunner.scanMethods(host.sourceDir(),
                Collections.singletonList(new DexKitBridgeRunner.MethodSpec("getter", pickerClass.getName(),
                        "int", 0).details(true).number(qualityIndex)));
        String propertyArray = pickerClass.getName() + "#" + metadata.getName();
        DexMethod getter = propertyGetter(hits(getters, "getter"), propertyArray);
        List<DexMethod> readers = new ArrayList<>();
        for (DexMethod raw : hits(getters, "getter")) if (getter.identity().equals(raw.identity())) {
            for (DexMethod call : raw.invoked()) {
                if (!call.isStatic() && "java.lang.Object".equals(call.returnType())
                        && call.paramTypes().equals(Arrays.asList("java.lang.Object", metadata.getType().getComponentType().getName()))) {
                    readers.add(call);
                }
            }
        }
        DexMethod reader = unique(readers, "picker property reader");
        List<DexMethod> cameraStates = new ArrayList<>();
        for (DexMethod raw : hits(strings, "camera_state")) {
            if (pickerClass.getName().equals(raw.owner()) && "<init>".equals(raw.name())) cameraStates.add(raw);
        }
        unique(cameraStates, "picker camera saved state");
        DexKitBridgeRunner.QueryResult callers = DexKitBridgeRunner.findCallersOfPair(
                host.sourceDir(), apply.owner(), apply.name(), getter.owner(), getter.name());
        if (!callers.error.isEmpty() || callers.matchCount != callers.hits.size()) {
            throw new IllegalStateException("apply callers query incomplete");
        }
        Map<String, Integer> selectionUses = new LinkedHashMap<>();
        for (DexMethod raw : callers.hits) {
            Set<String> selections = fieldsOfList(raw.usedFields(), pickerClass);
            for (String selection : selections) selectionUses.put(selection, selectionUses.getOrDefault(selection, 0) + 1);
        }
        Set<String> selections = new LinkedHashSet<>();
        for (Map.Entry<String, Integer> field : selectionUses.entrySet()) if (field.getValue() >= 2) selections.add(field.getKey());
        result.put(DexKitOriginalPhotoFingerprint.PICKER, pickerClass.getName());
        result.put(DexKitOriginalPhotoFingerprint.GET_QUALITY, getter.name());
        result.put(DexKitOriginalPhotoFingerprint.METADATA, metadata.getName());
        result.put(DexKitOriginalPhotoFingerprint.PROPERTY_CLASS, reader.owner());
        result.put(DexKitOriginalPhotoFingerprint.PROPERTY_READ, reader.name());
        result.put(DexKitOriginalPhotoFingerprint.SELECTION, one(selections, "native picker selection list"));

        List<DexMethod> conversions = new ArrayList<>();
        Map<String, DexKitBridgeRunner.QueryResult> conversionQueries = DexKitBridgeRunner.scanMethods(host.sourceDir(),
                outgoingSpecs(hits(strings, "outgoing")));
        for (DexKitBridgeRunner.QueryResult query : conversionQueries.values()) {
            if (!query.error.isEmpty() || query.matchCount != query.hits.size()) {
                throw new IllegalStateException("outgoing query incomplete");
            }
            for (DexMethod raw : query.hits) {
                DexMethod method = raw;
                if (!DexKitOriginalPhotoFingerprint.isOutgoing(method, apply.owner(),
                        orderedFlags.get(0), orderedFlags.get(1))) continue;
                if (!Runnable.class.isAssignableFrom(Class.forName(raw.owner(), false, host.loader()))) continue;
                conversions.add(method);
            }
        }
        // Trace route: if the photo-provider anchor is gone, follow the two native
        // quality flags to the runnable that reads both. A non-empty anchored set is
        // never replaced, so anchored ambiguity still fails closed.
        if (conversions.isEmpty()) conversions = traceConversions(host, apply.owner(),
                orderedFlags.get(0), orderedFlags.get(1));
        DexMethod conversion = unique(conversions, "photo conversion runnable");
        result.put(DexKitOriginalPhotoFingerprint.OUTGOING, conversion.owner());
        result.put(DexKitOriginalPhotoFingerprint.OUTGOING_METHOD, conversion.name());
        List<DexMethod> shares = new ArrayList<>();
        for (DexMethod raw : hits(strings, "share")) {
            DexMethod method = raw;
            if (DexKitOriginalPhotoFingerprint.SHARE_VIEW.equals(raw.owner()) && !raw.isStatic()
                    && "void".equals(raw.returnType()) && raw.paramTypes().equals(Arrays.asList("android.os.Bundle"))
                    && invokes(method, "android.os.BaseBundle#getBoolean")
                    && invokes(method, "android.os.Bundle#getParcelableArrayList")) shares.add(method);
        }
        result.put(DexKitOriginalPhotoFingerprint.SHARE, unique(shares, "photo share consumer").name());
        DexKitOriginalPhotoFingerprint.bind(result, host.loader());
        diagnostics.put(DexKitOriginalPhotoFingerprint.PREFIX + "state", "resolved");
        return result;
    }

    private static List<DexKitBridgeRunner.MethodSpec> outgoingSpecs(List<DexMethod> anchors) {
        List<DexKitBridgeRunner.MethodSpec> specs = new ArrayList<>();
        Set<String> owners = new LinkedHashSet<>();
        for (DexMethod anchor : anchors) owners.add(anchor.owner());
        for (String owner : owners) specs.add(new DexKitBridgeRunner.MethodSpec(owner, owner, "void", 0).details(false));
        return specs;
    }

    /** Independent trace of outgoing conversion: zero-arg {@code run()} reading both photo flags. */
    private static List<DexMethod> traceConversions(DexKitScanTransport.HostIdentity host,
            String mediaItem, String flagOne, String flagTwo) throws Exception {
        DexKitBridgeRunner.QueryResult found = DexKitBridgeRunner.findMethodsUsingFields(
                host.sourceDir(), "run", "void", 0, mediaItem, Arrays.asList(flagOne, flagTwo));
        if (!found.error.isEmpty() || found.matchCount != found.hits.size()) {
            throw new IllegalStateException("photo flag trace incomplete");
        }
        List<DexMethod> traced = new ArrayList<>();
        for (DexMethod raw : found.hits) {
            if (raw.isStatic() || !DexKitOriginalPhotoFingerprint.isOutgoing(
                    raw, mediaItem, flagOne, flagTwo)) continue;
            if (!Runnable.class.isAssignableFrom(Class.forName(raw.owner(), false, host.loader()))) continue;
            traced.add(raw);
        }
        return traced;
    }
    private static DexMethod propertyGetter(List<DexMethod> hits, String metadata) {
        List<DexMethod> matches = new ArrayList<>();
        for (DexMethod raw : hits) if (!raw.isStatic() && raw.usedFields().contains(metadata)) matches.add(raw);
        return unique(matches, "picker property getter");
    }
    private static List<DexMethod> hits(Map<String, DexKitBridgeRunner.QueryResult> queries, String id) {
        DexKitBridgeRunner.QueryResult query = queries.get(id);
        if (query == null || !query.error.isEmpty() || query.matchCount != query.hits.size()) {
            throw new IllegalStateException("query incomplete: " + id);
        }
        return query.hits;
    }
    private static boolean invokes(DexMethod method, String identity) {
        return method.invoked().stream().anyMatch(call -> identity.equals(call.identity()));
    }

    private static DexMethod unique(List<DexMethod> candidates, String name) {
        DexMethod result = candidates.size() == 1 ? candidates.get(0) : null;
        if (result == null) throw new IllegalArgumentException((candidates.isEmpty() ? "no_" : "ambiguous_") + name.replace(' ', '_'));
        return result;
    }
    private static String one(Set<String> candidates, String name) {
        if (candidates.size() != 1) throw new IllegalArgumentException((candidates.isEmpty() ? "no_" : "ambiguous_") + name.replace(' ', '_'));
        return candidates.iterator().next();
    }
    private static Set<String> fieldsOfType(List<String> references, Class<?> owner, Class<?> type) throws Exception {
        Set<String> fields = new LinkedHashSet<>();
        for (String reference : references) if (reference.startsWith(owner.getName() + "#")) {
            String name = reference.substring(reference.indexOf('#') + 1);
            Field field = owner.getDeclaredField(name);
            if (field.getType() == type && !Modifier.isStatic(field.getModifiers())) fields.add(name);
        }
        return fields;
    }
    private static Set<String> fieldsOfList(List<String> references, Class<?> owner) throws Exception {
        Set<String> fields = new LinkedHashSet<>();
        for (String reference : references) if (reference.startsWith(owner.getName() + "#")) {
            String name = reference.substring(reference.indexOf('#') + 1);
            Field field = owner.getDeclaredField(name);
            if (List.class.isAssignableFrom(field.getType()) && !Modifier.isStatic(field.getModifiers())) fields.add(name);
        }
        return fields;
    }
}
