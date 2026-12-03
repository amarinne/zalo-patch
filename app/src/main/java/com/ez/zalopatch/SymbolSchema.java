package com.ez.zalopatch;

import android.content.Context;
import android.database.Cursor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class SymbolSchema {
    public static final int SUPPORTED_BUNDLE_VERSION = SymbolProfile.SUPPORTED_BUNDLE_VERSION;
    public static final int SUPPORTED_SCHEMA_VERSION = SymbolProfile.SUPPORTED_SCHEMA_VERSION;
    public static final String TARGET_PACKAGE = ModuleIpcContract.TARGET_PACKAGE;
    public static final String MODULE_PACKAGE = ModuleIpcContract.MODULE_PACKAGE;
    public static final String ASSET_NAME = "symbol-schema.json";
    private static volatile SymbolProfile cachedHookSchema;
    private static volatile SymbolProfile exactHookSchema;
    private static volatile long cachedHookVersionCode = Long.MIN_VALUE;
    private static volatile long cachedHookGeneration = Long.MIN_VALUE;
    private static volatile String moduleApkPath;

    private SymbolSchema() {
    }

    public static SymbolProfile active(Context context) {
        context = hookContext(context);
        long installedVersionCode = installedZaloVersionCode(context);
        SymbolProfile bundled = bundledForVersion(context, installedVersionCode);
        SymbolProfile remote = remoteForModule(context, installedVersionCode);
        return SymbolProfileSelection.select(bundled, remote);
    }

    public static SymbolProfile activeForHooks(Context context) {
        context = hookContext(context);
        if (context instanceof android.content.ContextWrapper && HostPackages.renamed(context)
                && isModuleProcess(context)) return active(context);
        long installedVersionCode = installedZaloVersionCode(context);
        long generation = SchemaCacheGeneration.current();
        SymbolProfile cached = cachedHookSchema;
        if (cached != null && cachedHookVersionCode == installedVersionCode
                && cachedHookGeneration == generation) {
            return cached;
        }
        synchronized (SymbolSchema.class) {
            generation = SchemaCacheGeneration.current();
            cached = cachedHookSchema;
            if (cached == null || cachedHookVersionCode != installedVersionCode
                    || cachedHookGeneration != generation) {
                SymbolProfile bundled = bundledForVersion(context, installedVersionCode);
                SymbolProfile remote = HookConfig.hasAuthoritativeSnapshot()
                        && !HostPackages.renamed(context)
                        ? SymbolCatalogMirror.read(installedVersionCode)
                        : remoteFromProvider(context, installedVersionCode);
                if (remote == null) {
                    remote = SymbolCatalogMirror.read(installedVersionCode);
                }
                cached = SymbolProfileSelection.select(bundled, remote);
                exactHookSchema = cached;
                cachedHookSchema = cached;
                cachedHookVersionCode = installedVersionCode;
                cachedHookGeneration = generation;
            }
            return cached;
        }
    }

    public static SymbolProfile activeForProcess(Context context) {
        context = hookContext(context);
        if (isModuleProcess(context)) {
            return active(context);
        }
        return activeForHooks(context);
    }

    static SymbolProfile exactForProcess(Context context) {
        if (isModuleProcess(context)) return active(context);
        activeForHooks(context);
        return exactHookSchema;
    }

    static boolean isModuleProcess(Context context) {
        return HostPackages.isModuleProcess(context);
    }

    public static SymbolProfile bundled(Context context) {
        context = hookContext(context);
        return bundledForVersion(context, installedZaloVersionCode(context));
    }

    public static void invalidate() {
        SchemaCacheGeneration.invalidate();
        cachedHookSchema = null;
        exactHookSchema = null;
        cachedHookVersionCode = Long.MIN_VALUE;
        cachedHookGeneration = Long.MIN_VALUE;
    }

    private static SymbolProfile remoteForModule(Context context, long installedVersionCode) {
        if (context == null || !MODULE_PACKAGE.equals(context.getPackageName())) {
            return null;
        }
        try {
            if (HostPackages.renamed(context)) {
                return selectRemoteEntry(SymbolCatalogCache.load(HostPackages.base(context),
                        installedVersionCode), installedVersionCode);
            }
            android.content.SharedPreferences preferences = ModulePreferences.open(context);
            String storedLightweight = preferences.getString(
                    ZaloArtifactKeys.KEY_LIGHTWEIGHT, "");
            ZaloArtifactIdentity current = ZaloArtifactIdentity.capture(context, false);
            if (!current.lightweightKey.equals(storedLightweight)) {
                return null;
            }
            SymbolCatalogContract.Entry entry = SymbolCatalogCache.load(
                    context, installedVersionCode);
            if (entry == null) return null;
            SymbolProfile active = SymbolProfile.select(entry.profileJson,
                    "Remote catalog " + entry.sequence, installedVersionCode);
            return active.valid ? active : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static SymbolProfile selectRemoteEntry(SymbolCatalogContract.Entry entry, long installedVersionCode) {
        if (entry == null) return null;
        try {
            SymbolProfile active = SymbolProfile.select(entry.profileJson,
                    "Remote catalog " + entry.sequence, installedVersionCode);
            return active.valid ? active : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static SymbolProfile remoteFromProvider(Context context, long installedVersionCode) {
        if (context == null) return null;
        try (Cursor cursor = context.getContentResolver().query(
                ModuleIpcContract.symbolSchemaUri(),
                null, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            int jsonIndex = cursor.getColumnIndex("json");
            int sourceIndex = cursor.getColumnIndex("source");
            int validIndex = cursor.getColumnIndex("valid");
            if (jsonIndex < 0 || validIndex < 0 || cursor.getInt(validIndex) != 1) return null;
            String json = cursor.getString(jsonIndex);
            String source = sourceIndex < 0 ? "Remote catalog" : cursor.getString(sourceIndex);
            if (json == null || source == null || !source.startsWith("Remote catalog")) return null;
            SymbolProfile active = SymbolProfile.select(json, source, installedVersionCode);
            return active.valid ? active : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static SymbolProfile bundledForVersion(Context context, long installedVersionCode) {
        try {
            return SymbolProfile.select(readBundledJson(context), "Bundled", installedVersionCode);
        } catch (Throwable throwable) {
            return SymbolProfile.invalid("Bundled", "",
                    "Bundled schema unavailable: " + throwable.getMessage(), false,
                    installedVersionCode, 0, "");
        }
    }

    static SymbolProfile selectBundledForVersion(Context context, long installedVersionCode) {
        return bundledForVersion(hookContext(context), installedVersionCode);
    }

    public static JSONObject bundledSymbolsForVersion(Context context, long versionCode) {
        try {
            context = hookContext(context);
            JSONArray profiles = new JSONObject(readBundledJson(context))
                    .optJSONArray("profiles");
            if (profiles == null) {
                return null;
            }
            for (int index = 0; index < profiles.length(); index++) {
                JSONObject profile = profiles.optJSONObject(index);
                if (profile == null) {
                    continue;
                }
                JSONObject range = profile.optJSONObject("zalo_version");
                long min = range == null ? -1L : range.optLong("min_code", -1L);
                long max = range == null ? -1L : range.optLong("max_code", -1L);
                if (versionCode > 0L && versionCode >= min && versionCode <= max) {
                    return profile.optJSONObject("symbols");
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static SymbolProfile probeProfileForHooks(Context context) {
        context = hookContext(context);
        try {
            String bundleJson = readBundledJson(context);
            JSONArray profiles = new JSONObject(bundleJson).optJSONArray("profiles");
            if (profiles == null || profiles.length() == 0) {
                return null;
            }
            long newestCode = -1L;
            int newestRevision = Integer.MIN_VALUE;
            for (int index = 0; index < profiles.length(); index++) {
                JSONObject profile = profiles.optJSONObject(index);
                if (profile == null) continue;
                int revision = profile.optInt("schema_revision", Integer.MIN_VALUE);
                JSONObject range = profile.optJSONObject("zalo_version");
                long code = range == null ? -1L : range.optLong("min_code", -1L);
                if (revision > newestRevision && code > 0L) {
                    newestRevision = revision;
                    newestCode = code;
                }
            }
            if (newestCode <= 0L) {
                return null;
            }
            SymbolProfile probe = SymbolProfile.select(bundleJson, "Probe", newestCode);
            return probe.valid ? probe : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static List<SymbolProfile> fallbackProfilesForHooks(Context context,
                                                               long installedVersionCode) {
        context = hookContext(context);
        List<SymbolProfile> candidates = new ArrayList<>();
        try {
            String bundleJson = readBundledJson(context);
            JSONArray profiles = new JSONObject(bundleJson).optJSONArray("profiles");
            if (profiles == null) {
                return candidates;
            }
            List<Long> codes = new ArrayList<>();
            for (int index = 0; index < profiles.length(); index++) {
                JSONObject profile = profiles.optJSONObject(index);
                if (profile == null) continue;
                JSONObject range = profile.optJSONObject("zalo_version");
                long code = range == null ? -1L : range.optLong("min_code", -1L);
                if (code > 0L && code != installedVersionCode && !codes.contains(code)) {
                    codes.add(code);
                }
            }
            orderByVersionDistance(codes, installedVersionCode);
            for (long code : codes) {
                SymbolProfile candidate = SymbolProfile.select(bundleJson, "Fallback profile " + code, code);
                if (candidate.valid) {
                    candidates.add(candidate);
                }
            }
        } catch (Throwable ignored) {
            return candidates;
        }
        return candidates;
    }

    static void orderByVersionDistance(List<Long> codes, long installedVersionCode) {
        Collections.sort(codes, (left, right) -> {
            long leftDistance = Math.abs(left - installedVersionCode);
            long rightDistance = Math.abs(right - installedVersionCode);
            if (leftDistance != rightDistance) {
                return Long.compare(leftDistance, rightDistance);
            }
            return Long.compare(right, left);
        });
    }

    public static void adoptForHooks(SymbolProfile profile, long installedVersionCode) {
        if (profile == null || !profile.valid) {
            return;
        }
        synchronized (SymbolSchema.class) {
            cachedHookSchema = profile;
            cachedHookVersionCode = installedVersionCode;
            cachedHookGeneration = SchemaCacheGeneration.current();
        }
    }

    public static SymbolProfile dexkitOverlayForHooks(String profileJson, long installedVersionCode) {
        return SymbolProfile.parseOverlay(profileJson, installedVersionCode);
    }

    public static void setModuleApkPath(String path) {
        if (path != null && !path.isEmpty() && !path.equals(moduleApkPath)) {
            moduleApkPath = path;
            cachedHookSchema = null;
            exactHookSchema = null;
            cachedHookVersionCode = Long.MIN_VALUE;
            cachedHookGeneration = Long.MIN_VALUE;
        }
    }

    public static void setModuleApkPathFromClassLoader(ClassLoader classLoader) {
        String path = apkPathFromClassLoader(classLoader);
        if (path == null || path.isEmpty()) {
            path = apkPathFromProcMaps();
        }
        setModuleApkPath(path);
    }

    public static String metadataSummary(Context context) {
        SymbolProfile active = active(context);
        StringBuilder summary = new StringBuilder();
        if (active.valid) {
            summary.append(active.source).append(" · schema v")
                    .append(active.schemaVersion).append(".").append(active.schemaRevision)
                    .append(" · exact Zalo ").append(active.minCode);
            if (active.source.startsWith("Bundled")) {
                summary.append(" · ").append(active.profileCount).append(" profiles bundled");
            }
            summary
                    .append(" · ").append(active.string("artifact.verification", "unverified"));
        } else {
            summary.append("Bundled profiles · installed Zalo ")
                    .append(active.installedVersionCode)
                    .append(" · supported ")
                    .append(active.supportedVersionCodes.isEmpty()
                            ? "none" : active.supportedVersionCodes)
                    .append("\n").append(active.validation);
        }
        return summary.toString();
    }

    public static List<ProfileInfo> catalog(Context context) {
        try {
            JSONObject bundle = new JSONObject(readBundledJson(hookContext(context)));
            JSONArray profiles = bundle.optJSONArray("profiles");
            if (profiles == null) return Collections.emptyList();
            ArrayList<ProfileInfo> result = new ArrayList<>();
            for (int index = 0; index < profiles.length(); index++) {
                JSONObject profile = profiles.optJSONObject(index);
                if (profile == null) continue;
                result.add(profileInfo(profile, "Bundled"));
            }
            long installedVersionCode = installedZaloVersionCode(context);
            SymbolProfile remote = remoteForModule(context, installedVersionCode);
            addRemoteProfileIfMissing(result, remote);
            Collections.sort(result, (left, right) -> Long.compare(right.versionCode,
                    left.versionCode));
            return Collections.unmodifiableList(result);
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    private static ProfileInfo profileInfo(JSONObject profile, String source) {
        JSONObject version = profile.optJSONObject("zalo_version");
        JSONObject artifact = profile.optJSONObject("artifact");
        JSONObject symbols = profile.optJSONObject("symbols");
        ArrayList<String> paths = new ArrayList<>();
        collectLeafPaths(symbols, "symbols", paths);
        Collections.sort(paths);
        return new ProfileInfo(
                version == null ? -1L : version.optLong("min_code", -1L),
                profile.optInt("schema_revision", -1),
                artifact == null ? "unverified"
                        : artifact.optString("verification", "unverified"),
                version == null ? "" : version.optString("notes", ""), source, paths);
    }

    static void addRemoteProfileIfMissing(List<ProfileInfo> profiles, SymbolProfile remote) {
        if (profiles == null || remote == null || !remote.valid
                || containsVersion(profiles, remote.minCode)) {
            return;
        }
        profiles.add(profileInfo(remote.root, remote.source));
    }

    private static boolean containsVersion(List<ProfileInfo> profiles, long versionCode) {
        for (ProfileInfo profile : profiles) {
            if (profile.versionCode == versionCode) return true;
        }
        return false;
    }

    private static void collectLeafPaths(JSONObject object, String prefix, List<String> output) {
        if (object == null) return;
        java.util.Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = object.opt(key);
            String path = prefix + "." + key;
            if (value instanceof JSONObject) {
                collectLeafPaths((JSONObject) value, path, output);
            } else if (value instanceof JSONArray) {
                JSONArray array = (JSONArray) value;
                if (array.length() == 0) {
                    output.add(path + " = []");
                } else {
                    for (int index = 0; index < array.length(); index++) {
                        Object item = array.opt(index);
                        if (item instanceof JSONObject) {
                            collectLeafPaths((JSONObject) item,
                                    path + "[" + index + "]", output);
                        } else {
                            output.add(path + "[" + index + "] = " + String.valueOf(item));
                        }
                    }
                }
            } else {
                output.add(path + " = " + String.valueOf(value));
            }
        }
    }

    public static String string(Context context, String path, String fallback) {
        SymbolProfile active = activeForHooks(context);
        return active.valid ? active.string(path, fallback) : "";
    }

    public static ResolvedString stringForHooks(Context context, String path, String fallback) {
        SymbolProfile active = activeForHooks(context);
        if (!active.valid) {
            return new ResolvedString("", "no_compatible_profile", active.source, false);
        }
        String value = active.string(path, "");
        if (!value.isEmpty()) {
            return new ResolvedString(value, sourceKey(active.source), active.source, false);
        }
        SymbolProfile bundled = bundled(context);
        value = bundled.string(path, "");
        if (!value.isEmpty()) {
            return new ResolvedString(value, "bundled_direct", bundled.source, false);
        }
        return new ResolvedString(fallback, "java_fallback", "Java fallback", true);
    }

    private static String sourceKey(String source) {
        if (source == null || source.isEmpty()) {
            return "unknown";
        }
        return source.toLowerCase(java.util.Locale.US).replace(' ', '_');
    }

    public static int integer(Context context, String path, int fallback) {
        SymbolProfile active = activeForHooks(context);
        return active.valid ? active.integer(path, fallback) : fallback;
    }

    public static List<String> strings(Context context, String path, String... fallback) {
        SymbolProfile active = activeForHooks(context);
        if (!active.valid) {
            return new ArrayList<>();
        }
        List<String> values = active.strings(path);
        if (!values.isEmpty()) {
            return values;
        }
        ArrayList<String> defaults = new ArrayList<>();
        if (fallback != null) {
            for (String item : fallback) {
                defaults.add(item);
            }
        }
        return defaults;
    }

    static SymbolProfile select(String json, String source, long installedVersionCode)
            throws JSONException {
        return SymbolProfile.select(json, source, installedVersionCode);
    }

    public static long installedZaloVersionCode(Context context) {
        return HostPackages.installedTargetVersionCode(context);
    }

    private static String readAsset(Context context, String name) throws IOException {
        try (InputStream input = context.getAssets().open(name)) {
            return ByteStreams.readUtf8(input);
        }
    }

    private static String readBundledJson(Context context) throws IOException {
        try {
            if (context != null && MODULE_PACKAGE.equals(context.getPackageName())) {
                return readAsset(context, ASSET_NAME);
            }
        } catch (IOException ignored) {
        }
        Context moduleContext = moduleContext(context);
        if (moduleContext != null) {
            try {
                return readAsset(moduleContext, ASSET_NAME);
            } catch (IOException ignored) {
            }
            try {
                String sourceDir = moduleContext.getApplicationInfo().sourceDir;
                if (sourceDir != null && !sourceDir.isEmpty()) {
                    setModuleApkPath(sourceDir);
                }
            } catch (Throwable ignored) {
            }
        }
        String embeddedJson = BundledSymbolSchemaJson.json();
        if (embeddedJson != null && !embeddedJson.isEmpty()) {
            return embeddedJson;
        }
        String path = moduleApkPath;
        if (path == null || path.isEmpty()) {
            path = apkPathFromClassLoader(SymbolSchema.class.getClassLoader());
            if (path == null || path.isEmpty()) {
                path = apkPathFromProcMaps();
            }
            setModuleApkPath(path);
        }
        if (path == null || path.isEmpty()) {
            throw new IOException("module APK path unavailable");
        }
        try (ZipFile zipFile = new ZipFile(path)) {
            ZipEntry entry = zipFile.getEntry("assets/" + ASSET_NAME);
            if (entry == null) {
                throw new IOException("asset missing from module APK " + path);
            }
            try (InputStream input = zipFile.getInputStream(entry)) {
                return ByteStreams.readUtf8(input);
            }
        } catch (IOException exception) {
            throw new IOException("module=" + path + ", " + exception.getMessage(), exception);
        }
    }

    private static Context moduleContext(Context context) {
        context = hookContext(context);
        if (context == null) {
            return null;
        }
        if (MODULE_PACKAGE.equals(context.getPackageName())) {
            return context;
        }
        try {
            return context.createPackageContext(MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Context hookContext(Context context) {
        return context != null ? context : HookProcessContext.resolve();
    }

    private static String apkPathFromClassLoader(ClassLoader classLoader) {
        if (classLoader == null) {
            return "";
        }
        String text = String.valueOf(classLoader);
        int packageIndex = text.indexOf("com.ez.zalopatch");
        if (packageIndex < 0) {
            return "";
        }
        int apkEnd = text.indexOf(".apk", packageIndex);
        if (apkEnd < 0) {
            return "";
        }
        int start = text.lastIndexOf('"', apkEnd);
        int altStart = text.lastIndexOf(' ', apkEnd);
        start = Math.max(start, altStart);
        if (start < 0) {
            start = text.lastIndexOf('[', apkEnd);
        }
        if (start < 0) {
            start = 0;
        } else {
            start++;
        }
        return text.substring(start, apkEnd + 4);
    }

    private static String apkPathFromProcMaps() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/maps"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int packageIndex = line.indexOf("com.ez.zalopatch");
                if (packageIndex < 0) {
                    continue;
                }
                int apkEnd = line.indexOf(".apk", packageIndex);
                if (apkEnd < 0) {
                    continue;
                }
                int start = line.lastIndexOf(' ', apkEnd);
                return line.substring(start < 0 ? 0 : start + 1, apkEnd + 4);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    public static final class ProfileInfo {
        public final long versionCode;
        public final int schemaRevision;
        public final String verification;
        public final String notes;
        public final String source;
        public final List<String> symbolPaths;

        ProfileInfo(long versionCode, int schemaRevision, String verification, String notes,
                    String source, List<String> symbolPaths) {
            this.versionCode = versionCode;
            this.schemaRevision = schemaRevision;
            this.verification = verification;
            this.notes = notes;
            this.source = source;
            this.symbolPaths = Collections.unmodifiableList(new ArrayList<>(symbolPaths));
        }
    }

    public static final class ResolvedString {
        public final String value;
        public final String source;
        public final String schemaSource;
        public final boolean fallback;

        ResolvedString(String value, String source, String schemaSource, boolean fallback) {
            this.value = value;
            this.source = source;
            this.schemaSource = schemaSource;
            this.fallback = fallback;
        }
    }
}
