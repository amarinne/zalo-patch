package com.ez.zalopatch;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public final class TranslationLanguageDetectorTest {
    @Test
    public void masksNeutralTokensAndDetectsNoProseOnlyWhenEmpty() {
        for (String neutral : new String[]{
                "", "   ", "a", "123456", "https://example.com/a?b=1", "www.zalo.me/chat",
                "user.name+1@example.co.vn", "@minh_99", "100k", "500đ", "50.000₫", "$12.50",
                "+84 912 345 678", "550e8400-e29b-41d4-a716-446655440000", "AB-123",
                "😂😂👍", "!!!...", "ok", "OKAY", "hahaha", "kkkk", "6666"}) {
            assertEquals("Expected NO_PROSE for: " + neutral,
                    TranslationLanguageDetector.VerdictKind.NO_PROSE,
                    TranslationLanguageDetector.detect(neutral).kind());
        }
        TranslationLanguageDetector.Verdict withHandleAndPrice =
                TranslationLanguageDetector.detect("@minh giao hang 100k");
        assertTrue(withHandleAndPrice.isKnown());
        assertEquals("vi", withHandleAndPrice.code());
    }

    @Test
    public void conservativeScriptDetectionAndZeroFalseActivations() {
        assertEquals("ja", TranslationLanguageDetector.detect("こんにちは世界").code());
        assertEquals("ko", TranslationLanguageDetector.detect("안녕하세요").code());
        assertEquals("zh-CN", TranslationLanguageDetector.detect("你好吗").code());
        assertEquals("zh-TW", TranslationLanguageDetector.detect("請問這個多少錢").code());
        assertEquals("ru", TranslationLanguageDetector.detect("Привет мир").code());
        assertEquals("uk", TranslationLanguageDetector.detect("Привіт друже").code());

        // Standalone ambiguous words, bare Han, bare Cyrillic, and shared Latin diacritics MUST be UNKNOWN.
        for (String ambiguous : new String[]{"ko", "dc", "nha", "ban", "an", "em", "café", "東京", "漢字", "тест", "мир"}) {
            TranslationLanguageDetector.Verdict v = TranslationLanguageDetector.detect(ambiguous);
            assertEquals("Expected UNKNOWN for: " + ambiguous,
                    TranslationLanguageDetector.VerdictKind.UNKNOWN, v.kind());
        }
    }

    @Test
    public void scoresNoDiacriticViAndEnAndDetectsMixedClauses() {
        assertEquals("vi", TranslationLanguageDetector.detect("xin chao ban").code());
        assertEquals("vi", TranslationLanguageDetector.detect("duoc khong nha").code());
        assertEquals("vi", TranslationLanguageDetector.detect("minh chua biet").code());
        assertEquals("en", TranslationLanguageDetector.detect("please send it").code());
        assertEquals("en", TranslationLanguageDetector.detect("check your schedule today").code());

        TranslationLanguageDetector.Verdict mixed =
                TranslationLanguageDetector.detect("giao hang nha / thank you");
        assertTrue(mixed.isMixed());
        assertEquals(List.of("vi", "en"), mixed.codes());
    }

    @Test
    public void capsCodePointsWithoutMutatingOriginalInput() {
        String longText = "please send ".repeat(300);
        TranslationLanguageDetector.Verdict v = TranslationLanguageDetector.detect(longText);
        assertTrue(v.isKnown());
        assertEquals("en", v.code());
        assertTrue(longText.length() > TranslationLanguageDetector.MAX_CODE_POINTS);
    }

    @Test
    public void resolvesProviderEvidenceConservatively() {
        assertEquals("", TranslationLanguageDetector.validateProviderCode("auto"));
        assertEquals("", TranslationLanguageDetector.validateProviderCode("und"));
        assertEquals("", TranslationLanguageDetector.validateProviderCode("not a code!"));
        assertEquals("zh-CN", TranslationLanguageDetector.validateProviderCode("zh_Hans"));

        TranslationLanguageDetector.Verdict mixed = TranslationLanguageDetector.detect("giao hang nha / thank you");
        assertTrue(TranslationLanguageDetector.resolveProviderEvidence(mixed, "en").isMixed());

        TranslationLanguageDetector.Verdict strongVi = TranslationLanguageDetector.detect("giao hang duoc khong");
        assertEquals("vi", TranslationLanguageDetector.resolveProviderEvidence(strongVi, "vi").code());
        assertTrue(TranslationLanguageDetector.resolveProviderEvidence(strongVi, "en").isUnknown());

        TranslationLanguageDetector.Verdict unknown = TranslationLanguageDetector.detect("東京");
        assertEquals("ja", TranslationLanguageDetector.resolveProviderEvidence(unknown, "ja").code());
        assertTrue(TranslationLanguageDetector.resolveProviderEvidence(unknown, "und").isUnknown());
    }
}
