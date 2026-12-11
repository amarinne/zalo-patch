package com.ez.zalopatch;

import org.junit.Test;

import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TranslationModesTest {
    @Test
    public void targetLanguageResolvesExplicitAndLocaleFallback() {
        assertEquals("en", TranslationModes.codeForChoice(TranslationModes.LANG_EN, Locale.JAPAN));
        assertEquals("vi", TranslationModes.codeForChoice(TranslationModes.LANG_VI, Locale.US));
        assertEquals("zh-CN", TranslationModes.codeForChoice(TranslationModes.LANG_ZH, Locale.US));
        assertEquals("vi", TranslationModes.codeForChoice(TranslationModes.LANG_AUTO, Locale.forLanguageTag("vi-VN")));
        assertEquals("zh-CN", TranslationModes.codeForChoice(TranslationModes.LANG_AUTO, Locale.SIMPLIFIED_CHINESE));
        assertEquals("ar", TranslationModes.codeForChoice(TranslationModes.LANG_AUTO, Locale.forLanguageTag("ar-SA")));
        assertEquals("en", TranslationModes.codeForChoice(TranslationModes.LANG_AUTO, Locale.forLanguageTag("is-IS")));
    }

    @Test
    public void outgoingLanguageFollowsSafeEmptyChatPolicyD4B() {
        assertEquals("zh-CN", TranslationModes.outgoingCodeForChoice(
                TranslationModes.LANG_AUTO, "zh", "vi"));
        assertEquals("ja", TranslationModes.outgoingCodeForChoice(
                TranslationModes.LANG_AUTO, "ja", "en"));
        // D4 = B: empty/unknown chat NEVER silently falls back to "en" or "vi".
        assertEquals("", TranslationModes.outgoingCodeForChoice(
                TranslationModes.LANG_AUTO, "", "en"));
        assertEquals("", TranslationModes.outgoingCodeForChoice(
                TranslationModes.LANG_AUTO, "", "vi"));
        assertEquals("ko", TranslationModes.outgoingCodeForChoice(
                TranslationModes.LANG_KO, "zh", "vi"));

        assertEquals("vi", TranslationModes.suggestedEmptyChatOutgoingCode("en"));
        assertEquals("vi", TranslationModes.suggestedEmptyChatOutgoingCode("zh-CN"));
        assertEquals("en", TranslationModes.suggestedEmptyChatOutgoingCode("vi"));
        assertEquals("Auto (Tiếng Việt)", TranslationModes.autoReplyLabel("Auto (%1$s)", TranslationModes.LANG_EN, java.util.Locale.US));
        assertEquals("Auto (English)", TranslationModes.autoReplyLabel("Auto (%1$s)", TranslationModes.LANG_AUTO, java.util.Locale.forLanguageTag("vi-VN")));

        assertEquals("", TranslationChatState.resolveOutgoingCode("off", TranslationModes.LANG_EN, TranslationChatState.Kind.FOREIGN, "ja"));
        assertEquals("fr", TranslationChatState.resolveOutgoingCode("fr", TranslationModes.LANG_EN, TranslationChatState.Kind.READABLE, ""));
        assertEquals("ko", TranslationChatState.resolveOutgoingCode("", TranslationModes.LANG_KO, TranslationChatState.Kind.UNKNOWN, ""));
        assertEquals("", TranslationChatState.resolveOutgoingCode("", TranslationModes.LANG_KO, TranslationChatState.Kind.READABLE, ""));
        assertEquals("ja", TranslationChatState.resolveOutgoingCode("", TranslationModes.LANG_AUTO, TranslationChatState.Kind.FOREIGN, "ja"));
        assertEquals("", TranslationChatState.resolveOutgoingCode("", TranslationModes.LANG_AUTO, TranslationChatState.Kind.UNKNOWN, "ja"));
        assertEquals("", TranslationChatState.resolveOutgoingCode("", TranslationModes.LANG_AUTO, TranslationChatState.Kind.MIXED, "ja"));
    }

    @Test
    public void scriptDetectionAndSkipHeuristicsWork() {
        assertEquals("zh-CN", TranslationModes.guessScriptLanguage("你好世界"));
        assertEquals("ja", TranslationModes.guessScriptLanguage("こんにちは世界"));
        assertEquals("ko", TranslationModes.guessScriptLanguage("안녕하세요"));
        assertEquals("vi", TranslationModes.guessScriptLanguage("Xin chào bạn nhé"));
        assertEquals("th", TranslationModes.guessScriptLanguage("สวัสดีครับ"));
        assertEquals("ru", TranslationModes.guessScriptLanguage("Привет мир"));
        assertEquals("", TranslationModes.guessScriptLanguage("Hello world"));

        assertTrue(TranslationModes.shouldSkipText(""));
        assertTrue(TranslationModes.shouldSkipText("a"));
        assertTrue(TranslationModes.shouldSkipText("123456"));
        assertTrue(TranslationModes.shouldSkipText("https://example.com/abc"));
        assertFalse(TranslationModes.shouldSkipText("Hi"));
        assertFalse(TranslationModes.shouldSkipText("好"));
    }

    @Test
    public void foreignDetectionMatchesExpectedPairs() {
        assertTrue(TranslationModes.clearlyMatchesTarget("Xin chào mọi người", "vi"));
        assertFalse(TranslationModes.clearlyMatchesTarget("Xin chào mọi người", "en"));
        assertTrue(TranslationModes.likelyForeign("Please send the file", "vi"));
        assertFalse(TranslationModes.likelyForeign("Please send the file", "vi", java.util.Set.of("en")));
        assertFalse(TranslationModes.likelyForeign("café", "vi"));
        assertFalse(TranslationModes.likelyForeign("Bonjour mon ami", "vi"));
        assertTrue(TranslationModes.likelyForeign("Bonjour mon ami", "zh-CN"));
        assertFalse(TranslationModes.likelyForeign("Bonjour ami", "zh-CN"));
        assertTrue(TranslationModes.likelyForeign("你好吗", "en"));
        assertFalse(TranslationModes.likelyForeign("你好吗", "zh-CN"));
    }

    @Test
    public void attributionLabelNamesGoogleTranslateOrModelAcrossLocales() {
        assertEquals("Translated by test-model",
                TranslationModes.attributionLabel("ai", TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK,
                        "test-model", Locale.US));
        assertEquals("Translated by Google Translate",
                TranslationModes.attributionLabel("google", TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK,
                        "test-model", Locale.US));
        assertEquals("Translated by Google Translate",
                TranslationModes.attributionLabel("", TranslationModes.ENGINE_GOOGLE_FREE, "", Locale.US));
        assertEquals("Translated by Custom AI",
                TranslationModes.attributionLabel("ai", TranslationModes.ENGINE_CUSTOM_AI, "", Locale.US));
        assertEquals("D\u1ecbch b\u1edfi gpt-4o-mini",
                TranslationModes.attributionLabel("ai", TranslationModes.ENGINE_CUSTOM_AI,
                        "gpt-4o-mini", Locale.forLanguageTag("vi-VN")));
        assertEquals("D\u1ecbch b\u1edfi Google D\u1ecbch",
                TranslationModes.attributionLabel("google", TranslationModes.ENGINE_GOOGLE_FREE,
                        "", Locale.forLanguageTag("vi-VN")));
        assertEquals("\u7531 deepseek-chat \u7ffb\u8bd1",
                TranslationModes.attributionLabel("ai", TranslationModes.ENGINE_CUSTOM_AI,
                        "deepseek-chat", Locale.SIMPLIFIED_CHINESE));
        assertEquals("\u7531 Google \u7ffb\u8bd1 \u7ffb\u8bd1",
                TranslationModes.attributionLabel("google", TranslationModes.ENGINE_GOOGLE_FREE,
                        "", Locale.SIMPLIFIED_CHINESE));
    }

    @Test
    public void comprehensiveLanguageCatalogMatchesChoicesAndScripts() {
        assertEquals(50, TranslationModes.LANGUAGES.size());
        assertEquals(51, TranslationModes.CHOICE_VALUES.length);
        assertEquals("zh-TW", TranslationModes.codeForChoice(12, Locale.US));
        assertEquals("ar", TranslationModes.codeForChoice(18, Locale.US));
        assertEquals("km", TranslationModes.codeForChoice(22, Locale.US));
        assertEquals("sw", TranslationModes.codeForChoice(50, Locale.US));
        assertEquals("zh-TW", TranslationModes.localeToCode(Locale.TRADITIONAL_CHINESE));
        assertFalse(TranslationModes.sameLanguage("zh-CN", "zh-TW"));
        assertTrue(TranslationModes.sameLanguage("zh-Hans", "zh-CN"));
        assertEquals("ar", TranslationModes.guessScriptLanguage("مرحبا بالعالم"));
        assertEquals("hi", TranslationModes.guessScriptLanguage("नमस्ते दुनिया"));
        assertEquals("km", TranslationModes.guessScriptLanguage("សួស្តីពិភពលោក"));
        assertEquals("el", TranslationModes.guessScriptLanguage("Γεια σου κόσμε"));
        for (int i = 0; i <= 50; i++) {
            assertEquals(i, Tweaks.coerceInt(Tweaks.KEY_TRANSLATE_TARGET_LANG, i));
            assertEquals(i, Tweaks.coerceInt(Tweaks.KEY_TRANSLATE_OUTGOING_LANG, i));
        }
        assertEquals(TranslationModes.TRIGGER_LONG_PRESS_ONLY,
                Tweaks.coerceInt(Tweaks.KEY_TRANSLATE_TRIGGER_MODE, TranslationModes.TRIGGER_LONG_PRESS_ONLY));
        // Retired trigger value 2 migrates cleanly to 0 (Offer in foreign chats).
        assertEquals(TranslationModes.TRIGGER_PER_CHAT_BAR,
                Tweaks.coerceInt(Tweaks.KEY_TRANSLATE_TRIGGER_MODE, 2));
        // D1: Fresh default for outgoing mode is OUTGOING_BUTTON (2), preserving stored 0.
        assertEquals(TranslationModes.OUTGOING_BUTTON, Tweaks.defaultInt(Tweaks.KEY_TRANSLATE_OUTGOING_MODE));
        assertEquals(TranslationModes.OUTGOING_OFF, Tweaks.coerceInt(Tweaks.KEY_TRANSLATE_OUTGOING_MODE, 0));
        assertEquals("en,ja", TranslationModes.normalizeReadLangs("ja-JP, en_US, invalid, en"));
    }
}
