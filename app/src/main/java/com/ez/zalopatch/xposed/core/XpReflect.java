package com.ez.zalopatch.xposed.core;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Reflection helpers for hook-side code.
 *
 * <p>Replaces the {@code XposedHelpers} subset this module used under the legacy API 82
 * contract. LibXposed API 102 ships no equivalent helper, and the legacy helper class
 * cannot be called from an API 102 module, so the exact call shapes the features rely on
 * live here: class lookup, field access, and best-match method invocation. Anything not
 * listed here was unused and stays unimplemented on purpose.
 */
public final class XpReflect {
    private XpReflect() {
    }

    public static Class<?> findClass(String className, ClassLoader classLoader)
            throws ClassNotFoundException {
        return Class.forName(className, false, classLoader);
    }

    public static Class<?> findClassIfExists(String className, ClassLoader classLoader) {
        if (className == null || className.isEmpty() || classLoader == null) {
            return null;
        }
        try {
            return Class.forName(className, false, classLoader);
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    public static Object getObjectField(Object target, String fieldName) throws Throwable {
        return findField(target == null ? null : target.getClass(), fieldName).get(target);
    }

    public static int getIntField(Object target, String fieldName) throws Throwable {
        return findField(target.getClass(), fieldName).getInt(target);
    }

    public static Object getStaticObjectField(Class<?> clazz, String fieldName) throws Throwable {
        return findField(clazz, fieldName).get(null);
    }

    public static void setObjectField(Object target, String fieldName, Object value)
            throws Throwable {
        findField(target.getClass(), fieldName).set(target, value);
    }

    public static void setBooleanField(Object target, String fieldName, boolean value)
            throws Throwable {
        findField(target.getClass(), fieldName).setBoolean(target, value);
    }

    public static void setIntField(Object target, String fieldName, int value) throws Throwable {
        findField(target.getClass(), fieldName).setInt(target, value);
    }

    public static Object callMethod(Object target, String methodName, Object... args)
            throws Throwable {
        Method method = findMethod(target.getClass(), methodName, false, args);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    public static Object callStaticMethod(Class<?> clazz, String methodName, Object... args)
            throws Throwable {
        Method method = findMethod(clazz, methodName, true, args);
        method.setAccessible(true);
        return method.invoke(null, args);
    }

    public static <T> T newInstance(Class<T> clazz, Object... args) throws Throwable {
        for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
            if (matches(constructor.getParameterTypes(), args)) {
                constructor.setAccessible(true);
                return clazz.cast(constructor.newInstance(args));
            }
        }
        throw new NoSuchMethodException(
                clazz.getName() + "#<init>(" + args.length + " args) not found");
    }

    /** Remembers one member per key, including that none exists, so hook callbacks scan a class once. */
    public static final class MemberCache<T extends AccessibleObject> {
        private final Map<String, Optional<T>> members = new ConcurrentHashMap<>();

        public T get(String key, Supplier<T> lookup) {
            return members.computeIfAbsent(key, ignored -> {
                T member = lookup.get();
                if (member != null) member.setAccessible(true);
                return Optional.ofNullable(member);
            }).orElse(null);
        }
    }

    private static final MemberCache<Field> FIELDS = new MemberCache<>();

    /** Cached {@link #declaredField}; null when the owner, the name, or the field is missing. */
    public static Field cachedField(Class<?> owner, String name) {
        return owner == null || name == null || name.isEmpty() ? null
                : FIELDS.get(owner.getName() + "#" + name, () -> declaredField(owner, name));
    }

    /** First declared field with this name walking up the hierarchy, or null. */
    private static Field declaredField(Class<?> owner, String name) {
        for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (name.equals(field.getName())) return field;
            }
        }
        return null;
    }

    /** Tests instance fields up the hierarchy, below Object, until one matches. */
    public static boolean anyInstanceField(Class<?> type, Predicate<Field> test) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && test.test(field)) return true;
            }
        }
        return false;
    }

    private static Field findField(Class<?> clazz, String fieldName) throws Throwable {
        Field field = declaredField(clazz, fieldName);
        if (field != null) {
            field.setAccessible(true);
            return field;
        }
        throw new NoSuchFieldException(
                (clazz == null ? "<null>" : clazz.getName()) + "#" + fieldName + " not found");
    }

    private static Method findMethod(Class<?> clazz, String methodName, boolean staticOnly,
                                     Object[] args) throws Throwable {
        Method selected = null;
        // Complete the scan so a later superclass linkage failure still reaches the caller.
        for (Class<?> current = clazz; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (methodName.equals(method.getName())
                        && Modifier.isStatic(method.getModifiers()) == staticOnly
                        && matches(method.getParameterTypes(), args)
                        && selected == null) {
                    selected = method;
                }
            }
        }
        if (selected == null) {
            throw new NoSuchMethodException(
                    clazz.getName() + "#" + methodName + "(" + args.length + " args) not found");
        }
        return selected;
    }

    private static boolean matches(Class<?>[] parameterTypes, Object[] args) {
        if (parameterTypes.length != args.length) {
            return false;
        }
        for (int index = 0; index < parameterTypes.length; index++) {
            if (!assignable(parameterTypes[index], args[index])) {
                return false;
            }
        }
        return true;
    }

    private static boolean assignable(Class<?> parameterType, Object argument) {
        if (argument == null) {
            return !parameterType.isPrimitive();
        }
        Class<?> argumentType = argument.getClass();
        if (parameterType.isPrimitive()) {
            return box(parameterType) == argumentType;
        }
        return parameterType.isAssignableFrom(argumentType);
    }

    private static Class<?> box(Class<?> primitive) {
        if (primitive == boolean.class) return Boolean.class;
        if (primitive == byte.class) return Byte.class;
        if (primitive == char.class) return Character.class;
        if (primitive == short.class) return Short.class;
        if (primitive == int.class) return Integer.class;
        if (primitive == long.class) return Long.class;
        if (primitive == float.class) return Float.class;
        if (primitive == double.class) return Double.class;
        return Void.class;
    }
}
