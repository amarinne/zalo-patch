package com.ez.zalopatch;

import org.json.JSONObject;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class TranslationApiConfig {
    public static final String DEFAULT_ENDPOINT = "https://api.openai.com/v1/chat/completions";
    public static final String DEFAULT_MODEL = "gpt-4o-mini";
    public static final int MAX_BYTES = 8 * 1024, MAX_API_KEY_BYTES = 512;
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "::1", "[::1]");

    public final String endpoint, apiKey, model, customPrompt;

    public TranslationApiConfig(String endpoint, String apiKey, String model, String customPrompt) {
        this.endpoint = normalizeEndpoint(endpoint);
        this.apiKey = Objects.requireNonNullElse(apiKey, "").trim();
        this.model = Optional.ofNullable(model).map(String::trim).filter(s -> !s.isEmpty()).orElse(DEFAULT_MODEL);
        this.customPrompt = Objects.requireNonNullElse(customPrompt, "").trim();
    }

    public static TranslationApiConfig empty() { return new TranslationApiConfig(DEFAULT_ENDPOINT, "", DEFAULT_MODEL, ""); }

    public boolean isConfigured() {
        return validateEndpoint(endpoint).isEmpty() && !apiKey.isEmpty()
                && apiKey.getBytes(StandardCharsets.UTF_8).length <= MAX_API_KEY_BYTES && !model.isEmpty();
    }

    public boolean isOfficialOpenAiHost() {
        try { return "api.openai.com".equalsIgnoreCase(new URI(endpoint).getHost()); } catch (Exception ignored) { return false; }
    }

    public String modelsEndpoint() {
        for (String suf : new String[]{"/chat/completions", "/completions"}) {
            if (endpoint.endsWith(suf)) return endpoint.substring(0, endpoint.length() - suf.length()) + "/models";
        }
        return endpoint + "/models";
    }

    public String maskedApiKey() {
        return apiKey.isEmpty() ? "" : (apiKey.length() <= 8 ? "\u2022\u2022\u2022\u2022" : "\u2022\u2022\u2022\u2022" + apiKey.substring(apiKey.length() - 4));
    }

    public String cacheFingerprint() { return HashUtils.sha256(endpoint + "\n" + model + "\n" + customPrompt); }

    public TranslationApiConfig withEdited(String newEndpoint, String typedKey, String newModel, String newPrompt, boolean clearKey) {
        String key = clearKey ? "" : Optional.ofNullable(typedKey).map(String::trim).filter(s -> !s.isEmpty()).orElse(apiKey);
        return new TranslationApiConfig(newEndpoint, key, newModel, newPrompt);
    }

    public static String validateEndpoint(String raw) {
        String value = Objects.requireNonNullElse(raw, "").trim();
        if (value.isEmpty()) return "empty";
        if (value.indexOf('?') >= 0 || value.indexOf('#') >= 0) return "has_query_or_fragment";
        try {
            URI uri = new URI(value);
            String scheme = Objects.requireNonNullElse(uri.getScheme(), "").toLowerCase(Locale.ROOT);
            String host = Objects.requireNonNullElse(uri.getHost(), "").toLowerCase(Locale.ROOT);
            if (scheme.isEmpty() || host.isEmpty()) return "malformed";
            if (uri.getUserInfo() != null) return "has_credentials";
            return ("https".equals(scheme) || ("http".equals(scheme) && LOOPBACK.contains(host))) ? "" : "insecure";
        } catch (Exception malformed) { return "malformed"; }
    }

    public static String normalizeEndpoint(String raw) {
        String value = Objects.requireNonNullElse(raw, "").trim();
        if (value.isEmpty()) return DEFAULT_ENDPOINT;
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        if (!validateEndpoint(value).isEmpty() || value.endsWith("/chat/completions") || value.endsWith("/completions")) return value;
        return value + "/chat/completions";
    }

    public static Object redactPreferenceValue(String key, Object value) {
        return ModulePreferences.KEY_TRANSLATION_API_PREF.equals(key) && value instanceof String s ? redactedJson(s) : value;
    }

    public static String redactedJson(String raw) {
        TranslationApiConfig cfg = decode(raw);
        String keyMarker = cfg.apiKey.isEmpty() ? ""
                : (cfg.apiKey.length() == 71 && cfg.apiKey.startsWith("sha256:") ? cfg.apiKey : "sha256:" + HashUtils.sha256(cfg.apiKey));
        return encode(new TranslationApiConfig(cfg.endpoint, keyMarker, cfg.model, cfg.customPrompt));
    }

    public static String encode(TranslationApiConfig config) {
        TranslationApiConfig safe = Objects.requireNonNullElse(config, empty());
        try {
            String out = new JSONObject().put("v", 1).put("endpoint", safe.endpoint)
                    .put("apiKey", safe.apiKey).put("model", safe.model).put("prompt", safe.customPrompt).toString();
            if (out.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new IllegalArgumentException("translation API config too large");
            return out;
        } catch (RuntimeException runtime) { throw runtime; }
        catch (Exception error) { throw new IllegalStateException("translation API encode failed", error); }
    }

    public static TranslationApiConfig decode(String raw) {
        if (Objects.requireNonNullElse(raw, "").trim().isEmpty() || raw.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return empty();
        try {
            JSONObject json = new JSONObject(raw);
            return new TranslationApiConfig(json.optString("endpoint", DEFAULT_ENDPOINT), json.optString("apiKey", ""),
                    json.optString("model", DEFAULT_MODEL), json.optString("prompt", ""));
        } catch (Exception ignored) { return empty(); }
    }

    @Override public boolean equals(Object other) {
        return this == other || (other instanceof TranslationApiConfig that && Objects.equals(endpoint, that.endpoint)
                && Objects.equals(apiKey, that.apiKey) && Objects.equals(model, that.model) && Objects.equals(customPrompt, that.customPrompt));
    }
    @Override public int hashCode() { return Objects.hash(endpoint, apiKey, model, customPrompt); }
    @Override public String toString() { return "TranslationApiConfig{endpoint=" + endpoint + ", model=" + model + ", configured=" + isConfigured() + "}"; }
}
