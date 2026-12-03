package com.ez.zalopatch;

import java.lang.reflect.Method;

public final class SystemProps {
    private static volatile boolean resolved;
    private static volatile Method getMethod;

    private SystemProps() {
    }

    public static String get(String key, String fallback) {
        Method method = resolveGet();
        if (method == null) {
            return fallback;
        }
        try {
            Object value = method.invoke(null, key, fallback);
            return value instanceof String ? (String) value : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    public static String getOrNull(String key) {
        String value = get(key, "");
        return value == null || value.isEmpty() ? null : value;
    }

    public static boolean getBooleanFlag(String key) {
        String value = get(key, "0");
        return "1".equals(value) || "true".equalsIgnoreCase(value);
    }

    private static Method resolveGet() {
        if (!resolved) {
            synchronized (SystemProps.class) {
                if (!resolved) {
                    try {
                        Class<?> properties = Class.forName("android.os.SystemProperties");
                        getMethod = properties.getMethod("get", String.class, String.class);
                    } catch (Throwable ignored) {
                        getMethod = null;
                    }
                    resolved = true;
                }
            }
        }
        return getMethod;
    }
}
