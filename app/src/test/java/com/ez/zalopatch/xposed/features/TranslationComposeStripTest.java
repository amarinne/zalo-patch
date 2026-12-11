package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.TranslationChatState.Kind;
import com.ez.zalopatch.TranslationModes;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public final class TranslationComposeStripTest {
    private static final int BUTTON = TranslationModes.OUTGOING_BUTTON;

    @Test public void hidesForEmptyOffReadableAndAlreadyTargetDrafts() {
        assertFalse(TranslationComposeStrip.shouldShow(BUTTON, "", Kind.FOREIGN, "   ", "ja"));
        assertFalse(TranslationComposeStrip.shouldShow(TranslationModes.OUTGOING_OFF, "", Kind.FOREIGN, "xin chào bạn", "ja"));
        assertFalse(TranslationComposeStrip.shouldShow(BUTTON, "off", Kind.FOREIGN, "xin chào bạn", "ja"));
        assertFalse(TranslationComposeStrip.shouldShow(BUTTON, "", Kind.READABLE, "xin chào bạn", ""));
        assertFalse(TranslationComposeStrip.shouldShow(BUTTON, "", Kind.FOREIGN, "こんにちは、元気ですか", "ja"));
    }

    @Test public void showsInForeignChatsAndWhileTypingInUnknownOrMixedChats() {
        assertTrue(TranslationComposeStrip.shouldShow(BUTTON, "", Kind.FOREIGN, "xin chào bạn", "ja"));
        assertTrue(TranslationComposeStrip.shouldShow(TranslationModes.OUTGOING_NATIVE_PREVIEW, "", Kind.UNKNOWN, "xin chào bạn", ""));
        assertTrue(TranslationComposeStrip.shouldShow(BUTTON, "", Kind.MIXED, "xin chào bạn", ""));
        assertTrue(TranslationComposeStrip.shouldShow(BUTTON, "en", Kind.READABLE, "xin chào bạn", "en"));
    }

    @Test public void livePreviewNeedsTwoWordsOrSixCharacters() {
        assertFalse(TranslationComposeStrip.previewEligible("hi"));
        assertFalse(TranslationComposeStrip.previewEligible("  chào "));
        assertTrue(TranslationComposeStrip.previewEligible("hi you"));
        assertTrue(TranslationComposeStrip.previewEligible("comment"));
    }

    @Test public void replyPickerListsOffThenSuggestionThenEveryLanguage() {
        List<String> forEnglishReader = TranslationComposeStrip.replyChoices("en");
        assertEquals(List.of("off", "vi"), forEnglishReader.subList(0, 2));
        assertEquals(TranslationModes.LANGUAGES.size() + 1, forEnglishReader.size());
        assertEquals("en", TranslationComposeStrip.replyChoices("vi").get(1));
    }
}
