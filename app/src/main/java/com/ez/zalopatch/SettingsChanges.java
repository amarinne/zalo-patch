package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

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
        return active == null || active.moduleVersion() != BuildConfig.VERSION_CODE || pendingCount(context) > 0;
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
            return differences(ModulePreferences.open(context), active.values(), setting -> false,
                    TranslationApiConfig::redactedJson);
        }
    }

    /**
     * Counts restart-applied settings and payloads whose saved value differs from the loaded one.
     * An unreadable payload counts as changed.
     *
     * @param comparableApi form in which the two translation API payloads are compared; the
     *                      companion only keeps a redacted copy of the loaded one
     */
    static int differences(SharedPreferences saved, Map<String, String> loaded,
                           Predicate<Tweaks.SettingDef> excluded, UnaryOperator<String> comparableApi) {
        boolean translationActive = Boolean.parseBoolean(loaded.get(Tweaks.KEY_AUTO_TRANSLATE));
        int count = 0;
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            if (!setting.requiresRestart() || excluded.test(setting)
                    || (translationActive && Tweaks.isLiveTranslationKey(setting.key()))) continue;
            if (!savedValue(saved, setting).equals(loaded.getOrDefault(
                    setting.key(), String.valueOf(setting.defaultValue())))) count++;
        }
        try {
            String savedRules = NotificationRuleStore.encode(NotificationRuleStore.resolve(null,
                    saved.getString(ModulePreferences.KEY_NOTIFICATION_RULES_PREF, null)));
            if (!savedRules.equals(NotificationRuleStore.encode(NotificationRuleStore.decode(
                    loaded.get(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR))))) count++;
        } catch (Exception invalid) { count++; }
        if (!translationActive) {
            try {
                if (!comparableApi.apply(saved.getString(ModulePreferences.KEY_TRANSLATION_API_PREF, null))
                        .equals(comparableApi.apply(loaded.get(ModulePreferences.KEY_TRANSLATION_API_MIRROR)))) count++;
            } catch (Exception invalid) { count++; }
        }
        return count;
    }

    static String savedValue(SharedPreferences prefs, Tweaks.SettingDef setting) {
        if (setting instanceof Tweaks.IntChoice c) return String.valueOf(c.coerce(prefs.getInt(c.key(), c.defaultValue())));
        if (setting instanceof Tweaks.StringSetting s) return s.normalize(prefs.getString(s.key(), s.defaultValue()));
        return String.valueOf(prefs.getBoolean(setting.key(), false));
    }

    /** Adds the saved notification rules and translation API settings in their published form. */
    static void putPayloads(Map<String, String> values, String savedRules, String savedApi) throws Exception {
        values.put(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR,
                NotificationRuleStore.encode(NotificationRuleStore.resolve(null, savedRules)));
        values.put(ModulePreferences.KEY_TRANSLATION_API_MIRROR,
                TranslationApiConfig.encode(TranslationApiConfig.decode(savedApi)));
    }

    static boolean runtimeBoolean(Context context, String key) {
        ConfigSnapshot active = active(context);
        return active != null && Boolean.parseBoolean(active.values().get(key));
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
