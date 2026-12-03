package com.ez.zalopatch.xposed.core;

import android.content.Context;

import com.ez.zalopatch.DexKitAnchors;
import com.ez.zalopatch.DexKitVideoAdsFingerprint;
import com.ez.zalopatch.DexKitZinstantFingerprint;
import com.ez.zalopatch.HashUtils;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.SystemProps;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

final class DexKitProfileComparison {
    private DexKitProfileComparison() {
    }

    /**
     * Debug-only comparison entry. When {@code debug.zalopatch.dexkit_compare_apk} names a
     * retained APK and {@code debug.zalopatch.dexkit_compare_version} its versionCode, resolve
     * every anchor against that APK and diff it against the bundled exact profile for that
     * release. Returns true when it ran so the caller skips normal arming. Never touches the
     * cache, the artifact, or hook targets.
     */
    static boolean maybeRunComparison(Context context) {
        String apkPath = systemProperty("debug.zalopatch.dexkit_compare_apk");
        if (apkPath == null || apkPath.isEmpty()) {
            return false;
        }
        long versionCode;
        try {
            versionCode = Long.parseLong(
                    systemProperty("debug.zalopatch.dexkit_compare_version").trim());
        } catch (Throwable ignored) {
            versionCode = 0L;
        }
        try {
            compareAgainstBundledProfile(context, apkPath, versionCode);
        } catch (Throwable throwable) {
            XpLog.e("ZaloPatch: DexKit compare failed", throwable);
        }
        return true;
    }

    static void compareAgainstBundledProfile(Context context, String apkPath, long versionCode) {
        String loadError = DexKitBridgeRunner.ensureLoaded();
        if (loadError != null) {
            XpLog.i("ZaloPatch: DexKit compare unavailable: native_load_failed " + loadError);
            return;
        }
        File apk = new File(apkPath);
        if (!apk.isFile()) {
            XpLog.i("ZaloPatch: DexKit compare unavailable: apk missing " + apkPath);
            return;
        }
        String codeDigest;
        try {
            codeDigest = HashUtils.sha256(apk);
        } catch (Throwable throwable) {
            codeDigest = "";
        }
        ClassLoader targetLoader = context.getClassLoader();
        try {
            File optimized = new File(context.getCodeCacheDir(), "dexkit-compare");
            optimized.mkdirs();
            final ClassLoader parent = context.getClassLoader();
            // Child-first for app code: obfuscated names (e.g. tf1.w) exist in both the
            // installed and the retained release with different members; parent-first would
            // silently reflect the installed class. Framework and shared libs stay parent-first.
            targetLoader = new dalvik.system.DexClassLoader(
                    apkPath, optimized.getAbsolutePath(), null, parent) {
                @Override
                protected Class<?> loadClass(String name, boolean resolve)
                        throws ClassNotFoundException {
                    synchronized (this) {
                        Class<?> cached = findLoadedClass(name);
                        if (cached != null) {
                            return cached;
                        }
                        boolean shared = name.startsWith("java.")
                                || name.startsWith("javax.")
                                || name.startsWith("android.")
                                || name.startsWith("androidx.")
                                || name.startsWith("kotlin.")
                                || name.startsWith("kotlinx.")
                                || name.startsWith("com.google.");
                        if (!shared) {
                            try {
                                Class<?> found = findClass(name);
                                if (resolve) {
                                    resolveClass(found);
                                }
                                return found;
                            } catch (ClassNotFoundException ignored) {
                            }
                        }
                        return super.loadClass(name, resolve);
                    }
                }
            };
        } catch (Throwable ignored) {
        }
        DexKitScanTransport.HostIdentity host = new DexKitScanTransport.HostIdentity(
                versionCode, 0L, apkPath, apk.length(), targetLoader);
        Map<String, DexKitBridgeRunner.QueryResult> results;
        Map<String, DexKitBridgeRunner.QueryResult> stringResults;
        try {
            results = DexKitBridgeRunner.scanMethods(apkPath, DexKitFamilyResolver.familySpecs());
            stringResults = DexKitBridgeRunner.scanStrings(apkPath, DexKitFamilyResolver.stringSpecs());
        } catch (Throwable throwable) {
            XpLog.e("ZaloPatch: DexKit compare scan failed", throwable);
            return;
        }
        boolean retained = DexKitZinstantFingerprint.isRetainedVersion(versionCode);
        Map<String, String> resolved = new LinkedHashMap<>();
        Map<String, String> anchorStatus = new LinkedHashMap<>();
        resolved.putAll(DexKitSystemResolvers.resolveWebview(host, codeDigest, results, retained, anchorStatus));
        resolved.putAll(DexKitSystemResolvers.resolvePasscode(codeDigest, stringResults, retained, anchorStatus));
        resolved.putAll(DexKitSystemResolvers.resolveRemoteConfig(stringResults, anchorStatus));
        resolved.putAll(DexKitSystemResolvers.resolveTelemetry(results, stringResults, anchorStatus));
        resolved.putAll(DexKitBottomTabsResolver.resolve(context, host, anchorStatus, false));
        resolved.putAll(DexKitSystemResolvers.resolveMe(results, anchorStatus));
        resolved.putAll(DexKitInboxResolver.resolve(host, anchorStatus));
        resolved.putAll(DexKitMessagingResolvers.resolveChat(host, results, anchorStatus));
        resolved.putAll(DexKitMessagingResolvers.resolveStoryRequests(results, anchorStatus));
        resolved.putAll(DexKitAdsResolvers.resolveAdtima(apkPath, results, anchorStatus));
        resolved.putAll(DexKitAdsResolvers.resolveStoryAds(DexKitOverlayPreflight.loaderOf(host), results, anchorStatus));
        for (DexKitVideoAdsFingerprint.Route route : DexKitVideoAdsFingerprint.Route.values()) {
            resolved.putAll(DexKitAdsResolvers.resolveVideoAds(host, route, results, anchorStatus));
        }
        JSONObject symbols = SymbolSchema.bundledSymbolsForVersion(context, versionCode);
        int agree = 0;
        int disagree = 0;
        int missing = 0;
        int unprofiled = 0;
        for (DexKitAnchors.Anchor anchor : DexKitAnchors.all()) {
            String actual = resolved.get(anchor.path);
            if (actual == null || actual.isEmpty()) {
                missing++;
                continue;
            }
            String expected = expectedAnchorValue(symbols, anchor.path);
            if (expected.isEmpty()) {
                unprofiled++;
                XpLog.i("ZaloPatch: DexKit compare " + anchor.path
                        + " = " + actual + " (no profile value)");
            } else if (expected.equals(actual) || expected.equals(simpleName(actual))) {
                agree++;
            } else {
                disagree++;
                XpLog.i("ZaloPatch: DexKit compare " + anchor.path
                        + " dexkit=" + actual + " profile=" + expected);
            }
        }
        XpLog.i("ZaloPatch: DexKit compare summary version=" + versionCode
                + " anchors=" + DexKitAnchors.all().size()
                + " agree=" + agree + " disagree=" + disagree
                + " missing=" + missing + " unprofiled=" + unprofiled);
        XpLog.i("ZaloPatch: DexKit compare status " + DexKitFamilyResolver.anchorStatusForLog(anchorStatus));
    }

