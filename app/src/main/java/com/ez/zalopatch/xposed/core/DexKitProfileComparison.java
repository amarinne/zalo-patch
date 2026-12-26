package com.ez.zalopatch.xposed.core;

import android.content.Context;

import com.ez.zalopatch.DexKitAnchors;
import com.ez.zalopatch.DexKitFamilyState;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.SystemProps;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
        String installedApk = context != null && context.getApplicationInfo() != null
                ? context.getApplicationInfo().sourceDir : "";
        ClassLoader targetLoader = context.getClassLoader();
        if (!apkPath.equals(installedApk)) {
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
        }
        DexKitScanTransport.HostIdentity host = new DexKitScanTransport.HostIdentity(
                versionCode, 0L, apkPath, apk.length(),
                DexKitScanTransport.computeHeaderDigest(apkPath), targetLoader);
        DexKitFamilyResolver.ColdScanOutput scan = DexKitFamilyResolver.executeColdScan(
                context, "", host, null, null, null,
                new LinkedHashSet<>(DexKitFamilyState.FAMILIES), System.nanoTime(), false);
        if (!scan.errorKind().isEmpty() || scan.entry() == null) {
            XpLog.i("ZaloPatch: DexKit compare failed error=" + scan.errorKind()
                    + " detail=" + scan.errorDetail());
            return;
        }
        Map<String, String> resolved = new LinkedHashMap<>(scan.entry().extended());
        Map<String, String> rawResolved = scan.rawExtended() != null
                ? scan.rawExtended() : new LinkedHashMap<>();
        if (!scan.entry().adBind().isEmpty()) {
            resolved.put("symbols.zinstant.ad_bind_method", scan.entry().adBind());
        }
        if (!scan.entry().feedBind().isEmpty()) {
            resolved.put("symbols.zinstant.feed_bind_method", scan.entry().feedBind());
        }
        StringBuilder famSummary = new StringBuilder();
        for (Map.Entry<String, DexKitFamilyState.State> item : scan.entry().families().entrySet()) {
            if (famSummary.length() > 0) famSummary.append(' ');
            famSummary.append(item.getKey()).append('=').append(item.getValue().status());
        }
        XpLog.i("ZaloPatch: DexKit compare families (" + scan.durationMs() + "ms) " + famSummary);
        JSONObject symbols = SymbolSchema.bundledSymbolsForVersion(context, versionCode);
        int agree = 0;
        int disagree = 0;
        int missing = 0;
        int unprofiled = 0;
        for (DexKitAnchors.Anchor anchor : DexKitAnchors.all()) {
            String actual = resolved.get(anchor.path());
            String expected = expectedAnchorValue(symbols, anchor.path());
            if (actual == null || actual.isEmpty()) {
                missing++;
                if (!expected.isEmpty()) {
                    String raw = rawResolved.get(anchor.path());
                    XpLog.i("ZaloPatch: DexKit compare MISSING " + anchor.path()
                            + " profile=" + expected
                            + (raw == null || raw.isEmpty() ? "" : " raw=" + raw + " (preflight_dropped)"));
                }
                continue;
            }
            if (expected.isEmpty()) {
                unprofiled++;
                XpLog.i("ZaloPatch: DexKit compare " + anchor.path()
                        + " = " + actual + " (no profile value)");
            } else if (expected.equals(actual) || expected.equals(simpleName(actual))) {
                agree++;
            } else {
                disagree++;
                XpLog.i("ZaloPatch: DexKit compare DISAGREE " + anchor.path()
                        + " dexkit=" + actual + " profile=" + expected);
            }
        }
        XpLog.i("ZaloPatch: DexKit compare summary version=" + versionCode
                + " anchors=" + DexKitAnchors.all().size()
                + " agree=" + agree + " disagree=" + disagree
                + " missing=" + missing + " unprofiled=" + unprofiled);
        XpLog.i("ZaloPatch: DexKit compare status " + scan.anchorStatus());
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
