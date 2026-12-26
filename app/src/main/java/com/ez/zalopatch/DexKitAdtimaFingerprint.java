package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Dependency-free semantic fingerprints for Adtima's offline and tracking gates. */
public final class DexKitAdtimaFingerprint {
    public static final String QUERY_OFFLINE_WINDOW = "adtima.offline_window.literal";
    public static final String QUERY_ADTIMA_CALL = "adtima.offline_window.adtima_call";
    public static final String QUERY_TRACKING_GATE = "adtima.tracking_gate";
    public static final String OFFLINE_WINDOW_LITERAL = "n";
    public static final String ADTIMA_OWNER = "com.adtima.Adtima";
    public static final String CURRENT_TIME_DESCRIPTOR =
            "Ljava/lang/System;->currentTimeMillis()J";
    public static final String LONG_VALUE_DESCRIPTOR = "Ljava/lang/Long;->longValue()J";
    public static final String OFFLINE_WINDOW_CLASS = "symbols.adtima.offline_window_class";
    public static final String OFFLINE_WINDOW_METHOD = "symbols.adtima.offline_window_method";
    public static final String TRACKING_GATE_CLASS = "symbols.adtima.tracking_gate_class";
    public static final String TRACKING_GATE_METHOD = "symbols.adtima.tracking_gate_method";

    private DexKitAdtimaFingerprint() {
    }

    /** JVM descriptor of a resolved static {@code () -> boolean} gate. */
    public static String descriptor(DexMethod gate) {
        return "L" + gate.owner().replace('.', '/') + ";->" + gate.name() + "()Z";
    }

    /**
     * The exact-marker hits that are also in the evidence query, which already requires the
     * Adtima call, the current-time read, and the stored-timestamp read together.
     */
    public static DexMatch<DexMethod> resolveOfflineWindow(List<DexMethod> exactMarker, List<DexMethod> evidence) {
        List<DexMethod> markers = gates(exactMarker);
        List<DexMethod> evidenced = gates(evidence);
        Set<String> evidenceIds = identities(evidenced);
        if (identities(markers).size() != markers.size() || evidenceIds.size() != evidenced.size()) {
            return DexMatch.none("ambiguous_offline_window");
        }
        markers.removeIf(hit -> !evidenceIds.contains(hit.identity()));
        return DexMatch.unique(markers, "no_offline_window", "ambiguous_offline_window");
    }

    private static List<DexMethod> gates(List<DexMethod> hits) {
        List<DexMethod> gates = new ArrayList<>(hits);
        gates.removeIf(hit -> !hit.named() || !hit.hasShape(true, "boolean"));
        return gates;
    }

    /** The caller list is constrained natively by the exact offline-window descriptor. */
    public static DexMatch<DexMethod> resolveTrackingGate(DexMethod offlineWindow, List<DexMethod> exactCallers) {
        List<DexMethod> matches = gates(exactCallers);
        matches.removeIf(hit -> offlineWindow.identity().equals(hit.identity()));
        return DexMatch.unique(matches, "no_tracking_gate", "ambiguous_tracking_gate");
    }

    private static Set<String> identities(List<DexMethod> hits) {
        Set<String> identities = new HashSet<>();
        for (DexMethod hit : hits) identities.add(hit.identity());
        return identities;
    }

    /** A full family map exists only when both independently unique gates resolve. */
    public static Map<String, String> descriptors(DexMatch<DexMethod> offline, DexMatch<DexMethod> tracking) {
        Map<String, String> result = new LinkedHashMap<>();
        if (offline.resolved() && tracking.resolved()) {
            result.put(OFFLINE_WINDOW_CLASS, offline.get().owner());
            result.put(OFFLINE_WINDOW_METHOD, offline.get().name());
            result.put(TRACKING_GATE_CLASS, tracking.get().owner());
            result.put(TRACKING_GATE_METHOD, tracking.get().name());
        }
        return result;
    }
}
