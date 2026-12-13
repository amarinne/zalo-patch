package com.ez.zalopatch;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.os.Build;
import android.os.Bundle;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Single authoritative owner of module APK path and installation/runtime mode classification per
 * host process (Decision 21).
 *
 * <p>Resolved once at host startup ({@code Application#attach(base)}, safe when
 * {@code getApplicationContext()} is null) and consumed identically by hook config loading,
 * renamed-clone admission, artifact compatibility, runtime reporting, and the in-Zalo settings
 * entrance. Mode is derived from positive loader/wrapper/framework signals, never from
 * {@code PROP_CAP_REMOTE} advertisements or visibility-filtered package lookups.
 */
public final class RuntimeMode {
    public static final String LSPATCH_METADATA_KEY = "lspatch";
    public static final String NPATCH_METADATA_KEY = "npatch";
    public static final String LSPATCH_CONFIG_ASSET = "lspatch/config.json";
    public static final String NPATCH_CONFIG_ASSET = "npatch/config.json";
    private static final String[] PATCH_CONFIG_ASSETS = {
            LSPATCH_CONFIG_ASSET,
            NPATCH_CONFIG_ASSET
    };
    private static final String LSPATCH_ORIGIN_ZIP_ENTRY = "assets/lspatch/origin.apk";
    private static final String NPATCH_ORIGIN_ZIP_ENTRY = "assets/npatch/origin.apk";

    private static final String[] LSPATCH_CLASSES = {
            "org.lsposed.lspatch.loader.LSPApplication",
            "org.lsposed.lspatch.metaloader.LSPAppComponentFactoryStub",
            "org.lsposed.lspatch.service.ILSPApplicationService",
            "top.nkbe.npatch.loader.LSPApplication",
            "top.nkbe.npatch.metaloader.LSPAppComponentFactoryStub",
            "top.nkbe.npatch.service.RemoteApplicationService",
            "top.nkbe.npatch.service.IntegrApplicationService",
            "top.nkbe.npatch.service.NeoLocalApplicationService"
    };
    private static final String[] LSPOSED_CLASSES = {
            "org.lsposed.lspd.impl.LSPosedBridge",
            "org.lsposed.lspd.nativebridge.NativeAPI",
            "org.lsposed.lspd.nativebridge.HookBridge",
            "org.lsposed.lspd.loader.Main"
    };

    public enum Loader {
        LSPOSED("lsposed"),
        LSPATCH_MANAGER("lspatch_manager"),
        LSPATCH_INTEGRATED("lspatch_integrated"),
        UNKNOWN("unknown");

        public final String wireValue;

        Loader(String wireValue) {
            this.wireValue = wireValue;
        }

        public static Loader parse(String value) {
            if (value == null) return UNKNOWN;
            for (Loader loader : values()) {
                if (loader.wireValue.equalsIgnoreCase(value)) {
                    return loader;
                }
            }
            return UNKNOWN;
        }
    }

    public enum ConfigOwner {
        COMPANION("companion"),
        HOST("host");

        public final String wireValue;

        ConfigOwner(String wireValue) {
            this.wireValue = wireValue;
        }

        public static ConfigOwner parse(String value) {
            return HOST.wireValue.equalsIgnoreCase(value) ? HOST : COMPANION;
        }
    }

    public static final class Signals {
        public final Boolean wrapperMetadataUseManager;
        public final Boolean assetConfigUseManager;
        public final boolean hasLspatchMarker;
        public final boolean hasLsposedMarker;
        public final boolean moduleInsideHostDataDir;
        public final boolean moduleUnderDataApp;
        public final boolean hasStrongLsposedRuntimeEvidence;
        public final boolean hasLspatchFrameworkName;
        public final int frameworkApiVersion;

        public Signals(
                Boolean wrapperMetadataUseManager,
                Boolean assetConfigUseManager,
                boolean hasLspatchMarker,
                boolean hasLsposedMarker,
                boolean moduleInsideHostDataDir,
                boolean moduleUnderDataApp) {
            this(wrapperMetadataUseManager, assetConfigUseManager, hasLspatchMarker,
                    hasLsposedMarker, moduleInsideHostDataDir, moduleUnderDataApp,
                    false, false, 0);
        }

        public Signals(
                Boolean wrapperMetadataUseManager,
                Boolean assetConfigUseManager,
                boolean hasLspatchMarker,
                boolean hasLsposedMarker,
                boolean moduleInsideHostDataDir,
                boolean moduleUnderDataApp,
                boolean hasStrongLsposedRuntimeEvidence,
                boolean hasLspatchFrameworkName,
                int frameworkApiVersion) {
            this.wrapperMetadataUseManager = wrapperMetadataUseManager;
            this.assetConfigUseManager = assetConfigUseManager;
            this.hasLspatchMarker = hasLspatchMarker;
            this.hasLsposedMarker = hasLsposedMarker;
            this.moduleInsideHostDataDir = moduleInsideHostDataDir;
            this.moduleUnderDataApp = moduleUnderDataApp;
            this.hasStrongLsposedRuntimeEvidence = hasStrongLsposedRuntimeEvidence;
            this.hasLspatchFrameworkName = hasLspatchFrameworkName;
            this.frameworkApiVersion = Math.max(0, frameworkApiVersion);
        }
    }

    public static final class Decision {
        public final Loader loader;
        public final ConfigOwner owner;
        public final String evidence;

        public Decision(Loader loader, ConfigOwner owner, String evidence) {
            this.loader = loader == null ? Loader.UNKNOWN : loader;
            this.owner = owner == null ? ConfigOwner.COMPANION : owner;
            this.evidence = evidence == null ? "" : evidence;
        }

        public boolean isHostOwned() {
            return owner == ConfigOwner.HOST;
        }

        public boolean isLspatch() {
            return loader == Loader.LSPATCH_MANAGER || loader == Loader.LSPATCH_INTEGRATED;
        }

        /** True when any positive LSPatch signal was observed, even if mode fell back to UNKNOWN. */
        public boolean hasLspatchEvidence() {
            return isLspatch()
                    || "lspatch_marker_without_config".equals(evidence)
                    || "conflicting_lspatch_useManager".equals(evidence);
        }
    }

    private static final Decision DEFAULT_UNKNOWN =
            new Decision(Loader.UNKNOWN, ConfigOwner.COMPANION, "uninitialized");
    private static volatile Decision frozen;
    private static volatile String moduleApkPath = "";
    private static volatile boolean authoritativeModuleApkPath;
    private static volatile String frameworkName = "";
    private static volatile int frameworkApiVersion;

    private RuntimeMode() {
    }

    /**
     * Records the authoritative framework-supplied module APK path ({@code sourceDir} or legacy
     * {@code StartupParam.modulePath}). Always takes precedence over classloader/maps scraping.
     */
    public static synchronized boolean setModuleApkPath(String path) {
        if (path == null || path.isEmpty() || !path.startsWith("/")) {
            return false;
        }
        boolean changed = !path.equals(moduleApkPath);
        moduleApkPath = path;
        authoritativeModuleApkPath = true;
        return changed;
    }

    /**
     * Fallback-only module APK path discovery from the module classloader (or {@code /proc/self/maps}).
     * Never overwrites an authoritative framework-supplied path and rejects malformed/non-file paths.
     */
    public static synchronized boolean setModuleApkPathFallbackFromClassLoader(
            ClassLoader classLoader) {
        if (authoritativeModuleApkPath && !moduleApkPath.isEmpty()) {
            return false;
        }
        String candidate = parseApkPathFromClassLoaderText(
                classLoader == null ? null : String.valueOf(classLoader));
        if (!isExistingAbsoluteFile(candidate)) {
            candidate = apkPathFromProcMaps();
        }
        if (!isExistingAbsoluteFile(candidate)) {
            return false;
        }
        boolean changed = !candidate.equals(moduleApkPath);
        moduleApkPath = candidate;
        return changed;
    }

    public static String moduleApkPath() {
        String current = moduleApkPath;
        if (current != null && !current.isEmpty()) {
            return current;
        }
        setModuleApkPathFallbackFromClassLoader(RuntimeMode.class.getClassLoader());
        return moduleApkPath;
    }

    /** Records framework identity supplied by the modern or legacy entry point. */
    public static synchronized void setFrameworkEvidence(String name, int apiVersion) {
        frameworkName = name == null ? "" : name.trim();
        frameworkApiVersion = Math.max(0, apiVersion);
    }

    public static String frameworkName() {
        return frameworkName;
    }

    public static int frameworkApiVersion() {
        return frameworkApiVersion;
    }

    /** Returns the frozen process decision, or a fail-closed COMPANION default before resolve. */
    public static Decision current() {
        Decision decision = frozen;
        return decision != null ? decision : DEFAULT_UNKNOWN;
    }

    public static boolean isResolved() {
        return frozen != null;
    }

    /** Resolves and freezes the process decision once (idempotent on repeated calls). */
    public static synchronized Decision resolve(Context hostContext) {
        if (frozen != null) {
            return frozen;
        }
        Signals signals = collectSignals(hostContext, moduleApkPath(),
                frameworkName, frameworkApiVersion);
        frozen = classify(signals);
        return frozen;
    }

    /** Re-evaluates and freezes (used on hot reload or explicit test setup). */
    public static synchronized Decision resolveFresh(Context hostContext) {
        Signals signals = collectSignals(hostContext, moduleApkPath(),
                frameworkName, frameworkApiVersion);
        frozen = classify(signals);
        return frozen;
    }

    static synchronized void resetForTests() {
        frozen = null;
        moduleApkPath = "";
        authoritativeModuleApkPath = false;
        frameworkName = "";
        frameworkApiVersion = 0;
    }

    /** Pure-JVM mode classification from positive loader, wrapper, and framework signals. */
    public static Decision classify(Signals signals) {
        if (signals == null) {
            return new Decision(Loader.UNKNOWN, ConfigOwner.COMPANION, "null_signals");
        }
        if (signals.wrapperMetadataUseManager != null
                && signals.assetConfigUseManager != null
                && !signals.wrapperMetadataUseManager.equals(signals.assetConfigUseManager)) {
            return new Decision(Loader.UNKNOWN, ConfigOwner.COMPANION,
                    "conflicting_lspatch_useManager");
        }
        if (signals.wrapperMetadataUseManager != null) {
            return signals.wrapperMetadataUseManager
                    ? new Decision(Loader.LSPATCH_MANAGER, ConfigOwner.COMPANION,
                            "wrapper_metadata:useManager=true")
                    : new Decision(Loader.LSPATCH_INTEGRATED, ConfigOwner.HOST,
                            "wrapper_metadata:useManager=false");
        }
        if (signals.assetConfigUseManager != null) {
            return signals.assetConfigUseManager
                    ? new Decision(Loader.LSPATCH_MANAGER, ConfigOwner.COMPANION,
                            "asset_config:useManager=true")
                    : new Decision(Loader.LSPATCH_INTEGRATED, ConfigOwner.HOST,
                            "asset_config:useManager=false");
        }
        if (signals.hasLspatchMarker || signals.hasLspatchFrameworkName) {
            if (signals.moduleInsideHostDataDir) {
                return new Decision(Loader.LSPATCH_INTEGRATED, ConfigOwner.HOST,
                        "lspatch_marker+module_in_host_data_dir");
            }
            if (signals.moduleUnderDataApp) {
                return new Decision(Loader.LSPATCH_MANAGER, ConfigOwner.COMPANION,
                        "lspatch_marker+module_in_data_app");
            }
            return new Decision(Loader.UNKNOWN, ConfigOwner.COMPANION,
                    "lspatch_marker_without_config");
        }
        if (signals.moduleInsideHostDataDir) {
            return new Decision(Loader.LSPATCH_INTEGRATED, ConfigOwner.HOST,
                    "module_in_host_data_dir");
        }
        if (signals.hasLsposedMarker) {
            return new Decision(Loader.LSPOSED, ConfigOwner.COMPANION, "lsposed_marker");
        }
        if (signals.hasStrongLsposedRuntimeEvidence) {
            return new Decision(Loader.LSPOSED, ConfigOwner.COMPANION, "lsposed_runtime_evidence");
        }
        if (signals.moduleUnderDataApp) {
            return new Decision(Loader.LSPOSED, ConfigOwner.COMPANION, "module_in_data_app");
        }
        if (signals.frameworkApiVersion >= 100) {
            return new Decision(Loader.LSPOSED, ConfigOwner.COMPANION,
                    "libxposed_api_" + signals.frameworkApiVersion);
        }
        return new Decision(Loader.UNKNOWN, ConfigOwner.COMPANION, "no_loader_signals");
    }

    /**
     * Parses a module APK path out of {@code ClassLoader#toString()} output, including formats
     * like {@code LspModuleClassLoader[module=/data/app/.../base.apk, ...]} and standard
     * {@code PathClassLoader[DexPathList[[zip file "/data/app/.../base.apk"],...]]}.
     * Always returns an absolute path starting with {@code /}, or empty string if absent.
     */
    public static String parseApkPathFromClassLoaderText(String text) {
        if (text == null || text.isEmpty()) return "";
        int packageIndex = text.indexOf(ModuleIpcContract.MODULE_PACKAGE);
        if (packageIndex < 0) return "";
        int apkEnd = text.indexOf(".apk", packageIndex);
        if (apkEnd < 0) return "";
        int start = apkEnd;
        while (start > 0 && !isPathDelimiter(text.charAt(start - 1))) start--;
        String candidate = text.substring(start, apkEnd + 4).trim();
        return candidate.startsWith("/") ? candidate : "";
    }

    /** Decodes LSPatch's base64 manifest metadata value into its useManager flag, if present. */
    public static Boolean decodeLspatchMetadataUseManager(String base64Value) {
        if (base64Value == null || base64Value.trim().isEmpty()) {
            return null;
        }
        try {
            byte[] decoded = Base64.getMimeDecoder().decode(base64Value.trim());
            return parseUseManagerJson(new String(decoded, StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Boolean parseUseManagerJson(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            JSONObject obj = new JSONObject(json);
            if (!obj.has("useManager")) {
                return null;
            }
            return obj.getBoolean("useManager");
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isModulePathInsideHostDataDir(String apkPath, String hostDataDir) {
        if (apkPath == null || apkPath.isEmpty()
                || hostDataDir == null || hostDataDir.isEmpty()) {
            return false;
        }
        String normalizedApk = canonicalizeDataPath(apkPath);
        String normalizedDir = canonicalizeDataPath(hostDataDir);
        if (!normalizedDir.endsWith("/")) {
            normalizedDir = normalizedDir + "/";
        }
        return normalizedApk.startsWith(normalizedDir);
    }

    public static boolean isModulePathUnderDataApp(String apkPath) {
        return apkPath != null && apkPath.startsWith("/data/app/");
    }

    static boolean hasStrongLsposedEvidence(String name, String... runtimeEvidence) {
        if (name != null) {
            String lower = name.toLowerCase(Locale.US);
            if (!isLspatchFrameworkName(name)
                    && (lower.contains("lsposed") || lower.contains("vector"))) {
                return true;
            }
        }
        if (runtimeEvidence == null) {
            return false;
        }
        for (String item : runtimeEvidence) {
            String value = item == null ? "" : item.toLowerCase(Locale.US);
            if (value.contains("org.lsposed.lspd.")
                    || value.contains("/data/adb/lspd/")
                    || value.contains("/data/adb/modules/zygisk_lsposed/")
                    || value.contains("/data/adb/modules/lsposed/")
                    || value.contains("lspd.dex")) {
                return true;
            }
        }
        return false;
    }

    static boolean isLspatchFrameworkName(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.US);
        return lower.contains("lspatch") || lower.contains("npatch");
    }

    static Signals collectSignals(
            Context context, String apkPath, String fwName, int apiVersion) {
        boolean lspatchName = isLspatchFrameworkName(fwName);
        if (context == null) {
            boolean strongLsposed = hasStrongLsposedEvidence(fwName);
            return new Signals(null, null, false, false, false,
                    isModulePathUnderDataApp(apkPath), strongLsposed, lspatchName, apiVersion);
        }
        Context app = context.getApplicationContext();
        Context safe = app != null ? app : context;

        String packageName = safePackageName(safe);
        ApplicationInfo liveInfo = safeApplicationInfo(safe);
        ApplicationInfo wrapperInfo = queryWrapperApplicationInfo(safe, packageName);
        ApplicationInfo effectiveInfo = wrapperInfo != null ? wrapperInfo : liveInfo;

        Boolean wrapperUseManager = readWrapperMetadataUseManager(wrapperInfo, liveInfo);
        Boolean assetUseManager = readAssetConfigUseManager(safe, wrapperInfo, liveInfo);
        boolean definitiveConfig = wrapperUseManager != null || assetUseManager != null;
        boolean lspatchMarker = !definitiveConfig && hasLspatchMarker(safe, packageName, effectiveInfo);
        boolean lsposedMarker = !definitiveConfig && hasAnyClass(LSPOSED_CLASSES, safe);
        boolean strongLsposed = !definitiveConfig
                && hasStrongLsposedEvidence(fwName, runtimeClassLoaderEvidence(safe));

        String dataDir = effectiveInfo == null ? null : effectiveInfo.dataDir;
        if ((dataDir == null || dataDir.isEmpty()) && liveInfo != null) {
            dataDir = liveInfo.dataDir;
        }
        boolean insideHostDataDir = isModulePathInsideHostDataDir(apkPath, dataDir);
        boolean underDataApp = isModulePathUnderDataApp(apkPath);

        return new Signals(
                wrapperUseManager,
                assetUseManager,
                lspatchMarker,
                lsposedMarker,
                insideHostDataDir,
                underDataApp,
                strongLsposed,
                lspatchName,
                apiVersion);
    }

    private static String canonicalizeDataPath(String path) {
        if (path.startsWith("/data/data/")) {
            return "/data/user/0/" + path.substring("/data/data/".length());
        }
        return path;
    }

    private static boolean isExistingAbsoluteFile(String path) {
        if (path == null || !path.startsWith("/")) {
            return false;
        }
        try {
            return new File(path).isFile();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String apkPathFromProcMaps() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/maps"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int packageIndex = line.indexOf(ModuleIpcContract.MODULE_PACKAGE);
                if (packageIndex < 0) {
                    continue;
                }
                int slashIndex = line.indexOf('/');
                int apkEnd = line.indexOf(".apk", packageIndex);
                if (slashIndex >= 0 && apkEnd > slashIndex) {
                    String candidate = line.substring(slashIndex, apkEnd + 4).trim();
                    if (isExistingAbsoluteFile(candidate)) {
                        return candidate;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String safePackageName(Context context) {
        try {
            return context.getPackageName();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static ApplicationInfo safeApplicationInfo(Context context) {
        try {
            return context.getApplicationInfo();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static ApplicationInfo queryWrapperApplicationInfo(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return null;
        }
        try {
            PackageManager pm = context.getPackageManager();
            if (pm == null) {
                return null;
            }
            return pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Boolean readWrapperMetadataUseManager(
            ApplicationInfo wrapperInfo, ApplicationInfo liveInfo) {
        Boolean fromWrapper = readMetadataFromInfo(wrapperInfo);
        if (fromWrapper != null) {
            return fromWrapper;
        }
        return readMetadataFromInfo(liveInfo);
    }

    private static Boolean readMetadataFromInfo(ApplicationInfo info) {
        if (info == null) {
            return null;
        }
        Bundle meta = info.metaData;
        if (meta == null) {
            return null;
        }
        try {
            Boolean fromLspatch = decodeLspatchMetadataUseManager(meta.getString(LSPATCH_METADATA_KEY));
            if (fromLspatch != null) {
                return fromLspatch;
            }
            return decodeLspatchMetadataUseManager(meta.getString(NPATCH_METADATA_KEY));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Boolean readAssetConfigUseManager(
            Context context, ApplicationInfo wrapperInfo, ApplicationInfo liveInfo) {
        if (wrapperInfo != null && wrapperInfo.sourceDir != null) {
            Boolean fromWrapperZip = readAssetFromApkZip(wrapperInfo.sourceDir);
            if (fromWrapperZip != null) {
                return fromWrapperZip;
            }
        }
        if (liveInfo != null && liveInfo.sourceDir != null
                && (wrapperInfo == null || !liveInfo.sourceDir.equals(wrapperInfo.sourceDir))) {
            Boolean fromLiveZip = readAssetFromApkZip(liveInfo.sourceDir);
            if (fromLiveZip != null) {
                return fromLiveZip;
            }
        }
        for (String asset : PATCH_CONFIG_ASSETS) {
            try (InputStream input = context.getAssets().open(asset)) {
                Boolean parsed = parseUseManagerJson(ByteStreams.readUtf8(input));
                if (parsed != null) {
                    return parsed;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    static Boolean readAssetFromApkZip(String apkPath) {
        if (apkPath == null || apkPath.isEmpty()) {
            return null;
        }
        try (ZipFile zip = new ZipFile(apkPath)) {
            for (String asset : PATCH_CONFIG_ASSETS) {
                ZipEntry entry = zip.getEntry("assets/" + asset);
                if (entry == null) {
                    continue;
                }
                try (InputStream input = zip.getInputStream(entry)) {
                    Boolean parsed = parseUseManagerJson(ByteStreams.readUtf8(input));
                    if (parsed != null) {
                        return parsed;
                    }
                }
            }
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean hasLspatchMarker(
            Context context, String pkg, ApplicationInfo info) {
        if (info != null) {
            if (startsWithLspatch(info.className)) {
                return true;
            }
            if (Build.VERSION.SDK_INT >= 28 && startsWithLspatch(info.appComponentFactory)) {
                return true;
            }
        }
        if (pkg != null && !pkg.isEmpty()) {
            try {
                PackageManager pm = context.getPackageManager();
                if (pm != null) {
                    PackageInfo pkgInfo = pm.getPackageInfo(pkg, PackageManager.GET_PROVIDERS);
                    if (pkgInfo != null && pkgInfo.providers != null) {
                        for (ProviderInfo provider : pkgInfo.providers) {
                            if (provider.authority != null
                                    && (provider.authority.contains("lspatch.documents")
                                            || provider.authority.contains("npatch.documents"))) {
                                return true;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return hasAnyClass(LSPATCH_CLASSES, context);
    }

    static boolean startsWithLspatch(String value) {
        return value != null
                && (value.startsWith("org.lsposed.lspatch.") || value.startsWith("top.nkbe.npatch."));
    }

    private static boolean hasAnyClass(String[] names, Context context) {
        ClassLoader[] loaders = runtimeClassLoaders(context);
        for (String name : names) {
            for (ClassLoader loader : loaders) {
                if (loader == null) {
                    continue;
                }
                try {
                    Class.forName(name, false, loader);
                    return true;
                } catch (Throwable ignored) {
                }
            }
        }
        return false;
    }

    private static String[] runtimeClassLoaderEvidence(Context context) {
        ClassLoader[] loaders = runtimeClassLoaders(context);
        String[] evidence = new String[loaders.length * 2];
        int index = 0;
        for (ClassLoader loader : loaders) {
            if (loader == null) {
                continue;
            }
            try {
                evidence[index++] = bounded(loader.getClass().getName(), 256);
            } catch (Throwable ignored) {
            }
            try {
                evidence[index++] = bounded(String.valueOf(loader), 512);
            } catch (Throwable ignored) {
            }
        }
        return evidence;
    }

    private static ClassLoader[] runtimeClassLoaders(Context context) {
        return new ClassLoader[]{
                RuntimeMode.class.getClassLoader(),
                safeClassLoader(context),
                Thread.currentThread().getContextClassLoader(),
                ClassLoader.getSystemClassLoader()
        };
    }

    private static String bounded(String value, int maxLength) {
        if (value == null) return "";
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    /**
     * Resolves the APK containing real host DEX files. Under LSPatch, PackageManager's sourceDir
     * points to the thin wrapper APK while real DEX code lives in the extracted origin.apk mounted
     * into the process's live ApplicationInfo and ClassLoader.
     */
    public static String resolveHostDexApkPath(Context context, String pmSourceDir) {
        String liveDir = null;
        String loaderText = null;
        if (context != null) {
            ApplicationInfo liveInfo = safeApplicationInfo(context);
            if (liveInfo != null) liveDir = liveInfo.sourceDir;
            ClassLoader loader = safeClassLoader(context);
            if (loader != null) loaderText = String.valueOf(loader);
        }
        return resolveHostDexApkPath(pmSourceDir, liveDir, loaderText, current().hasLspatchEvidence());
    }

    static String resolveHostDexApkPath(
            String pmSourceDir, String liveSourceDir, String classLoaderText, boolean lspatchHint) {
        String base = java.util.Objects.toString(pmSourceDir, "");
        boolean liveDiffers = liveSourceDir != null && !liveSourceDir.isEmpty()
                && !liveSourceDir.equals(base);
        if (!lspatchHint && !liveDiffers) return base;
        boolean wrapped = !base.isEmpty()
                && (hasZipEntry(base, LSPATCH_ORIGIN_ZIP_ENTRY)
                        || hasZipEntry(base, NPATCH_ORIGIN_ZIP_ENTRY));
        if (liveDiffers && isExistingAbsoluteFile(liveSourceDir) && (lspatchHint || wrapped)) {
            return liveSourceDir;
        }
        if (wrapped) {
            String fromLoader = parseOriginApkPathFromClassLoaderText(classLoaderText, base);
            if (isExistingAbsoluteFile(fromLoader)) return fromLoader;
        }
        return base;
    }

    static String parseOriginApkPathFromClassLoaderText(String text, String excludePath) {
        if (text == null || text.isEmpty()) return "";
        String fallback = "";
        for (int pos = 0; (pos = text.indexOf(".apk", pos)) >= 0; pos += 4) {
            int start = pos;
            while (start > 0 && !isPathDelimiter(text.charAt(start - 1))) start--;
            String candidate = text.substring(start, pos + 4).trim();
            if (!candidate.startsWith("/") || candidate.equals(excludePath)
                    || candidate.contains(ModuleIpcContract.MODULE_PACKAGE)) continue;
            String lower = candidate.toLowerCase(Locale.US);
            if (lower.contains("/lspatch/")
                    || lower.contains("/npatch/")
                    || lower.contains("/cache/code_cache/")
                    || lower.contains("origin")) return candidate;
            if (fallback.isEmpty()) fallback = candidate;
        }
        return fallback;
    }

    private static boolean isPathDelimiter(char ch) {
        return ch == '"' || ch == '\'' || ch == ' ' || ch == '[' || ch == '('
                || ch == '=' || ch == ':' || ch == ',';
    }

    private static boolean hasZipEntry(String apkPath, String entryName) {
        if (!isExistingAbsoluteFile(apkPath)) return false;
        try (ZipFile zip = new ZipFile(apkPath)) {
            return zip.getEntry(entryName) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static ClassLoader safeClassLoader(Context context) {
        try {
            return context.getClassLoader();
        } catch (Throwable ignored) {
            return null;
        }
    }
}
