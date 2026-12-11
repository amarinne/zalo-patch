package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Host-private configuration and cache store for {@link RuntimeMode.ConfigOwner#HOST}
 * (standalone Integrated LSPatch).
 *
 * <p>Draft edits share {@link SettingsTransaction} rollback/repair guarantees with companion mode.
 * Published snapshots and DexKit cache live in atomic, fsynced files under
 * {@code noBackupFilesDir/zalopatch/} (falling back to {@code filesDir/zalopatch/}), serialized
 * across host processes by {@code snapshot.lock} and {@code dexkit-scan.lock}.
 */
public final class EmbeddedConfig {
    static final String PREFS_TWEAKS = "zalopatch_embedded_tweaks";
    static final String PREFS_UI = "zalopatch_embedded_ui";
    static final String STORE_DIR_NAME = "zalopatch";
    static final String SNAPSHOT_FILE_NAME = "snapshot-v1.json";
    static final String TRANSLATION_LIVE_FILE_NAME = "translation-live-v1.json";
    static final String SNAPSHOT_LOCK_FILE_NAME = "snapshot.lock";
    static final String DEXKIT_FILE_NAME = "dexkit-cache.json";
    static final String DEXKIT_LOCK_FILE_NAME = "dexkit-scan.lock";
    public static final String LANGUAGE_SYSTEM = "";
    public static final String LANGUAGE_EN = "en";
    public static final String LANGUAGE_VI = "vi";
    public static final String LANGUAGE_ZH = "zh";
    private static final Set<String> SUPPORTED_LANGUAGES = Set.of(LANGUAGE_EN, LANGUAGE_VI, LANGUAGE_ZH);
    private static final String KEY_LANGUAGE = "ui_language";
    private static final String KEY_AUTO_UPDATE_CHECK = "auto_update_check";
    private static final String KEY_DEXKIT_CACHE = "dexkit_cache_json";
    private static final Object LOCK = new Object();

    /** Test-only hook invoked after reading a prior-version snapshot and before acquiring snapshot.lock. */
    static volatile Runnable beforeMigrationLockForTest;

    private EmbeddedConfig() {
    }

    /**
     * Resolves a non-null Context safely even during {@code Application#attach(Context base)}, when
     * Android has not yet assigned {@code LoadedApk.mApplication} and
     * {@code base.getApplicationContext()} returns {@code null}.
     */
    static Context safeContext(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    static SharedPreferences tweaksPrefs(Context context) {
        return safeContext(context).getSharedPreferences(PREFS_TWEAKS, Context.MODE_PRIVATE);
    }

    static SharedPreferences uiPrefs(Context context) {
        return safeContext(context).getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE);
    }

    static File storeDir(Context context) {
        Context safe = safeContext(context);
        if (safe == null) {
            return null;
        }
        File base = null;
        try {
            base = safe.getNoBackupFilesDir();
        } catch (Throwable ignored) {
        }
        if (base == null) {
            try {
                base = safe.getFilesDir();
            } catch (Throwable ignored) {
            }
        }
        return base == null ? null : new File(base, STORE_DIR_NAME);
    }

    public static boolean autoUpdateCheckEnabled(Context context) {
        Context safe = safeContext(context);
        return safe == null || uiPrefs(safe).getBoolean(KEY_AUTO_UPDATE_CHECK, true);
    }

    public static void setAutoUpdateCheckEnabled(Context context, boolean enabled) {
        Context safe = safeContext(context);
        if (safe != null) {
            uiPrefs(safe).edit().putBoolean(KEY_AUTO_UPDATE_CHECK, enabled).apply();
        }
    }

    public static boolean getBoolean(Context context, String key) {
        return !isCompanionOnlyKey(key) && context != null && tweaksPrefs(context).getBoolean(key, false);
    }

    public static boolean putBoolean(Context context, String key, boolean value) {
        return save(context, Collections.singletonMap(key, value));
    }

    public static int getInt(Context context, String key) {
        if (context == null) {
            return Tweaks.defaultInt(key);
        }
        int raw = tweaksPrefs(context).getInt(key, Tweaks.defaultInt(key));
        return Tweaks.coerceInt(key, raw);
    }

    public static boolean putInt(Context context, String key, int value) {
        return save(context, Collections.singletonMap(key, Tweaks.coerceInt(key, value)));
    }

    public static String getString(Context context, String key) {
        return context == null ? Tweaks.defaultString(key) : Tweaks.normalizeString(key, tweaksPrefs(context).getString(key, Tweaks.defaultString(key)));
    }
    public static boolean putString(Context context, String key, String value) { return save(context, Collections.singletonMap(key, Tweaks.normalizeString(key, value))); }

    public static boolean save(Context context, Map<String, ?> changes) {
        Context safe = safeContext(context);
        if (safe == null || changes == null) return false;
        boolean saved;
        synchronized (LOCK) {
            SharedPreferences prefs = tweaksPrefs(safe);
            saved = SettingsTransaction.save(prefs, changes, false, prefs.getLong(ModulePreferences.KEY_SETTINGS_GENERATION, 0L));
        }
        if (saved && changes.keySet().stream().anyMatch(Tweaks::isLiveTranslationKey)) publishTranslationLive(safe);
        return saved;
    }

    public static boolean publishTranslationLive(Context context) {
        Context safe = safeContext(context);
        File dir = storeDir(safe);
        if (safe == null || dir == null) return false;
        synchronized (LOCK) {
            SharedPreferences prefs = tweaksPrefs(safe);
            if (!SettingsTransaction.canPublish(prefs)) return false;
            try {
                Map<String, String> values = new TreeMap<>();
                Tweaks.ALL.stream().filter(s -> Tweaks.isLiveTranslationKey(s.key())).forEach(s -> values.put(s.key(), readSettingAsString(prefs, s)));
                values.put(ModulePreferences.KEY_TRANSLATION_API_MIRROR, prefs.getString(ModulePreferences.KEY_TRANSLATION_API_PREF, null));
                return writeAtomicFile(dir, TRANSLATION_LIVE_FILE_NAME, ConfigSnapshot.encodeTranslationLive(
                        values, safe.getPackageName(), prefs.getLong(ModulePreferences.KEY_SETTINGS_GENERATION, 0L), BuildConfig.VERSION_CODE));
            } catch (Exception ignored) { return false; }
        }
    }

    public static ConfigSnapshot readTranslationLiveSnapshot(Context context) {
        Context safe = safeContext(context);
        File dir = storeDir(safe);
        return (safe == null || dir == null) ? null : ConfigSnapshot.decodeTranslationLive(
                readFileUtf8(new File(dir, TRANSLATION_LIVE_FILE_NAME)), safe.getPackageName(), BuildConfig.VERSION_CODE);
    }

    private static String readSettingAsString(SharedPreferences prefs, Tweaks.SettingDef setting) {
        if (setting instanceof Tweaks.IntChoice c) return String.valueOf(c.coerce(prefs.getInt(c.key(), c.defaultValue())));
        if (setting instanceof Tweaks.StringSetting s) return s.normalize(prefs.getString(s.key(), s.defaultValue()));
        return String.valueOf(prefs.getBoolean(setting.key(), false));
    }

    public static boolean canPublish(Context context) {
        Context safe = safeContext(context);
        return safe != null && SettingsTransaction.canPublish(tweaksPrefs(safe));
    }

    public static NotificationRuleStore.RuleSet loadRules(Context context) {
        Context safe = safeContext(context);
        if (safe == null) {
            return NotificationRuleStore.RuleSet.empty();
        }
        String raw = tweaksPrefs(safe).getString(ModulePreferences.KEY_NOTIFICATION_RULES_PREF, null);
        return NotificationRuleStore.resolve(null, raw);
    }

    public static boolean saveRules(Context context, NotificationRuleStore.RuleSet rules) {
        Context safe = safeContext(context);
        if (safe == null || rules == null) {
            return false;
        }
        try {
            String encoded = NotificationRuleStore.encode(rules);
            return save(safe, Collections.singletonMap(
                    ModulePreferences.KEY_NOTIFICATION_RULES_PREF, encoded));
        } catch (Exception ignored) {
            return false;
        }
    }

    public static String loadTranslationApiRaw(Context context) {
        Context safe = safeContext(context);
        if (safe == null) return null;
        return tweaksPrefs(safe).getString(ModulePreferences.KEY_TRANSLATION_API_PREF, null);
    }

    public static boolean saveTranslationApiRaw(Context context, String encoded) {
        Context safe = safeContext(context);
        if (safe == null || encoded == null) return false;
        return save(safe, Collections.singletonMap(
                ModulePreferences.KEY_TRANSLATION_API_PREF, encoded));
    }

    /**
     * Startup snapshot load for {@link RuntimeMode.ConfigOwner#HOST}.
     *
     * <p>Reads the atomic file under {@code noBackupFilesDir/zalopatch/snapshot-v1.json}. If a
     * valid snapshot from an older module {@code versionCode} exists after a repatch upgrade, it is
     * re-stamped under {@code snapshot.lock} after re-reading disk so a concurrent Apply from the
     * UI process can never be rolled back.
     */
    public static ConfigSnapshot readPublishedSnapshot(Context context) {
        Context safe = safeContext(context);
        if (safe == null) {
            return null;
        }
        File dir = storeDir(safe);
        if (dir == null) {
            return null;
        }
        String encoded = readFileUtf8(new File(dir, SNAPSHOT_FILE_NAME));
        if (encoded == null) {
            return null;
        }
        ConfigSnapshot current = ConfigSnapshot.decode(encoded, BuildConfig.VERSION_CODE);
        if (current != null) {
            return current;
        }
        ConfigSnapshot previous = ConfigSnapshot.previous(encoded, BuildConfig.VERSION_CODE);
        if (previous == null) {
            return null;
        }
        Runnable hook = beforeMigrationLockForTest;
        if (hook != null) {
            hook.run();
        }
        return migratePriorPublishedSnapshot(dir, previous);
    }

    private static ConfigSnapshot migratePriorPublishedSnapshot(File dir, ConfigSnapshot fallbackPrior) {
        synchronized (LOCK) {
            try (FileLockLease lock = acquireBlockingLock(dir, SNAPSHOT_LOCK_FILE_NAME)) {
                if (lock == null) {
                    return null;
                }
                // Re-read under lock: another process may have already migrated or published a
                // newer generation while this process waited.
                String latestRaw = readFileUtf8(new File(dir, SNAPSHOT_FILE_NAME));
                if (latestRaw == null) {
                    return null;
                }
                ConfigSnapshot alreadyCurrent = ConfigSnapshot.decode(
                        latestRaw, BuildConfig.VERSION_CODE);
                if (alreadyCurrent != null) {
                    return alreadyCurrent;
                }
                ConfigSnapshot previous = ConfigSnapshot.previous(
                        latestRaw, BuildConfig.VERSION_CODE);
                if (previous == null) {
                    previous = fallbackPrior;
                }
                Map<String, String> values = new TreeMap<>();
                for (Tweaks.SettingDef setting : Tweaks.ALL) {
                    if (isCompanionOnlyKey(setting.key())) {
                        values.put(setting.key(), "false");
                        continue;
                    }
                    String prior = previous.values.get(setting.key());
                    values.put(setting.key(),
                            prior != null ? prior : String.valueOf(setting.defaultValue()));
                }
                String rules = previous.values.get(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR);
                values.put(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR,
                        rules != null ? rules
                                : NotificationRuleStore.encode(NotificationRuleStore.RuleSet.empty()));
                String api = previous.values.get(ModulePreferences.KEY_TRANSLATION_API_MIRROR);
                values.put(ModulePreferences.KEY_TRANSLATION_API_MIRROR,
                        api != null ? api : TranslationApiConfig.encode(TranslationApiConfig.empty()));
                ConfigSnapshot upgraded = new ConfigSnapshot(
                        values, previous.id, previous.generation, BuildConfig.VERSION_CODE);
                String encoded = upgraded.encode();
                if (!writeAtomicFile(dir, SNAPSHOT_FILE_NAME, encoded)) {
                    return null;
                }
                return upgraded;
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    /**
     * Publishes current saved embedded drafts into an atomic, fsynced snapshot file under
     * {@code snapshot.lock} and reads it back to verify integrity before returning true.
     * Refuses publication while a failed save repair is pending. Companion-only keys stay forced off.
     */
    public static boolean publishSnapshot(Context context) {
        Context safe = safeContext(context);
        if (safe == null) {
            return false;
        }
        File dir = storeDir(safe);
        if (dir == null) {
            return false;
        }
        synchronized (LOCK) {
            SharedPreferences prefs = tweaksPrefs(safe);
            if (!SettingsTransaction.canPublish(prefs)) {
                return false;
            }
            try (FileLockLease lock = acquireBlockingLock(dir, SNAPSHOT_LOCK_FILE_NAME)) {
                if (lock == null) {
                    return false;
                }
                long generation = prefs.getLong(ModulePreferences.KEY_SETTINGS_GENERATION, 0L);
                Map<String, String> values = new TreeMap<>();
                for (Tweaks.SettingDef setting : Tweaks.ALL) {
                    if (isCompanionOnlyKey(setting.key())) {
                        values.put(setting.key(), "false");
                        continue;
                    }
                    values.put(setting.key(), readSettingAsString(prefs, setting));
                }
                String rulesRaw = prefs.getString(ModulePreferences.KEY_NOTIFICATION_RULES_PREF, null);
                values.put(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR,
                        NotificationRuleStore.encode(NotificationRuleStore.resolve(null, rulesRaw)));
                String apiRaw = prefs.getString(ModulePreferences.KEY_TRANSLATION_API_PREF, null);
                values.put(ModulePreferences.KEY_TRANSLATION_API_MIRROR,
                        TranslationApiConfig.encode(TranslationApiConfig.decode(apiRaw)));
                String id = UUID.randomUUID().toString();
                ConfigSnapshot snapshot = new ConfigSnapshot(
                        values, id, generation, BuildConfig.VERSION_CODE);
                String encoded = snapshot.encode();
                if (!writeAtomicFile(dir, SNAPSHOT_FILE_NAME, encoded)) {
                    return false;
                }
                // Read-back verification ensures disk persistence before closing Zalo.
                String readBack = readFileUtf8(new File(dir, SNAPSHOT_FILE_NAME));
                ConfigSnapshot verified = ConfigSnapshot.decode(readBack, BuildConfig.VERSION_CODE);
                return verified != null && id.equals(verified.id);
            } catch (Exception ignored) {
                return false;
            }
        }
    }

    /** Returns the published snapshot ID on disk (empty if none published yet). */
    public static String publishedSnapshotId(Context context) {
        ConfigSnapshot snapshot = readPublishedSnapshot(context);
        return snapshot == null ? "" : snapshot.id;
    }

    public static boolean isCompanionOnlyKey(String key) {
        Tweaks.SettingDef def = Tweaks.find(key);
        return def != null && !def.requirement().isMet(RuntimeMode.ConfigOwner.HOST, Build.VERSION.SDK_INT);
    }

    /**
     * Counts restart-applied differences between saved embedded drafts and the snapshot loaded by
     * the running process (pass empty map when the process started on defaults).
     */
    public static int pendingCount(Context context, Map<String, String> loadedValues) {
        Context safe = safeContext(context);
        if (safe == null) {
            return 0;
        }
        Map<String, String> baseline = loadedValues == null ? Collections.emptyMap() : loadedValues;
        synchronized (LOCK) {
            boolean translationActive = "true".equalsIgnoreCase(baseline.get(Tweaks.KEY_AUTO_TRANSLATE));
            int count = 0;
            for (Tweaks.SettingDef setting : Tweaks.ALL) {
                if (!setting.requiresRestart() || isCompanionOnlyKey(setting.key())
                        || (translationActive && Tweaks.isLiveTranslationKey(setting.key()))) {
                    continue;
                }
                String saved = setting instanceof Tweaks.Toggle
                        ? String.valueOf(getBoolean(safe, setting.key()))
                        : (setting instanceof Tweaks.StringSetting
                        ? getString(safe, setting.key())
                        : String.valueOf(getInt(safe, setting.key())));
                String loaded = baseline.getOrDefault(
                        setting.key(), String.valueOf(setting.defaultValue()));
                if (!saved.equals(loaded)) {
                    count++;
                }
            }
            try {
                String savedRules = NotificationRuleStore.encode(loadRules(safe));
                String loadedRules = NotificationRuleStore.encode(NotificationRuleStore.decode(
                        baseline.get(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR)));
                if (!savedRules.equals(loadedRules)) {
                    count++;
                }
            } catch (Exception invalid) {
                count++;
            }
            if (!translationActive) {
                try {
                    String savedApi = TranslationApiConfig.encode(
                            TranslationApiConfig.decode(loadTranslationApiRaw(safe)));
                    String loadedApi = TranslationApiConfig.encode(TranslationApiConfig.decode(
                            baseline.get(ModulePreferences.KEY_TRANSLATION_API_MIRROR)));
                    if (!savedApi.equals(loadedApi)) {
                        count++;
                    }
                } catch (Exception invalid) {
                    count++;
                }
            }
            return count;
        }
    }

    public static boolean needsRestart(
            Context context, Map<String, String> loadedValues, int loadedModuleVersion) {
        if (context == null) {
            return false;
        }
        if (loadedModuleVersion > 0 && loadedModuleVersion != BuildConfig.VERSION_CODE) {
            return true;
        }
        return pendingCount(context, loadedValues) > 0;
    }

    public static String exportBackupJson(Context context) throws Exception {
        Context safe = safeContext(context);
        LinkedHashMap<String, Object> values = SettingsBackup.collectPortableValues(tweaksPrefs(safe));
        return SettingsBackup.encodeSettings(
                values, System.currentTimeMillis(), BuildConfig.VERSION_NAME, loadRules(safe));
    }

    public static int importBackupJson(Context context, String json) throws Exception {
        Context safe = safeContext(context);
        SettingsBackup.BackupData backup = SettingsBackup.decodeBackup(json);
        Map<String, Object> updates = SettingsBackup.buildImportUpdates(backup);
        if (!save(safe, updates)) {
            throw new IOException("Preference write failed");
        }
        return backup.settings.size() + (backup.hasRules ? backup.rules.total() : 0);
    }

    public static boolean resetAll(Context context) {
        Context safe = safeContext(context);
        if (safe == null) {
            return false;
        }
        synchronized (LOCK) {
            Map<String, Object> defaults = new LinkedHashMap<>();
            for (Tweaks.SettingDef setting : Tweaks.ALL) {
                defaults.put(setting.key(), setting.defaultValue());
            }
            try {
                defaults.put(ModulePreferences.KEY_NOTIFICATION_RULES_PREF,
                        NotificationRuleStore.encode(NotificationRuleStore.RuleSet.empty()));
                defaults.put(ModulePreferences.KEY_TRANSLATION_API_PREF,
                        TranslationApiConfig.encode(TranslationApiConfig.empty()));
            } catch (Exception ignored) {
            }
            return save(safe, defaults);
        }
    }

    public static boolean isSupportedOverride(String language) {
        return language != null && SUPPORTED_LANGUAGES.contains(language);
    }

    public static Locale localeForLanguage(String language) {
        return isSupportedOverride(language) ? Locale.forLanguageTag(language) : null;
    }

    public static String language(Context context) {
        Context safe = safeContext(context);
        String saved = safe == null ? LANGUAGE_SYSTEM : uiPrefs(safe).getString(KEY_LANGUAGE, LANGUAGE_SYSTEM);
        return isSupportedOverride(saved) ? saved : LANGUAGE_SYSTEM;
    }

    public static boolean setLanguage(Context context, String language) {
        Context safe = safeContext(context);
        return safe != null && uiPrefs(safe).edit()
                .putString(KEY_LANGUAGE, isSupportedOverride(language) ? language : LANGUAGE_SYSTEM).commit();
    }

    /** Non-blocking cross-process file lock for cold DexKit scans in HOST mode. */
    public static final class ScanLease implements AutoCloseable {
        private final FileLockLease delegate;

        ScanLease(FileLockLease delegate) {
            this.delegate = delegate;
        }

        @Override
        public void close() {
            if (delegate != null) {
                delegate.close();
            }
        }
    }

    /**
     * Attempts to claim the exclusive cross-process DexKit scan lock (null if another process holds
     * it or the host store directory is unavailable).
     */
    public static ScanLease tryClaimDexKitScanLock(Context context) {
        File dir = storeDir(context);
        if (dir == null) {
            return null;
        }
        FileLockLease lease = tryAcquireNonBlockingLock(dir, DEXKIT_LOCK_FILE_NAME);
        return lease == null ? null : new ScanLease(lease);
    }

    public static String readDexKitCache(Context context) {
        Context safe = safeContext(context);
        if (safe == null) {
            return "";
        }
        File dir = storeDir(safe);
        if (dir != null) {
            String fromFile = readFileUtf8(new File(dir, DEXKIT_FILE_NAME));
            if (fromFile != null) {
                return fromFile;
            }
        }
        return uiPrefs(safe).getString(KEY_DEXKIT_CACHE, "");
    }

    public static boolean writeDexKitCache(Context context, String json) {
        Context safe = safeContext(context);
        if (safe == null || json == null || json.isEmpty()) {
            return false;
        }
        File dir = storeDir(safe);
        if (dir != null) {
            return writeAtomicFile(dir, DEXKIT_FILE_NAME, json);
        }
        return uiPrefs(safe).edit().putString(KEY_DEXKIT_CACHE, json).commit();
    }

    public static boolean clearDexKitCache(Context context) {
        Context safe = safeContext(context);
        if (safe == null) {
            return false;
        }
        File dir = storeDir(safe);
        boolean fileRemoved = true;
        if (dir != null) {
            File target = new File(dir, DEXKIT_FILE_NAME);
            if (target.exists()) {
                fileRemoved = target.delete();
            }
        }
        uiPrefs(safe).edit().remove(KEY_DEXKIT_CACHE).commit();
        return fileRemoved;
    }

    private static final class FileLockLease implements AutoCloseable {
        private final RandomAccessFile raf;
        private final FileLock lock;

        FileLockLease(RandomAccessFile raf, FileLock lock) {
            this.raf = raf;
            this.lock = lock;
        }

        @Override
        public void close() {
            try {
                if (lock != null && lock.isValid()) {
                    lock.release();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (raf != null) {
                    raf.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static FileLockLease acquireBlockingLock(File dir, String lockFileName) {
        if (dir == null || (!dir.exists() && !dir.mkdirs())) {
            return null;
        }
        File lockFile = new File(dir, lockFileName);
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(lockFile, "rw");
            FileLock lock = raf.getChannel().lock();
            if (lock == null) {
                raf.close();
                return null;
            }
            return new FileLockLease(raf, lock);
        } catch (Throwable ignored) {
            closeQuietly(raf);
            return null;
        }
    }

    private static FileLockLease tryAcquireNonBlockingLock(File dir, String lockFileName) {
        if (dir == null || (!dir.exists() && !dir.mkdirs())) {
            return null;
        }
        File lockFile = new File(dir, lockFileName);
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(lockFile, "rw");
            FileLock lock = raf.getChannel().tryLock();
            if (lock == null) {
                raf.close();
                return null;
            }
            return new FileLockLease(raf, lock);
        } catch (Throwable ignored) {
            closeQuietly(raf);
            return null;
        }
    }

    private static void closeQuietly(RandomAccessFile raf) {
        if (raf != null) {
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String readFileUtf8(File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        try (FileInputStream input = new FileInputStream(file)) {
            return ByteStreams.readUtf8(input);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean writeAtomicFile(File dir, String name, String content) {
        if (!dir.exists() && !dir.mkdirs()) {
            return false;
        }
        File target = new File(dir, name);
        File temp = new File(dir, name + ".tmp." + UUID.randomUUID());
        try {
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.getFD().sync();
            }
            try {
                Files.move(temp.toPath(), target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return true;
            } catch (AtomicMoveNotSupportedException fallback) {
                if (temp.renameTo(target)) {
                    return true;
                }
                temp.delete();
                return false;
            }
        } catch (Throwable ignored) {
            temp.delete();
            return false;
        }
    }
}
