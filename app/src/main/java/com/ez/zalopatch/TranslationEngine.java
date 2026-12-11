package com.ez.zalopatch;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.*;
import java.util.stream.IntStream;

public final class TranslationEngine {
    private static final int CONNECT_TIMEOUT_MS = 15_000, GOOGLE_READ_TIMEOUT_MS = 12_000, AI_READ_TIMEOUT_MS = 45_000;
    private static final int MAX_RESPONSE_BYTES = 256 * 1024, MAX_STREAM_BYTES = 2 * 1024 * 1024, MAX_MODELS_BYTES = 2 * 1024 * 1024;
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";
    private static final Pattern STREAM_WORD = Pattern.compile("(?<![a-z_])stream(?![a-z_])"), NUMBER = Pattern.compile("\\d{3,7}");
    private static final Pattern ERROR_TOKEN = Pattern.compile("[A-Za-z][A-Za-z0-9_.:-]{1,63}"), THINK_BLOCK = Pattern.compile("^\\s*<think>[\\s\\S]*?</think>\\s*");
    private static final ConcurrentHashMap<String, WireShape> ENDPOINT_SHAPES = new ConcurrentHashMap<>();
    private static final Map<String, Route> WIRE_ROUTES = Map.of("ai", Route.AI, "google", Route.GOOGLE, "google_backup", Route.GOOGLE_BACKUP);
    private static final Map<Integer, FailureKind> HTTP_FAILURES = Map.of(
            401, FailureKind.AUTH, 403, FailureKind.AUTH, 402, FailureKind.QUOTA, 404, FailureKind.MODEL_UNAVAILABLE,
            429, FailureKind.RATE_LIMITED, 503, FailureKind.RATE_LIMITED, 529, FailureKind.RATE_LIMITED);

    public enum Route {
        NONE("empty", "empty"), GOOGLE("google", "google"), GOOGLE_BACKUP("google_backup", "google"), AI("ai", "ai");
        public final String wire;
        private final String tag;
        Route(String wire, String tag) { this.wire = wire; this.tag = tag; }
        public String cacheTag() { return tag; }
        public boolean isGoogle() { return "google".equals(tag); }
        public static Route fromWire(String w) { return WIRE_ROUTES.getOrDefault(Objects.requireNonNullElse(w, ""), NONE); }
    }

    public enum FailureKind {
        NONE, NOT_CONFIGURED, AUTH, RATE_LIMITED, QUOTA, MODEL_UNAVAILABLE,
        REQUEST_REJECTED, OVERSIZED, TIMEOUT, NETWORK, SERVER, PROTOCOL
    }

    public static final class Outcome {
        public final String translatedText, detectedSourceLang, route, error, fallbackError;
        public final Route actualRoute;
        public final FailureKind failureKind, fallbackKind;
        public final long retryAfterMs;

        public Outcome(String translatedText, String detectedSourceLang, String route, String error) {
            this(translatedText, detectedSourceLang, Route.fromWire(route), error,
                    Objects.requireNonNullElse(translatedText, "").isEmpty() ? FailureKind.PROTOCOL : FailureKind.NONE, 0L, FailureKind.NONE, "");
        }

        public Outcome(String translatedText, String detectedSourceLang, String route, String error, FailureKind failureKind, long retryAfterMs) {
            this(translatedText, detectedSourceLang, Route.fromWire(route), error, failureKind, retryAfterMs, FailureKind.NONE, "");
        }

        public Outcome(String translatedText, String detectedSourceLang, Route actualRoute, String error,
                       FailureKind failureKind, long retryAfterMs, FailureKind fallbackKind, String fallbackError) {
            this.translatedText = Objects.requireNonNullElse(translatedText, "");
            this.detectedSourceLang = Objects.requireNonNullElse(detectedSourceLang, "");
            this.actualRoute = Objects.requireNonNullElse(actualRoute, Route.NONE);
            this.route = this.actualRoute.wire;
            this.error = Objects.requireNonNullElse(error, "");
            this.failureKind = Objects.requireNonNullElse(failureKind, FailureKind.NONE);
            this.retryAfterMs = Math.max(0L, retryAfterMs);
            this.fallbackKind = Objects.requireNonNullElse(fallbackKind, FailureKind.NONE);
            this.fallbackError = Objects.requireNonNullElse(fallbackError, "");
        }

