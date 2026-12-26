package com.ez.zalopatch;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;

/**
 * Module-private, host-scoped store for the latest host-reported call/message reliability snapshot.
 *
 * <p>Stale module or Zalo versions read as not checked so an outdated report is never shown as
 * live state after a Zalo or module update.
 */
final class CallReliabilityStore {
    private static final String PREFS = "call_reliability_v1";
    private static final String KEY_REPORTED = "reported";
    private static final String KEY_SCHEMA = "schema";
    private static final String KEY_MODULE_VERSION = "module_version";
    private static final String KEY_ZALO_VERSION = "zalo_version";
    private static final String KEY_UPDATED_AT = "updated_at";
    private static final String KEY_NOTIFICATIONS = "notifications";
    private static final String KEY_CALL_CHANNEL = "call_channel_importance";
    private static final String KEY_CHAT_CHANNEL = "chat_channel_importance";
    private static final String KEY_FULL_SCREEN = "full_screen";
    private static final String KEY_BACKGROUND_RESTRICTED = "background_restricted";
    private static final String KEY_DATA_RESTRICTED = "data_restricted";

    private CallReliabilityStore() {
    }

    static CallReliability.HostSnapshot current(Context context) {
        return current(context, HostPackages.installedTargetVersionCode(context));
    }

    static CallReliability.HostSnapshot current(Context context, long installedVersion) {
        if (context == null || installedVersion <= 0L) {
            return CallReliability.HostSnapshot.notChecked(installedVersion);
        }
        SharedPreferences prefs = preferences(context);
        if (!prefs.getBoolean(KEY_REPORTED, false)
                || prefs.getInt(KEY_SCHEMA, -1) != CallReliability.SCHEMA_VERSION
                || prefs.getInt(KEY_MODULE_VERSION, -1) != BuildConfig.VERSION_CODE
                || prefs.getLong(KEY_ZALO_VERSION, -1L) != installedVersion) {
            return CallReliability.HostSnapshot.notChecked(installedVersion);
        }
        return new CallReliability.HostSnapshot(
                true,
                prefs.getInt(KEY_SCHEMA, CallReliability.SCHEMA_VERSION),
                prefs.getInt(KEY_MODULE_VERSION, -1),
                prefs.getLong(KEY_ZALO_VERSION, -1L),
                prefs.getLong(KEY_UPDATED_AT, 0L),
                prefs.getInt(KEY_NOTIFICATIONS, -1),
                prefs.getInt(KEY_CALL_CHANNEL, -1),
                prefs.getInt(KEY_CHAT_CHANNEL, -1),
                prefs.getInt(KEY_FULL_SCREEN, -1),
                prefs.getInt(KEY_BACKGROUND_RESTRICTED, -1),
                prefs.getInt(KEY_DATA_RESTRICTED, -1));
    }

    static boolean sameAndroidUser(int callerUid, int moduleUid) {
        if (callerUid < 0 || moduleUid < 0) return false;
        return ZaloInstance.androidUser(callerUid) == ZaloInstance.androidUser(moduleUid);
    }

    static boolean recordFromBundle(Context host, Bundle extras, long installedVersion) {
        if (host == null || extras == null) return false;
        long zaloVersion = extras.getLong("zalo_version_code", -1L);
        if (installedVersion <= 0L || zaloVersion != installedVersion) return false;
        return record(host,
                extras.getInt("schema", -1),
                extras.getInt("module_version_code", -1),
                zaloVersion,
                extras.getInt("notifications", -1),
                extras.getInt("call_channel_importance", -1),
                extras.getInt("chat_channel_importance", -1),
                extras.getInt("full_screen", -1),
                extras.getInt("background_restricted", -1),
                extras.getInt("data_restricted", -1));
    }

    static boolean recordFromIntent(Context host, Intent intent, long installedVersion) {
        if (host == null || intent == null) return false;
        long zaloVersion = intent.getLongExtra("zalo_version_code", -1L);
        if (installedVersion <= 0L || zaloVersion != installedVersion) return false;
        return record(host,
                intent.getIntExtra("schema", -1),
                intent.getIntExtra("module_version_code", -1),
                zaloVersion,
                intent.getIntExtra("notifications", -1),
                intent.getIntExtra("call_channel_importance", -1),
                intent.getIntExtra("chat_channel_importance", -1),
                intent.getIntExtra("full_screen", -1),
                intent.getIntExtra("background_restricted", -1),
                intent.getIntExtra("data_restricted", -1));
    }

    static boolean record(
            Context context,
            int schemaVersion,
            int moduleVersionCode,
            long zaloVersionCode,
            int notificationsEnabled,
            int callChannelImportance,
            int chatChannelImportance,
            int fullScreenIntent,
            int backgroundRestricted,
            int dataRestricted) {
        if (context == null
                || schemaVersion != CallReliability.SCHEMA_VERSION
                || moduleVersionCode != BuildConfig.VERSION_CODE
                || zaloVersionCode <= 0L) {
            return false;
        }
        return preferences(context).edit()
                .putBoolean(KEY_REPORTED, true)
                .putInt(KEY_SCHEMA, schemaVersion)
                .putInt(KEY_MODULE_VERSION, moduleVersionCode)
                .putLong(KEY_ZALO_VERSION, zaloVersionCode)
                .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                .putInt(KEY_NOTIFICATIONS, normalizeRange(notificationsEnabled, 0, 1))
                .putInt(KEY_CALL_CHANNEL, normalizeRange(callChannelImportance, 0, 5))
                .putInt(KEY_CHAT_CHANNEL, normalizeRange(chatChannelImportance, 0, 5))
                .putInt(KEY_FULL_SCREEN, normalizeRange(fullScreenIntent, 0, 1))
                .putInt(KEY_BACKGROUND_RESTRICTED, normalizeRange(backgroundRestricted, 0, 1))
                .putInt(KEY_DATA_RESTRICTED, normalizeRange(dataRestricted, 1, 3))
                .commit();
    }

    static void clearForTest(Context context) {
        preferences(context).edit().clear().commit();
    }

    private static int normalizeRange(int value, int min, int max) {
        return value >= min && value <= max ? value : -1;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