    /** Ground-truth value for one anchor, mapping flat bottom-tabs leaves onto the nested profile. */
    private static String expectedAnchorValue(JSONObject symbols, String path) {
        if (symbols == null || path == null) {
            return "";
        }
        if (path.startsWith("symbols.bottom_tabs.")) {
            JSONObject bottom = symbols.optJSONObject("bottom_tabs");
            if (bottom == null) {
                return "";
            }
            String leaf = path.substring("symbols.bottom_tabs.".length());
            JSONArray array = bottom.optJSONArray("current_tab_symbols");
            JSONObject definition = array != null && array.length() > 0
                    ? array.optJSONObject(0) : null;
            if (definition != null) {
                if (definition.has(leaf)) {
                    return definition.optString(leaf, "");
                }
                if (leaf.endsWith("_index_field")) {
                    JSONObject index = definition.optJSONObject("index_fields");
                    String role = leaf.substring(0, leaf.length() - "_index_field".length());
                    if (index != null && index.has(role)) {
                        return index.optString(role, "");
                    }
                }
                if (leaf.endsWith("_enabled_field")) {
                    JSONObject enabled = definition.optJSONObject("enabled_fields");
                    String role = leaf.substring(0, leaf.length() - "_enabled_field".length());
                    if (enabled != null && enabled.has(role)) {
                        return enabled.optString(role, "");
                    }
                }
            }
            JSONObject methods = bottom.optJSONObject("current_methods");
            if (methods != null && leaf.endsWith("_method")) {
                String role = leaf.substring(0, leaf.length() - "_method".length());
                if (methods.has(role)) {
                    return methods.optString(role, "");
                }
            }
            return "";
        }
        String[] parts = path.split("\\.");
        Object node = symbols;
        for (int index = 1; index < parts.length; index++) {
            if (!(node instanceof JSONObject)) {
                return "";
            }
            Object value = ((JSONObject) node).opt(parts[index]);
            if (index == parts.length - 1) {
                return value == null ? "" : String.valueOf(value);
            }
            node = value;
        }
        return "";
    }

    /** Method part of a {@code Class#method} descriptor, for profile values that store the name only. */
    private static String simpleName(String descriptor) {
        if (descriptor == null) {
            return "";
        }
        int hash = descriptor.lastIndexOf('#');
        return hash < 0 ? descriptor : descriptor.substring(hash + 1);
    }

    private static String systemProperty(String key) {
        return SystemProps.get(key, "");
    }
}