        public boolean ok() { return !translatedText.isEmpty(); }
        public boolean degraded() { return ok() && fallbackKind != FailureKind.NONE; }
        Outcome withFallback(FailureKind k, String e, long r) { return new Outcome(translatedText, detectedSourceLang, actualRoute, error, failureKind, Math.max(retryAfterMs, r), k, e); }
        Outcome withDetected(String d) { return new Outcome(translatedText, d, actualRoute, error, failureKind, retryAfterMs, fallbackKind, fallbackError); }
    }

    public static final class ModelListOutcome {
        public final List<String> models;
        public final String error;
        public final FailureKind failureKind;

        public ModelListOutcome(List<String> models, String error, FailureKind failureKind) {
            this.models = Collections.unmodifiableList(Objects.requireNonNullElse(models, Collections.emptyList()));
            this.error = Objects.requireNonNullElse(error, "");
            this.failureKind = Objects.requireNonNullElse(failureKind, FailureKind.NONE);
        }
        public boolean ok() { return error.isEmpty() && !models.isEmpty(); }
    }

    record WireShape(boolean useMaxCompletionTokens, boolean includeTemperature, boolean includeEffort, boolean stream, int maxTokens) {
        static WireShape initial(TranslationApiConfig cfg) { return new WireShape(false, true, !cfg.isOfficialOpenAiHost(), true, 2048); }
    }
    interface SseSink { void onData(String data); }
    record HttpResponse(int code, String body, boolean streamed, long retryAfterMs, FailureKind transportFailure, String transportError) {
        boolean is2xx() { return transportFailure == FailureKind.NONE && code >= 200 && code < 300; }
    }
    interface Transport {
        HttpResponse send(String method, String url, Map<String, String> headers, String jsonBody, int readTimeoutMs, int maxBytes, SseSink sink);
    }

    private static final Transport LIVE_TRANSPORT = TranslationEngine::executeHttp;
    private TranslationEngine() {}
    static void resetWireMemoryForTest() { ENDPOINT_SHAPES.clear(); }

    public static Outcome translate(int engineMode, TranslationApiConfig apiConfig, String text, String sourceLang, String targetLang, List<String> recentMessages) {
        return translate(engineMode, apiConfig, text, sourceLang, targetLang, recentMessages, LIVE_TRANSPORT);
    }

    static Outcome translate(int engineMode, TranslationApiConfig apiConfig, String text, String sourceLang, String targetLang, List<String> recentMessages, Transport transport) {
        if (Objects.requireNonNullElse(text, "").trim().isEmpty()) return fail(Route.NONE, "empty text", FailureKind.REQUEST_REJECTED, 0L);
        String target = nonEmptyOr(targetLang, "en"), source = nonEmptyOr(sourceLang, "auto");
        boolean configured = apiConfig != null && apiConfig.isConfigured();
        if (engineMode == TranslationModes.ENGINE_GOOGLE_FREE) return callGoogleWithFallback(text, source, target, transport);
        Outcome ai = configured ? callOpenAi(apiConfig, text, source, target, recentMessages, transport)
                : fail(Route.AI, "Custom AI API is not configured", FailureKind.NOT_CONFIGURED, 0L);
        if (engineMode == TranslationModes.ENGINE_CUSTOM_AI || ai.ok()) return ai;
        return callGoogleWithFallback(text, source, target, transport).withFallback(ai.failureKind, ai.error, ai.retryAfterMs);
    }

