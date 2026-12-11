package com.ez.zalopatch;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/** One atomic, restart-applied configuration, including explicit empty payloads. */
final class ConfigSnapshot {
    static final String GROUP = "hook_config_v1";
    static final String KEY = "internal.config_snapshot";
    static final String LEGACY_KEY = "internal.settings_snapshot";
    static final String TRANSLATION_KEY = "internal.translation_live_snapshot";
    private static final String TRANSLATION_HOST = "internal.translation_host";

    /**
     * The original keeps the historical remote group. A clone gets one deterministic group from
     * its existing package scope, so a publication for one instance is invisible to another.
     * The key inside the group stays unchanged.
     */
    static String remoteGroup(String hostPackage) {
        String scope = HostPackages.scopeSuffix(hostPackage);
        return scope.isEmpty() ? GROUP : GROUP + "." + scope;
    }

    /**
     * A clone may only consume its own provider publication. A valid original/module snapshot
     * must never be accepted as a fallback for a clone, even when the clone's copy is missing.
     */
    static String providerSnapshotFor(String hostPackage, String moduleEncoded, String targetEncoded) {
        boolean original = hostPackage == null || HostPackages.ZALO.equals(hostPackage);
        return original && moduleEncoded != null ? moduleEncoded : targetEncoded;
    }
    private static final String RULES_DIGEST = "internal.rules_sha256";
    static final int MAX_BYTES = 256 * 1024;
    final Map<String, String> values;
    final String id;
    final long generation;
    final int moduleVersion;

    ConfigSnapshot(Map<String, String> values, String id, long generation, int moduleVersion) {
        this.values = Collections.unmodifiableMap(new TreeMap<>(values));
        this.id = id;
        this.generation = generation;
        this.moduleVersion = moduleVersion;
    }

    String encode() throws Exception {
        JSONObject json = new JSONObject();
        json.put("format", 1);
        json.put("id", id);
        json.put("generation", generation);
        json.put("module", moduleVersion);
        json.put("values", new JSONObject(values));
        json.put("sha256", digest());
        String encoded = json.toString();
        if (encoded.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("configuration snapshot too large");
        }
        return encoded;
    }

