package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/** Module-process publication. This class never requests root or hot reloads hooks. */
final class FrameworkConfig {
    private static final Object serviceLock = new Object();
    private static volatile XposedService service;
    private static volatile boolean remoteExpected;

    private FrameworkConfig() {}

    static void initialize(Context context) {
        // A legacy framework has no service; never inherit modern transport expectation.
        if (BuildConfig.LSPATCH) { remoteExpected = false; return; }
        remoteExpected = context.getSharedPreferences("config_transport", Context.MODE_PRIVATE)
                .getBoolean("remote_expected", false);
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(XposedService bound) {
                try {
                    boolean supported = ConfigSnapshot.remoteSupported(bound.getFrameworkProperties(),
                            XposedService.PROP_CAP_REMOTE);
                    synchronized (serviceLock) {
                        remoteExpected = supported;
                        context.getSharedPreferences("config_transport", Context.MODE_PRIVATE).edit()
                                .putBoolean("remote_expected", remoteExpected).apply();
                        service = supported ? bound : null;
                    }
                    if (supported) Log.i("ZaloPatch", "Config service framework=" + bound.getFrameworkName()
                            + " version=" + bound.getFrameworkVersion() + " remote=true");
                    new Thread(() -> refreshState(context), "config-service-sync").start();
                } catch (Throwable error) {
                    Log.i("ZaloPatch", "Config service unavailable " + error.getClass().getSimpleName());
                }
            }
            @Override public void onServiceDied(XposedService dead) {
                synchronized (serviceLock) {
                    if (service == dead) service = null;
                }
            }
        });
    }

    static boolean hasRemoteService() { return service != null; }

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
        for (Settings.Setting<?> setting : Settings.all()) {
            String value = published.values.get(setting.key);
            if (setting.type == Settings.Type.BOOLEAN) {
                if (!SettingsPropertyMirror.writeBoolean(hostPackage, setting.key,
                        Boolean.parseBoolean(value))) return false;
            } else if (setting.type == Settings.Type.INT) {
                if (!SettingsPropertyMirror.writeInt(hostPackage, setting.key,
                        Integer.parseInt(value))) return false;
            }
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
                for (Settings.Setting<?> setting : Settings.all()) {
                    Object value = persisted.get(setting.key);
                    values.put(setting.key, String.valueOf(value == null ? setting.defaultValue : value));
                }
                values.put(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR,
                        NotificationRuleStore.encode(NotificationRuleStore.resolve(null,
                                (String) persisted.get(ModulePreferences.KEY_NOTIFICATION_RULES_PREF))));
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
                    local, snapshot.encode());
        } catch (Throwable error) {
            Log.i("ZaloPatch", "Config publication failed " + error.getClass().getSimpleName());
            return false;
        }
    }

    /** Canonical publication remains the default for existing callers and fixtures. */
    static boolean publishSnapshot(SharedPreferences local, String encoded) {
        return publishSnapshot(ConfigSnapshot.GROUP, local, encoded);
    }

    static boolean publishSnapshot(String group, SharedPreferences local, String encoded) {
        XposedService bound;
        synchronized (serviceLock) {
            bound = service;
            if (bound == null && remoteExpected) return false;
        }
        // commit() is the IPC acknowledgment. A service-library readback may only be local cache.
        return ConfigSnapshot.publish(bound == null ? null
                        : () -> bound.getRemotePreferences(group).edit()
                                .putString(ConfigSnapshot.KEY, encoded).commit(),
                () -> {
                    synchronized (serviceLock) {
                        // A replacement service has not acknowledged this publication.
                        if (service != bound || (bound == null && remoteExpected)) return false;
                        return local.edit().putString(ConfigSnapshot.KEY, encoded).commit();
                    }
                });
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
