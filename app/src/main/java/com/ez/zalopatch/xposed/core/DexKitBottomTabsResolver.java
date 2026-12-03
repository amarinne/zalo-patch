package com.ez.zalopatch.xposed.core;

import android.content.Context;

import com.ez.zalopatch.DexKitBottomTabsFingerprint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class DexKitBottomTabsResolver {
    private DexKitBottomTabsResolver() {
    }

    /**
     * Live bottom-tabs checks for family arming: the resolved enum must declare a
     * GROUP constant, and calling the resolved index getters on the singleton must
     * not contradict the letter roles. Inconclusive calibration (uninitialized or
     * hidden-tab state) abstains rather than vetoing; contradiction vetoes.
     */
    static boolean tabsLiveChecks(ClassLoader loader, Map<String, String> extended) {
        if (extended == null
                || !extended.containsKey(DexKitBottomTabsFingerprint.ANCHOR_ENUM_CLASS)) {
            return false;
        }
        try {
            Class<?> enumClass = Class.forName(
                    extended.get(DexKitBottomTabsFingerprint.ANCHOR_ENUM_CLASS),
                    false, loader);
            enumClass.getField("GROUP");
        } catch (Throwable ignored) {
            return false;
        }
        String calibration = calibrateBottomTabs(loader, extended);
        return extended.containsKey(DexKitBottomTabsFingerprint.ANCHOR_LIST)
                ? "full".equals(calibration) : !"contradicted".equals(calibration);
    }

    /**
     * Calls the resolved index getters on the state singleton and compares values
     * against letter roles. Returns "full", "contradicted", or "inconclusive".
     * Any reflection failure abstains.
     */
    private static String calibrateBottomTabs(ClassLoader loader, Map<String, String> extended) {
        return calibrateBottomTabsDetailed(loader, extended).status;
    }

    /** Calibration outcome plus measured values for scan forensics. */
    private static final class Calibration {
        final String status;
        final String values;

        Calibration(String status, String values) {
            this.status = status == null ? "inconclusive" : status;
            this.values = values == null ? "" : values;
        }
    }

    private static Calibration calibrateBottomTabsDetailed(ClassLoader loader,
                                                           Map<String, String> extended) {
        if (extended == null || loader == null) {
            return new Calibration("inconclusive", "");
        }
        try {
            String stateClass = extended.get(DexKitBottomTabsFingerprint.ANCHOR_STATE_CLASS);
            String singleton = extended.get(DexKitBottomTabsFingerprint.ANCHOR_SINGLETON);
            if (stateClass == null || stateClass.isEmpty()
                    || singleton == null || singleton.isEmpty()) {
                return new Calibration("inconclusive", "");
            }
            Class<?> state = Class.forName(stateClass, false, loader);
            java.lang.reflect.Method singletonMethod = state.getDeclaredMethod(singleton);
            singletonMethod.setAccessible(true);
            Object instance = singletonMethod.invoke(null);
            if (instance == null) {
                return new Calibration("inconclusive", "");
            }
            if (extended.containsKey(DexKitBottomTabsFingerprint.ANCHOR_LIST)) {
                Map<String, Integer> indexes = new LinkedHashMap<>();
                for (String role : DexKitBottomTabsFingerprint.INDEX_ROLES) {
                    java.lang.reflect.Field field = state.getDeclaredField(extended.get(
                            DexKitBottomTabsFingerprint.fieldAnchorForIndexRole(role)));
                    field.setAccessible(true);
                    indexes.put(role, field.getInt(instance));
                }
                java.lang.reflect.Field list = state.getDeclaredField(
                        extended.get(DexKitBottomTabsFingerprint.ANCHOR_LIST));
                list.setAccessible(true);
                List<?> tabs = (List<?>) list.get(instance);
                List<String> names = new ArrayList<>();
                for (Object tab : tabs) {
                    if (!(tab instanceof Enum<?>)) return new Calibration("contradicted", "non-enum tab");
                    names.add(((Enum<?>) tab).name());
                }
                Map<String, Boolean> enabled = new LinkedHashMap<>();
                for (String role : DexKitBottomTabsFingerprint.ENABLED_ROLES) {
                    java.lang.reflect.Field field = state.getDeclaredField(extended.get(
                            DexKitBottomTabsFingerprint.fieldAnchorForEnabledRole(role)));
                    field.setAccessible(true);
                    enabled.put(role, field.getBoolean(instance));
                }
                java.lang.reflect.Field icons = state.getDeclaredField(
                        extended.get("symbols.bottom_tabs.icons_field"));
                java.lang.reflect.Field preloaded = state.getDeclaredField(
                        extended.get("symbols.bottom_tabs.preloaded_field"));
                icons.setAccessible(true);
                preloaded.setAccessible(true);
                int[] iconValues = (int[]) icons.get(instance);
                boolean[] preloadValues = (boolean[]) preloaded.get(instance);
                if (iconValues == null || preloadValues == null
                        || iconValues.length != tabs.size() || preloadValues.length != tabs.size()) {
                    return new Calibration("contradicted", "tab arrays/list mismatch");
                }
                return new Calibration(DexKitBottomTabsFingerprint.calibrateState(names, indexes, enabled),
                        names.toString() + " " + indexes + " " + enabled);
            }
            Map<String, String> roles = new LinkedHashMap<>();
            for (String role : DexKitBottomTabsFingerprint.INDEX_ROLES) {
                String method = extended.get(
                        DexKitBottomTabsFingerprint.anchorForIndexRole(role));
                if (method != null && !method.isEmpty()) {
                    roles.put(role, method);
                }
            }
            Map<String, Integer> values = new LinkedHashMap<>();
            StringBuilder measured = new StringBuilder();
            for (Map.Entry<String, String> role : roles.entrySet()) {
                try {
                    java.lang.reflect.Method getter =
                            state.getDeclaredMethod(role.getValue());
                    getter.setAccessible(true);
                    Object value = getter.invoke(instance);
                    if (value instanceof Integer) {
                        values.put(role.getValue(), (Integer) value);
                        if (measured.length() > 0) {
                            measured.append(' ');
                        }
                        measured.append(role.getValue()).append('=').append(value);
                    }
                } catch (Throwable ignored) {
                }
            }
            return new Calibration(
                    DexKitBottomTabsFingerprint.calibrate(values, roles),
                    measured.toString());
        } catch (Throwable ignored) {
            return new Calibration("inconclusive", "");
        }
    }

    /**
     * Resolves the bottom-tabs state family: DexKit class prefilter, signature
     * scoring, runtime field layout, letter-gated mapping, enum GROUP check, and
     * live calibration. Every stage fails closed with a recorded status.
     */
    static Map<String, String> resolve(Context context,
            DexKitScanTransport.HostIdentity host, Map<String, String> anchorStatus,
            boolean calibrate) {
        Map<String, String> resolved = new LinkedHashMap<>();
        java.util.Map<String, DexKitBridgeRunner.ClassQueryResult> classes;
        try {
            classes = DexKitBridgeRunner.scanClasses(host.sourceDir,
                    java.util.Collections.singletonList(
                            new DexKitBridgeRunner.ClassSpec(
                                    DexKitBottomTabsFingerprint.QUERY_STATE_CANDIDATES)));
        } catch (Throwable throwable) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state", "bridge_failed");
            }
            return resolved;
        }
        DexKitBridgeRunner.ClassQueryResult candidates =
                classes.get(DexKitBottomTabsFingerprint.QUERY_STATE_CANDIDATES);
        if (candidates == null || !candidates.error.isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state",
                        candidates == null ? "query_missing" : candidates.error);
            }
            return resolved;
        }
        if (anchorStatus != null) {
            anchorStatus.put("symbols.bottom_tabs.candidates",
                    String.valueOf(candidates.classNames.size()));
            StringBuilder names = new StringBuilder();
            for (int index = 0; index < candidates.classNames.size() && index < 8; index++) {
                if (names.length() > 0) {
                    names.append(',');
                }
                names.append(candidates.classNames.get(index));
            }
            anchorStatus.put("symbols.bottom_tabs.candidate_names", names.toString());
        }
        if (candidates.classNames.isEmpty() || candidates.classNames.size() > 150) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state",
                        candidates.classNames.isEmpty()
                                ? "no_candidates" : "too_many_candidates");
            }
            return resolved;
        }
        java.util.Map<String, DexKitBridgeRunner.QueryResult> dumps;
        try {
            java.util.List<DexKitBridgeRunner.MethodSpec> specs = new ArrayList<>();
            for (String candidate : candidates.classNames) {
                specs.add(new DexKitBridgeRunner.MethodSpec(
                        DexKitBottomTabsFingerprint.QUERY_STATE_CANDIDATES + "." + candidate,
                        candidate, null, null, false));
            }
            dumps = DexKitBridgeRunner.scanMethods(host.sourceDir, specs);
        } catch (Throwable throwable) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state", "bridge_failed");
            }
            return resolved;
        }
        Map<String, List<DexKitBottomTabsFingerprint.MethodHit>> plain = new LinkedHashMap<>();
        int dumpErrors = 0;
        int dumpHits = 0;
        for (String candidate : candidates.classNames) {
            DexKitBridgeRunner.QueryResult dump = dumps.get(
                    DexKitBottomTabsFingerprint.QUERY_STATE_CANDIDATES + "." + candidate);
            if (dump == null || !dump.error.isEmpty()) {
                dumpErrors++;
                continue;
            }
            dumpHits += dump.hits.size();
            List<DexKitBottomTabsFingerprint.MethodHit> hits = new ArrayList<>();
            for (DexKitBridgeRunner.RawHit raw : dump.hits) {
                hits.add(new DexKitBottomTabsFingerprint.MethodHit(
                        raw.className, raw.methodName, raw.returnTypeName,
                        raw.paramTypeNames, raw.isStatic,
                        new ArrayList<String>(), new ArrayList<String>()));
            }
            plain.put(candidate, hits);
        }
        if (anchorStatus != null) {
            anchorStatus.put("symbols.bottom_tabs.dump_errors", String.valueOf(dumpErrors));
            anchorStatus.put("symbols.bottom_tabs.dump_hits", String.valueOf(dumpHits));
        }
        String stateClass = DexKitBottomTabsFingerprint.selectStateClass(
                plain, stableWidgetReferences(host, anchorStatus));
        if (anchorStatus != null) {
            anchorStatus.put("symbols.bottom_tabs.selected",
                    stateClass.isEmpty() ? "none" : stateClass);
            StringBuilder shapes = new StringBuilder();
            for (Map.Entry<String, String> shape
                    : DexKitBottomTabsFingerprint.shapeSummary(plain).entrySet()) {
                if (shapes.length() > 0) {
                    shapes.append(' ');
                }
                shapes.append(shortName(shape.getKey())).append('=').append(shape.getValue());
            }
            anchorStatus.put("symbols.bottom_tabs.shapes", shapes.toString());
        }
        if (stateClass.isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state", "ambiguous_or_no_shape_match");
            }
            return resolved;
        }
        java.util.Map<String, DexKitBridgeRunner.QueryResult> detailed;
        try {
            detailed = DexKitBridgeRunner.scanMethods(host.sourceDir,
                    java.util.Collections.singletonList(
                            new DexKitBridgeRunner.MethodSpec(
                                    DexKitBottomTabsFingerprint.QUERY_STATE_CANDIDATES
                                            + ".detail",
                                    stateClass, null, null, true)));
        } catch (Throwable throwable) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state", "bridge_failed");
            }
            return resolved;
        }
        DexKitBridgeRunner.QueryResult detail = detailed.get(
                DexKitBottomTabsFingerprint.QUERY_STATE_CANDIDATES + ".detail");
        if (detail == null || !detail.error.isEmpty()) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state",
                        detail == null ? "query_missing" : detail.error);
            }
            return resolved;
        }
        List<DexKitBottomTabsFingerprint.MethodHit> methods = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : detail.hits) {
            methods.add(new DexKitBottomTabsFingerprint.MethodHit(
                    raw.className, raw.methodName, raw.returnTypeName,
                    raw.paramTypeNames, raw.isStatic, raw.usedFields,
                    invokedNames(raw)));
        }
        DexKitBottomTabsFingerprint.FieldLayout layout =
                reflectFieldLayout(host.loader, stateClass);
        if (layout == null) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state", "layout_unavailable");
            }
            return resolved;
        }
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(stateClass, methods, layout);
        if (!resolution.resolved()) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state", resolution.status);
                if ("field_shape_changed".equals(resolution.status)) {
                    anchorStatus.put("symbols.bottom_tabs.layout_ints",
                            layout.intFields.toString());
                    anchorStatus.put("symbols.bottom_tabs.layout_bools",
                            layout.boolFields.toString());
                    anchorStatus.put("symbols.bottom_tabs.layout_arrays",
                            layout.intArrayField + "/" + layout.boolArrayField + "/"
                                    + layout.hasListField);
                }
            }
            return resolved;
        }
        if (!enumHasGroup(host.loader, resolution.enumClass)) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state", "enum_group_missing");
            }
            return resolved;
        }
        Calibration calibration = calibrate
                ? calibrateBottomTabsDetailed(host.loader, toExtended(resolution))
                : null;
        if (anchorStatus != null) {
            if (calibration == null) {
                anchorStatus.put("symbols.bottom_tabs.calibration", "skipped");
            } else {
                anchorStatus.put("symbols.bottom_tabs.calibration", calibration.status);
                if (!calibration.values.isEmpty()) {
                    anchorStatus.put("symbols.bottom_tabs.values", calibration.values);
                }
            }
        }
        if (calibration != null && ("contradicted".equals(calibration.status)
                || (resolution.anchors.containsKey(DexKitBottomTabsFingerprint.ANCHOR_LIST)
                && !"full".equals(calibration.status)))) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.state", "calibration_contradicted");
            }
            return resolved;
        }
        resolved.putAll(resolution.anchors);
        return resolved;
    }

    private static List<String> invokedNames(DexKitBridgeRunner.RawHit raw) {
        List<String> names = new ArrayList<>();
        if (raw == null || raw.invoked == null) {
            return names;
        }
        for (DexKitBridgeRunner.RawHit callee : raw.invoked) {
            names.add(callee.className + "#" + callee.methodName);
        }
        return names;
    }

    private static Map<String, String> toExtended(
            DexKitBottomTabsFingerprint.Resolution resolution) {
        Map<String, String> extended = new LinkedHashMap<>();
        if (resolution == null) {
            return extended;
        }
        extended.putAll(resolution.anchors);
        return extended;
    }

    /**
     * Classes referenced by the stable tab widget's field accesses. The widget reads the
     * state singleton ({@code state.Companion}) and calls its icon resolver, so this set
     * corroborates a shape match without pinning any obfuscated name. Advisory: a failed
     * or empty query leaves selection to the shape scan.
     */
    private static java.util.Set<String> stableWidgetReferences(
            DexKitScanTransport.HostIdentity host, Map<String, String> anchorStatus) {
        java.util.Set<String> referenced = new java.util.LinkedHashSet<>();
        try {
            java.util.Map<String, DexKitBridgeRunner.QueryResult> results =
                    DexKitBridgeRunner.scanMethods(host.sourceDir,
                            java.util.Collections.singletonList(
                                    new DexKitBridgeRunner.MethodSpec(
                                            DexKitBottomTabsFingerprint.QUERY_STABLE_WIDGET,
                                            DexKitBottomTabsFingerprint.STABLE_TAB_WIDGET,
                                            null, null, true, null, false)));
            DexKitBridgeRunner.QueryResult widget = results.get(
                    DexKitBottomTabsFingerprint.QUERY_STABLE_WIDGET);
            if (widget == null || !widget.error.isEmpty()) {
                if (anchorStatus != null) {
                    anchorStatus.put("symbols.bottom_tabs.widget",
                            widget == null ? "query_missing" : widget.error);
                }
                return referenced;
            }
            for (DexKitBridgeRunner.RawHit hit : widget.hits) {
                if (hit.usedFields == null) {
                    continue;
                }
                for (String used : hit.usedFields) {
                    String owner = DexKitBottomTabsFingerprint.ownerOfQualified(used);
                    if (!owner.isEmpty()) {
                        referenced.add(owner);
                    }
                }
            }
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.widget",
                        "hits=" + widget.hits.size() + " refs=" + referenced.size());
            }
        } catch (Throwable throwable) {
            if (anchorStatus != null) {
                anchorStatus.put("symbols.bottom_tabs.widget",
                        throwable.getClass().getSimpleName());
            }
        }
        return referenced;
    }

    /** Runtime field layout in declaration order; null when the shape mismatches. */
    private static DexKitBottomTabsFingerprint.FieldLayout reflectFieldLayout(
            ClassLoader loader, String stateClass) {
        if (loader == null || stateClass == null || stateClass.isEmpty()) {
            return null;
        }
        try {
            Class<?> state = Class.forName(stateClass, false, loader);
            List<String> ints = new ArrayList<>();
            List<String> bools = new ArrayList<>();
            String intArray = "";
            String boolArray = "";
            String list = "";
            for (java.lang.reflect.Field field : state.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                Class<?> type = field.getType();
                if (type == Integer.TYPE) {
                    ints.add(field.getName());
                } else if (type == Boolean.TYPE) {
                    bools.add(field.getName());
                } else if (type == int[].class) {
                    if (!intArray.isEmpty()) {
                        return null;
                    }
                    intArray = field.getName();
                } else if (type == boolean[].class) {
                    if (!boolArray.isEmpty()) {
                        return null;
                    }
                    boolArray = field.getName();
                } else if (java.util.List.class.isAssignableFrom(type)) {
                    if (!list.isEmpty()) return null;
                    list = field.getName();
                }
            }
            return new DexKitBottomTabsFingerprint.FieldLayout(
                    ints, bools, intArray, boolArray, list);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean enumHasGroup(ClassLoader loader, String enumClass) {
        if (loader == null || enumClass == null || enumClass.isEmpty()) {
            return false;
        }
        try {
            Class.forName(enumClass, false, loader).getField("GROUP");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String shortName(String path) {
        if (path == null) {
            return "?";
        }
        int lastDot = path.lastIndexOf('.');
        return lastDot < 0 ? path : path.substring(lastDot + 1);
    }
}
