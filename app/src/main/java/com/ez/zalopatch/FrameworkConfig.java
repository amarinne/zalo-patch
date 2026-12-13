package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArraySet;

import io.github.libxposed.service.HookedTarget;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/** Module-process publication. This class never requests root or hot reloads hooks. */
final class FrameworkConfig {
    static final class ServiceMetadata {
        final boolean serviceBound;
        final int apiVersion;
        final String frameworkName;
        final String frameworkVersion;
        final long frameworkVersionCode;
        final long frameworkProperties;
        final boolean remoteCapability;
        final boolean apiProtectionEnabled;

        ServiceMetadata(boolean serviceBound, int apiVersion, String frameworkName,
                        String frameworkVersion, long frameworkVersionCode,
                        long frameworkProperties) {
            this.serviceBound = serviceBound;
            this.apiVersion = Math.max(0, apiVersion);
            this.frameworkName = frameworkName == null ? "" : frameworkName.trim();
            this.frameworkVersion = frameworkVersion == null ? "" : frameworkVersion.trim();
            this.frameworkVersionCode = Math.max(0L, frameworkVersionCode);
            this.frameworkProperties = frameworkProperties;
            this.remoteCapability = ConfigSnapshot.remoteSupported(
                    frameworkProperties, XposedService.PROP_CAP_REMOTE);
            this.apiProtectionEnabled = (frameworkProperties & XposedService.PROP_RT_API_PROTECTION) != 0L;
        }

        static ServiceMetadata empty() {
            return new ServiceMetadata(false, 0, "", "", 0L, 0L);
        }
    }

    private static final Object serviceLock = new Object();
    private static volatile XposedService service;
    private static volatile XposedService boundService;
    private static volatile boolean remoteExpected;
    private static volatile String serviceFrameworkName = "";
    private static volatile String serviceFrameworkVersion = "";
    private static volatile long serviceFrameworkVersionCode;
    private static volatile int serviceApiVersion;
    private static volatile long serviceFrameworkProperties;
    private static final CopyOnWriteArraySet<Runnable> serviceListeners = new CopyOnWriteArraySet<>();

    private FrameworkConfig() {}

