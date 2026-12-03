package com.ez.zalopatch;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class SymbolProfile {
    public static final int SUPPORTED_BUNDLE_VERSION = 1;
    public static final int SUPPORTED_SCHEMA_VERSION = 1;

    public final JSONObject root;
    public final String json;
    public final String source;
    public final int schemaVersion;
    public final int schemaRevision;
    public final int minCode;
    public final int maxCode;
    public final String validation;
    public final boolean valid;
    public final boolean bundleValid;
    public final long installedVersionCode;
    public final int profileCount;
    public final String supportedVersionCodes;

    SymbolProfile(JSONObject root, String json, String source, int schemaVersion, int schemaRevision,
                  int minCode, int maxCode, String validation, boolean valid, boolean bundleValid,
                  long installedVersionCode, int profileCount, String supportedVersionCodes) {
        this.root = root;
        this.json = json;
        this.source = source;
        this.schemaVersion = schemaVersion;
        this.schemaRevision = schemaRevision;
        this.minCode = minCode;
        this.maxCode = maxCode;
        this.validation = validation;
        this.valid = valid;
        this.bundleValid = bundleValid;
        this.installedVersionCode = installedVersionCode;
        this.profileCount = profileCount;
        this.supportedVersionCodes = supportedVersionCodes == null ? "" : supportedVersionCodes;
    }

    static SymbolProfile invalid(String source, String json, String validation, boolean bundleValid,
                                 long installedVersionCode, int profileCount,
                                 String supportedVersionCodes) {
        return new SymbolProfile(new JSONObject(), json, source, -1, -1, 0, 0,
                validation == null ? "Invalid schema" : validation, false, bundleValid,
                installedVersionCode, profileCount, supportedVersionCodes);
    }

    static SymbolProfile select(String json, String source, long installedVersionCode)
            throws JSONException {
        JSONObject bundle = new JSONObject(json);
        JSONArray profiles = bundle.optJSONArray("profiles");
        if (profiles == null) {
            SymbolProfile legacy = parseProfile(bundle, json, source, installedVersionCode, 1, "");
            if (!legacy.valid || installedVersionCode <= 0L
                    || legacy.minCode != installedVersionCode || legacy.maxCode != installedVersionCode) {
                String supported = legacy.minCode == legacy.maxCode && legacy.minCode > 0
                        ? String.valueOf(legacy.minCode) : "";
                return invalid(source, json,
                        "No exact bundled symbol profile for Zalo " + installedVersionCode
                                + supportedSuffix(supported), legacy.bundleValid,
                        installedVersionCode, legacy.valid ? 1 : 0, supported);
            }
            return legacy;
        }

        int bundleVersion = bundle.optInt("bundle_version", -1);
        if (bundleVersion != SUPPORTED_BUNDLE_VERSION) {
            return invalid(source, json, "Unsupported bundle_version " + bundleVersion,
                    false, installedVersionCode, profiles.length(), "");
        }
        String packageName = bundle.optString("zalo_package", "");
        if (!ModuleIpcContract.TARGET_PACKAGE.equals(packageName)) {
            return invalid(source, json, "Wrong target package " + packageName,
                    false, installedVersionCode, profiles.length(), "");
        }
        if (profiles.length() == 0) {
            return invalid(source, json, "Symbol profile bundle is empty",
                    false, installedVersionCode, 0, "");
        }

        ArrayList<Integer> codes = new ArrayList<>();
        JSONObject selected = null;
        for (int i = 0; i < profiles.length(); i++) {
            JSONObject profile = profiles.optJSONObject(i);
            if (profile == null) {
                return invalid(source, json, "Invalid symbol profile at index " + i,
                        false, installedVersionCode, profiles.length(), joinCodes(codes));
            }
            SymbolProfile parsed = parseProfile(profile, profile.toString(), source,
                    installedVersionCode, profiles.length(), "");
            if (!parsed.valid) {
                return invalid(source, json,
                        "Invalid symbol profile at index " + i + ": " + parsed.validation,
                        false, installedVersionCode, profiles.length(), joinCodes(codes));
            }
            int code = parsed.minCode;
            if (codes.contains(code)) {
                return invalid(source, json, "Duplicate symbol profile for Zalo " + code,
                        false, installedVersionCode, profiles.length(), joinCodes(codes));
            }
            codes.add(code);
            if (code == installedVersionCode) {
                selected = profile;
            }
        }

        String supported = joinCodes(codes);
        if (selected == null) {
            return invalid(source, "",
                    "No exact bundled symbol profile for Zalo " + installedVersionCode
                            + supportedSuffix(supported), true,
                    installedVersionCode, profiles.length(), supported);
        }
        return parseProfile(selected, selected.toString(),
                source + " profile " + installedVersionCode, installedVersionCode,
                profiles.length(), supported);
    }

    static SymbolProfile parseOverlay(String profileJson, long installedVersionCode) {
        try {
            if (profileJson == null || profileJson.isEmpty() || installedVersionCode <= 0L) {
                return null;
            }
            JSONObject root = new JSONObject(profileJson);
            SymbolProfile parsed = parseProfile(root, profileJson, "DexKit overlay",
                    installedVersionCode, 1, "");
            return parsed.valid ? parsed : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static SymbolProfile parseProfile(JSONObject root, String json, String source,
                                              long installedVersionCode, int profileCount,
                                              String supportedVersionCodes) {
        int schemaVersion = root.optInt("schema_version", -1);
        int schemaRevision = root.optInt("schema_revision", schemaVersion);
        String packageName = root.optString("zalo_package", "");
        JSONObject range = root.optJSONObject("zalo_version");
        int minCode = range == null ? 0 : range.optInt("min_code", 0);
        int maxCode = range == null ? 0 : range.optInt("max_code", 0);
        String validation = validate(schemaVersion, packageName, minCode, maxCode);
        if (validation.isEmpty()) {
            validation = validateArtifact(root.optJSONObject("artifact"));
        }
        boolean valid = validation.isEmpty();
        return new SymbolProfile(root, json, source, schemaVersion, schemaRevision, minCode, maxCode,
                validation, valid, valid, installedVersionCode, profileCount,
                supportedVersionCodes);
    }

    private static String validate(int schemaVersion, String packageName, int minCode, int maxCode) {
        if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            return "Unsupported schema_version " + schemaVersion;
        }
        if (!ModuleIpcContract.TARGET_PACKAGE.equals(packageName)) {
            return "Wrong target package " + packageName;
        }
        if (minCode <= 0 || maxCode != minCode) {
            return "Symbol profile must target one exact Zalo versionCode";
        }
        return "";
    }

    private static String validateArtifact(JSONObject artifact) {
        if (artifact == null) {
            return "Symbol profile artifact metadata missing";
        }
        String baseHash = artifact.optString("base_apk_sha256", "");
        String signerHash = artifact.optString("signer_sha256", "");
        String hookCodeApk = artifact.optString("hook_code_apk", "");
        String verification = artifact.optString("verification", "");
        if (!isSha256(baseHash)) {
            return "Symbol profile base APK SHA-256 invalid";
        }
        if (!isSha256(signerHash)) {
            return "Symbol profile signer SHA-256 invalid";
        }
        if (!"base".equals(hookCodeApk)) {
            return "Symbol profile hook code APK must be base";
        }
        if (!("static-verified".equals(verification)
                || "instrumented".equals(verification)
                || "device-smoke-tested".equals(verification)
                || "device-verified".equals(verification))) {
            return "Symbol profile verification state invalid";
        }
        return "";
    }

    private static boolean isSha256(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private static String joinCodes(List<Integer> codes) {
        StringBuilder result = new StringBuilder();
        for (Integer code : codes) {
            if (result.length() > 0) {
                result.append(", ");
            }
            result.append(code);
        }
        return result.toString();
    }

    private static String supportedSuffix(String supported) {
        return supported == null || supported.isEmpty() ? "" : "; bundled versions: " + supported;
    }

    public String string(String path, String fallback) {
        Object value = value(path);
        return value instanceof String && !((String) value).isEmpty() ? (String) value : fallback;
    }

    public int integer(String path, int fallback) {
        Object value = value(path);
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    public List<String> strings(String path) {
        ArrayList<String> values = new ArrayList<>();
        Object value = value(path);
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) {
                String item = array.optString(i, "");
                if (!item.isEmpty()) {
                    values.add(item);
                }
            }
        }
        return values;
    }

    public String settingString(String key, String field, String fallback) {
        JSONObject settings = object("ui.settings");
        JSONObject item = settings == null ? null : settings.optJSONObject(key);
        if (item == null) {
            return fallback;
        }
        String value = item.optString(field, "");
        return value.isEmpty() ? fallback : value;
    }

    public String sectionString(String section, String field, String fallback) {
        JSONObject sections = object("ui.sections");
        JSONObject item = sections == null ? null : sections.optJSONObject(section);
        if (item == null) {
            return fallback;
        }
        String value = item.optString(field, "");
        return value.isEmpty() ? fallback : value;
    }

    Object value(String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        Object current = root;
        String[] parts = path.split("\\.");
        for (String part : parts) {
            if (!(current instanceof JSONObject)) {
                return null;
            }
            JSONObject object = (JSONObject) current;
            if (!object.has(part)) {
                return null;
            }
            current = object.opt(part);
        }
        return current == JSONObject.NULL ? null : current;
    }

    private JSONObject object(String path) {
        Object value = value(path);
        return value instanceof JSONObject ? (JSONObject) value : null;
    }
}
