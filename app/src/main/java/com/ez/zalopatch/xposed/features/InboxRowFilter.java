package com.ez.zalopatch.xposed.features;

import java.text.Normalizer;
import java.util.Locale;

/** Pure-JVM inbox row filtering rules for Business Box, zStyle OA, and OA decluttering. */
final class InboxRowFilter {
    static final String BIZ_BOX_SENTINEL = "-20251126";

    private InboxRowFilter() {
    }

    static boolean isBizBoxSentinel(String uid) {
        return BIZ_BOX_SENTINEL.equals(uid);
    }

    /**
     * Matches the promotional {@code zStyle} Official Account display name in Vietnamese or
     * English (for example {@code "zStyle – Phong cách Zalo"} or {@code "zStyle"}).
     * Callers must gate this with OA row classification so regular chats are never hidden.
     */
    static boolean isZStyleOaName(String displayName) {
        String normalized = normalize(displayName);
        if (normalized.isEmpty()) {
            return false;
        }
        if ("zstyle".equals(normalized) || "z style".equals(normalized)) {
            return true;
        }
        if (normalized.startsWith("zstyle ") || normalized.startsWith("zstyle-")
                || normalized.startsWith("zstyle\u2013") || normalized.startsWith("zstyle\u2014")
                || normalized.startsWith("z style ") || normalized.startsWith("z style-")) {
            return true;
        }
        return normalized.contains("phong cach zalo")
                || (normalized.contains("zstyle") && normalized.contains("zalo"));
    }

    /**
     * Main-list OA hiding applies only in the unfocused "All" inbox view so tapping the
     * OA category chip still lists Official Account conversations normally.
     */
    static boolean shouldHideOaInCategory(boolean hideOaChats, String selectedCategory,
                                          String focusedCategory) {
        return hideOaChats && focusedCategory != null && focusedCategory.equals(selectedCategory);
    }

    /**
     * Hides the promotional zStyle OA conversation from the main Messages list while
     * leaving explicit OA-chip browsing intact.
     */
    static boolean shouldHideZStyleOaInCategory(boolean hideZStyleOa, String selectedCategory,
                                                String focusedCategory, boolean isOa,
                                                String displayName) {
        return hideZStyleOa && isOa
                && focusedCategory != null && focusedCategory.equals(selectedCategory)
                && isZStyleOaName(displayName);
    }

    static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim().toLowerCase(Locale.US);
        if (trimmed.isEmpty()) {
            return "";
        }
        String decomposed = Normalizer.normalize(trimmed, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('\u0111', 'd')
                .replaceAll("\\s+", " ");
    }
}
