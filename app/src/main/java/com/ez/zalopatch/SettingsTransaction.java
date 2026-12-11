package com.ez.zalopatch;

import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Host-safe transactional draft store shared by companion ({@link SettingsStore}) and Integrated
 * ({@link EmbeddedConfig}) owners.
 *
 * <p>Validates keys and value types, increments the settings generation, commits synchronously,
 * and rolls back Android's in-memory {@link SharedPreferences} cache when {@code commit()} returns
 * {@code false}. While a rollback repair is still pending, publication is blocked so a rejected
 * edit can never be published into a runtime snapshot.
 */
final class SettingsTransaction {
    private static final Map<SharedPreferences, Map<String, Object>> REPAIRS = new WeakHashMap<>();

    private SettingsTransaction() {
    }

    static boolean save(
            SharedPreferences prefs,
            Map<String, ?> changes,
            boolean trackPendingKeys,
            long currentGeneration) {
        if (prefs == null || changes == null) {
            return false;
        }
        synchronized (REPAIRS) {
            if (!ensureRepairedLocked(prefs)) {
                return false;
            }
            Map<String, ?> before = prefs.getAll();
            Map<String, Object> updates = new HashMap<>();
            Set<String> pendingKeys = trackPendingKeys
                    ? new HashSet<>(prefs.getStringSet(
                            ModulePreferences.KEY_SETTINGS_PENDING, Collections.emptySet()))
                    : null;
            for (Map.Entry<String, ?> entry : changes.entrySet()) {
                String key = entry.getKey();
                Tweaks.SettingDef setting = Tweaks.find(key);
                if (setting == null
                        && !ModulePreferences.KEY_NOTIFICATION_RULES_PREF.equals(key)
                        && !ModulePreferences.KEY_TRANSLATION_API_PREF.equals(key)) {
                    return false;
                }
                Object nextVal = entry.getValue();
                if (setting != null) {
                    if (setting instanceof Tweaks.Toggle && !(nextVal instanceof Boolean)) return false;
                    if (setting instanceof Tweaks.IntChoice && !(nextVal instanceof Integer)) return false;
                    if (setting instanceof Tweaks.StringSetting s) {
                        if (!(nextVal instanceof String)) return false;
                        nextVal = s.normalize((String) nextVal);
                    }
                } else if (!(nextVal instanceof String)) {
                    return false;
                }
                Object previous = before.get(key);
                if (previous == null && setting != null) {
                    previous = setting.defaultValue();
                }
                if (!Objects.equals(previous, nextVal)) {
                    updates.put(key, nextVal);
                    if (pendingKeys != null) {
                        if (setting != null && setting.requiresRestart()) {
                            pendingKeys.add(key);
                        }
                        if (ModulePreferences.KEY_NOTIFICATION_RULES_PREF.equals(key)) {
                            pendingKeys.add(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR);
                        }
                        if (ModulePreferences.KEY_TRANSLATION_API_PREF.equals(key)) {
                            pendingKeys.add(ModulePreferences.KEY_TRANSLATION_API_MIRROR);
                        }
                    }
                }
            }
            if (updates.isEmpty()) {
                return true;
            }
            updates.put(ModulePreferences.KEY_SETTINGS_GENERATION, currentGeneration + 1L);
            if (pendingKeys != null) {
                updates.put(ModulePreferences.KEY_SETTINGS_PENDING, pendingKeys);
            }
            SharedPreferences.Editor editor = prefs.edit();
            updates.forEach((key, value) -> put(editor, key, value));
            if (editor.commit()) {
                return true;
            }
            // Android updates its memory cache even when commit() returns false. Restore the
            // prior values immediately; if rollback fails, block publication until repaired.
            Map<String, Object> rollback = new HashMap<>();
            for (String key : updates.keySet()) {
                rollback.put(key, before.get(key));
            }
            if (!restore(prefs, rollback)) {
                REPAIRS.put(prefs, rollback);
            }
            return false;
        }
    }

    static boolean canPublish(SharedPreferences prefs) {
        if (prefs == null) {
            return false;
        }
        synchronized (REPAIRS) {
            return !REPAIRS.containsKey(prefs);
        }
    }

    static boolean ensureRepaired(SharedPreferences prefs) {
        if (prefs == null) {
            return false;
        }
        synchronized (REPAIRS) {
            return ensureRepairedLocked(prefs);
        }
    }

    static void clearRepair(SharedPreferences prefs) {
        if (prefs == null) {
            return;
        }
        synchronized (REPAIRS) {
            REPAIRS.remove(prefs);
        }
    }

    private static boolean ensureRepairedLocked(SharedPreferences prefs) {
        Map<String, Object> repair = REPAIRS.get(prefs);
        if (repair == null) {
            return true;
        }
        if (!restore(prefs, repair)) {
            return false;
        }
        REPAIRS.remove(prefs);
        return true;
    }

    private static boolean restore(SharedPreferences prefs, Map<String, Object> values) {
        SharedPreferences.Editor editor = prefs.edit();
        values.forEach((key, value) -> {
            if (value == null) {
                editor.remove(key);
            } else {
                put(editor, key, value);
            }
        });
        return editor.commit();
    }

    @SuppressWarnings("unchecked")
    private static void put(SharedPreferences.Editor editor, String key, Object value) {
        if (value instanceof Boolean) {
            editor.putBoolean(key, (Boolean) value);
        } else if (value instanceof Integer) {
            editor.putInt(key, (Integer) value);
        } else if (value instanceof Long) {
            editor.putLong(key, (Long) value);
        } else if (value instanceof String) {
            editor.putString(key, (String) value);
        } else if (value instanceof Set) {
            editor.putStringSet(key, (Set<String>) value);
        } else {
            throw new IllegalArgumentException("Unsupported preference: " + key);
        }
    }
}
