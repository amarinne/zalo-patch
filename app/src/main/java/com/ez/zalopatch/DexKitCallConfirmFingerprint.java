package com.ez.zalopatch;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Semantic fingerprint for Zalo's chat call initiation entrypoints (voice, video, OA, group call,
 * and group call-back join).
 */
@NullMarked
public final class DexKitCallConfirmFingerprint {
    public static final String PREFIX = "symbols.call_confirm.";
    public static final String CONTACT_PROFILE = "com.zing.zalo.control.ContactProfile";
    public static final String JSON_OBJECT = "org.json.JSONObject";

    public static final String QUERY_MAKE_CALL = "call_confirm.make_call";
    public static final String QUERY_GROUP_CALL = "call_confirm.group_call";
    public static final String QUERY_JOIN_GROUP_CALL = "call_confirm.join_group_call";

    public static final String MAKE_CALL_MARKER = "can not use call: getCanUseCall false";
    public static final List<String> GROUP_CALL_MARKERS = Collections.unmodifiableList(Arrays.asList(
            "gr_call_create", "tip.groupcall.csc.group"));
    public static final List<String> JOIN_GROUP_CALL_MARKERS = Collections.unmodifiableList(Arrays.asList(
            "callId", "hostId", "members", "extraData"));

    public static final List<String> CLASSES = Collections.unmodifiableList(Arrays.asList(
            "presenter_class", "call_type_enum_class"));
    public static final List<String> METHODS = Collections.unmodifiableList(Arrays.asList(
            "make_call_method", "group_call_method", "join_group_call_method"));

    private DexKitCallConfirmFingerprint() {
    }

    public static List<String> paths() {
        List<String> result = new ArrayList<>();
        for (String name : CLASSES) {
            result.add(PREFIX + name);
        }
        for (String name : METHODS) {
            result.add(PREFIX + name);
        }
        return Collections.unmodifiableList(result);
    }

    public static boolean isVideoCallType(@Nullable Object callType) {
        if (!(callType instanceof Enum<?> enumValue)) {
            return false;
        }
        String name = enumValue.name();
        return "VIDEO_CALL".equals(name) || "VIDEO_CALL_OA".equals(name);
    }

    public static Binding bind(Map<String, String> symbols, ClassLoader loader) throws Exception {
        for (String path : paths()) {
            String value = symbols.get(path);
            if (value == null || value.isEmpty()) {
                throw new IllegalArgumentException("missing call-confirm binding: " + path);
            }
        }
        Class<?> presenter = Class.forName(require(symbols, "presenter_class"), false, loader);
        Class<?> callTypeEnum = Class.forName(require(symbols, "call_type_enum_class"), false, loader);
        if (!callTypeEnum.isEnum()) {
            throw new IllegalArgumentException("call_type_enum_class is not an enum");
        }
        Object[] constants = callTypeEnum.getEnumConstants();
        boolean hasCall = false;
        boolean hasVideoCall = false;
        if (constants != null) {
            for (Object constant : constants) {
                if (constant instanceof Enum<?> enumConstant) {
                    if ("CALL".equals(enumConstant.name())) hasCall = true;
                    if ("VIDEO_CALL".equals(enumConstant.name())) hasVideoCall = true;
                }
            }
        }
        if (!hasCall || !hasVideoCall) {
            throw new IllegalArgumentException("call_type_enum_class missing CALL/VIDEO_CALL");
        }

        Class<?> contactProfile = Class.forName(CONTACT_PROFILE, false, loader);
        Class<?> jsonObject = Class.forName(JSON_OBJECT, false, loader);

        Method makeCall = instanceVoidMethod(presenter, require(symbols, "make_call_method"),
                callTypeEnum, int.class, contactProfile, jsonObject);
        Method groupCall = instanceVoidMethod(presenter, require(symbols, "group_call_method"));
        Method joinGroupCall = instanceVoidMethod(presenter, require(symbols, "join_group_call_method"),
                String.class, String.class, int.class, int.class, int.class);

        return new Binding(presenter, callTypeEnum, makeCall, groupCall, joinGroupCall);
    }

    private static String require(Map<String, String> symbols, String leaf) {
        String value = symbols.get(PREFIX + leaf);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("missing call-confirm binding: " + leaf);
        }
        return value;
    }

    private static Method instanceVoidMethod(Class<?> owner, String name, Class<?>... params)
            throws Exception {
        Method method = owner.getDeclaredMethod(name, params);
        int mods = method.getModifiers();
        if (Modifier.isStatic(mods) || Modifier.isAbstract(mods) || method.getReturnType() != void.class) {
            throw new IllegalArgumentException("call-confirm method shape changed: " + name);
        }
        method.setAccessible(true);
        return method;
    }

    public static final class Binding {
        public final Class<?> presenter;
        public final Class<?> callTypeEnum;
        public final Method makeCall;
        public final Method groupCall;
        public final Method joinGroupCall;

        Binding(Class<?> presenter, Class<?> callTypeEnum, Method makeCall,
                Method groupCall, Method joinGroupCall) {
            this.presenter = presenter;
            this.callTypeEnum = callTypeEnum;
            this.makeCall = makeCall;
            this.groupCall = groupCall;
            this.joinGroupCall = joinGroupCall;
        }
    }
}
