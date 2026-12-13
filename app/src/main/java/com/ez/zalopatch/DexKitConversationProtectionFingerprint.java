package com.ez.zalopatch;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.NullMarked;

/**
 * Semantic fingerprint for Zalo's conversation protection screenshot/FLAG_SECURE controller
 * and remote-config block-sharing gate key.
 */
@NullMarked
public final class DexKitConversationProtectionFingerprint {
    public static final String PREFIX = "symbols.conversation_protection.";
    public static final String ANCHOR_GUARD_CLASS = PREFIX + "screenshot_guard_class";
    public static final String ANCHOR_GUARD_METHOD = PREFIX + "screenshot_guard_method";
    public static final String QUERY_SCREENSHOT_GUARD = "conversation_protection.screenshot_guard";

    /** Log tag emitted by Zalo's FLAG_SECURE / ChatHeadManager window-flag helper. */
    public static final String SCREENSHOT_GUARD_MARKER = "ChatHeadManager";

    /** Remote config integer key controlling block-sharing checks across chat & media viewers. */
    public static final String BLOCK_SHARING_ENABLE_KEY = "chat.chat_privacy.block_sharing_enable";

    public static final List<String> CLASSES = Collections.unmodifiableList(Arrays.asList(
            "screenshot_guard_class"));
    public static final List<String> METHODS = Collections.unmodifiableList(Arrays.asList(
            "screenshot_guard_method"));

    private DexKitConversationProtectionFingerprint() {
    }

    public static List<String> paths() {
        return Collections.unmodifiableList(Arrays.asList(ANCHOR_GUARD_CLASS, ANCHOR_GUARD_METHOD));
    }

    public static Binding bind(Map<String, String> symbols, ClassLoader loader) throws Exception {
        String className = symbols.get(ANCHOR_GUARD_CLASS);
        String methodName = symbols.get(ANCHOR_GUARD_METHOD);
        if (className == null || className.isEmpty() || methodName == null || methodName.isEmpty()) {
            throw new IllegalArgumentException("missing conversation-protection binding");
        }
        Class<?> guardClass = Class.forName(className, false, loader);
        Method guardMethod = guardClass.getDeclaredMethod(methodName, boolean.class);
        int mods = guardMethod.getModifiers();
        if (Modifier.isStatic(mods) || Modifier.isAbstract(mods)
                || guardMethod.getReturnType() != void.class) {
            throw new IllegalArgumentException("screenshot guard method shape changed");
        }
        guardMethod.setAccessible(true);
        return new Binding(guardClass, guardMethod);
    }

    public static final class Binding {
        public final Class<?> guardClass;
        public final Method guardMethod;

        Binding(Class<?> guardClass, Method guardMethod) {
            this.guardClass = guardClass;
            this.guardMethod = guardMethod;
        }
    }
}
