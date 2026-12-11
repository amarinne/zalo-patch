package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** Persistent UI apply state. Kept outside portable settings backups. */
final class SettingsChanges {
    /**
     * Module-process only: which settings changed since the last apply, for the pending-changes bar.
     * Deliberately not the hook-readable Tweaks file and not the UiSettings file; see
     * {@link Tweaks#PREFS_NAME}.
     */
    private static final String KEY_PENDING_COUNT = "pending_change_count";
    private static final String KEY_PENDING_KEYS = "pending_change_keys";
    private static final String KEY_GENERATION = ModulePreferences.KEY_UI_GENERATION;

    private SettingsChanges() {
    }

    private static final String ACTIVE = "active_config_snapshot";

    static ConfigSnapshot active(Context context) {
        String encoded = preferences(context).getString(ACTIVE, null);
        ConfigSnapshot snapshot = ConfigSnapshot.decode(encoded, BuildConfig.VERSION_CODE);
        return snapshot != null ? snapshot : ConfigSnapshot.previous(encoded, BuildConfig.VERSION_CODE);
    }

    static boolean needsRestart(Context context) {
        ConfigSnapshot active = active(context);
        return active == null || active.moduleVersion != BuildConfig.VERSION_CODE || pendingCount(context) > 0;
    }

    /** Compare saved intent with the snapshot acknowledged by Zalo, never a restart command. */
    static int pendingCount(Context context) {
        synchronized (ModulePreferences.SETTINGS_LOCK) {
            ConfigSnapshot active = active(context);
            if (active == null) {
                Set<String> keys = new HashSet<>(preferences(context).getStringSet(
                        KEY_PENDING_KEYS, java.util.Collections.emptySet()));
                keys.addAll(ModulePreferences.open(context).getStringSet(
                        ModulePreferences.KEY_SETTINGS_PENDING, java.util.Collections.emptySet()));
                keys.remove(Tweaks.KEY_NOTIFICATION_HISTORY_RETENTION);
                return keys.size();
            }
            boolean translationActive = Boolean.parseBoolean(active.values.get(Tweaks.KEY_AUTO_TRANSLATE));
            int count = 0;
            for (Tweaks.SettingDef setting : Tweaks.ALL) {
                if (!setting.requiresRestart()
                        || (translationActive && Tweaks.isLiveTranslationKey(setting.key()))) continue;
                String saved = setting instanceof Tweaks.Toggle
                        ? String.valueOf(SettingsStore.getBoolean(context, setting.key()))
                        : (setting instanceof Tweaks.StringSetting
                        ? SettingsStore.getString(context, setting.key())
                        : String.valueOf(SettingsStore.getInt(context, setting.key())));
                String loaded = active.values.getOrDefault(setting.key(), String.valueOf(setting.defaultValue()));
                if (!saved.equals(loaded)) count++;
            }
            try {
                String saved = NotificationRuleStore.encode(NotificationRuleStore.load(context));
                String loaded = NotificationRuleStore.encode(NotificationRuleStore.decode(
                        active.values.get(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR)));
                if (!saved.equals(loaded)) count++;
            } catch (Exception invalid) { count++; }
            if (!translationActive) {
                try {
                    String savedApi = TranslationApiConfig.redactedJson(
                            TranslationApiConfig.encode(TranslationApiStore.load(context)));
                    String loadedApi = TranslationApiConfig.redactedJson(
                            active.values.get(ModulePreferences.KEY_TRANSLATION_API_MIRROR));
                    if (!savedApi.equals(loadedApi)) count++;
                } catch (Exception invalid) { count++; }
            }
            return count;
        }
    }

    static boolean runtimeBoolean(Context context, String key) {
        ConfigSnapshot active = active(context);
        return active != null && Boolean.parseBoolean(active.values.get(key));
    }

    static boolean acknowledge(Context context, ConfigSnapshot snapshot) {
        synchronized (ModulePreferences.SETTINGS_LOCK) {
            try {
                SharedPreferences preferences = preferences(context);
                String before = preferences.getString(ACTIVE, null);
                if (preferences.edit().putString(ACTIVE, snapshot.redactedForUiAudit().encode()).commit()) return true;
                SharedPreferences.Editor rollback = preferences.edit();
                if (before == null) rollback.remove(ACTIVE);
                else rollback.putString(ACTIVE, before);
                rollback.commit();
                return false;
            } catch (Exception invalid) { return false; }
        }
    }

    static synchronized void markChanged(Context context, String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        SharedPreferences preferences = preferences(context);
        Set<String> keys = new HashSet<>(preferences.getStringSet(
                KEY_PENDING_KEYS, java.util.Collections.emptySet()));
        keys.add(key);
        preferences.edit()
                .putStringSet(KEY_PENDING_KEYS, keys)
                .putLong(KEY_GENERATION, generation(context) + 1L)
                .commit();
    }

    static long generation(Context context) {
        return ModulePreferences.settingsGeneration(context);
    }

    static synchronized void clearIfGeneration(Context context, long generation) {
        SharedPreferences preferences = preferences(context);
        if (preferences.getLong(KEY_GENERATION, 0L) != generation) {
            return;
        }
        preferences(context).edit()
                .remove(KEY_PENDING_COUNT)
                .remove(KEY_PENDING_KEYS)
                .commit();
    }

    static SharedPreferences preferences(Context context) {
        return ModulePreferences.uiPreferences(context);
    }
}