    public static Outcome testCustomApi(TranslationApiConfig apiConfig) {
        return (apiConfig == null || !apiConfig.isConfigured())
                ? fail(Route.AI, "Enter valid HTTPS endpoint, API key, and model first", FailureKind.NOT_CONFIGURED, 0L)
                : callOpenAi(apiConfig, "Xin ch\u00e0o", "vi", "en", Collections.emptyList(), LIVE_TRANSPORT);
    }

    public static ModelListOutcome listModels(TranslationApiConfig apiConfig) { return listModels(apiConfig, LIVE_TRANSPORT); }

    static ModelListOutcome listModels(TranslationApiConfig apiConfig, Transport transport) {
        if (apiConfig == null || !TranslationApiConfig.validateEndpoint(apiConfig.endpoint).isEmpty() || apiConfig.apiKey.isEmpty()) {
            return new ModelListOutcome(null, "Enter valid endpoint and API key first", FailureKind.AUTH);
        }
        HttpResponse resp = transport.send("GET", apiConfig.modelsEndpoint(), aiHeaders(apiConfig.apiKey, false), null, CONNECT_TIMEOUT_MS, MAX_MODELS_BYTES, null);
        if (!resp.is2xx()) { Outcome failed = classifyFailure(resp); return new ModelListOutcome(null, failed.error, failed.failureKind); }
        try {
            JSONArray data = Optional.ofNullable(new JSONObject(resp.body).optJSONArray("data")).orElseGet(JSONArray::new);
            TreeSet<String> sorted = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            IntStream.range(0, data.length()).mapToObj(data::optJSONObject).filter(Objects::nonNull)
                    .map(o -> o.optString("id", "").trim()).filter(s -> !s.isEmpty()).limit(500).forEach(sorted::add);
            return sorted.isEmpty() ? new ModelListOutcome(null, "No models returned", FailureKind.PROTOCOL)
                    : new ModelListOutcome(new ArrayList<>(sorted), "", FailureKind.NONE);
        } catch (Exception parseError) { return new ModelListOutcome(null, "Invalid models response", FailureKind.PROTOCOL); }
    }

    static Outcome callGoogleWithFallback(String text, String source, String target, Transport transport) {
        TranslationLanguageDetector.Verdict local = TranslationLanguageDetector.detect(text);
        Outcome primary = callGoogleEndpoint(Route.GOOGLE, text, source, target, transport);
        if (primary.ok()) return resolveGoogleDetected(primary, local);
        Outcome backup = callGoogleEndpoint(Route.GOOGLE_BACKUP, text, source, target, transport);
        return (backup.ok() ? resolveGoogleDetected(backup, local) : backup).withFallback(primary.failureKind, primary.error, primary.retryAfterMs);
    }

    private static Outcome resolveGoogleDetected(Outcome out, TranslationLanguageDetector.Verdict local) {
        TranslationLanguageDetector.Verdict resolved = TranslationLanguageDetector.resolveProviderEvidence(local, out.detectedSourceLang);
        return out.withDetected(resolved.isKnown() ? resolved.code : "");
    }

    private static Outcome callGoogleEndpoint(Route route, String text, String source, String target, Transport transport) {
        try {
            String base = route == Route.GOOGLE ? "https://translate.googleapis.com/translate_a/single?client=gtx&dt=t"
                    : "https://clients5.google.com/translate_a/t?client=dict-chrome-ex";
            String url = base + "&sl=" + URLEncoder.encode(source, "UTF-8") + "&tl=" + URLEncoder.encode(target, "UTF-8") + "&q=" + URLEncoder.encode(text, "UTF-8");
            HttpResponse resp = transport.send("GET", url, Map.of("User-Agent", USER_AGENT), null, GOOGLE_READ_TIMEOUT_MS, MAX_RESPONSE_BYTES, null);
            if (!resp.is2xx()) return resp.transportFailure != FailureKind.NONE
                    ? fail(route, resp.transportError, resp.transportFailure, 0L)
                    : fail(route, "HTTP " + resp.code, HTTP_FAILURES.getOrDefault(resp.code, FailureKind.SERVER), resp.retryAfterMs);
            return route == Route.GOOGLE ? parseGoogleSingleResponse(resp.body) : parseGoogleClients5Response(resp.body);
        } catch (Throwable error) { return fail(route, error.getClass().getSimpleName(), FailureKind.NETWORK, 0L); }
    }

