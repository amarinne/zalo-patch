package com.ez.zalopatch;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DexKit fingerprint for Zalo's in-app update and in-app review prompt gates:
 * <ul>
 *   <li>{@code inapp_review}: static {@code (String)Z} interval gate logging
 *       {@code "- Checking if interval condition is valid -"} and reading
 *       {@code "platform.inapp_review"};</li>
 *   <li>{@code update_push}: static {@code (JSONObject)V} remote update payload handler
 *       writing {@code "TIMESTAMP_PUSH_NOTI_UPDATE_VERSION"} and
 *       {@code "HAD_SHOWN_UPDATE_VERSION"};</li>
 *   <li>{@code update_badge}: static {@code ()Z} prompt/badge gate reading
 *       {@code "HAD_SHOWN_UPDATE_VERSION"}.</li>
 * </ul>
 */
public final class DexKitUpdatePopupsFingerprint {
    public static final String PREFIX = "symbols.update_popups.";
    public static final String ANCHOR_REVIEW_CLASS = PREFIX + "inapp_review_class";
    public static final String ANCHOR_REVIEW_METHOD = PREFIX + "inapp_review_check_method";
    public static final String ANCHOR_UPDATE_MANAGER_CLASS = PREFIX + "update_manager_class";
    public static final String ANCHOR_UPDATE_PUSH_METHOD = PREFIX + "update_push_method";
    public static final String ANCHOR_UPDATE_BADGE_CLASS = PREFIX + "update_badge_class";
    public static final String ANCHOR_UPDATE_BADGE_METHOD = PREFIX + "update_badge_method";

    public static final String QUERY_REVIEW = "update_popups.inapp_review";
    public static final String QUERY_UPDATE_PUSH = "update_popups.update_push";
    public static final String QUERY_UPDATE_BADGE = "update_popups.update_badge";

    public static final List<String> REVIEW_STRINGS = Collections.unmodifiableList(Arrays.asList(
            "- Checking if interval condition is valid -", "platform.inapp_review"));
    public static final List<String> UPDATE_PUSH_STRINGS = Collections.unmodifiableList(Arrays.asList(
            "TIMESTAMP_PUSH_NOTI_UPDATE_VERSION", "HAD_SHOWN_UPDATE_VERSION"));
    public static final List<String> UPDATE_BADGE_STRINGS = Collections.unmodifiableList(
            Collections.singletonList("HAD_SHOWN_UPDATE_VERSION"));

    public static final List<String> ANCHORS = Collections.unmodifiableList(Arrays.asList(
            ANCHOR_REVIEW_CLASS, ANCHOR_REVIEW_METHOD,
            ANCHOR_UPDATE_MANAGER_CLASS, ANCHOR_UPDATE_PUSH_METHOD,
            ANCHOR_UPDATE_BADGE_CLASS, ANCHOR_UPDATE_BADGE_METHOD));

    private DexKitUpdatePopupsFingerprint() {
    }

    public static DexMatch<DexMethod> resolveReviewGate(List<DexMethod> hits) {
        return uniqueStatic(hits, "no_review_gate", "ambiguous_review_gate", "boolean", "java.lang.String");
    }

    public static DexMatch<DexMethod> resolveUpdatePush(List<DexMethod> hits) {
        return uniqueStatic(hits, "no_update_push", "ambiguous_update_push", "void", "org.json.JSONObject");
    }

    public static DexMatch<DexMethod> resolveUpdateBadge(List<DexMethod> hits) {
        return uniqueStatic(hits, "no_update_badge", "ambiguous_update_badge", "boolean");
    }

    private static DexMatch<DexMethod> uniqueStatic(List<DexMethod> hits, String emptyStatus,
                                                    String ambiguousStatus, String returnType,
                                                    String... paramTypes) {
        Map<String, DexMethod> matched = new LinkedHashMap<>();
        for (DexMethod hit : hits) {
            if (hit.named() && hit.hasShape(true, returnType, paramTypes)) matched.put(hit.identity(), hit);
        }
        return DexMatch.unique(matched.values(), emptyStatus, ambiguousStatus);
    }

    public static Method reviewMethod(Class<?> owner, String name) {
        return staticMethod(owner, name, Boolean.TYPE, String.class);
    }

    public static Method updatePushMethod(Class<?> owner, String name) {
        return staticMethod(owner, name, Void.TYPE, org.json.JSONObject.class);
    }

    public static Method updateBadgeMethod(Class<?> owner, String name) {
        return staticMethod(owner, name, Boolean.TYPE);
    }

    private static Method staticMethod(Class<?> owner, String name, Class<?> returnType,
                                       Class<?>... params) {
        if (owner == null || name == null || name.isEmpty()) {
            return null;
        }
        try {
            Method method = owner.getDeclaredMethod(name, params);
            return Modifier.isStatic(method.getModifiers()) && method.getReturnType() == returnType
                    ? method : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
