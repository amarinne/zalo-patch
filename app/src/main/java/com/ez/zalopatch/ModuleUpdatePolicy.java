package com.ez.zalopatch;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ModuleUpdatePolicy {
    public static final long DEFAULT_AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    public static final long DEFAULT_RATE_LIMIT_COOLDOWN_MS = 60L * 60L * 1000L;
    private static final long MIN_RETRY_AFTER_MS = 60L * 1000L;
    private static final long MAX_RETRY_AFTER_MS = 24L * 60L * 60L * 1000L;
    private static final int MAX_NOTES_LENGTH = 4_000;
    private static final Pattern ASSET_BUILD_CODE =
            Pattern.compile("-B(\\d+)\\.apk$", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_BUILD_CODE = Pattern.compile("^(\\d+)-");
    private static final Pattern SEMVER_CORE = Pattern.compile("(\\d+(?:\\.\\d+){1,3})");
    private static final Pattern SHA256_DIGEST = Pattern.compile("^sha256:([0-9a-fA-F]{64})$");

    public enum InstallStrategy {
        DIRECT_INSTALL("direct_install"),
        REPATCH_HOST("repatch_host"),
        MANUAL_COMPATIBILITY_CHECK("manual_compatibility_check");

        public final String wireValue;

        InstallStrategy(String wireValue) {
            this.wireValue = wireValue;
        }
    }

    public enum Mode {
        LSPOSED("lsposed", InstallStrategy.DIRECT_INSTALL),
        VECTOR("vector", InstallStrategy.DIRECT_INSTALL),
        LSPOSED_OR_VECTOR("lsposed_or_vector", InstallStrategy.DIRECT_INSTALL),
        LSPATCH_MANAGER("lspatch_manager", InstallStrategy.DIRECT_INSTALL),
        LSPATCH_INTEGRATED("lspatch_integrated", InstallStrategy.REPATCH_HOST),
        LSPATCH_LEGACY("lspatch_legacy", InstallStrategy.MANUAL_COMPATIBILITY_CHECK),
        OTHER("other", InstallStrategy.DIRECT_INSTALL),
        UNOBSERVED("unobserved", InstallStrategy.DIRECT_INSTALL);

        public final String wireValue;
        public final InstallStrategy strategy;

        Mode(String wireValue, InstallStrategy strategy) {
            this.wireValue = wireValue;
            this.strategy = strategy;
        }
    }

    public static final class ModeInfo {
        public final Mode mode;
        public final String detectedFrameworkName;

        public ModeInfo(Mode mode, String detectedFrameworkName) {
            this.mode = mode == null ? Mode.UNOBSERVED : mode;
            this.detectedFrameworkName = detectedFrameworkName == null
                    ? "" : detectedFrameworkName.trim();
        }

        public InstallStrategy installStrategy() {
            return mode.strategy;
        }
    }

    public static final class ReleaseInfo {
        public final String versionName;
        public final int versionCode;
        public final String tagName;
        public final String releaseUrl;
        public final String assetName;
        public final String downloadUrl;
        public final String assetSha256;
        public final long assetSizeBytes;
        public final String notes;
        public final boolean legacyAsset;

        public ReleaseInfo(String versionName, int versionCode, String tagName, String releaseUrl,
                           String assetName, String downloadUrl, String assetSha256,
                           long assetSizeBytes, String notes, boolean legacyAsset) {
            this.versionName = versionName == null ? "" : versionName.trim();
            this.versionCode = Math.max(0, versionCode);
            this.tagName = tagName == null ? "" : tagName.trim();
            this.releaseUrl = releaseUrl == null ? "" : releaseUrl.trim();
            this.assetName = assetName == null ? "" : assetName.trim();
            this.downloadUrl = downloadUrl == null ? "" : downloadUrl.trim();
            this.assetSha256 = assetSha256 == null ? "" : assetSha256.trim().toLowerCase(Locale.ROOT);
            this.assetSizeBytes = Math.max(0L, assetSizeBytes);
            this.notes = notes == null ? "" : notes;
            this.legacyAsset = legacyAsset;
        }
    }

    private ModuleUpdatePolicy() {
    }

    public static ModeInfo classifyMode(
            boolean legacyLspatchBuild,
            boolean runtimeReported,
            String loaderWireValue,
            String ownerWireValue,
            String reportedFrameworkName,
            String serviceFrameworkName) {
        String reported = sanitizeName(reportedFrameworkName);
        String service = sanitizeName(serviceFrameworkName);
        String effective = !reported.isEmpty() ? reported : service;
        String loader = normalizeToken(loaderWireValue);
        String owner = normalizeToken(ownerWireValue);

        if (legacyLspatchBuild) {
            return new ModeInfo(Mode.LSPATCH_LEGACY, effective);
        }
        if ("host".equals(owner) || "lspatch_integrated".equals(loader)) {
            return new ModeInfo(Mode.LSPATCH_INTEGRATED, effective);
        }
        if ("lspatch_manager".equals(loader)) {
            return new ModeInfo(Mode.LSPATCH_MANAGER, effective);
        }
        String lower = effective.toLowerCase(Locale.ROOT);
        if (lower.contains("lspatch") || lower.contains("npatch")) {
            return new ModeInfo(Mode.LSPATCH_MANAGER, effective);
        }
        if (lower.contains("vector")) {
            return new ModeInfo(Mode.VECTOR, effective);
        }
        if (lower.contains("lsposed")) {
            return new ModeInfo(Mode.LSPOSED, effective);
        }
        if ("lsposed".equals(loader)) {
            return effective.isEmpty()
                    ? new ModeInfo(Mode.LSPOSED_OR_VECTOR, "")
                    : new ModeInfo(Mode.OTHER, effective);
        }
        if (!effective.isEmpty() || runtimeReported) {
            return new ModeInfo(Mode.OTHER, effective);
        }
        return new ModeInfo(Mode.UNOBSERVED, "");
    }

    public static ReleaseInfo parseGitHubRelease(String json, boolean legacyLspatchBuild) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(json);
            if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) {
                return null;
            }
            String tagName = root.optString("tag_name", "").trim();
            String releaseName = root.optString("name", "").trim();
            String versionName = extractVersionName(tagName, releaseName);
            if (versionName.isEmpty()) {
                return null;
            }
            String rawReleaseUrl = root.optString("html_url", "").trim();
            String releaseUrl = isAllowedReleaseUrl(rawReleaseUrl) ? rawReleaseUrl : "";
            String notes = boundText(root.optString("body", "").trim(), MAX_NOTES_LENGTH);

            String assetName = "";
            String downloadUrl = "";
            String assetSha256 = "";
            long assetSizeBytes = 0L;
            boolean legacyAsset = false;
            int versionCode = extractTagVersionCode(tagName);

            JSONArray assets = root.optJSONArray("assets");
            JSONObject chosen = selectApkAsset(assets, legacyLspatchBuild);
            if (chosen != null) {
                assetName = chosen.optString("name", "").trim();
                downloadUrl = chosen.optString("browser_download_url", "").trim();
                assetSizeBytes = Math.max(0L, chosen.optLong("size", 0L));
                assetSha256 = extractSha256Digest(chosen.optString("digest", ""));
                legacyAsset = isLegacyApkName(assetName);
                int assetCode = extractAssetVersionCode(assetName);
                if (assetCode > 0) {
                    versionCode = assetCode;
                }
            } else if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject item = assets.optJSONObject(i);
                    if (item == null) continue;
                    int assetCode = extractAssetVersionCode(item.optString("name", ""));
                    if (assetCode > 0) {
                        versionCode = assetCode;
                        break;
                    }
                }
            }
            return new ReleaseInfo(versionName, versionCode, tagName, releaseUrl,
                    assetName, downloadUrl, assetSha256, assetSizeBytes, notes, legacyAsset);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean isUpdateAvailable(
            int currentVersionCode, String currentVersionName, ReleaseInfo remote) {
        if (remote == null) {
            return false;
        }
        if (remote.versionCode > 0 && currentVersionCode > 0) {
            return remote.versionCode > currentVersionCode;
        }
        return compareVersions(remote.versionName, currentVersionName) > 0;
    }

    public static boolean canDirectInstall(ModeInfo mode, ReleaseInfo remote) {
        if (mode == null || remote == null || !isAllowedDownloadUrl(remote.downloadUrl)) {
            return false;
        }
        if (mode.mode == Mode.LSPATCH_INTEGRATED) {
            return false;
        }
        if (mode.mode == Mode.LSPATCH_LEGACY) {
            return remote.legacyAsset;
        }
        return !remote.legacyAsset;
    }

    public static boolean canDownloadForRepatch(ModeInfo mode, ReleaseInfo remote) {
        return mode != null
                && mode.mode == Mode.LSPATCH_INTEGRATED
                && remote != null
                && !remote.legacyAsset
                && isAllowedDownloadUrl(remote.downloadUrl);
    }

    public static boolean shouldAutoCheck(
            boolean autoCheckEnabled,
            boolean instrumented,
            long nowMs,
            long lastCheckedAtMs,
            long retryAfterMs,
            long intervalMs) {
        if (!autoCheckEnabled || instrumented) {
            return false;
        }
        if (retryAfterMs > nowMs) {
            return false;
        }
        long effectiveInterval = Math.max(MIN_RETRY_AFTER_MS, intervalMs);
        return lastCheckedAtMs <= 0L || nowMs - lastCheckedAtMs >= effectiveInterval;
    }

    public static long parseRateLimitRetryAfterMs(
            long nowMs, String retryAfterHeader, String rateLimitResetHeader, long defaultCooldownMs) {
        Long deltaSeconds = parsePositiveLong(retryAfterHeader);
        if (deltaSeconds != null) {
            return nowMs + clamp(deltaSeconds * 1000L, MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS);
        }
        Long resetEpochSeconds = parsePositiveLong(rateLimitResetHeader);
        if (resetEpochSeconds != null) {
            long deltaMs = resetEpochSeconds * 1000L - nowMs;
            return nowMs + clamp(deltaMs, MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS);
        }
        return nowMs + clamp(defaultCooldownMs, MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS);
    }

    public static boolean isAllowedEndpointUrl(String url) {
        URI uri = parseHttpsUri(url);
        return uri != null
                && uri.getQuery() == null
                && uri.getPath() != null
                && !uri.getPath().isEmpty();
    }

    public static boolean isAllowedReleaseUrl(String url) {
        URI uri = parseHttpsUri(url);
        if (uri == null) return false;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return "github.com".equals(host) || "www.github.com".equals(host);
    }

    public static boolean isAllowedDownloadUrl(String url) {
        URI uri = parseHttpsUri(url);
        if (uri == null) return false;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return "github.com".equals(host)
                || "www.github.com".equals(host)
                || host.endsWith(".githubusercontent.com");
    }

    public static int compareVersions(String left, String right) {
        int[] a = parseVersionParts(left);
        int[] b = parseVersionParts(right);
        if (a.length == 0 || b.length == 0) {
            return 0;
        }
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int av = i < a.length ? a[i] : 0;
            int bv = i < b.length ? b[i] : 0;
            if (av != bv) {
                return Integer.compare(av, bv);
            }
        }
        return 0;
    }

    private static JSONObject selectApkAsset(JSONArray assets, boolean legacyLspatchBuild) {
        if (assets == null) return null;
        JSONObject fallback = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) continue;
            String name = asset.optString("name", "").trim();
            String url = asset.optString("browser_download_url", "").trim();
            if (!name.toLowerCase(Locale.ROOT).endsWith(".apk") || !isAllowedDownloadUrl(url)) {
                continue;
            }
            boolean isLegacy = isLegacyApkName(name);
            if (legacyLspatchBuild != isLegacy) {
                continue;
            }
            if (name.toLowerCase(Locale.ROOT).startsWith("zalo-patch")) {
                return asset;
            }
            if (fallback == null) {
                fallback = asset;
            }
        }
        return fallback;
    }

    private static boolean isLegacyApkName(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).contains("lspatch");
    }

    private static String extractVersionName(String tagName, String releaseName) {
        String candidate = !tagName.isEmpty() ? tagName : releaseName;
        if (candidate.startsWith("v") || candidate.startsWith("V")) {
            candidate = candidate.substring(1);
        }
        Matcher matcher = SEMVER_CORE.matcher(candidate);
        if (matcher.find()) {
            return matcher.group(1);
        }
        if (!releaseName.isEmpty()) {
            Matcher fallback = SEMVER_CORE.matcher(releaseName);
            if (fallback.find()) {
                return fallback.group(1);
            }
        }
        return candidate;
    }

    private static int extractAssetVersionCode(String assetName) {
        if (assetName == null) return 0;
        Matcher matcher = ASSET_BUILD_CODE.matcher(assetName.trim());
        return matcher.find() ? parsePositiveInt(matcher.group(1)) : 0;
    }

    private static int extractTagVersionCode(String tagName) {
        if (tagName == null) return 0;
        Matcher matcher = TAG_BUILD_CODE.matcher(tagName.trim());
        return matcher.find() ? parsePositiveInt(matcher.group(1)) : 0;
    }

    private static String extractSha256Digest(String digest) {
        if (digest == null) return "";
        Matcher matcher = SHA256_DIGEST.matcher(digest.trim());
        return matcher.matches() ? matcher.group(1).toLowerCase(Locale.ROOT) : "";
    }

    private static int[] parseVersionParts(String value) {
        if (value == null || value.trim().isEmpty()) {
            return new int[0];
        }
        Matcher matcher = SEMVER_CORE.matcher(value.trim());
        if (!matcher.find()) {
            return new int[0];
        }
        String[] raw = matcher.group(1).split("\\.");
        int[] parts = new int[raw.length];
        for (int i = 0; i < raw.length; i++) {
            parts[i] = parsePositiveInt(raw[i]);
        }
        return parts;
    }

    private static URI parseHttpsUri(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            URI uri = URI.create(raw.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null
                    || uri.getHost().isEmpty()
                    || uri.getUserInfo() != null
                    || uri.getFragment() != null) {
                return null;
            }
            return uri;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String sanitizeName(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.length() <= 64 ? trimmed : trimmed.substring(0, 64);
    }

    private static String normalizeToken(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String boundText(String text, int maxLength) {
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    private static int parsePositiveInt(String value) {
        try {
            int parsed = Integer.parseInt(value);
            return Math.max(0, parsed);
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static Long parsePositiveLong(String value) {
        if (value == null || value.trim().isEmpty()) return null;
        try {
            long parsed = Long.parseLong(value.trim());
            return parsed > 0L ? parsed : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static long clamp(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }
}
