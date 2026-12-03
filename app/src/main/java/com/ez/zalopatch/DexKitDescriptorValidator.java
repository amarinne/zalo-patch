package com.ez.zalopatch;

public final class DexKitDescriptorValidator {
    private static final String CLASS_PATTERN =
            "[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*";
    private static final String MEMBER_PATTERN = "[A-Za-z_$][A-Za-z0-9_$]*";

    private DexKitDescriptorValidator() {
    }

    public static boolean isValidClass(String symbol) {
        return hasValidLength(symbol, 256) && symbol.matches(CLASS_PATTERN);
    }

    public static boolean isValidMember(String symbol) {
        return hasValidLength(symbol, 256) && symbol.matches(MEMBER_PATTERN);
    }

    public static boolean isValidClassList(String symbol) {
        if (!hasValidLength(symbol, 2048)) {
            return false;
        }
        String previous = "";
        String[] classes = symbol.split(",", -1);
        if (classes.length > 8) {
            return false;
        }
        for (String name : classes) {
            if (!isValidClass(name) || name.compareTo(previous) <= 0) {
                return false;
            }
            previous = name;
        }
        return true;
    }

    private static boolean hasValidLength(String symbol, int maxLength) {
        return symbol != null && !symbol.isEmpty() && symbol.length() <= maxLength
                && !symbol.contains(";") && !symbol.contains("=");
    }
}
