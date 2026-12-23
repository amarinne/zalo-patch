package com.ez.zalopatch.xposed.core;

import android.content.Context;
import android.os.Looper;

import com.ez.zalopatch.BottomTabsArrays;
import com.ez.zalopatch.DexKitBottomTabsFingerprint;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;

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
            if (Class.forName(extended.get(DexKitBottomTabsFingerprint.ANCHOR_ENUM_CLASS), false, loader)
                    .getField("GROUP") == null) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
        String calibration = calibrateBottomTabs(loader, extended);
        return !extended.containsKey(DexKitBottomTabsFingerprint.ANCHOR_REFRESH)
                ? "full".equals(calibration) : !"contradicted".equals(calibration);
    }

    /**
     * Calls the resolved index getters on the state singleton and compares values
     * against letter roles. Returns "full", "contradicted", or "inconclusive".
     * Any reflection failure abstains.
     */
    static String calibrateBottomTabs(ClassLoader loader, Map<String, String> extended) {
        return calibrateBottomTabsDetailed(loader, extended).status;
    }

    /** Calibration outcome plus measured values for scan forensics. */
    private static final class Calibration {
        final String status;
        final String values;

        Calibration(String status, String values) {
            this.status = java.util.Objects.toString(status, "inconclusive");
            this.values = java.util.Objects.toString(values, "");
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
            if (Looper.getMainLooper() == null) {
                return new Calibration("inconclusive", "");
            }
            Class<?> state = Class.forName(stateClass, false, loader);
            Method singletonMethod = state.getDeclaredMethod(singleton);
            singletonMethod.setAccessible(true);
            Object instance = singletonMethod.invoke(null);
            if (instance == null) return new Calibration("inconclusive", "");
            if (!extended.containsKey(DexKitBottomTabsFingerprint.ANCHOR_REFRESH)) {
                Map<String, Integer> indexes = new LinkedHashMap<>();
                for (String role : DexKitBottomTabsFingerprint.INDEX_ROLES) {
                    Field field = state.getDeclaredField(extended.get(
                            DexKitBottomTabsFingerprint.fieldAnchorForIndexRole(role)));
                    field.setAccessible(true);
                    indexes.put(role, field.getInt(instance));
                }
                Field list = state.getDeclaredField(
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
                    Field field = state.getDeclaredField(extended.get(
                            DexKitBottomTabsFingerprint.fieldAnchorForEnabledRole(role)));
                    field.setAccessible(true);
                    enabled.put(role, field.getBoolean(instance));
                }
                Field icons = state.getDeclaredField(
                        extended.get("symbols.bottom_tabs.icons_field"));
                Field preloaded = state.getDeclaredField(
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
                        names + " " + indexes + " " + enabled);
            }
            Map<String, String> roles = new LinkedHashMap<>();
            for (String role : DexKitBottomTabsFingerprint.INDEX_ROLES) {
                String method = extended.get(DexKitBottomTabsFingerprint.anchorForIndexRole(role));
                if (method != null && !method.isEmpty()) roles.put(role, method);
            }
            Map<String, Integer> values = new LinkedHashMap<>();
            StringBuilder measured = new StringBuilder();
            for (Map.Entry<String, String> role : roles.entrySet()) {
                try {
                    Method getter = state.getDeclaredMethod(role.getValue());
                    getter.setAccessible(true);
                    Object value = getter.invoke(instance);
                    if (value instanceof Integer) {
                        values.put(role.getValue(), (Integer) value);
                        if (measured.length() > 0) measured.append(' ');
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
    private static void putStatus(Map<String, String> status, String key, String value) {
        if (status != null) status.put(key, value);
    }

    static Map<String, String> resolve(Context context,
            DexKitScanTransport.HostIdentity host, Map<String, String> anchorStatus,
            boolean calibrate) {
        Map<String, String> resolved = new LinkedHashMap<>();
        Map<String, DexKitBridgeRunner.ClassQueryResult> classes;
        try {
            classes = DexKitBridgeRunner.scanClasses(host.sourceDir,
                    Collections.singletonList(new DexKitBridgeRunner.ClassSpec(
                            DexKitBottomTabsFingerprint.QUERY_STATE_CANDIDATES,
                            DexKitBottomTabsFingerprint.STATE_REQUIRED_FIELD_TYPES)));
        } catch (Throwable throwable) {
            putStatus(anchorStatus, "symbols.bottom_tabs.state", "bridge_failed");
            return resolved;
        }
        DexKitBridgeRunner.ClassQueryResult candidates =
                classes.get(DexKitBottomTabsFingerprint.QUERY_STATE_CANDIDATES);
        if (candidates == null || !candidates.error.isEmpty()) {
            putStatus(anchorStatus, "symbols.bottom_tabs.state",
                    candidates == null ? "query_missing" : candidates.error);
            return resolved;
        }
        putStatus(anchorStatus, "symbols.bottom_tabs.candidates",
                String.valueOf(candidates.classNames.size()));
        putStatus(anchorStatus, "symbols.bottom_tabs.candidate_names",
                String.join(",", candidates.classNames.subList(
                        0, Math.min(8, candidates.classNames.size()))));
        if (candidates.classNames.isEmpty() || candidates.classNames.size() > 150) {
            putStatus(anchorStatus, "symbols.bottom_tabs.state",
                    candidates.classNames.isEmpty() ? "no_candidates" : "too_many_candidates");
            return resolved;
        }
        Map<String, DexKitBridgeRunner.QueryResult> dumps = new LinkedHashMap<>();
        List<DexKitBridgeRunner.MethodSpec> fallbackSpecs = new ArrayList<>();
        for (String candidate : candidates.classNames) {
            String key = DexKitBottomTabsFingerprint.QUERY_STATE_CANDIDATES + "." + candidate;
            DexKitBridgeRunner.QueryResult reflected =
                    DexKitBridgeRunner.reflectMethods(host.loader, candidate, null, null);
            if (reflected != null) dumps.put(key, reflected);
            else fallbackSpecs.add(new DexKitBridgeRunner.MethodSpec(key, candidate, null, null));
        }
        if (!fallbackSpecs.isEmpty()) {
            try {
                dumps.putAll(DexKitBridgeRunner.scanMethods(host.sourceDir, fallbackSpecs));
            } catch (Throwable throwable) {
                putStatus(anchorStatus, "symbols.bottom_tabs.state", "bridge_failed");
                return resolved;
            }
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
                        Collections.emptyList(), Collections.emptyList()));
            }
            plain.put(candidate, hits);
        }
        putStatus(anchorStatus, "symbols.bottom_tabs.dump_errors", String.valueOf(dumpErrors));
        putStatus(anchorStatus, "symbols.bottom_tabs.dump_hits", String.valueOf(dumpHits));
        String stateClass = DexKitBottomTabsFingerprint.selectStateClass(plain);
        if (stateClass.isEmpty()) {
            stateClass = DexKitBottomTabsFingerprint.selectStateClass(
                    plain, stableWidgetReferences(host, anchorStatus));
        }
        putStatus(anchorStatus, "symbols.bottom_tabs.selected",
                stateClass.isEmpty() ? "none" : stateClass);
        if (anchorStatus != null) {
            StringJoiner shapes = new StringJoiner(" ");
            for (Map.Entry<String, String> shape
                    : DexKitBottomTabsFingerprint.shapeSummary(plain).entrySet()) {
                shapes.add(shortName(shape.getKey()) + "=" + shape.getValue());
            }
            anchorStatus.put("symbols.bottom_tabs.shapes", shapes.toString());
        }
        if (stateClass.isEmpty()) {
            putStatus(anchorStatus, "symbols.bottom_tabs.state", "ambiguous_or_no_shape_match");
            return resolved;
        }
        DexKitBridgeRunner.QueryResult detail =
                DexKitBridgeRunner.scanClassDetails(host.sourceDir, stateClass);
        if (!detail.error.isEmpty()) {
            putStatus(anchorStatus, "symbols.bottom_tabs.state", detail.error);
            return resolved;
        }
        List<DexKitBottomTabsFingerprint.MethodHit> methods = new ArrayList<>();
        for (DexKitBridgeRunner.RawHit raw : detail.hits) {
            methods.add(new DexKitBottomTabsFingerprint.MethodHit(
                    raw.className, raw.methodName, raw.returnTypeName,
                    raw.paramTypeNames, raw.isStatic, raw.usedFields, invokedNames(raw)));
        }
        DexKitBottomTabsFingerprint.FieldLayout layout = reflectFieldLayout(host.loader, stateClass);
        if (layout == null) {
            putStatus(anchorStatus, "symbols.bottom_tabs.state", "layout_unavailable");
            return resolved;
        }
        DexKitBottomTabsFingerprint.Resolution resolution =
                DexKitBottomTabsFingerprint.resolve(stateClass, methods, layout);
        if (!resolution.resolved()) {
            putStatus(anchorStatus, "symbols.bottom_tabs.state", resolution.status);
            if ("field_shape_changed".equals(resolution.status)) {
                putStatus(anchorStatus, "symbols.bottom_tabs.layout_ints", layout.intFields.toString());
                putStatus(anchorStatus, "symbols.bottom_tabs.layout_bools", layout.boolFields.toString());
                putStatus(anchorStatus, "symbols.bottom_tabs.layout_arrays",
                        layout.intArrayField + "/" + layout.boolArrayField + "/" + layout.hasListField);
            }
            return resolved;
        }
        if (!enumHasGroup(host.loader, resolution.enumClass)) {
            putStatus(anchorStatus, "symbols.bottom_tabs.state", "enum_group_missing");
            return resolved;
        }
        Calibration calibration = calibrate
                ? calibrateBottomTabsDetailed(host.loader, resolution.anchors) : null;
        putStatus(anchorStatus, "symbols.bottom_tabs.calibration",
                calibration == null ? "skipped" : calibration.status);
        if (calibration != null && !calibration.values.isEmpty()) {
            putStatus(anchorStatus, "symbols.bottom_tabs.values", calibration.values);
        }
        if (calibration != null && ("contradicted".equals(calibration.status)
                || (!resolution.anchors.containsKey(DexKitBottomTabsFingerprint.ANCHOR_REFRESH)
                && !"full".equals(calibration.status)))) {
            putStatus(anchorStatus, "symbols.bottom_tabs.state", "calibration_contradicted");
            return resolved;
        }
        resolved.putAll(resolution.anchors);
        String consumers = discoverConsumerAdapters(host.loader, stateClass);
        if (!consumers.isEmpty()) {
            resolved.put(DexKitBottomTabsFingerprint.ANCHOR_CONSUMER_ADAPTERS, consumers);
        }
        return resolved;
    }

    /** MainTabView fields co-located with stateClass that hold icon/preload arrays. */
    private static String discoverConsumerAdapters(ClassLoader loader, String stateClass) {
        if (loader == null || stateClass == null || stateClass.isEmpty()) return "";
        TreeSet<String> found = new TreeSet<>();
        int stateDot = stateClass.lastIndexOf('.');
        String statePkg = stateDot < 0 ? "" : stateClass.substring(0, stateDot);
        try {
            Class<?> mainTabView = Class.forName(
                    "com.zing.zalo.ui.maintab.MainTabView", false, loader);
            for (Field field : mainTabView.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                Class<?> type = field.getType();
                if (type.isPrimitive() || type.isArray() || type.isInterface() || type.isEnum()) {
                    continue;
                }
                String name = type.getName();
                if (name.equals(stateClass) || name.startsWith("java.")
                        || name.startsWith("javax.") || name.startsWith("android.")
                        || name.startsWith("androidx.") || name.startsWith("kotlin.")) continue;
                int dot = name.lastIndexOf('.');
                String pkg = dot < 0 ? "" : name.substring(0, dot);
                if (statePkg.equals(pkg) && BottomTabsArrays.hasTabArrayFields(type)) {
                    found.add(name);
                    if (found.size() >= 8) break;
                }
            }
        } catch (Throwable ignored) {
        }
        return String.join(",", found);
    }

    private static List<String> invokedNames(DexKitBridgeRunner.RawHit raw) {
        List<String> names = new ArrayList<>(raw.invoked.size());
        for (DexKitBridgeRunner.RawHit callee : raw.invoked) {
            names.add(callee.className + "#" + callee.methodName);
        }
        return names;
    }

    /** Classes referenced by the stable tab widget's field accesses. */
    private static Set<String> stableWidgetReferences(
            DexKitScanTransport.HostIdentity host, Map<String, String> anchorStatus) {
        Set<String> referenced = new LinkedHashSet<>();
        try {
            Map<String, DexKitBridgeRunner.QueryResult> results = DexKitBridgeRunner.scanMethods(
                    host.sourceDir, Collections.singletonList(new DexKitBridgeRunner.MethodSpec(
                            DexKitBottomTabsFingerprint.QUERY_STABLE_WIDGET,
                            DexKitBottomTabsFingerprint.STABLE_TAB_WIDGET, null, null)
                            .details(false)));
            DexKitBridgeRunner.QueryResult widget = results.get(
                    DexKitBottomTabsFingerprint.QUERY_STABLE_WIDGET);
            if (widget == null || !widget.error.isEmpty()) {
                putStatus(anchorStatus, "symbols.bottom_tabs.widget",
                        widget == null ? "query_missing" : widget.error);
                return referenced;
            }
            for (DexKitBridgeRunner.RawHit hit : widget.hits) {
                if (hit.usedFields == null) continue;
                for (String used : hit.usedFields) {
                    String owner = DexKitBottomTabsFingerprint.ownerOfQualified(used);
                    if (!owner.isEmpty()) referenced.add(owner);
                }
            }
            putStatus(anchorStatus, "symbols.bottom_tabs.widget",
                    "hits=" + widget.hits.size() + " refs=" + referenced.size());
        } catch (Throwable throwable) {
            putStatus(anchorStatus, "symbols.bottom_tabs.widget",
                    throwable.getClass().getSimpleName());
        }
        return referenced;
    }

    /** Runtime field layout in declaration order; null when the shape mismatches. */
    private static DexKitBottomTabsFingerprint.FieldLayout reflectFieldLayout(
            ClassLoader loader, String stateClass) {
        if (loader == null || stateClass == null || stateClass.isEmpty()) return null;
        try {
            Class<?> state = Class.forName(stateClass, false, loader);
            List<String> ints = new ArrayList<>();
            List<String> bools = new ArrayList<>();
            String intArray = "";
            String boolArray = "";
            String list = "";
            for (Field field : state.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                Class<?> type = field.getType();
                if (type == Integer.TYPE) ints.add(field.getName());
                else if (type == Boolean.TYPE) bools.add(field.getName());
                else if (type == int[].class) {
                    if (!intArray.isEmpty()) return null;
                    intArray = field.getName();
                } else if (type == boolean[].class) {
                    if (!boolArray.isEmpty()) return null;
                    boolArray = field.getName();
                } else if (List.class.isAssignableFrom(type)) {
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
        if (loader == null || enumClass == null || enumClass.isEmpty()) return false;
        try {
            return Class.forName(enumClass, false, loader).getField("GROUP") != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String shortName(String path) {
        if (path == null) return "?";
        int lastDot = path.lastIndexOf('.');
        return lastDot < 0 ? path : path.substring(lastDot + 1);
    }
}