    static void initialize(Context context) {
        SettingsStore.setRemoteTranslationPublisher(FrameworkConfig::publishTranslationLiveRemote);
        HostPackages.setCloneRemovalListener(FrameworkConfig::deleteCloneRemotePreferences);
        // A legacy framework has no service; never inherit modern transport expectation.
        if (BuildConfig.LSPATCH) {
            remoteExpected = false;
            serviceFrameworkName = "";
            serviceFrameworkVersion = "";
            serviceFrameworkVersionCode = 0L;
            serviceApiVersion = 0;
            serviceFrameworkProperties = 0L;
            return;
        }
        SharedPreferences transportPrefs = context.getSharedPreferences(
                "config_transport", Context.MODE_PRIVATE);
        remoteExpected = transportPrefs.getBoolean("remote_expected", false);
        serviceFrameworkName = transportPrefs.getString("framework_name", "");
        serviceFrameworkVersion = transportPrefs.getString("framework_version", "");
        serviceFrameworkVersionCode = transportPrefs.getLong("framework_version_code", 0L);
        serviceApiVersion = transportPrefs.getInt("api_version", 0);
        serviceFrameworkProperties = transportPrefs.getLong("framework_properties", 0L);
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(XposedService bound) {
                try {
                    long props = bound.getFrameworkProperties();
                    boolean supported = ConfigSnapshot.remoteSupported(props,
                            XposedService.PROP_CAP_REMOTE);
                    String boundName = bound.getFrameworkName();
                    String trimmedName = boundName == null ? "" : boundName.trim();
                    String boundVersion = safeFrameworkVersion(bound);
                    long boundVersionCode = safeFrameworkVersionCode(bound);
                    int boundApiVersion = safeApiVersion(bound);
                    synchronized (serviceLock) {
                        boundService = bound;
                        remoteExpected = supported;
                        serviceFrameworkName = trimmedName;
                        serviceFrameworkVersion = boundVersion;
                        serviceFrameworkVersionCode = boundVersionCode;
                        serviceApiVersion = boundApiVersion;
                        serviceFrameworkProperties = props;
                        context.getSharedPreferences("config_transport", Context.MODE_PRIVATE).edit()
                                .putBoolean("remote_expected", remoteExpected)
                                .putString("framework_name", trimmedName)
                                .putString("framework_version", boundVersion)
                                .putLong("framework_version_code", boundVersionCode)
                                .putInt("api_version", boundApiVersion)
                                .putLong("framework_properties", props)
                                .apply();
                        service = supported ? bound : null;
                    }
                    notifyServiceListeners();
                    if (supported) Log.i("ZaloPatch", "Config service framework=" + bound.getFrameworkName()
                            + " version=" + bound.getFrameworkVersion() + " remote=true");
                    new Thread(() -> { refreshState(context); SettingsStore.publishTranslationLive(context); }, "config-service-sync").start();
                } catch (Throwable error) {
                    Log.i("ZaloPatch", "Config service unavailable " + error.getClass().getSimpleName());
                }
            }
            @Override public void onServiceDied(XposedService dead) {
                synchronized (serviceLock) {
                    if (service == dead) service = null;
                    if (boundService == dead) boundService = null;
                }
                notifyServiceListeners();
            }
        });
    }

    static boolean hasRemoteService() { return service != null; }

    static XposedService currentService() {
        XposedService current = boundService;
        return current != null ? current : service;
    }

    static boolean supportsScopeRequests(Context context) {
        if (BuildConfig.LSPATCH) return false;
        XposedService active = currentService();
        if (active == null) return false;
        String name = serviceFrameworkName(context);
        if (name.isEmpty()) {
            try {
                String live = active.getFrameworkName();
                if (live != null) name = live.trim();
            } catch (Throwable ignored) {
            }
        }
        return !RuntimeMode.isLspatchFrameworkName(name);
    }

    static RunningTargetStatus.QueryResult runningTargets(Context context) {
        if (!supportsScopeRequests(context)) {
            return RunningTargetStatus.QueryResult.unavailable();
        }
        XposedService active = currentService();
        if (active == null) {
            return RunningTargetStatus.QueryResult.unavailable();
        }
        try {
            if (active.getApiVersion() < XposedService.API_102) {
                return RunningTargetStatus.QueryResult.unavailable();
            }
            List<HookedTarget> raw = active.getRunningTargets();
            if (raw == null) {
                return RunningTargetStatus.QueryResult.unavailable();
            }
            List<RunningTargetStatus.Target> targets = new ArrayList<>(raw.size());
            for (HookedTarget item : raw) {
                if (item != null) {
                    targets.add(RunningTargetStatus.Target.fromHookedTarget(item));
                }
            }
            return RunningTargetStatus.QueryResult.available(targets);
        } catch (Throwable unavailable) {
            return RunningTargetStatus.QueryResult.unavailable();
        }
    }

    static ServiceMetadata serviceMetadata(Context context) {
        if (BuildConfig.LSPATCH) {
            return ServiceMetadata.empty();
        }
        XposedService active = currentService();
        if (active != null) {
            int api = safeApiVersion(active);
            String name = safeFrameworkName(active);
            String version = safeFrameworkVersion(active);
            long versionCode = safeFrameworkVersionCode(active);
            long props = safeFrameworkProperties(active);
            return new ServiceMetadata(
                    true,
                    api > 0 ? api : serviceApiVersion,
                    !name.isEmpty() ? name : serviceFrameworkName(context),
                    !version.isEmpty() ? version : serviceFrameworkVersion,
                    versionCode > 0L ? versionCode : serviceFrameworkVersionCode,
                    props != 0L ? props : serviceFrameworkProperties);
        }
        if (context == null) {
            return new ServiceMetadata(false, serviceApiVersion, serviceFrameworkName,
                    serviceFrameworkVersion, serviceFrameworkVersionCode, serviceFrameworkProperties);
        }
        SharedPreferences prefs = HostPackages.base(context.getApplicationContext())
                .getSharedPreferences("config_transport", Context.MODE_PRIVATE);
        int api = serviceApiVersion > 0 ? serviceApiVersion : prefs.getInt("api_version", 0);
        String name = serviceFrameworkName(context);
        String version = !serviceFrameworkVersion.isEmpty()
                ? serviceFrameworkVersion : prefs.getString("framework_version", "");
        long versionCode = serviceFrameworkVersionCode > 0L
                ? serviceFrameworkVersionCode : prefs.getLong("framework_version_code", 0L);
        long props = serviceFrameworkProperties != 0L
                ? serviceFrameworkProperties : prefs.getLong("framework_properties", 0L);
        return new ServiceMetadata(false, api, name, version, versionCode, props);
    }

    /**
     * Deletes the remote preference group for a removed clone package. Never touches the base
     * {@link HostPackages#ZALO} group.
     */
    static boolean deleteCloneRemotePreferences(String packageName) {
        if (BuildConfig.LSPATCH || packageName == null || packageName.isEmpty()
                || HostPackages.ZALO.equals(packageName)) {
            return false;
        }
        String group = ConfigSnapshot.remoteGroup(packageName);
        if (ConfigSnapshot.GROUP.equals(group)) {
            return false;
        }
        XposedService active = currentService();
        if (active == null) {
            return false;
        }
        try {
            active.deleteRemotePreferences(group);
            return true;
        } catch (Throwable error) {
            Log.i("ZaloPatch", "Clone remote preference cleanup failed "
                    + error.getClass().getSimpleName());
            return false;
        }
    }

    private static int safeApiVersion(XposedService active) {
        try {
            return Math.max(0, active.getApiVersion());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String safeFrameworkName(XposedService active) {
        try {
            String value = active.getFrameworkName();
            return value == null ? "" : value.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String safeFrameworkVersion(XposedService active) {
        try {
            String value = active.getFrameworkVersion();
            return value == null ? "" : value.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static long safeFrameworkVersionCode(XposedService active) {
        try {
            return Math.max(0L, active.getFrameworkVersionCode());
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static long safeFrameworkProperties(XposedService active) {
        try {
            return active.getFrameworkProperties();
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    static void addServiceListener(Runnable listener) {
        if (listener != null) serviceListeners.add(listener);
    }

    static void removeServiceListener(Runnable listener) {
        if (listener != null) serviceListeners.remove(listener);
    }

    private static void notifyServiceListeners() {
        for (Runnable listener : serviceListeners) {
            try {
                listener.run();
            } catch (Throwable ignored) {
            }
        }
    }

    static String serviceFrameworkName(Context context) {
        String current = serviceFrameworkName;
        if (current != null && !current.isEmpty()) return current;
        if (context == null || BuildConfig.LSPATCH) return "";
        String stored = context.getApplicationContext()
                .getSharedPreferences("config_transport", Context.MODE_PRIVATE)
                .getString("framework_name", "");
        return stored == null ? "" : stored.trim();
    }

    static boolean usesRemoteTransport() { return remoteExpected || service != null; }

    static boolean hasPublishedSnapshot(Context context) {
        return ConfigSnapshot.decode(ModulePreferences.open(context).getString(ConfigSnapshot.KEY, null),
                BuildConfig.VERSION_CODE) != null;
    }

    static synchronized boolean apply(Context context) {
        return publish(context, true);
    }

    static synchronized boolean refreshState(Context context) {
        return publish(context, false);
    }

    static void syncDexKitMirror(Context context) {
        if (HostPackages.renamed(context)) return;
        refreshState(context);
    }

    public static boolean syncProperties(Context context) {
        synchronized (FrameworkConfig.class) {
            if (!apply(context)) return false;
            return usesRemoteTransport() || syncLegacyProperties(context);
        }
    }

    private static boolean syncLegacyProperties(Context context) {
        SharedPreferences prefs = ModulePreferences.open(context);
        ConfigSnapshot published = ConfigSnapshot.decode(prefs.getString(
                ConfigSnapshot.KEY, null), BuildConfig.VERSION_CODE);
        if (published == null) return false;
        String hostPackage = HostPackages.transportHost(context);
        boolean success = true;
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            String value = published.values.get(setting.key());
            boolean written = setting instanceof Tweaks.Toggle
                    ? SettingsPropertyMirror.writeBoolean(hostPackage, setting.key(), Boolean.parseBoolean(value))
                    : (setting instanceof Tweaks.StringSetting
                    ? SettingsPropertyMirror.writeBlob(hostPackage, setting.key(), value)
                    : SettingsPropertyMirror.writeInt(hostPackage, setting.key(), Integer.parseInt(value)));
            if (!written) return false;
        }
        mirrorArtifactStateLegacy(hostPackage, prefs);
        try {
            success &= SettingsPropertyMirror.writeBlob(hostPackage,
                    ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR,
                    published.values.get(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR));
        } catch (Exception ignored) {
            success = false;
        }
        DexKitMirror.syncLegacy(context);
        SymbolCatalogMirror.syncLegacy(context, HostPackages.installedTargetVersionCode(context));
        try {
            success &= SettingsPropertyMirror.writeBlob(hostPackage, ConfigSnapshot.LEGACY_KEY,
                    published.propertySnapshot().encode());
        } catch (Exception invalid) { success = false; }
        return success;
    }

    static void mirrorArtifactStateLegacy(SharedPreferences preferences) {
        mirrorArtifactStateLegacy(null, preferences);
    }

    static void mirrorArtifactStateLegacy(String hostPackage, SharedPreferences preferences) {
        for (String key : ZaloArtifactKeys.ARTIFACT_MIRROR_KEYS) {
            String value = preferences.getString(key, "");
            String mirrored = SettingsPropertyMirror.read(hostPackage, key);
            if (value.equals(mirrored == null ? "" : mirrored)) {
                continue;
            }
            SettingsPropertyMirror.writeOptional(hostPackage, key, value);
        }
    }

    private static boolean publish(Context context, boolean applySettings) {
        try {
            if (applySettings) TweakStore.initialize(context);
            long generation;
            Map<String, ?> persisted;
            synchronized (ModulePreferences.SETTINGS_LOCK) {
                if (!SettingsStore.canPublish(context)) return false;
                generation = SettingsChanges.generation(context);
                persisted = ModulePreferences.open(context).getAll();
            }
            SharedPreferences local = ModulePreferences.open(context);
            String encoded = local.getString(ConfigSnapshot.KEY, null);
            ConfigSnapshot previous = ConfigSnapshot.decode(encoded, BuildConfig.VERSION_CODE);
            if (previous == null) previous = ConfigSnapshot.previous(encoded, BuildConfig.VERSION_CODE);
            // Before snapshots existed, saved settings were already applied when no edits remained.
            if (!applySettings && previous == null && encoded == null
                    && SettingsChanges.pendingCount(context) == 0) applySettings = true;
            // State reconciliation must never publish pending per-toggle changes.
            if (!applySettings && previous == null) return false;
            Map<String, String> values = new TreeMap<>();
            if (applySettings) {
                for (Tweaks.SettingDef setting : Tweaks.ALL) {
                    Object value = persisted.get(setting.key());
                    values.put(setting.key(), String.valueOf(value == null ? setting.defaultValue() : value));
                }
                values.put(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR,
                        NotificationRuleStore.encode(NotificationRuleStore.resolve(null,
                                (String) persisted.get(ModulePreferences.KEY_NOTIFICATION_RULES_PREF))));
                values.put(ModulePreferences.KEY_TRANSLATION_API_MIRROR,
                        TranslationApiConfig.encode(TranslationApiConfig.decode(
                                persisted.get(ModulePreferences.KEY_TRANSLATION_API_PREF) instanceof String
                                        ? (String) persisted.get(ModulePreferences.KEY_TRANSLATION_API_PREF)
                                        : null)));
            } else {
                values.putAll(previous.values);
            }
            values.put(ModulePreferences.KEY_RUNTIME_DISCOVERY_REQUESTED,
                    String.valueOf(Boolean.TRUE.equals(persisted.get(ModulePreferences.KEY_RUNTIME_DISCOVERY_REQUESTED))));
            values.put(ModulePreferences.KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE,
                    String.valueOf(persisted.get(ModulePreferences.KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE) == null
                            ? -1L : persisted.get(ModulePreferences.KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE)));
            for (String key : ZaloArtifactKeys.ARTIFACT_MIRROR_KEYS) {
                Object value = persisted.get(key);
                values.put(key, value instanceof String ? (String) value : "");
            }
            values.putAll(DexKitMirror.snapshot(context));
            // Signed catalog content stays shared under the existing policy; only mutable target
            // state (settings, rules, artifact, DexKit budget) follows the scoped context.
            values.put(SymbolCatalogMirror.MIRROR_KEY, SymbolCatalogMirror.snapshot(
                    HostPackages.base(context), HostPackages.installedTargetVersionCode(context)));
            ConfigSnapshot snapshot = new ConfigSnapshot(values,
                    applySettings || previous.moduleVersion != BuildConfig.VERSION_CODE
                            ? UUID.randomUUID().toString() : previous.id,
                    applySettings ? generation : previous.generation,
                    BuildConfig.VERSION_CODE);
            return publishSnapshot(ConfigSnapshot.remoteGroup(HostPackages.transportHost(context)),
                    local, snapshot.encode(), allowsLocalPublishFallback(context));
        } catch (Throwable error) {
            Log.i("ZaloPatch", "Config publication failed " + error.getClass().getSimpleName());
            return false;
        }
    }

    static boolean allowsLocalPublishFallback(Context context) {
        if (context == null || BuildConfig.LSPATCH) return false;
        String name = serviceFrameworkName(context);
        if (!name.isEmpty()) return RuntimeMode.isLspatchFrameworkName(name);
        return RuntimeEnvironment.lastReportedLoader(context) == RuntimeMode.Loader.LSPATCH_MANAGER;
    }

    static boolean publishSnapshot(SharedPreferences local, String encoded) {
        return publishSnapshot(ConfigSnapshot.GROUP, local, encoded, false);
    }

    static boolean publishSnapshot(String group, SharedPreferences local, String encoded) {
        return publishSnapshot(group, local, encoded, false);
    }

    static boolean publishSnapshot(String group, SharedPreferences local, String encoded, boolean allowLocalFallback) {
        XposedService bound;
        synchronized (serviceLock) {
            bound = service;
            if (bound == null && remoteExpected && !allowLocalFallback) return false;
        }
        // commit() is the IPC acknowledgment. A service-library readback may only be local cache.
        return ConfigSnapshot.publish(bound == null ? null
                        : () -> bound.getRemotePreferences(group).edit().putString(ConfigSnapshot.KEY, encoded).commit(),
                () -> {
                    synchronized (serviceLock) {
                        if (service != bound || (bound == null && remoteExpected && !allowLocalFallback)) return false;
                        return local.edit().putString(ConfigSnapshot.KEY, encoded).commit();
                    }
                });
    }

    private static boolean publishTranslationLiveRemote(String group, String encoded) {
        XposedService bound;
        synchronized (serviceLock) { bound = service; }
        return bound == null || bound.getRemotePreferences(group).edit().putString(ConfigSnapshot.TRANSLATION_KEY, encoded).commit();
    }

    static synchronized void acknowledge(Context context, String snapshotId) {
        ConfigSnapshot published = ConfigSnapshot.decode(ModulePreferences.open(context)
                .getString(ConfigSnapshot.KEY, null), BuildConfig.VERSION_CODE);
        if (published != null && published.id.equals(snapshotId)) {
            // Newer edits do not invalidate evidence of what this process loaded.
            SettingsChanges.acknowledge(context, published);
        }
    }
}
