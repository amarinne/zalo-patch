package com.ez.zalopatch;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

    private static final String TO_STRING_PREFIX = "InputDataHolder(";
    private static final String[] REQUIRED_FIELDS = {
            "isMentionMe", "isMentionAll", "isMutedChat", "isAllowedByMuteMentionException"
    };
    private static final int MIN_INPUT_HOLDER_BOOL_PARAMS = 7;
    private static final int MAX_INPUT_HOLDER_BOOL_PARAMS = 12;

    private DexKitNotificationFingerprint() {}

    /** Verified constructor and semantic parameter indices for Zalo's {@code InputDataHolder}. */
    public static final class InputHolderLayout {
        public final Constructor<?> constructor;
        public final int paramCount, mentionMeIndex, mentionAllIndex, mutedChatIndex,
                allowedByMuteMentionExceptionIndex;

        InputHolderLayout(Constructor<?> constructor, int paramCount, int[] slots) {
            this.constructor = constructor;
            this.paramCount = paramCount;
            this.mentionMeIndex = slots[0];
            this.mentionAllIndex = slots[1];
            this.mutedChatIndex = slots[2];
            this.allowedByMuteMentionExceptionIndex = slots[3];
        }

        public String signature() {
            char[] z = new char[paramCount];
            Arrays.fill(z, 'Z');
            return "#<init>(" + new String(z) + ")";
        }
    }

    public static final class Hit {
        public final String owner, name, returnType;
        public final int paramCount;
        public final boolean isStatic, hasExpectedConstructor;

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

    /** Requires a unique toString() match whose owner declares a verified InputDataHolder ctor. */
    public static Hit select(int matchCount, List<Hit> hits, String error) {
        if (error == null || !error.isEmpty() || hits == null
                || matchCount != hits.size() || matchCount != 1) return null;
        Hit hit = hits.get(0);
        return hit != null && !hit.owner.isEmpty() && "toString".equals(hit.name)
                && "java.lang.String".equals(hit.returnType) && hit.paramCount == 0
                && !hit.isStatic && hit.hasExpectedConstructor ? hit : null;
    }

    /** Verified all-boolean constructor of Zalo's notification {@code InputDataHolder}. */
    public static Constructor<?> inputHolderConstructor(Class<?> owner) {
        InputHolderLayout layout = resolveInputHolderLayout(owner);
        return layout == null ? null : layout.constructor;
    }

    /** Resolves {@code InputDataHolder} ctor and verifies exact parameter indices via toString(). */
    public static InputHolderLayout resolveInputHolderLayout(Class<?> owner) {
        if (owner == null || owner.isInterface() || Modifier.isAbstract(owner.getModifiers())
                || owner.getSuperclass() != Object.class) return null;
        for (Field f : owner.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) && !f.isSynthetic() && f.getType() != boolean.class) {
                return null;
            }
        }
        Constructor<?> ctor = findAllBooleanConstructor(owner);
        if (ctor == null || !declaresToString(owner)) return null;
        int n = ctor.getParameterTypes().length;
        try {
            ctor.setAccessible(true);
            Map<String, String> base = parseToString(instantiate(ctor, n, -1));
            if (base == null) return null;
            for (String key : REQUIRED_FIELDS) {
                if (!"false".equals(base.get(key))) return null;
            }
            int[] slots = {-1, -1, -1, -1};
            for (int i = 0; i < n; i++) {
                Map<String, String> probe = parseToString(instantiate(ctor, n, i));
                if (probe == null) return null;
                int matched = 0;
                for (int k = 0; k < REQUIRED_FIELDS.length; k++) {
                    if ("true".equals(probe.get(REQUIRED_FIELDS[k]))) {
                        if (slots[k] >= 0 || ++matched > 1) return null;
                        slots[k] = i;
                    }
                }
            }
            for (int slot : slots) {
                if (slot < 0) return null;
            }
            return new InputHolderLayout(ctor, n, slots);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Constructor<?> findAllBooleanConstructor(Class<?> owner) {
        Constructor<?> found = null;
        for (Constructor<?> c : owner.getDeclaredConstructors()) {
            if (c.isSynthetic()) continue;
            Class<?>[] p = c.getParameterTypes();
            if (p.length < MIN_INPUT_HOLDER_BOOL_PARAMS || p.length > MAX_INPUT_HOLDER_BOOL_PARAMS) continue;
            boolean ok = true;
            for (Class<?> t : p) {
                if (t != boolean.class) { ok = false; break; }
            }
            if (!ok) continue;
            if (found != null) return null;
            found = c;
        }
        return found;
    }

    private static boolean declaresToString(Class<?> owner) {
        try {
            Method m = owner.getDeclaredMethod("toString");
            return !Modifier.isStatic(m.getModifiers()) && m.getReturnType() == String.class;
        } catch (NoSuchMethodException missing) {
            return false;
        }
    }

    private static String instantiate(Constructor<?> ctor, int n, int trueIndex)
            throws ReflectiveOperationException {
        Object[] args = new Object[n];
        for (int i = 0; i < n; i++) args[i] = i == trueIndex;
        Object obj = ctor.newInstance(args);
        return obj == null ? null : obj.toString();
    }

    private static Map<String, String> parseToString(String text) {
        if (text == null || !text.startsWith(TO_STRING_PREFIX) || !text.endsWith(")")) return null;
        String body = text.substring(TO_STRING_PREFIX.length(), text.length() - 1);
        if (body.isEmpty()) return null;
        Map<String, String> values = new LinkedHashMap<>();
        for (String entry : body.split(", ")) {
            int eq = entry.indexOf('=');
            if (eq <= 0 || eq == entry.length() - 1) return null;
            if (values.put(entry.substring(0, eq), entry.substring(eq + 1)) != null) return null;
        }
        return values;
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
