package com.ez.zalopatch;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TranslationEngineTest {
    @Before
    public void resetMemo() {
        TranslationEngine.resetWireMemoryForTest();
    }

    @Test
    public void parsesGoogleSingleWithDetectedLanguage() {
        String payload = "[[[\"Hello \",\"Xin ch\u00e0o \",null,null,10],"
                + "[\"world\",\"th\u1ebf gi\u1edbi\",null,null,10]],null,\"vi\"]";
        TranslationEngine.Outcome out = TranslationEngine.parseGoogleSingleResponse(payload);
        assertTrue(out.ok());
        assertEquals("Hello world", out.translatedText);
        assertEquals("vi", out.detectedSourceLang);
    }

    @Test
    public void parsesGoogleClients5Formats() {
        TranslationEngine.Outcome arrayPairs = TranslationEngine.parseGoogleClients5Response(
                "[[\"Hello world\",\"vi\"]]");
        assertTrue(arrayPairs.ok());
        assertEquals("Hello world", arrayPairs.translatedText);
        assertEquals("vi", arrayPairs.detectedSourceLang);

        TranslationEngine.Outcome flatStrings = TranslationEngine.parseGoogleClients5Response(
                "[\"Hello \",\"world\"]");
        assertTrue(flatStrings.ok());
        assertEquals("Hello world", flatStrings.translatedText);
    }

    @Test
    public void parsesOpenAiStringBlocksThinkTagsAndRejectsSafetyFilter() {
        String body = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"  Xin ch\u00e0o  \"}}]}";
        TranslationEngine.Outcome ok = TranslationEngine.parseOpenAiResponse(body, "en");
        assertTrue(ok.ok());
        assertEquals("Xin ch\u00e0o", ok.translatedText);
        assertEquals("en", ok.detectedSourceLang);

        String blockBody = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":["
                + "{\"type\":\"text\",\"text\":\"<think>reason</think>```\\nHello \"},"
                + "{\"type\":\"text\",\"text\":\"friend\\n```\"}]}}]}";
        TranslationEngine.Outcome blocks = TranslationEngine.parseOpenAiResponse(blockBody, "auto");
        assertTrue(blocks.ok());
        assertEquals("Hello friend", blocks.translatedText);

        String filtered = "{\"choices\":[{\"finish_reason\":\"content_filter\",\"message\":{\"content\":\"partial\"}}]}";
        TranslationEngine.Outcome blocked = TranslationEngine.parseOpenAiResponse(filtered, "auto");
        assertFalse(blocked.ok());
        assertEquals(TranslationEngine.FailureKind.PROTOCOL, blocked.failureKind);

        TranslationEngine.Outcome unconfigured = TranslationEngine.translate(
                TranslationModes.ENGINE_CUSTOM_AI, TranslationApiConfig.empty(),
                "Hello", "auto", "vi", java.util.Collections.emptyList());
        assertFalse(unconfigured.ok());
        assertEquals(TranslationEngine.FailureKind.NOT_CONFIGURED, unconfigured.failureKind);
        assertEquals(TranslationEngine.Route.AI, unconfigured.actualRoute);
        assertTrue(unconfigured.error.contains("not configured"));
    }

    @Test
    public void buildsJsonStructuredAdditivePromptAndTracksFallbackCauses() throws Exception {
        TranslationApiConfig cfg = new TranslationApiConfig(
                "https://api.example.com/v1", "sk-test-1234", "gpt-4o-mini", "Use friendly Vietnamese pronouns");
        String payload = TranslationEngine.buildOpenAiPayload(cfg, "Thank you so much", "vi",
                List.of("Hi there", "Order shipped"), TranslationEngine.WireShape.initial(cfg));
        JSONObject req = new JSONObject(payload);
        JSONObject sys = req.getJSONArray("messages").getJSONObject(0);
        JSONObject usr = req.getJSONArray("messages").getJSONObject(1);
        assertTrue(sys.getString("content").contains("Output ONLY the translated text"));
        JSONObject userJson = new JSONObject(usr.getString("content"));
        assertEquals("Use friendly Vietnamese pronouns", userJson.getString("guidance"));
        assertEquals("Thank you so much", userJson.getString("message"));
        assertEquals(2, userJson.getJSONArray("recent_messages").length());
        assertEquals("Order shipped", userJson.getJSONArray("recent_messages").getString(1));

        // AI fails with 401 -> Google primary succeeds -> Outcome carries Google text + AI fallback cause.
        TranslationEngine.Transport fallbackTransport = (method, url, headers, body, timeout, maxBytes, sink) -> {
            if ("POST".equals(method)) {
                return new TranslationEngine.HttpResponse(401, "{\"error\":{\"code\":\"invalid_key\"}}",
                        false, 0L, TranslationEngine.FailureKind.NONE, "");
            }
            return new TranslationEngine.HttpResponse(200, "[[[\"Cảm ơn\",\"Thank you\"]],null,\"en\"]",
                    false, 0L, TranslationEngine.FailureKind.NONE, "");
        };
        TranslationEngine.Outcome degraded = TranslationEngine.translate(
                TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK, cfg, "Thank you very much", "auto", "vi",
                List.of("Hi"), fallbackTransport);
        assertTrue(degraded.ok());
        assertTrue(degraded.degraded());
        assertEquals(TranslationEngine.Route.GOOGLE, degraded.actualRoute);
        assertEquals(TranslationEngine.FailureKind.AUTH, degraded.fallbackKind);
        assertTrue(degraded.fallbackError.contains("401"));

        // Retry-After cap of 30s is removed.
        assertEquals(120_000L, TranslationEngine.parseRetryAfterMs("120"));

        // Custom AI attaches local detector verdict (KNOWN -> "vi", UNKNOWN -> "").
        TranslationEngine.Transport okAi = (m, u, h, b, t, mb, s) -> new TranslationEngine.HttpResponse(
                200, "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"Hello\"}}]}",
                false, 0L, TranslationEngine.FailureKind.NONE, "");
        assertEquals("vi", TranslationEngine.callOpenAi(cfg, "Xin chào mọi người", "auto", "en", List.of(), okAi).detectedSourceLang);
        assertEquals("", TranslationEngine.callOpenAi(cfg, "東京", "auto", "en", List.of(), okAi).detectedSourceLang);
    }

    @Test
    public void streamsSseAndIgnoresReasoningDeltas() {
        TranslationApiConfig cfg = new TranslationApiConfig(
                "https://api.example.com/v1", "sk-test-1234", "gpt-4o-mini", "");
        TranslationEngine.Transport transport = (method, url, headers, body, timeout, maxBytes, sink) -> {
            assertTrue(body.contains("\"stream\":true"));
            assertTrue(body.contains("\"reasoning_effort\":\"low\""));
            sink.onData("{\"choices\":[{\"delta\":{\"reasoning_content\":\"thinking...\"}}]}");
            sink.onData("{\"choices\":[{\"delta\":{\"content\":\"Hello \"}}]}");
            sink.onData("{\"choices\":[{\"delta\":{\"content\":[{\"type\":\"text\",\"text\":\"world\"}]},\"finish_reason\":\"stop\"}]}");
            return new TranslationEngine.HttpResponse(200, "", true, 0L,
                    TranslationEngine.FailureKind.NONE, "");
        };
        TranslationEngine.Outcome out = TranslationEngine.callOpenAi(cfg, "Xin ch\u00e0o", "vi", "en", List.of(), transport);
        assertTrue(out.ok());
        assertEquals("Hello world", out.translatedText);
        assertEquals(TranslationEngine.FailureKind.NONE, out.failureKind);
    }

    @Test
    public void negotiates400ParametersAndRemembersWireShape() throws Exception {
        TranslationApiConfig cfg = new TranslationApiConfig(
                "https://strict.example.com/v1", "sk-test-1234", "o-reasoner", "");
        List<JSONObject> seen = new ArrayList<>();
        TranslationEngine.Transport transport = (method, url, headers, body, timeout, maxBytes, sink) -> {
            JSONObject req;
            try {
                req = new JSONObject(body);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            seen.add(req);
            if (req.has("temperature")) {
                return new TranslationEngine.HttpResponse(400,
                        "{\"error\":{\"message\":\"temperature is not supported; use max_completion_tokens; reasoning_effort unknown\"}}",
                        false, 0L, TranslationEngine.FailureKind.NONE, "");
            }
            if (req.optBoolean("stream", false)) {
                return new TranslationEngine.HttpResponse(400,
                        "{\"error\":{\"message\":\"stream parameter is unsupported\"}}",
                        false, 0L, TranslationEngine.FailureKind.NONE, "");
            }
            if (req.optInt("max_completion_tokens", 0) > 1024) {
                return new TranslationEngine.HttpResponse(400,
                        "{\"error\":{\"message\":\"valid range of max_completion_tokens is [1, 1024]\"}}",
                        false, 0L, TranslationEngine.FailureKind.NONE, "");
            }
            return new TranslationEngine.HttpResponse(200,
                    "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"Hi\"}}]}",
                    false, 0L, TranslationEngine.FailureKind.NONE, "");
        };

        TranslationEngine.Outcome first = TranslationEngine.callOpenAi(cfg, "Xin ch\u00e0o", "vi", "en", List.of(), transport);
        assertTrue(first.ok());
        assertEquals("Hi", first.translatedText);
        assertEquals(4, seen.size());

        TranslationEngine.Outcome second = TranslationEngine.callOpenAi(cfg, "Ch\u00e0o", "vi", "en", List.of(), transport);
        assertTrue(second.ok());
        assertEquals(5, seen.size());
        JSONObject remembered = seen.get(4);
        assertFalse(remembered.has("temperature"));
        assertFalse(remembered.has("reasoning_effort"));
        assertFalse(remembered.optBoolean("stream", false));
        assertEquals(1024, remembered.getInt("max_completion_tokens"));
    }

    @Test
    public void upstreamWordDoesNotDisableStreamingAndErrorsClassifyCleanly() {
        TranslationEngine.WireShape base = new TranslationEngine.WireShape(false, true, true, true, 2048);
        assertTrue(TranslationEngine.negotiate400("upstream error occurred", base).stream());

        TranslationEngine.Outcome auth = TranslationEngine.classifyFailure(
                new TranslationEngine.HttpResponse(401, "{\"error\":{\"code\":\"api_key_expired\"}}",
                        false, 0L, TranslationEngine.FailureKind.NONE, ""));
        assertEquals(TranslationEngine.FailureKind.AUTH, auth.failureKind);
        assertEquals("HTTP 401 (api_key_expired)", auth.error);

        TranslationEngine.Outcome rate = TranslationEngine.classifyFailure(
                new TranslationEngine.HttpResponse(429, "{}", false, 12_000L,
                        TranslationEngine.FailureKind.NONE, ""));
        assertEquals(TranslationEngine.FailureKind.RATE_LIMITED, rate.failureKind);
        assertEquals(12_000L, rate.retryAfterMs);

        TranslationEngine.Outcome missing = TranslationEngine.classifyFailure(
                new TranslationEngine.HttpResponse(404, "{\"error\":{\"code\":\"model_not_found\"}}",
                        false, 0L, TranslationEngine.FailureKind.NONE, ""));
        assertEquals(TranslationEngine.FailureKind.MODEL_UNAVAILABLE, missing.failureKind);
    }

    @Test
    public void listsSortedUniqueModelsFromModelsEndpoint() {
        TranslationApiConfig cfg = new TranslationApiConfig(
                "https://api.example.com/v1", "sk-test-1234", "test-model", "");
        TranslationEngine.Transport transport = (method, url, headers, body, timeout, maxBytes, sink) -> {
            assertEquals("GET", method);
            assertEquals("https://api.example.com/v1/models", url);
            return new TranslationEngine.HttpResponse(200,
                    "{\"data\":[{\"id\":\"test-model\"},{\"id\":\"gpt-4o-mini\"},{\"id\":\"test-model\"}]}",
                    false, 0L, TranslationEngine.FailureKind.NONE, "");
        };
        TranslationEngine.ModelListOutcome res = TranslationEngine.listModels(cfg, transport);
        assertTrue(res.ok());
        assertEquals(List.of("gpt-4o-mini", "test-model"), res.models());
    }
}