    static ConfigSnapshot decode(String encoded, int moduleVersion) {
        try {
            if (encoded == null || encoded.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
                return null;
            }
            JSONObject json = new JSONObject(encoded);
            if (json.getInt("format") != 1 || json.getInt("module") != moduleVersion
                    || json.getLong("generation") < 0 || json.getString("id").isEmpty()) {
                return null;
            }
            JSONObject entries = json.getJSONObject("values");
            Map<String, String> values = new TreeMap<>();
            java.util.Iterator<String> keys = entries.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                Object value = entries.get(key);
                if (!(value instanceof String)) return null;
                values.put(key, (String) value);
            }
            ConfigSnapshot snapshot = new ConfigSnapshot(values, json.getString("id"),
                    json.getLong("generation"), moduleVersion);
            if (json.has("sha256") && !snapshot.digest().equals(json.getString("sha256"))) return null;
            return snapshot;
        } catch (Exception ignored) {
            return null;
        }
    }

    ConfigSnapshot propertySnapshot() throws Exception {
        Map<String, String> compact = new TreeMap<>(settingsOnly().values);
        compact.remove(ModulePreferences.KEY_TRANSLATION_API_MIRROR);
        String rules = compact.remove(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR);
        if (rules == null) throw new IllegalArgumentException("Missing notification rules");
        compact.put(RULES_DIGEST, HashUtils.sha256(rules));
        return new ConfigSnapshot(compact, id, generation, moduleVersion);
    }

    ConfigSnapshot redactedForUiAudit() {
        Map<String, String> selected = new TreeMap<>(settingsOnly().values);
        String api = selected.get(ModulePreferences.KEY_TRANSLATION_API_MIRROR);
        if (api != null) {
            selected.put(ModulePreferences.KEY_TRANSLATION_API_MIRROR,
                    TranslationApiConfig.redactedJson(api));
        }
        return new ConfigSnapshot(selected, id, generation, moduleVersion);
    }

    static ConfigSnapshot decodeProperty(String encoded, int moduleVersion, String rules) {
        try {
            if (encoded == null || rules == null || !new JSONObject(encoded).has("sha256")) return null;
            ConfigSnapshot compact = decode(encoded, moduleVersion);
            if (compact == null || !HashUtils.sha256(rules).equals(compact.values.get(RULES_DIGEST))) return null;
            Map<String, String> values = new TreeMap<>(compact.values);
            values.remove(RULES_DIGEST);
            values.put(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR, rules);
            return new ConfigSnapshot(values, compact.id, compact.generation, moduleVersion);
        } catch (Exception invalid) { return null; }
    }

    private String digest() {
        StringBuilder material = new StringBuilder(id).append(':').append(moduleVersion)
                .append(':').append(generation);
        values.forEach((key, value) -> material.append(':').append(key.length()).append(':')
                .append(key).append(':').append(value.length()).append(':').append(value));
        return HashUtils.sha256(material.toString());
    }

    ConfigSnapshot settingsOnly() {
        Map<String, String> selected = new TreeMap<>();
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            selected.put(setting.key(), values.getOrDefault(setting.key(), String.valueOf(setting.defaultValue())));
        }
        if (values.containsKey(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR)) {
            selected.put(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR, values.get(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR));
        }
        if (values.containsKey(ModulePreferences.KEY_TRANSLATION_API_MIRROR)) {
            selected.put(ModulePreferences.KEY_TRANSLATION_API_MIRROR, values.get(ModulePreferences.KEY_TRANSLATION_API_MIRROR));
        }
        return new ConfigSnapshot(selected, id, generation, moduleVersion);
    }

    /** Read an older local snapshot only so the module app can republish it for this version. */
    static ConfigSnapshot previous(String encoded, int currentVersion) {
        try {
            if (encoded == null || encoded.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return null;
            int version = new JSONObject(encoded).getInt("module");
            return version > 0 && version < currentVersion ? decode(encoded, version) : null;
        } catch (Exception invalid) {
            return null;
        }
    }

    static String value(ConfigSnapshot snapshot, boolean authoritative, String key,
                        java.util.function.Supplier<String> fallback) {
        return authoritative ? (snapshot == null ? null : snapshot.values.get(key)) : fallback.get();
    }

    static boolean publish(java.util.function.BooleanSupplier remoteCommit,
                           java.util.function.BooleanSupplier localCommit) {
        return (remoteCommit == null || remoteCommit.getAsBoolean()) && localCommit.getAsBoolean();
    }

    boolean acknowledgedBy(String snapshotId, long currentGeneration) {
        return id.equals(snapshotId) && generation == currentGeneration;
    }

    static String encodeTranslationLive(Map<String, String> sourceValues, String hostPackage, long generation, int moduleVersion) throws Exception {
        String host = hostPackage == null || hostPackage.isEmpty() ? HostPackages.ZALO : hostPackage;
        Map<String, String> scoped = new TreeMap<>(Map.of(TRANSLATION_HOST, host,
                ModulePreferences.KEY_TRANSLATION_API_MIRROR, TranslationApiConfig.encode(TranslationApiConfig.decode(sourceValues.get(ModulePreferences.KEY_TRANSLATION_API_MIRROR)))));
        Tweaks.ALL.stream().filter(s -> Tweaks.isLiveTranslationKey(s.key()))
                .forEach(s -> scoped.put(s.key(), normalizeSettingString(s, sourceValues.get(s.key()))));
        return new ConfigSnapshot(scoped, "tr:" + generation, generation, moduleVersion).encode();
    }

    static ConfigSnapshot decodeTranslationLive(String encoded, String expectedHost, int moduleVersion) {
        ConfigSnapshot snap = decode(encoded, moduleVersion);
        String host = expectedHost == null || expectedHost.isEmpty() ? HostPackages.ZALO : expectedHost;
        return (snap != null && host.equals(snap.values.get(TRANSLATION_HOST))
                && snap.values.keySet().stream().allMatch(k -> TRANSLATION_HOST.equals(k) || Tweaks.isLiveTranslationKey(k))) ? snap : null;
    }

    private static String normalizeSettingString(Tweaks.SettingDef setting, String raw) {
        if (setting instanceof Tweaks.IntChoice c) {
            try { return String.valueOf(c.coerce(raw == null ? c.defaultValue() : Integer.parseInt(raw))); } catch (NumberFormatException ignored) { return String.valueOf(c.defaultValue()); }
        }
        return setting instanceof Tweaks.StringSetting s ? s.normalize(raw) : String.valueOf(Boolean.parseBoolean(raw));
    }

    static boolean remoteSupported(long properties, long remoteCapability) {
        return (properties & remoteCapability) != 0;
    }
}
