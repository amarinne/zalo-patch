package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;

public final class ModulePreferences {
    static final Object SETTINGS_LOCK = new Object();
    static final String KEY_SETTINGS_GENERATION = "internal.settings_generation";
    static final String KEY_SETTINGS_PENDING = "internal.settings_pending_keys";
    static final String KEY_NOTIFICATION_RULES_MIRROR = "notifications.custom_rules";
    static final String KEY_NOTIFICATION_RULES_PREF = "notifications.custom_rules_json";
    public static final String KEY_RUNTIME_DISCOVERY_REQUESTED =
            "diagnostics.runtime_discovery_requested";
    public static final String KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE =
            "diagnostics.runtime_discovery_last_version_code";
    static final String UI_PREFS = "settings_ui";
    static final String KEY_UI_GENERATION = "change_generation";

    private ModulePreferences() {
    }

    @SuppressWarnings("deprecation")
    static SharedPreferences open(Context context) {
        try {
            return context.getSharedPreferences(Tweaks.PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException ignored) {
            return context.getSharedPreferences(Tweaks.PREFS_NAME, Context.MODE_PRIVATE);
        }
    }

    static SharedPreferences uiPreferences(Context context) {
        return context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE);
    }

    static long settingsGeneration(Context context) {
        return Math.max(
                uiPreferences(context).getLong(KEY_UI_GENERATION, 0L),
                open(context).getLong(KEY_SETTINGS_GENERATION, 0L));
    }
}
