package com.ez.zalopatch;

import org.junit.Test;

import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public final class TranslationCacheStoreTest {
    @Test
    public void cacheKeyIncludesRouteFingerprintSourceTargetContextAndExcludesApiKey() {
        TranslationApiConfig a = new TranslationApiConfig("https://api.example.com/v1", "sk-key-1", "gpt-4o-mini", "casual");
        TranslationApiConfig b = new TranslationApiConfig("https://api.example.com/v1", "sk-key-2", "gpt-4o-mini", "casual");
        TranslationApiConfig c = new TranslationApiConfig("https://api.example.com/v1", "sk-key-1", "gpt-4o-mini", "formal");
        assertEquals(a.cacheFingerprint(), b.cacheFingerprint());
        assertNotEquals(a.cacheFingerprint(), c.cacheFingerprint());

        String ctx1 = TranslationCacheStore.contextDigest(List.of("hi"));
        String ctx2 = TranslationCacheStore.contextDigest(List.of("bye"));

        String kAi1 = TranslationCacheStore.cacheKey("ai", a.cacheFingerprint(), "auto", "vi", "Hello", ctx1);
        String kAi2 = TranslationCacheStore.cacheKey("ai", b.cacheFingerprint(), "auto", "vi", "Hello", ctx1);
        String kAiCtx = TranslationCacheStore.cacheKey("ai", a.cacheFingerprint(), "auto", "vi", "Hello", ctx2);
        String kGoogle = TranslationCacheStore.cacheKey("google", a.cacheFingerprint(), "auto", "vi", "Hello", ctx1);
        String kSrc = TranslationCacheStore.cacheKey("ai", a.cacheFingerprint(), "en", "vi", "Hello", ctx1);

        assertEquals(kAi1, kAi2);
        assertNotEquals(kAi1, kAiCtx);
        assertNotEquals(kAi1, kGoogle);
        assertNotEquals(kAi1, kSrc);
    }

    @Test
    public void memoryPeekAndPerChatPrefsAndOneTimeLegacyExcludedImportWork() {
        FrameworkConfigPublicationTest.Preferences prefs = new FrameworkConfigPublicationTest.Preferences();
        TranslationCacheStore store = new TranslationCacheStore(prefs.prefs);

        String key = TranslationCacheStore.cacheKey("google", "", "auto", "vi", "Hello", "");
        assertNull(store.peekMemory(key));
        store.put(key, "Xin chao", "en", "google");
        TranslationCacheStore.Cached hit = store.peekMemory(key);
        assertNotNull(hit);
        assertEquals("Xin chao", hit.translated);
        assertEquals("google", hit.route);

        store.setChatOutgoingOverride("t1", "ja");
        assertEquals("ja", store.chatOutgoingOverride("t1"));
        store.setChatOutgoingOverride("t1", "off");
        assertEquals("off", store.chatOutgoingOverride("t1"));
        store.setChatDisplayOverride("t1", TranslationModes.DISPLAY_BILINGUAL);
        assertEquals(TranslationModes.DISPLAY_BILINGUAL, store.chatDisplayOverride("t1"));
        store.setBarHidden("t1", true);
        assertTrue(store.isBarHidden("t1"));

        store.setLanguageExcluded("ja-JP", true);
        assertEquals(Set.of("ja"), store.excludedLanguages());
        assertEquals(Set.of("en", "ja"), store.effectiveReadLanguages(Set.of("en")));
        assertEquals(Set.of("ja"), store.consumeLegacyExcludedOnce());
        assertTrue(store.excludedLanguages().isEmpty());
        assertTrue(store.consumeLegacyExcludedOnce().isEmpty());
        store.setLanguageExcluded("ko", true);
        store.setLanguageExcluded("ko-KR", false);
        assertTrue(store.excludedLanguages().isEmpty());
    }
}
