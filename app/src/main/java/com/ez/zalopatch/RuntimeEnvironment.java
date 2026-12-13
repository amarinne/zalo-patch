package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/** Module-private record of the runtime that actually loaded the hook. */
public final class RuntimeEnvironment {
    private static final String PREFS = "runtime_environment_v1";
    private static final String KEY_REPORTED = "reported";
    private static final String KEY_FRAMEWORK = "framework";
    private static final String KEY_FRAMEWORK_NAME = "framework_name";
    private static final String KEY_RUNTIME_MODE = "runtime_mode";
    private static final String KEY_CONFIG_OWNER = "config_owner";
    private static final String KEY_RUNTIME_EVIDENCE = "runtime_evidence";
    private static final String KEY_MODULE_VERSION = "module_version";
    private static final String KEY_ZALO_VERSION = "zalo_version";
    private static final String KEY_UPDATED_AT = "updated_at";

    public enum Framework {
        LSPOSED,
        LSPATCH,
        UNKNOWN;

        public String value() {
            return name().toLowerCase(Locale.US);
        }

        public static Framework fromLoader(RuntimeMode.Loader loader) {
            if (loader == null) return UNKNOWN;
            if (loader == RuntimeMode.Loader.LSPOSED) return LSPOSED;
            if (loader == RuntimeMode.Loader.LSPATCH_MANAGER
                    || loader == RuntimeMode.Loader.LSPATCH_INTEGRATED) {
                return LSPATCH;
            }
            return UNKNOWN;
        }
    }

    public static final class Snapshot {
        public final boolean reported;
        public final Framework framework;
        public final String frameworkName;
        public final RuntimeMode.Loader loader;
        public final RuntimeMode.ConfigOwner owner;
        public final String evidence;
        public final int moduleVersionCode;
        public final long zaloVersionCode;
        public final long updatedAtMs;

        Snapshot(boolean reported, Framework framework, RuntimeMode.Loader loader,
                 RuntimeMode.ConfigOwner owner, String evidence,
                 int moduleVersionCode, long zaloVersionCode, long updatedAtMs) {
            this(reported, framework, "", loader, owner, evidence,
                    moduleVersionCode, zaloVersionCode, updatedAtMs);
        }

        Snapshot(boolean reported, Framework framework, String frameworkName,
                 RuntimeMode.Loader loader, RuntimeMode.ConfigOwner owner, String evidence,
                 int moduleVersionCode, long zaloVersionCode, long updatedAtMs) {
            this.reported = reported;
            this.framework = framework == null ? Framework.UNKNOWN : framework;
            this.frameworkName = frameworkName == null ? "" : frameworkName.trim();
            this.loader = loader == null ? RuntimeMode.Loader.UNKNOWN : loader;
            this.owner = owner == null ? RuntimeMode.ConfigOwner.COMPANION : owner;
            this.evidence = evidence == null ? "" : evidence;
            this.moduleVersionCode = moduleVersionCode;
            this.zaloVersionCode = zaloVersionCode;
            this.updatedAtMs = updatedAtMs;
        }

        static Snapshot pending(long zaloVersionCode) {
            return new Snapshot(false, Framework.UNKNOWN, "",
                    RuntimeMode.Loader.UNKNOWN, RuntimeMode.ConfigOwner.COMPANION, "",
                    BuildConfig.VERSION_CODE, zaloVersionCode, 0L);
        }
    }

    private RuntimeEnvironment() {
    }

    public static Snapshot current(Context context) {
        return current(context, HostPackages.installedTargetVersionCode(context));
    }

    static RuntimeMode.Loader lastReportedLoader(Context context) {
        Snapshot snapshot = context == null ? null : readUnchecked(preferences(context));
        return snapshot == null ? RuntimeMode.Loader.UNKNOWN : snapshot.loader;
    }

    /**
     * Reads the record only when it belongs to the same module/Zalo pair as this target. A clone
     * version move or an original record in another scope is Not checked, never reused.
     */
    static Snapshot current(Context context, long installedVersion) {
        SharedPreferences prefs = preferences(context);
        if (!prefs.getBoolean(KEY_REPORTED, false)
                || prefs.getInt(KEY_MODULE_VERSION, -1) != BuildConfig.VERSION_CODE
                || prefs.getLong(KEY_ZALO_VERSION, -1L) != installedVersion) {
            return Snapshot.pending(installedVersion);
        }
        return readUnchecked(prefs);
    }

    static boolean record(Context context, String frameworkValue,
                          String runtimeModeValue, String configOwnerValue,
                          String runtimeEvidence,
                          int moduleVersionCode, long zaloVersionCode) {
        return record(context, frameworkValue, "", runtimeModeValue, configOwnerValue,
                runtimeEvidence, moduleVersionCode, zaloVersionCode);
    }

