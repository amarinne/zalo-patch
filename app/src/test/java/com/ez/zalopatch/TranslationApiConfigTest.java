package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class TranslationApiConfigTest {
    @Test
    public void encodeDecodeRoundTripAndEndpointNormalization() {
        TranslationApiConfig original = new TranslationApiConfig(
                "https://api.example.com/v1/", "sk-secret-value-123", "gpt-4o-mini",
                "Translate concisely.");
        assertEquals("https://api.example.com/v1/chat/completions", original.endpoint);
        assertEquals("https://api.example.com/v1/models", original.modelsEndpoint());
        assertTrue(original.isConfigured());

        String encoded = TranslationApiConfig.encode(original);
        TranslationApiConfig decoded = TranslationApiConfig.decode(encoded);
        assertEquals(original, decoded);
        assertFalse(decoded.toString().contains("sk-secret-value-123"));
    }

    @Test
    public void normalizesBaseUrlsWithoutV1SuffixAndAllowsLoopbackHttp() {
        assertEquals("https://api.deepseek.com/chat/completions",
                TranslationApiConfig.normalizeEndpoint("https://api.deepseek.com"));
        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
                TranslationApiConfig.normalizeEndpoint("https://generativelanguage.googleapis.com/v1beta/openai/"));
        assertEquals("https://api.example.com/v1/chat/completions",
                TranslationApiConfig.normalizeEndpoint("https://api.example.com/v1"));
        assertEquals("http://127.0.0.1:11434/v1/chat/completions",
                TranslationApiConfig.normalizeEndpoint("http://127.0.0.1:11434/v1"));
        assertTrue(new TranslationApiConfig("http://localhost:8080/v1", "sk-local-1234", "qwen", "").isConfigured());
    }

    @Test
    public void rejectsInsecureMalformedCredentialedOrOversizedConfig() {
        assertFalse(TranslationApiConfig.empty().isConfigured());
        assertFalse(TranslationApiConfig.decode("not-json").isConfigured());
        assertFalse(new TranslationApiConfig("ftp://bad.example/v1", "k", "m", "").isConfigured());
        assertEquals("insecure", TranslationApiConfig.validateEndpoint("http://remote.example/v1"));
        assertFalse(new TranslationApiConfig("http://remote.example/v1", "k", "m", "").isConfigured());
        assertEquals("has_credentials", TranslationApiConfig.validateEndpoint("https://user:pass@api.example.com/v1"));
        assertEquals("has_query_or_fragment", TranslationApiConfig.validateEndpoint("https://api.example.com/v1?key=abc"));
        assertEquals("has_query_or_fragment", TranslationApiConfig.validateEndpoint("https://api.example.com/v1#frag"));
        assertFalse(new TranslationApiConfig("https://api.example.com/v1", "x".repeat(513), "m", "").isConfigured());
    }

    @Test
    public void maskingPreservingRedactionAndCacheFingerprint() {
        TranslationApiConfig a = new TranslationApiConfig(
                "https://api.example.com/v1", "sk-secret-abcd1234", "gpt-4o-mini", "");
        assertEquals("\u2022\u2022\u2022\u20221234", a.maskedApiKey());
        assertEquals("\u2022\u2022\u2022\u2022",
                new TranslationApiConfig("https://api.example.com/v1", "short", "m", "").maskedApiKey());

        TranslationApiConfig kept = a.withEdited(a.endpoint, "", "other-model", "prompt", false);
        assertEquals("sk-secret-abcd1234", kept.apiKey);
        assertEquals("other-model", kept.model);
        assertNotEquals(a.cacheFingerprint(), kept.cacheFingerprint());

        TranslationApiConfig rotatedKey = new TranslationApiConfig(
                a.endpoint, "sk-rotated-9999", a.model, a.customPrompt);
        assertEquals(a.cacheFingerprint(), rotatedKey.cacheFingerprint());

        TranslationApiConfig otherEndpoint = new TranslationApiConfig(
                "https://api.openai.com/v1", a.apiKey, a.model, a.customPrompt);
        assertNotEquals(a.cacheFingerprint(), otherEndpoint.cacheFingerprint());

        String redacted = TranslationApiConfig.redactedJson(TranslationApiConfig.encode(a));
        assertFalse(redacted.contains("sk-secret-abcd1234"));
        assertTrue(redacted.contains("sha256:"));
        assertEquals(redacted, TranslationApiConfig.redactedJson(redacted));
    }

    @Test
    public void officialOpenAiHostMatchesExactHostnameOnly() {
        assertTrue(new TranslationApiConfig("https://api.openai.com/v1", "k", "m", "").isOfficialOpenAiHost());
        assertTrue(new TranslationApiConfig("https://API.OPENAI.COM/v1", "k", "m", "").isOfficialOpenAiHost());
        assertFalse(new TranslationApiConfig("https://api.openai.com.proxy.example/v1", "k", "m", "").isOfficialOpenAiHost());
        assertFalse(new TranslationApiConfig("https://proxy.example/api.openai.com/v1", "k", "m", "").isOfficialOpenAiHost());
    }
}