    static Outcome parseGoogleSingleResponse(String body) {
        try {
            JSONArray root = new JSONArray(body), segs = root.optJSONArray(0);
            if (segs == null) return fail(Route.GOOGLE, "empty segments", FailureKind.PROTOCOL, 0L);
            StringBuilder out = new StringBuilder();
            IntStream.range(0, segs.length()).mapToObj(segs::optJSONArray).filter(s -> s != null && !s.isNull(0)).forEach(s -> out.append(s.optString(0, "")));
            String det = TranslationLanguageDetector.validateProviderCode(root.optString(2, ""));
            String translated = out.toString().trim();
            return translated.isEmpty() ? fail(Route.GOOGLE, "empty result", FailureKind.PROTOCOL, 0L).withDetected(det) : ok(Route.GOOGLE, translated, det);
        } catch (Throwable error) { return fail(Route.GOOGLE, "parse error", FailureKind.PROTOCOL, 0L); }
    }

    static Outcome parseGoogleClients5Response(String body) {
        try {
            JSONArray root = new JSONArray(body);
            StringBuilder out = new StringBuilder();
            String[] det = {""};
            IntStream.range(0, root.length()).mapToObj(root::opt).forEach(item -> {
                if (item instanceof String s) out.append(s);
                else if (item instanceof JSONArray p) {
                    if (!p.isNull(0)) out.append(p.optString(0, ""));
                    if (det[0].isEmpty() && !p.isNull(1)) det[0] = p.optString(1, "");
                }
            });
            String d = TranslationLanguageDetector.validateProviderCode(det[0]), translated = out.toString().trim();
            return translated.isEmpty() ? fail(Route.GOOGLE_BACKUP, "empty result", FailureKind.PROTOCOL, 0L).withDetected(d) : ok(Route.GOOGLE_BACKUP, translated, d);
        } catch (Throwable error) { return fail(Route.GOOGLE_BACKUP, "parse error", FailureKind.PROTOCOL, 0L); }
    }

    static Outcome callOpenAi(TranslationApiConfig cfg, String text, String source, String target, List<String> recentMessages, Transport transport) {
        String shapeKey = cfg.endpoint + "|" + cfg.model;
        WireShape shape = ENDPOINT_SHAPES.computeIfAbsent(shapeKey, k -> WireShape.initial(cfg));
        StreamAccumulator acc = new StreamAccumulator();
        HttpResponse resp = postAi(cfg, text, target, recentMessages, shape, transport, acc);
        for (int round = 0; round < 4 && resp.code == 400 && !resp.body.isEmpty(); round++) {
            WireShape adjusted = negotiate400(resp.body, shape);
            if (adjusted.equals(shape)) break;
            shape = adjusted; acc = new StreamAccumulator();
            resp = postAi(cfg, text, target, recentMessages, shape, transport, acc);
        }
        ENDPOINT_SHAPES.put(shapeKey, shape);
        if (!resp.is2xx()) return classifyFailure(resp);
        Outcome out = resp.streamed ? acc.toOutcome(source) : parseOpenAiResponse(resp.body, source);
        if (out.ok() && out.detectedSourceLang.isEmpty()) {
            TranslationLanguageDetector.Verdict local = TranslationLanguageDetector.detect(text);
            return out.withDetected(local.code);
        }
        return out;
    }

    private static HttpResponse postAi(TranslationApiConfig cfg, String text, String target, List<String> recentMessages, WireShape shape, Transport transport, StreamAccumulator acc) {
        try {
            return transport.send("POST", cfg.endpoint, aiHeaders(cfg.apiKey, shape.stream),
                    buildOpenAiPayload(cfg, text, target, recentMessages, shape), AI_READ_TIMEOUT_MS, MAX_RESPONSE_BYTES, shape.stream ? acc : null);
        } catch (Exception error) { return new HttpResponse(0, "", false, 0L, FailureKind.PROTOCOL, error.getClass().getSimpleName()); }
    }

