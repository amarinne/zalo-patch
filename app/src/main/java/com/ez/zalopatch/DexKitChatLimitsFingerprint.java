package com.ez.zalopatch;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.NullMarked;

/**
 * Semantic fingerprint for Zalo's quick-message cap checks and multi-select / batch-photo
 * remote-config limit keys.
 */
@NullMarked
public final class DexKitChatLimitsFingerprint {
    public static final String PREFIX = "symbols.chat_limits.";
    public static final String ANCHOR_QM_CAP_CLASS = PREFIX + "quick_message_cap_class";
    public static final String ANCHOR_QM_CAP_METHOD = PREFIX + "quick_message_cap_method";
    public static final String ANCHOR_QM_LIMIT_CLASS = PREFIX + "quick_message_limit_class";
    public static final String ANCHOR_QM_LIMIT_METHOD = PREFIX + "quick_message_limit_method";

    public static final String QUERY_QM_CAP = "chat_limits.quick_message_cap";
    public static final String QUERY_QM_LIMIT = "chat_limits.quick_message_limit";

    public static final String QUICK_MESSAGE_MAX_COUNT_KEY = "QUICK_MESSAGE_MAX_COUNT";
    public static final String MULTI_SELECT_MESSAGES_KEY =
            "features@chat_multi_selection.max_number_of_selected_messages";
    public static final String MAX_PHOTO_CHAT_SEND_KEY =
            "features@gallery.max_photo_chat_send";

    public static final int UNLIMITED_QUICK_MESSAGES_CAP = 9999;
    public static final int EXPANDED_MULTI_SELECT_MESSAGES = 200;
    public static final int EXPANDED_BATCH_PHOTO_SEND = 100;

    public static final List<String> CLASSES = Collections.unmodifiableList(Arrays.asList(
            "quick_message_cap_class", "quick_message_limit_class"));
    public static final List<String> METHODS = Collections.unmodifiableList(Arrays.asList(
            "quick_message_cap_method", "quick_message_limit_method"));

    private DexKitChatLimitsFingerprint() {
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

    public static Binding bind(Map<String, String> symbols, ClassLoader loader) throws Exception {
        for (String path : paths()) {
            String value = symbols.get(path);
            if (value == null || value.isEmpty()) {
                throw new IllegalArgumentException("missing chat-limits binding: " + path);
            }
        }
        Class<?> capClass = Class.forName(require(symbols, ANCHOR_QM_CAP_CLASS), false, loader);
        Method capMethod = capClass.getDeclaredMethod(require(symbols, ANCHOR_QM_CAP_METHOD));
        int capMods = capMethod.getModifiers();
        if (Modifier.isStatic(capMods) || Modifier.isAbstract(capMods)
                || capMethod.getReturnType() != boolean.class) {
            throw new IllegalArgumentException("quick-message cap method shape changed");
        }
        capMethod.setAccessible(true);

        Class<?> limitClass = Class.forName(require(symbols, ANCHOR_QM_LIMIT_CLASS), false, loader);
        Method limitMethod = limitClass.getDeclaredMethod(require(symbols, ANCHOR_QM_LIMIT_METHOD));
        int limitMods = limitMethod.getModifiers();
        if (!Modifier.isStatic(limitMods) || Modifier.isAbstract(limitMods)
                || limitMethod.getReturnType() != int.class) {
            throw new IllegalArgumentException("quick-message limit method shape changed");
        }
        limitMethod.setAccessible(true);

        return new Binding(capClass, capMethod, limitClass, limitMethod);
    }

    private static String require(Map<String, String> symbols, String path) {
        String value = symbols.get(path);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("missing chat-limits binding: " + path);
        }
        return value;
    }

    public static final class Binding {
        public final Class<?> capClass;
        public final Method capMethod;
        public final Class<?> limitClass;
        public final Method limitMethod;

        Binding(Class<?> capClass, Method capMethod, Class<?> limitClass, Method limitMethod) {
            this.capClass = capClass;
            this.capMethod = capMethod;
            this.limitClass = limitClass;
            this.limitMethod = limitMethod;
        }
    }
}
