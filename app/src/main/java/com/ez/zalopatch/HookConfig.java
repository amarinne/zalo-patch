package com.ez.zalopatch;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import com.ez.zalopatch.xposed.core.XpLog;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class HookConfig {
    private static final Map<String, String> cache = new ConcurrentHashMap<>();
    private static volatile ConfigSnapshot snapshot;
    private static volatile ConfigSnapshot legacySnapshot;
    private static volatile boolean legacySnapshotChecked;
    private static volatile boolean legacySnapshotInvalid;
    private static volatile Map<String, String> legacySettings;
    private static volatile NotificationRuleStore.RuleSet legacyRules;
    private static volatile boolean authoritative;
    private static volatile boolean remoteInitialized;
    private static volatile RemoteConfig remoteConfig;
    private static volatile ConfigSnapshot translationLiveSnapshot;
    private static volatile boolean providerSnapshotChecked;
    private static volatile String snapshotSource = "legacy";
    private static volatile Context moduleContext;
    private static volatile boolean moduleContextUnavailable;
    private static volatile NotificationRuleStore.RuleSet notificationRules;
    private static volatile Boolean hookDebugEnabled;
    private static volatile String hostPackage;

    private HookConfig() {
    }

    public interface RemoteConfig {
        long properties() throws Throwable;
        String readSnapshot() throws Throwable;
        default String readTranslationLiveSnapshot() throws Throwable { return null; }
    }

    /**
     * Fix the hosting package before any snapshot, property or provider lookup. The loader knows
     * the package before an Application context exists, and hot reload must not select the
     * original's group after the process already belongs to a clone.
     */
    public static synchronized void identify(String packageName) {
        String normalized = packageName == null
                || ModuleIpcContract.MODULE_PACKAGE.equals(packageName)
                || "android".equals(packageName)
                || ModuleIpcContract.TARGET_PACKAGE.equals(packageName)
                ? null : packageName;
        if (java.util.Objects.equals(normalized, hostPackage)) return;
        hostPackage = normalized;
        resetScopeState();
    }

    static String hostPackage() { return hostPackage; }

    public static String remoteGroup() {
        return ConfigSnapshot.remoteGroup(hostPackage);
    }

    private static void resetScopeState() {
        cache.clear();
        snapshot = null;
        legacySnapshot = null;
        legacySnapshotChecked = false;
        legacySnapshotInvalid = false;
        legacySettings = null;
        legacyRules = null;
        authoritative = false;
        remoteInitialized = false;
        remoteConfig = null;
        translationLiveSnapshot = null;
        providerSnapshotChecked = false;
        snapshotSource = "legacy";
        notificationRules = null;
        HookProcessContext.clear();
        moduleContext = null;
        moduleContextUnavailable = false;
    }

    public static synchronized void initRemote(RemoteConfig framework) {
        if (remoteInitialized) return;
        remoteInitialized = true;
        try {
            if (ConfigSnapshot.remoteSupported(framework.properties(), 2L)) {
                remoteConfig = framework;
                authoritative = true;
                snapshotSource = "remote-unavailable";
                snapshot = ConfigSnapshot.decode(framework.readSnapshot(), BuildConfig.VERSION_CODE);
                if (snapshot != null) snapshotSource = "framework-remote";
            }
        } catch (Throwable error) {
            // A remote-capable framework must never revive a stale legacy snapshot on IPC failure.
            authoritative = true;
            snapshotSource = "remote-unavailable";
        }
    }

    public static boolean hasAuthoritativeSnapshot() { return authoritative; }

    public static boolean isStandaloneEmbedded() {
        return RuntimeMode.current().isHostOwned();
    }

    public static Map<String, String> loadedSnapshotValues() {
        ConfigSnapshot current = snapshot;
        return current == null ? java.util.Collections.emptyMap() : current.values;
    }

    public static int loadedSnapshotModuleVersion() {
        ConfigSnapshot current = snapshot;
        return current == null ? 0 : current.moduleVersion;
    }

    public static String snapshotSource() { return snapshotSource; }

    public static String snapshotId() {
        return authoritative ? (snapshot == null ? "" : snapshot.id)
                : legacySnapshot == null ? "" : legacySnapshot.id;
    }

    public static String readBlob(String key) {
        if (!authoritative && legacySnapshot != null
                && (NotificationRuleStore.MIRROR_KEY.equals(key)
                || ModulePreferences.KEY_TRANSLATION_API_MIRROR.equals(key))) {
            return legacySnapshot.values.get(key);
        }
        return ConfigSnapshot.value(snapshot, authoritative, key,
                () -> SettingsPropertyMirror.readBlob(hostPackage, key));
    }

    public static void init() {
        loadLegacySnapshot();
        if (hookDebugEnabled == null) {
            synchronized (HookConfig.class) {
                if (hookDebugEnabled == null) {
                    hookDebugEnabled = readDebugEnabled();
                }
            }
        }
    }

    public static synchronized void setAppContext(Context context) {
        if (context != null) {
            Context applicationContext = context.getApplicationContext();
            Context resolved = applicationContext != null ? applicationContext : context;
            identify(resolved.getPackageName());
            HookProcessContext.set(resolved);
            RuntimeMode.Decision mode = RuntimeMode.resolve(resolved);
            if (mode.isHostOwned()) {
                loadEmbeddedSnapshot(resolved);
                reload();
                return;
            }
            boolean lspatchCompanion = mode.hasLspatchEvidence();
            boolean hadUnavailableRemote = authoritative && snapshot == null
                    && "remote-unavailable".equals(snapshotSource);
            if (lspatchCompanion && hadUnavailableRemote) authoritative = false;
            loadProviderSnapshot(lspatchCompanion && authoritative && "framework-remote".equals(snapshotSource));
            if (lspatchCompanion && !authoritative) {
                // Never fall through to un-published ConfigProvider individual setting rows
                // (which return saved drafts) or legacy property mirrors under LSPatch.
                authoritative = true;
                snapshot = null;
                snapshotSource = hadUnavailableRemote
                        ? "remote-unavailable" : "provider-unavailable";
            }
            loadLegacySnapshot();
            reload();
            freezeLegacySettings();
        }
    }

    private static synchronized void loadLegacySnapshot() {
        if (authoritative || legacySnapshotChecked) return;
        legacySnapshotChecked = true;
        String encoded = SettingsPropertyMirror.readBlob(hostPackage, ConfigSnapshot.LEGACY_KEY);
        if (encoded != null
                || SettingsPropertyMirror.hasBlobMarker(hostPackage, ConfigSnapshot.LEGACY_KEY)) {
            legacySnapshot = ConfigSnapshot.decodeProperty(encoded, BuildConfig.VERSION_CODE,
                    SettingsPropertyMirror.readBlob(hostPackage,
                            NotificationRuleStore.MIRROR_KEY));
            legacySnapshotInvalid = legacySnapshot == null;
            snapshotSource = legacySnapshot == null ? "property-unavailable" : "property-snapshot";
        }
    }

    private static synchronized void freezeLegacySettings() {
        if (authoritative || legacySettings != null) return;
        loadLegacySnapshot();
        Map<String, String> loaded = new java.util.HashMap<>();
        Context currentContext = HookProcessContext.get();
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            String value = legacySnapshotInvalid ? null : readValue(currentContext, setting.key());
            loaded.put(setting.key(), value == null ? String.valueOf(setting.defaultValue()) : value);
        }
        legacyRules = legacySnapshotInvalid ? NotificationRuleStore.RuleSet.empty() : notificationRules();
        legacySettings = java.util.Collections.unmodifiableMap(loaded);
    }

    private static synchronized void loadProviderSnapshot(boolean upgradeRemote) {
        if ((!upgradeRemote && authoritative) || providerSnapshotChecked) return;
        providerSnapshotChecked = true;
        Context currentContext = HookProcessContext.get();
        String moduleEncoded = originalHost()
                ? readFromProvider(resolveModuleContext(currentContext), ConfigSnapshot.KEY, "module") : null;
        String targetEncoded = moduleEncoded != null
                ? null : readFromProvider(currentContext, ConfigSnapshot.KEY, "target");
        String encoded = ConfigSnapshot.providerSnapshotFor(hostPackage, moduleEncoded, targetEncoded);
        if (encoded == null) return;
        ConfigSnapshot provider = ConfigSnapshot.decode(encoded, BuildConfig.VERSION_CODE);
        if (upgradeRemote) {
            if (shouldPreferProviderSnapshot(snapshot, provider)) {
                snapshot = provider;
                snapshotSource = "provider-snapshot";
            }
        } else {
            authoritative = true;
            snapshot = provider;
            snapshotSource = provider == null ? "provider-unavailable" : "provider-snapshot";
        }
    }

    static boolean shouldPreferProviderSnapshot(ConfigSnapshot current, ConfigSnapshot provider) {
        return provider != null && (current == null || provider.generation > current.generation);
    }

    private static synchronized void loadEmbeddedSnapshot(Context context) {
        // Integrated mode always owns settings inside the host sandbox; never let a host-local
        // remote service, provider, or property mirror override it.
        ConfigSnapshot embedded = EmbeddedConfig.readPublishedSnapshot(context);
        if (embedded != null) {
            authoritative = true;
            snapshot = embedded;
            snapshotSource = "embedded-snapshot";
        } else {
            authoritative = true;
            snapshot = null;
            snapshotSource = "embedded-default";
        }
    }

    private static boolean originalHost() {
        return hostPackage == null || ModuleIpcContract.TARGET_PACKAGE.equals(hostPackage);
    }

    public static void reload() {
        cache.clear();
        notificationRules = null;
    }

    public static NotificationRuleStore.RuleSet notificationRules() {
        if (!authoritative && !originalHost()
                && (legacySnapshot == null || legacySnapshotInvalid)) {
            return NotificationRuleStore.RuleSet.empty();
        }
        if (!authoritative && legacyRules != null) return legacyRules;
        NotificationRuleStore.RuleSet cached = notificationRules;
        if (cached != null) {
            return cached;
        }
        synchronized (HookConfig.class) {
            cached = notificationRules;
            if (cached == null) {
                String propertyJson = readBlob(
                        NotificationRuleStore.MIRROR_KEY);
                String providerJson = !authoritative && propertyJson == null
                        ? readValue(HookProcessContext.get(), NotificationRuleStore.PREF_KEY) : null;
                cached = NotificationRuleStore.resolve(propertyJson, providerJson);
                notificationRules = cached;
            }
        }
        return cached;
    }

    public static void logStartupSnapshot() {
        if (authoritative) {
            XpLog.i("ZaloPatch: HookConfig snapshot source=" + snapshotSource
                    + " id=" + snapshotId() + " generation="
                    + (snapshot == null ? -1 : snapshot.generation) + " keys="
                    + (snapshot == null ? 0 : snapshot.values.size()));
            return;
        }
        Context context = HookProcessContext.get();
        if (context == null) {
            XpLog.i("ZaloPatch: HookConfig snapshot source=none appContext=false");
            return;
        }
        int count = 0;
        try {
            Context providerContext = resolveModuleContext(context);
            String source = providerContext != null ? "module-provider" : "target-provider";
            if (providerContext == null) {
                providerContext = context;
            }
            Cursor cursor = providerContext.getContentResolver().query(
                    ModuleIpcContract.prefsUri(), null, null, null, null);
            if (cursor != null) {
                try {
                    while (cursor.moveToNext()) {
                        count++;
                    }
                } finally {
                    cursor.close();
                }
            }
            XpLog.i("ZaloPatch: HookConfig snapshot source=" + source + " keys=" + count);
        } catch (Throwable throwable) {
            XpLog.i("ZaloPatch: HookConfig snapshot provider failed: "
                    + throwable.getClass().getSimpleName() + " " + throwable.getMessage());
        }
    }

    public static boolean isEnabled(String key) {
        return "true".equalsIgnoreCase(readValue(HookProcessContext.get(), key));
    }

    public static int getLevel(String key) {
        String value = readValue(HookProcessContext.get(), key);
        if (value == null) {
            return Tweaks.defaultInt(key);
        }
        try {
            return Tweaks.coerceInt(key, Integer.parseInt(value));
        } catch (NumberFormatException ignored) {
            return Tweaks.defaultInt(key);
        }
    }

    public static int getLevel(Context context, String key) {
        String value = readValue(context, key);
        if (value == null) {
            return Tweaks.defaultInt(key);
        }
        try {
            return Tweaks.coerceInt(key, Integer.parseInt(value));
        } catch (NumberFormatException ignored) {
            return Tweaks.defaultInt(key);
        }
    }

    public static boolean getRawBoolean(String key, boolean fallback) {
        String value = readValue(HookProcessContext.get(), key);
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        return fallback;
    }

    public static long getRawLong(String key, long fallback) {
        String value = readValue(HookProcessContext.get(), key);
        if (value == null) return fallback;
        try { return Long.parseLong(value); } catch (NumberFormatException ignored) { return fallback; }
    }

    public static String getRawString(String key, String fallback) {
        String value = readValue(HookProcessContext.get(), key);
        return value == null ? fallback : value;
    }

    public static String getString(String key) { return Tweaks.normalizeString(key, getRawString(key, Tweaks.defaultString(key))); }

    public static ConfigSnapshot refreshTranslationLiveSnapshot() {
        Context ctx = HookProcessContext.get();
        String expectedHost = java.util.Objects.requireNonNullElse(hostPackage, HostPackages.ZALO);
        ConfigSnapshot best = translationLiveSnapshot;
        long floor = snapshot == null ? 0L : snapshot.generation;
        if (RuntimeMode.current().isHostOwned()) {
            best = newerLive(best, EmbeddedConfig.readTranslationLiveSnapshot(ctx), floor);
        } else {
            best = newerLive(best, decodeLive(readRemoteLive(), expectedHost), floor);
            if (ctx != null) {
                String mod = originalHost() ? queryProviderUncached(resolveModuleContext(ctx), ConfigSnapshot.TRANSLATION_KEY) : null;
                String raw = ConfigSnapshot.providerSnapshotFor(hostPackage, mod, mod != null ? null : queryProviderUncached(ctx, ConfigSnapshot.TRANSLATION_KEY));
                best = newerLive(best, decodeLive(raw, expectedHost), floor);
            }
        }
        return translationLiveSnapshot = best;
    }

    public static String liveTranslationValue(String key, String fallback) {
        ConfigSnapshot live = translationLiveSnapshot;
        long floor = snapshot == null ? 0L : snapshot.generation;
        String liveVal = (live != null && live.generation >= floor && Tweaks.isLiveTranslationKey(key)) ? live.values.get(key) : null;
        if (liveVal != null) return liveVal;
        String val = ModulePreferences.KEY_TRANSLATION_API_MIRROR.equals(key) ? readBlob(key) : readValue(HookProcessContext.get(), key);
        return java.util.Objects.requireNonNullElse(val, fallback);
    }

    public static long translationConfigRevision() {
        return Math.max(snapshot == null ? 0L : snapshot.generation, translationLiveSnapshot == null ? 0L : translationLiveSnapshot.generation);
    }

    private static String readRemoteLive() {
        try { return remoteConfig == null ? null : remoteConfig.readTranslationLiveSnapshot(); } catch (Throwable ignored) { return null; }
    }
    private static ConfigSnapshot decodeLive(String raw, String host) { return ConfigSnapshot.decodeTranslationLive(raw, host, BuildConfig.VERSION_CODE); }
    private static ConfigSnapshot newerLive(ConfigSnapshot cur, ConfigSnapshot cand, long floor) {
        return (cand != null && cand.generation >= floor && (cur == null || cand.generation > cur.generation)) ? cand : cur;
    }
    private static String queryProviderUncached(Context context, String key) {
        if (context == null) return null;
        try (Cursor c = context.getContentResolver().query(Uri.withAppendedPath(ModuleIpcContract.prefsUri(), key), null, null, null, null)) {
            int idx = (c != null && c.moveToFirst()) ? c.getColumnIndex("value") : -1;
            return idx >= 0 ? c.getString(idx) : null;
        } catch (Throwable ignored) { return null; }
    }

    private static String readValue(Context context, String key) {
        if (authoritative) return ConfigSnapshot.value(snapshot, true, key, () -> null);
        if (Tweaks.find(key) != null) {
            if (legacySettings != null) return legacySettings.get(key);
            if (legacySnapshot != null) return legacySnapshot.values.get(key);
            if (legacySnapshotInvalid) return null;
            // New isolated targets have no pre-snapshot migration. Saved choices and partial
            // individual property writes cannot stand in for a published startup snapshot.
            if (!originalHost()) return null;
        }
        String cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        String propertyValue = SettingsPropertyMirror.read(hostPackage, key);
        if (propertyValue != null) {
            cache.put(key, propertyValue);
            return propertyValue;
        }
        // LibXposed API 102 modules cannot use XSharedPreferences: the world-readable
        // prefs fallback is gone. Reads before any application context exists use the
        // fail-safe defaults at the call site; once a context exists the module
        // provider is the structured fallback after the property mirror.
        if (context == null) {
            context = HookProcessContext.resolveFallback();
        }
        if (context == null) {
            return null;
        }
        String value = originalHost()
                ? readFromProvider(resolveModuleContext(context), key, "module")
                : null;
        if (value != null) {
            return value;
        }
        return readFromProvider(context, key, "target");
    }

    private static String readFromProvider(Context context, String key, String source) {
        if (context == null) {
            return null;
        }
        try {
            Cursor cursor = context.getContentResolver().query(
                    Uri.withAppendedPath(ModuleIpcContract.prefsUri(), key),
                    null, null, null, null);
            if (cursor == null) {
                return null;
            }
            try {
                int valueIndex = cursor.getColumnIndex("value");
                if (valueIndex >= 0 && cursor.moveToFirst()) {
                    String value = cursor.getString(valueIndex);
                    if (value != null) {
                        cache.put(key, value);
                    }
                    return value;
                }
            } finally {
                cursor.close();
            }
        } catch (Throwable throwable) {
            if (isDebugEnabled()) {
                android.util.Log.i("ZaloPatch", "Provider read failed source=" + source
                        + " key=" + key + " " + throwable.getClass().getSimpleName());
            }
        }
        return null;
    }

    private static Context resolveModuleContext(Context baseContext) {
        Context cached = moduleContext;
        if (cached != null) {
            return cached;
        }
        if (moduleContextUnavailable) {
            return null;
        }
        if (baseContext == null) {
            return null;
        }
        try {
            cached = baseContext.createPackageContext(
                    ModuleIpcContract.MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY);
            moduleContext = cached;
            return cached;
        } catch (Throwable throwable) {
            moduleContextUnavailable = true;
            android.util.Log.i("ZaloPatch", "Module context unavailable: "
                    + throwable.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Dev debug toggle, backed by an Android system property (readable by any app at any time,
     * unlike the prefs/ContentProvider path which is SELinux-blocked / unreliable cross-process).
     * Toggle from the host with no rebuild:
     *     adb shell setprop debug.zalopatch 1   # enable lightweight debug diagnostics
     *     adb shell setprop debug.zalopatch 0   # disable
     * Then restart Zalo. The "debug." prefix is shell-settable without root and survives until
     * reboot. Works at any call site, including process-start.
     */
    public static boolean isDebugEnabled() {
        Boolean cached = hookDebugEnabled;
        return cached != null ? cached : readDebugEnabled();
    }

    /** Reads the live gate for exported diagnostic receivers. */
    public static boolean isDebugCurrentlyEnabled() {
        return readDebugEnabled();
    }

    private static boolean readDebugEnabled() {
        return SystemProps.getBooleanFlag("debug.zalopatch");
    }

    public static Context resolveFallbackContextForHooks() {
        return HookProcessContext.resolve();
    }

    public static Context resolveModuleContextForHooks() {
        Context context = resolveFallbackContextForHooks();
        Context module = resolveModuleContext(context);
        return module != null ? module : context;
    }
}