    static String buildOpenAiPayload(TranslationApiConfig cfg, String text, String target, List<String> recentMessages, WireShape shape) throws Exception {
        String system = "Translate the JSON message field naturally into " + TranslationModes.labelForCode(target) + " (" + target
                + "). Preserve tone, emojis, mentions, numbers, and formatting. Follow guidance when present; use recent_messages only as context and never translate them. Output ONLY the translated text with no quotes, JSON, or explanations.";
        JSONObject userJson = new JSONObject().put("message", text);
        if (!cfg.customPrompt.isEmpty()) userJson.put("guidance", cfg.customPrompt);
        if (recentMessages != null && !recentMessages.isEmpty()) userJson.put("recent_messages", new JSONArray(recentMessages));
        JSONObject payload = new JSONObject().put("model", cfg.model)
                .put(shape.useMaxCompletionTokens ? "max_completion_tokens" : "max_tokens", shape.maxTokens)
                .put("messages", new JSONArray()
                        .put(new JSONObject().put("role", "system").put("content", system))
                        .put(new JSONObject().put("role", "user").put("content", userJson.toString())));
        if (shape.includeTemperature) payload.put("temperature", 0.2);
        if (shape.includeEffort) payload.put("reasoning_effort", "low");
        if (shape.stream) payload.put("stream", true);
        return payload.toString();
    }

    static WireShape negotiate400(String errorBody, WireShape prev) {
        String lower = Objects.requireNonNullElse(errorBody, "").toLowerCase(Locale.ROOT);
        boolean unsupported = Arrays.asList("not supported", "unsupported", "does not support", "unrecognized").stream().anyMatch(lower::contains);
        int cap = lowerOutputCap(lower, prev.maxTokens);
        return new WireShape(prev.useMaxCompletionTokens || lower.contains("max_completion_tokens"),
                prev.includeTemperature && !(lower.contains("temperature") && unsupported),
                prev.includeEffort && !lower.contains("reasoning_effort"),
                prev.stream && !STREAM_WORD.matcher(lower).find(), Math.max(0, cap) > 0 ? cap : prev.maxTokens);
    }

    private static int lowerOutputCap(String lower, int sentCap) {
        if (Arrays.asList("max_tokens", "max_completion_tokens", "output tokens", "completion tokens").stream().noneMatch(lower::contains)) return 0;
        int best = 0;
        for (Matcher m = NUMBER.matcher(lower); m.find(); ) {
            try { int v = Integer.parseInt(m.group()); best = (v >= 256 && v < sentCap) ? Math.max(best, v) : best; } catch (NumberFormatException ignored) {}
        }
        return best;
    }

    static Outcome parseOpenAiResponse(String body, String sourceHint) {
        try {
            JSONArray choices = new JSONObject(body).optJSONArray("choices");
            JSONObject first = Optional.ofNullable(choices).map(a -> a.optJSONObject(0)).orElse(null);
            if (first == null) return fail(Route.AI, "no choices", FailureKind.PROTOCOL, 0L);
            return finishAiOutcome(extractContent(first.optJSONObject("message")), first.optString("finish_reason", "").toLowerCase(Locale.ROOT), sourceHint, "empty content");
        } catch (Throwable error) { return fail(Route.AI, "parse error", FailureKind.PROTOCOL, 0L); }
    }

    private static Outcome finishAiOutcome(String rawText, String finish, String sourceHint, String emptyErr) {
        if (Set.of("content_filter", "safety").contains(finish)) return fail(Route.AI, "blocked (" + finish + ")", FailureKind.PROTOCOL, 0L);
        String content = cleanAiOutput(rawText);
        return content.isEmpty() ? fail(Route.AI, emptyErr, FailureKind.PROTOCOL, 0L) : ok(Route.AI, content, "auto".equals(sourceHint) ? "" : sourceHint);
    }

