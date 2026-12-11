package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.*;

public final class TranslationApiDialogTest {
    @Test public void providerIsInferredFromEndpointHost() {
        assertEquals(0, TranslationApiDialog.inferProvider("https://api.openai.com/v1/chat/completions"));
        assertEquals(1, TranslationApiDialog.inferProvider("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"));
        assertEquals(2, TranslationApiDialog.inferProvider("https://openrouter.ai/api/v1/chat/completions"));
        assertEquals(3, TranslationApiDialog.inferProvider("https://api.deepseek.com/v1/chat/completions"));
        assertEquals(4, TranslationApiDialog.inferProvider("https://API.groq.com/openai/v1/chat/completions"));
        assertEquals(5, TranslationApiDialog.inferProvider("http://localhost:11434/v1/chat/completions"));
        assertEquals(TranslationApiDialog.PROVIDER_CUSTOM, TranslationApiDialog.inferProvider("https://llm.example.com/v1"));
        assertEquals(TranslationApiDialog.PROVIDER_CUSTOM, TranslationApiDialog.inferProvider("not a url"));
    }

    @Test public void presetEndpointsPassValidation() {
        for (String endpoint : TranslationApiDialog.PROVIDER_ENDPOINTS) assertEquals(endpoint, "", TranslationApiConfig.validateEndpoint(endpoint));
    }

    @Test public void failureKindsMapToShortLabels() {
        assertEquals(R.string.zp_tr_err_auth, TranslationApiDialog.failureLabel(TranslationEngine.FailureKind.AUTH));
        assertEquals(R.string.zp_tr_err_setup, TranslationApiDialog.failureLabel(TranslationEngine.FailureKind.NOT_CONFIGURED));
        assertEquals(R.string.zp_tr_err_failed, TranslationApiDialog.failureLabel(TranslationEngine.FailureKind.PROTOCOL));
        assertEquals(R.string.zp_tr_err_failed, TranslationApiDialog.failureLabel(TranslationEngine.FailureKind.NONE));
    }
}
