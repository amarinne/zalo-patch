package com.ez.zalopatch;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** The story-ad binder must contain every exact event marker and have one live View owner. */
public final class DexKitStoryAdFingerprint {
    public static final String ANCHOR_CLASS = "symbols.story_ads.view_class";
    public static final String ANCHOR_BIND = "symbols.story_ads.bind_method";
    public static final String QUERY_BIND = "story_ads.bind";
    public static final List<String> MARKERS = Collections.unmodifiableList(Arrays.asList(
            "click_story_ad_cta", "click_name_story_ad", "send_message_story_ad"));

    private DexKitStoryAdFingerprint() { }

    /** The scanned instance binder must also be the owner's live declared binder. */
    public static boolean isLiveBinder(DexMethod hit, Class<?> owner) {
        Method method = binding(owner, hit.name());
        if (method == null || hit.isStatic() || !"void".equals(hit.returnType())) return false;
        List<String> parameters = new ArrayList<>();
        for (Class<?> type : method.getParameterTypes()) parameters.add(type.getName());
        return parameters.equals(hit.paramTypes());
    }

    /** Unique declared binder. Overloads are unavailable rather than selected by arity. */
    public static Method binding(Class<?> owner, String name) {
        if (owner == null || name == null || name.isEmpty() || name.startsWith("<")
                || owner.isInterface() || Modifier.isAbstract(owner.getModifiers())
                || owner.getDeclaredConstructors().length == 0) return null;
        Method found = null;
        for (Method method : owner.getDeclaredMethods()) {
            if (!name.equals(method.getName())) continue;
            if (found != null || method.getReturnType() != void.class
                    || method.getParameterTypes().length == 0
                    || Modifier.isStatic(method.getModifiers())
                    || Modifier.isAbstract(method.getModifiers())
                    || method.isSynthetic()) return null;
            found = method;
        }
        return found;
    }

    /** Only successful calls on the dedicated qualified owner may change its view. */
    public static boolean shouldCollapse(boolean enabled, boolean successful,
                                         Class<?> qualifiedOwner, Object receiver) {
        return enabled && successful && qualifiedOwner != null && receiver != null
                && receiver.getClass() == qualifiedOwner;
    }
}