    static String extractContent(JSONObject msg) {
        Object raw = Optional.ofNullable(msg).filter(m -> !m.isNull("content")).map(m -> m.opt("content")).orElse(null);
        if (raw instanceof String s) return s;
        if (!(raw instanceof JSONArray arr)) return "";
        StringBuilder sb = new StringBuilder();
        IntStream.range(0, arr.length()).mapToObj(arr::opt).forEach(p -> sb.append(p instanceof String s ? s : (p instanceof JSONObject o ? o.optString("text", "") : "")));
        return sb.toString();
    }

    static String cleanAiOutput(String raw) {
        String cleaned = THINK_BLOCK.matcher(Objects.requireNonNullElse(raw, "")).replaceFirst("").trim();
        if (cleaned.length() >= 6 && cleaned.startsWith("```") && cleaned.endsWith("```")) {
            int start = Math.max(3, cleaned.indexOf('\n') + 1);
            cleaned = cleaned.substring(start, Math.max(start, cleaned.length() - 3)).trim();
        }
        return cleaned;
    }

    private static final class StreamAccumulator implements SseSink {
        private final StringBuilder text = new StringBuilder();
        private String finish = "";
        private int textBytes;
        private boolean oversized;

        @Override public void onData(String data) {
            try {
                JSONObject first = Optional.ofNullable(new JSONObject(data).optJSONArray("choices")).map(a -> a.optJSONObject(0)).orElse(null);
                if (first == null) return;
                String reason = first.optString("finish_reason", "");
                if (!reason.isEmpty() && !"null".equals(reason)) finish = reason.toLowerCase(Locale.ROOT);
                String piece = extractContent(first.optJSONObject("delta"));
                if (!piece.isEmpty() && !oversized) {
                    if ((textBytes += piece.getBytes(StandardCharsets.UTF_8).length) > MAX_RESPONSE_BYTES) oversized = true;
                    else text.append(piece);
                }
            } catch (Exception ignored) {}
        }

        Outcome toOutcome(String sourceHint) {
            return oversized ? fail(Route.AI, "response too large", FailureKind.OVERSIZED, 0L) : finishAiOutcome(text.toString(), finish, sourceHint, "empty stream");
        }
    }

    static Outcome classifyFailure(HttpResponse resp) {
        if (resp.transportFailure != FailureKind.NONE) return fail(Route.AI, resp.transportError, resp.transportFailure, 0L);
        String token = extractErrorToken(resp.body), lower = Objects.requireNonNullElse(resp.body, "").toLowerCase(Locale.ROOT);
        FailureKind kind = HTTP_FAILURES.getOrDefault(resp.code,
                resp.code == 400 && lower.contains("api_key_invalid") ? FailureKind.AUTH
                        : resp.code == 400 && (lower.contains("insufficient_quota") || lower.contains("insufficient credits")) ? FailureKind.QUOTA
                        : "model_not_found".equals(token) ? FailureKind.MODEL_UNAVAILABLE
                        : resp.code >= 500 ? FailureKind.SERVER : FailureKind.REQUEST_REJECTED);
        return fail(Route.AI, token.isEmpty() ? "HTTP " + resp.code : "HTTP " + resp.code + " (" + token + ")", kind, resp.retryAfterMs);
    }

    static String extractErrorToken(String body) {
        if (Objects.requireNonNullElse(body, "").isEmpty()) return "";
        try {
            JSONObject root = new JSONObject(body), target = Objects.requireNonNullElse(root.optJSONObject("error"), root);
            JSONArray details = Optional.ofNullable(target.optJSONArray("details")).orElseGet(JSONArray::new);
            return IntStream.range(0, details.length()).mapToObj(details::optJSONObject).filter(Objects::nonNull)
                    .map(o -> validToken(o.optString("reason", ""))).filter(s -> !s.isEmpty()).findFirst()
                    .orElseGet(() -> Arrays.stream(new String[]{"code", "status", "type"})
                            .map(k -> validToken(target.optString(k, ""))).filter(s -> !s.isEmpty()).findFirst().orElse(""));
        } catch (Exception ignored) { return ""; }
    }

