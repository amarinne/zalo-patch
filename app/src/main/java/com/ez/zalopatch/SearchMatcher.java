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

    /**
     * Ranked fuzzy matcher for language pickers: returns 0 (exact), 1 (prefix), 2 (substring),
     * 3 (subsequence), 4 (typo within edit distance), or -1 (no match). Every whitespace token
     * in {@code query} must match at least one candidate.
     */
    public static int fuzzyScore(String query, CharSequence... candidates) {
        String normalized = fold(query).trim();
        if (normalized.isEmpty()) return 0;
        String[] terms = normalized.split("\\s+");
        int worst = 0;
        for (String term : terms) {
            int best = Integer.MAX_VALUE;
            for (CharSequence c : candidates) {
                if (c == null) continue;
                int score = termScore(term, fold(c.toString()));
                if (score >= 0 && score < best) best = score;
            }
            if (best == Integer.MAX_VALUE) return -1;
            if (best > worst) worst = best;
        }
        return worst;
    }

    private static int termScore(String term, String target) {
        if (target.isEmpty()) return -1;
        if (target.equals(term)) return 0;
        if (target.startsWith(term)) return 1;
        for (String word : target.split("[\\s()\\-/,]+")) {
            if (word.equals(term)) return 0;
            if (word.startsWith(term)) return 1;
        }
        if (target.contains(term)) return 2;
        if (isSubsequence(term, target)) return 3;
        int maxDist = term.length() >= 6 ? 2 : term.length() >= 3 ? 1 : 0;
        if (maxDist > 0) {
            for (String word : target.split("[\\s()\\-/,]+")) {
                if (word.length() < 2) continue;
                int cmpLen = Math.min(word.length(), term.length() + maxDist);
                if (editDistance(term, word.substring(0, cmpLen), maxDist) <= maxDist
                        || editDistance(term, word, maxDist) <= maxDist) {
                    return 4;
                }
            }
        }
        return -1;
    }

    private static boolean isSubsequence(String needle, String haystack) {
        int i = 0;
        for (int j = 0; j < haystack.length() && i < needle.length(); j++) {
            if (haystack.charAt(j) == needle.charAt(i)) i++;
        }
        return i == needle.length();
    }

    private static int editDistance(String a, String b, int limit) {
        int n = a.length(), m = b.length();
        if (Math.abs(n - m) > limit) return limit + 1;
        int[] prev = new int[m + 1];
        int[] curr = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            curr[0] = i;
            int rowMin = curr[0];
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
                if (curr[j] < rowMin) rowMin = curr[j];
            }
            if (rowMin > limit) return limit + 1;
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[m];
    }

    static String fold(String value) {
        String raw = Objects.requireNonNullElse(value, "");
        return COMBINING_MARKS.matcher(Normalizer.normalize(raw, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT).replace('đ', 'd');
    }
}
