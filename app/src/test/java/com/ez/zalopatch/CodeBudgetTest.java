package com.ez.zalopatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.Test;

public class CodeBudgetTest {
    static final int MAX_MAIN_LINES = 60_650;
    static final int MAX_MAIN_BRANCHES = 7_110;
    static final int MAX_FILE_LINES = 1_760;

    private static final Pattern BRANCH = Pattern.compile("\\b(?:if|switch|catch)\\s*\\(");
    private static final Pattern TERNARY = Pattern.compile("(?<![<,(\\s])\\s*\\?(?!\\s*(?:extends\\b|super\\b|>|,))");

    record Budget(int lines, int branches, int largestFile, String largestPath) {}

    @Test
    public void mainSourcesStayWithinBudget() throws IOException {
        Budget budget = measure(Paths.get("src/main/java"));
        List<String> failures = new ArrayList<>();
        if (budget.lines() > MAX_MAIN_LINES) {
            failures.add("main lines " + budget.lines() + " > " + MAX_MAIN_LINES);
        }
        if (budget.branches() > MAX_MAIN_BRANCHES) {
            failures.add("main branches " + budget.branches() + " > " + MAX_MAIN_BRANCHES);
        }
        if (budget.largestFile() > MAX_FILE_LINES) {
            failures.add(budget.largestPath() + " has " + budget.largestFile() + " lines > " + MAX_FILE_LINES);
        }
        assertTrue(String.join("\n", failures), failures.isEmpty());
    }

    @Test
    public void counterRejectsCommentsStringsAndGenericWildcards() {
        assertEquals(0, branches("// if (x) {}\n/* switch (y) */ String s = \"catch (e)\"; List<? extends A> a;"));
        assertEquals(4, branches("if (a) {} switch (b) {} try {} catch (E e) {} int x = a ? 1 : 2;"));
    }

    @Test
    public void mainSourcesAvoidAndroidUnsupportedPatternFlags() throws IOException {
        assertTrue(usesUnsupportedPatternFlag("Pattern.compile(\"x\", Pattern.UNICODE_CHARACTER_CLASS)"));
        assertTrue(usesUnsupportedPatternFlag("Pattern.compile(\"x\", Pattern.CANON_EQ)"));
        assertEquals(false, usesUnsupportedPatternFlag("Pattern.compile(\"\\\\p{L}+\", Pattern.CASE_INSENSITIVE)"));
        List<String> hits = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Paths.get("src/main/java"))) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java")).sorted()::iterator) {
                if (usesUnsupportedPatternFlag(stripCommentsAndStrings(Files.readString(file, StandardCharsets.UTF_8)))) {
                    hits.add(file.toString());
                }
            }
        }
        assertTrue("Android ART throws IllegalArgumentException on UNICODE_CHARACTER_CLASS / CANON_EQ: " + hits, hits.isEmpty());
    }

    private static boolean usesUnsupportedPatternFlag(String code) {
        return code.contains("UNICODE_CHARACTER_CLASS") || code.contains("CANON_EQ");
    }

    static Budget measure(Path root) throws IOException {
        int lines = 0;
        int branches = 0;
        int largest = 0;
        String largestPath = "";
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java")).sorted()::iterator) {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                int fileLines = (int) text.lines().count();
                lines += fileLines;
                branches += branches(text);
                if (fileLines > largest) {
                    largest = fileLines;
                    largestPath = root.relativize(file).toString();
                }
            }
        }
        return new Budget(lines, branches, largest, largestPath);
    }

    static int branches(String source) {
        String code = stripCommentsAndStrings(source);
        return count(BRANCH.matcher(code)) + count(TERNARY.matcher(code));
    }

    private static int count(Matcher matcher) {
        int n = 0;
        while (matcher.find()) {
            n++;
        }
        return n;
    }

    private static String stripCommentsAndStrings(String src) {
        StringBuilder out = new StringBuilder(src.length());
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (src.startsWith("//", i)) {
                while (i < n && src.charAt(i) != '\n') {
                    i++;
                }
            } else if (src.startsWith("/*", i)) {
                int end = src.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
            } else if (src.startsWith("\"\"\"", i)) {
                int end = src.indexOf("\"\"\"", i + 3);
                i = end < 0 ? n : end + 3;
                out.append(" \"\" ");
            } else if (c == '"' || c == '\'') {
                i++;
                while (i < n && src.charAt(i) != c) {
                    i += src.charAt(i) == '\\' ? 2 : 1;
                }
                i++;
                out.append(" \"\" ");
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}