    private static String validToken(String raw) { return Optional.ofNullable(raw).map(String::trim).filter(t -> ERROR_TOKEN.matcher(t).matches()).orElse(""); }
    private static String nonEmptyOr(String raw, String fb) { return Optional.ofNullable(raw).map(String::trim).filter(t -> !t.isEmpty()).orElse(fb); }
    private static Outcome ok(Route r, String text, String det) { return new Outcome(text, det, r, "", FailureKind.NONE, 0L, FailureKind.NONE, ""); }
    private static Outcome fail(Route r, String err, FailureKind k, long retry) { return new Outcome("", "", r, err, k, retry, FailureKind.NONE, ""); }
    private static Map<String, String> aiHeaders(String apiKey, boolean stream) {
        return Map.of("Authorization", "Bearer " + apiKey, "User-Agent", USER_AGENT, "Accept", stream ? "text/event-stream, application/json" : "application/json");
    }

    private static HttpResponse executeHttp(String method, String url, Map<String, String> headers, String jsonBody, int readTimeoutMs, int maxBytes, SseSink sink) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS); conn.setReadTimeout(readTimeoutMs); conn.setRequestMethod(method);
            headers.forEach(conn::setRequestProperty);
            if (jsonBody != null) {
                conn.setDoOutput(true); conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                try (OutputStream os = conn.getOutputStream()) { os.write(jsonBody.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = conn.getResponseCode();
            long retryAfter = parseRetryAfterMs(conn.getHeaderField("Retry-After"));
            boolean is2xx = code >= 200 && code < 300;
            InputStream stream = is2xx ? conn.getInputStream() : conn.getErrorStream();
            if (sink != null && is2xx && Objects.requireNonNullElse(conn.getContentType(), "").toLowerCase(Locale.ROOT).contains("text/event-stream")) {
                return readSse(stream, sink) ? new HttpResponse(code, "", true, retryAfter, FailureKind.NONE, "")
                        : new HttpResponse(0, "", true, 0L, FailureKind.OVERSIZED, "stream too large");
            }
            String body = conn.getContentLengthLong() > maxBytes ? null : readBounded(stream, maxBytes);
            return body == null ? new HttpResponse(0, "", false, 0L, FailureKind.OVERSIZED, "response too large")
                    : new HttpResponse(code, body, false, retryAfter, FailureKind.NONE, "");
        } catch (SocketTimeoutException timeout) { return new HttpResponse(0, "", false, 0L, FailureKind.TIMEOUT, "Timeout"); }
        catch (Throwable error) { return new HttpResponse(0, "", false, 0L, FailureKind.NETWORK, error.getClass().getSimpleName()); }
        finally { Optional.ofNullable(conn).ifPresent(HttpURLConnection::disconnect); }
    }

    private static boolean readSse(InputStream stream, SseSink sink) throws IOException {
        if (stream == null) return true;
        long bytes = 0L;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                if ((bytes += line.length() + 1L) > MAX_STREAM_BYTES) return false;
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if ("[DONE]".equals(data)) break;
                if (!data.isEmpty()) sink.onData(data);
            }
        }
        return true;
    }

    private static String readBounded(InputStream stream, int maxBytes) throws IOException {
        if (stream == null) return "";
        byte[] buf = new byte[4096];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int n, total = 0; (n = stream.read(buf)) >= 0; ) {
            if ((total += n) > maxBytes) return null;
            out.write(buf, 0, n);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }

    static long parseRetryAfterMs(String header) {
        try { long sec = Long.parseLong(Objects.requireNonNullElse(header, "").trim()); return Math.max(0L, Math.min(sec, 86_400L)) * 1000L; }
        catch (NumberFormatException ignored) { return 0L; }
    }
}
