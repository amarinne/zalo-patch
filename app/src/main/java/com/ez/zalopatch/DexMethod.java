package com.ez.zalopatch;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** One method seen by a DexKit query. Queries without invoke or field detail leave those lists empty. */
@NullMarked
public record DexMethod(String owner, String name, String returnType, List<String> paramTypes,
                        boolean isStatic, List<DexMethod> invoked, List<String> usedFields) {
    public DexMethod {
        paramTypes = List.copyOf(paramTypes);
        invoked = List.copyOf(invoked);
        usedFields = List.copyOf(usedFields);
    }

    public DexMethod(String owner, String name, String returnType, List<String> paramTypes, boolean isStatic) {
        this(owner, name, returnType, paramTypes, isStatic, List.of(), List.of());
    }

    public DexMethod withInvoked(List<DexMethod> callees) {
        return new DexMethod(owner, name, returnType, paramTypes, isStatic, callees, usedFields);
    }

    public DexMethod withUsedFields(List<String> fields) {
        return new DexMethod(owner, name, returnType, paramTypes, isStatic, invoked, fields);
    }

    public int paramCount() {
        return paramTypes.size();
    }

    public String identity() {
        return owner + "#" + name;
    }

    public boolean named() {
        return !owner.isEmpty() && !name.isEmpty();
    }

    public boolean hasShape(boolean expectStatic, String expectedReturn, String... expectedParams) {
        return isStatic == expectStatic && expectedReturn.equals(returnType)
                && paramTypes.equals(List.of(expectedParams));
    }

    public static boolean isPrimitive(String typeName) {
        return switch (typeName) {
            case "boolean", "byte", "char", "short", "int", "long", "float", "double", "void" -> true;
            default -> false;
        };
    }

    /** Dotted form of a JVM type descriptor; readable names pass through. */
    public static String normalizeType(@Nullable String type) {
        if (type == null || type.isEmpty()) return "";
        if (type.charAt(0) == 'L' && type.endsWith(";")) {
            return type.substring(1, type.length() - 1).replace('/', '.');
        }
        return switch (type) {
            case "V" -> "void";
            case "Z" -> "boolean";
            case "B" -> "byte";
            case "C" -> "char";
            case "S" -> "short";
            case "I" -> "int";
            case "J" -> "long";
            case "F" -> "float";
            case "D" -> "double";
            default -> type;
        };
    }
}
