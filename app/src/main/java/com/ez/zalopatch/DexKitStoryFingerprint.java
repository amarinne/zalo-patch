package com.ez.zalopatch;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** Selects only the outbound story-view serializers. Each request route resolves independently. */
public final class DexKitStoryFingerprint {
    public static final String ANCHOR_SEEN_CLASS = "symbols.stories.seen_request_class";
    public static final String ANCHOR_SEEN_METHOD = "symbols.stories.seen_request_method";
    public static final String ANCHOR_SUGGESTED_CLASS = "symbols.stories.suggested_seen_request_class";
    public static final String ANCHOR_SUGGESTED_METHOD = "symbols.stories.suggested_seen_request_method";
    public static final String QUERY_SEEN = "stories.seen_request";
    public static final String QUERY_SUGGESTED = "stories.suggested_seen_request";
    /**
     * Historic literal. Releases through 261101901 carried it in the serializer body; 261102901
     * moved it to the caller, so the query keys on the command number instead and the
     * method's payload write plus {@code Long.parseLong} call stay mandatory.
     */
    public static final int SEEN_COMMAND = 1343;
    public static final int SUGGESTED_COMMAND = 1356;

    private DexKitStoryFingerprint() { }

    /**
     * The query already requires the command number plus the serializer's payload write and
     * {@code Long.parseLong} call. Zero or multiple instance serializers never authorize a hook.
     */
    public static DexMatch<DexMethod> evaluate(boolean suggested, List<DexMethod> hits) {
        List<DexMethod> matches = new ArrayList<>(hits);
        matches.removeIf(hit -> !hit.named()
                || !hit.hasShape(false, "void", parameterNames(suggested).toArray(new String[0])));
        return DexMatch.unique(matches, "no_request", "ambiguous_request");
    }

    public static List<String> parameterNames(boolean suggested) {
        return suggested ? List.of("int", "int", "java.lang.String") : List.of("int", "java.lang.String");
    }

    /** The catalog and overlay use the same public instance serializer shape. */
    public static Method requestMethod(Class<?> owner, String name, boolean suggested) {
        if (owner == null || name == null || name.isEmpty() || owner.isInterface()
                || Modifier.isAbstract(owner.getModifiers())) return null;
        try {
            Method method = owner.getDeclaredMethod(name, parameterTypes(suggested));
            int modifiers = method.getModifiers();
            return method.getReturnType() == Void.TYPE && Modifier.isPublic(modifiers)
                    && !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers)
                    && !Modifier.isNative(modifiers) ? method : null;
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    public static Class<?>[] parameterTypes(boolean suggested) {
        return suggested ? new Class<?>[]{Integer.TYPE, Integer.TYPE, String.class}
                : new Class<?>[]{Integer.TYPE, String.class};
    }
}