    static boolean record(Context context, String frameworkValue,
                          String frameworkNameValue,
                          String runtimeModeValue, String configOwnerValue,
                          String runtimeEvidence,
                          int moduleVersionCode, long zaloVersionCode) {
        if (moduleVersionCode != BuildConfig.VERSION_CODE || zaloVersionCode <= 0L) return false;
        RuntimeMode.Loader loader = RuntimeMode.Loader.parse(runtimeModeValue);
        RuntimeMode.ConfigOwner owner = RuntimeMode.ConfigOwner.parse(configOwnerValue);
        Framework framework = loader != RuntimeMode.Loader.UNKNOWN
                ? Framework.fromLoader(loader)
                : parseFramework(frameworkValue);
        String boundedName = frameworkNameValue == null ? "" : frameworkNameValue.trim();
        if (boundedName.length() > 64) boundedName = boundedName.substring(0, 64);
        String boundedEvidence = runtimeEvidence == null ? ""
                : (runtimeEvidence.length() <= 128 ? runtimeEvidence : runtimeEvidence.substring(0, 128));
        SharedPreferences prefs = preferences(context);
        Snapshot incoming = new Snapshot(true, framework, boundedName, loader, owner, boundedEvidence,
                moduleVersionCode, zaloVersionCode, System.currentTimeMillis());
        Snapshot merged = merge(readUnchecked(prefs), incoming);
        return prefs.edit()
                .putBoolean(KEY_REPORTED, true)
                .putString(KEY_FRAMEWORK, merged.framework.value())
                .putString(KEY_FRAMEWORK_NAME, merged.frameworkName)
                .putString(KEY_RUNTIME_MODE, merged.loader.wireValue)
                .putString(KEY_CONFIG_OWNER, merged.owner.wireValue)
                .putString(KEY_RUNTIME_EVIDENCE, merged.evidence)
                .putInt(KEY_MODULE_VERSION, merged.moduleVersionCode)
                .putLong(KEY_ZALO_VERSION, merged.zaloVersionCode)
                .putLong(KEY_UPDATED_AT, merged.updatedAtMs)
                .commit();
    }

    static Snapshot merge(Snapshot current, Snapshot incoming) {
        if (current == null || !current.reported
                || current.moduleVersionCode != incoming.moduleVersionCode
                || current.zaloVersionCode != incoming.zaloVersionCode) {
            return incoming;
        }
        return incoming;
    }

    static void clearForTest(Context context) {
        preferences(context).edit().clear().commit();
    }

    static java.util.Map<String, ?> snapshotForTest(Context context) {
        return new java.util.HashMap<>(preferences(context).getAll());
    }

    static void restoreForTest(Context context, java.util.Map<String, ?> values) {
        SharedPreferences.Editor editor = preferences(context).edit().clear();
        if (values != null) {
            for (java.util.Map.Entry<String, ?> entry : values.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof Boolean) editor.putBoolean(entry.getKey(), (Boolean) value);
                else if (value instanceof Integer) editor.putInt(entry.getKey(), (Integer) value);
                else if (value instanceof Long) editor.putLong(entry.getKey(), (Long) value);
                else if (value instanceof String) editor.putString(entry.getKey(), (String) value);
            }
        }
        editor.commit();
    }

    private static Snapshot readUnchecked(SharedPreferences prefs) {
        if (!prefs.getBoolean(KEY_REPORTED, false)) return null;
        RuntimeMode.Loader loader = RuntimeMode.Loader.parse(prefs.getString(KEY_RUNTIME_MODE, ""));
        RuntimeMode.ConfigOwner owner = RuntimeMode.ConfigOwner.parse(
                prefs.getString(KEY_CONFIG_OWNER, ""));
        Framework framework = loader != RuntimeMode.Loader.UNKNOWN
                ? Framework.fromLoader(loader)
                : parseFramework(prefs.getString(KEY_FRAMEWORK, ""));
        return new Snapshot(true, framework, prefs.getString(KEY_FRAMEWORK_NAME, ""),
                loader, owner,
                prefs.getString(KEY_RUNTIME_EVIDENCE, ""),
                prefs.getInt(KEY_MODULE_VERSION, -1),
                prefs.getLong(KEY_ZALO_VERSION, -1L),
                prefs.getLong(KEY_UPDATED_AT, 0L));
    }

    private static Framework parseFramework(String value) {
        if ("lsposed".equalsIgnoreCase(value)) return Framework.LSPOSED;
        if ("lspatch".equalsIgnoreCase(value) || "npatch".equalsIgnoreCase(value)) {
            return Framework.LSPATCH;
        }
        return Framework.UNKNOWN;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
