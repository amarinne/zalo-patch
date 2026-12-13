package com.ez.zalopatch;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Shared DexKit fingerprint and live-shape validator for Zalo's notification input holder
 * ({@code InputDataHolder}) and seen-manager conversation mark-read guard.
 */
public final class DexKitNotificationFingerprint {
    public static final String ANCHOR_INPUT_HOLDER_CLASS =
            "symbols.notifications.input_data_holder_class";
    public static final String QUERY_INPUT_HOLDER = "notifications.input_data_holder";

    public static final List<String> MARKERS = Collections.unmodifiableList(Arrays.asList(
            "InputDataHolder(isOffNotiSetting=",
            ", isMentionAll=",
            ", isAllowedByMuteMentionException="));

    private static final int INPUT_HOLDER_BOOL_PARAMS = 7;

    private DexKitNotificationFingerprint() {
    }

    public static final class Hit {
        public final String owner;
        public final String name;
        public final String returnType;
        public final int paramCount;
        public final boolean isStatic;
        public final boolean hasExpectedConstructor;

        public Hit(String owner, String name, String returnType, int paramCount,
                   boolean isStatic, boolean hasExpectedConstructor) {
            this.owner = owner == null ? "" : owner;
            this.name = name == null ? "" : name;
            this.returnType = returnType == null ? "" : returnType;
            this.paramCount = paramCount;
            this.isStatic = isStatic;
            this.hasExpectedConstructor = hasExpectedConstructor;
        }
    }

    /** Requires a unique toString() match whose owner declares the exact 7-boolean constructor. */
    public static Hit select(int matchCount, List<Hit> hits, String error) {
        if (error == null || !error.isEmpty() || hits == null
                || matchCount != hits.size() || matchCount != 1) {
            return null;
        }
        Hit hit = hits.get(0);
        return hit != null && !hit.owner.isEmpty()
                && "toString".equals(hit.name)
                && "java.lang.String".equals(hit.returnType)
                && hit.paramCount == 0
                && !hit.isStatic
                && hit.hasExpectedConstructor ? hit : null;
    }

    /** Exact 7-boolean constructor of Zalo's notification {@code InputDataHolder}. */
    public static Constructor<?> inputHolderConstructor(Class<?> owner) {
        if (owner == null || owner.isInterface()
                || Modifier.isAbstract(owner.getModifiers())) {
            return null;
        }
        try {
            Constructor<?> ctor = owner.getDeclaredConstructor(
                    boolean.class, boolean.class, boolean.class, boolean.class,
                    boolean.class, boolean.class, boolean.class);
            if (ctor.getParameterTypes().length != INPUT_HOLDER_BOOL_PARAMS) {
                return null;
            }
            return ctor;
        } catch (NoSuchMethodException missing) {
            return null;
        }
    }

    /**
     * Suppresses {@code @All} mentions in an already-muted group without silencing direct
     * {@code @me} mentions. {@code isAllowedByMuteMentionException} is true only when the chat
     * was muted and bypassed exclusively because of a mention exception.
     */
    public static boolean shouldSuppressGroupAll(boolean isMentionMe,
                                                 boolean isMentionAll,
                                                 boolean isMutedChat,
                                                 boolean isAllowedByMuteMentionException) {
        return isMentionAll && !isMentionMe && !isMutedChat && isAllowedByMuteMentionException;
    }

    /**
     * Finds the unique non-static {@code void (String)} conversation mark-seen entrypoint on
     * Zalo's {@code SendSeenManager}. Returns null on absence or ambiguity (fail closed).
     */
    public static Method findSendSeenConversationMethod(Class<?> sendSeenManagerClass) {
        if (sendSeenManagerClass == null || sendSeenManagerClass.isInterface()) {
            return null;
        }
        Method found = null;
        for (Method candidate : sendSeenManagerClass.getDeclaredMethods()) {
            if (Modifier.isStatic(candidate.getModifiers())
                    || candidate.isSynthetic()
                    || candidate.getReturnType() != Void.TYPE) {
                continue;
            }
            Class<?>[] params = candidate.getParameterTypes();
            if (params.length != 1 || params[0] != String.class) {
                continue;
            }
            if (found != null) {
                return null;
            }
            found = candidate;
        }
        return found;
    }
}
