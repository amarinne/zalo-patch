package com.ez.zalopatch;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Case- and accent-insensitive multi-word matcher (including Vietnamese diacritics and đ/Đ). */
public final class SearchMatcher {
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");

    private SearchMatcher() {}

    public static boolean matches(String query, CharSequence... candidates) {
        String normalized = fold(query).trim();
        return normalized.isEmpty() || Arrays.stream(normalized.split("\\s+")).allMatch(term ->
                Arrays.stream(candidates).anyMatch(c -> c != null && fold(c.toString()).contains(term)));
    }

    static String fold(String value) {
        String raw = Objects.requireNonNullElse(value, "");
        return COMBINING_MARKS.matcher(Normalizer.normalize(raw, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT).replace('đ', 'd');
    }
}
