package com.ez.zalopatch;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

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

    public record MethodHit(String owner, String name, String returnType,
                            List<String> paramTypes, boolean isStatic) {}

    public record Resolution(String owner, String method, String status) {
        public boolean resolved() {
            return "resolved".equals(status);
        }
    }

    public static Resolution resolveReviewGate(List<MethodHit> hits) {
        return uniqueStatic(hits, "boolean", Collections.singletonList("java.lang.String"),
                "no_review_gate", "ambiguous_review_gate");
    }

    public static Resolution resolveUpdatePush(List<MethodHit> hits) {
        return uniqueStatic(hits, "void", Collections.singletonList("org.json.JSONObject"),
                "no_update_push", "ambiguous_update_push");
    }

    public static Resolution resolveUpdateBadge(List<MethodHit> hits) {
        return uniqueStatic(hits, "boolean", Collections.emptyList(),
                "no_update_badge", "ambiguous_update_badge");
    }

    private static Resolution uniqueStatic(List<MethodHit> hits, String returnType,
                                           List<String> paramTypes, String emptyStatus,
                                           String ambiguousStatus) {
        if (hits == null || hits.isEmpty()) {
            return new Resolution("", "", emptyStatus);
        }
        Set<String> matched = new LinkedHashSet<>();
        String owner = "";
        String method = "";
        for (MethodHit hit : hits) {
            if (hit == null || !hit.isStatic()
                    || hit.owner() == null || hit.owner().isEmpty()
                    || hit.name() == null || hit.name().isEmpty()
                    || !returnType.equals(hit.returnType())
                    || !paramTypes.equals(hit.paramTypes())) {
                continue;
            }
            String id = hit.owner() + "#" + hit.name();
            if (matched.add(id)) {
                owner = hit.owner();
                method = hit.name();
            }
        }
        if (matched.size() == 1) {
            return new Resolution(owner, method, "resolved");
        }
        return new Resolution("", "", matched.isEmpty() ? emptyStatus : ambiguousStatus);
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
