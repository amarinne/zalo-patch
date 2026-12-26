package com.ez.zalopatch;

import android.app.BroadcastOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

public final class ModuleIpcContract {
    public static final String MODULE_PACKAGE = "com.ez.zalopatch";
    public static final String TARGET_PACKAGE = "com.zing.zalo";
    public static final String AUTHORITY = "com.ez.zalopatch.config";
    public static final String SELF_CHECK_RECEIVER_CLASS = MODULE_PACKAGE + ".SelfCheckReceiver";
    public static final String STATUS_ACTIVITY_CLASS = MODULE_PACKAGE + ".StatusActivity";
    public static final String PARAM_HOST_PACKAGE = "host_package";

    public static final String PROVIDER_URI_STRING = "content://" + AUTHORITY;
    public static final String PREFS_URI_STRING = PROVIDER_URI_STRING + "/prefs";
    public static final String SELF_CHECK_URI_STRING = PROVIDER_URI_STRING + "/self_check";
    public static final String SYMBOL_SCHEMA_URI_STRING = PROVIDER_URI_STRING + "/symbol_schema";
    public static final String NOTIFICATION_HISTORY_URI_STRING =
            PROVIDER_URI_STRING + "/notification_history";
    public static final String DEXKIT_CACHE_URI_STRING = PROVIDER_URI_STRING + "/dexkit_cache";
    public static final String CALL_RECORDINGS_URI_STRING =
            PROVIDER_URI_STRING + "/call_recordings";
    public static final String CALL_RELIABILITY_URI_STRING =
            PROVIDER_URI_STRING + "/call_reliability";

    public static final String METHOD_REPORT_CALL_FINALIZATION =
            "report_call_recording_finalization";
    public static final String METHOD_IS_HOST_ALLOWED = "is_host_allowed";
    public static final String METHOD_SET_HOST_PACKAGES = "set_host_packages";
    public static final String METHOD_RECORD_SELF_CHECK = "record_self_check";
    public static final String METHOD_RECORD_NOTIFICATION_HISTORY =
            "record_notification_history";
    public static final String METHOD_RECONCILE_ZALO_ARTIFACT = "reconcile_zalo_artifact";
    public static final String METHOD_RECORD_RUNTIME_DISCOVERY_EVIDENCE =
            "record_runtime_discovery_evidence";
    public static final String METHOD_RECORD_RUNTIME_ENVIRONMENT = "record_runtime_environment";
    public static final String METHOD_RECORD_CALL_RELIABILITY = "record_call_reliability";
    public static final String METHOD_SET_CALL_FOCUS = "set_call_focus";
    public static final String METHOD_COMPLETE_RUNTIME_DISCOVERY = "complete_runtime_discovery";
    public static final String METHOD_RECORD_DEXKIT_CACHE = "record_dexkit_cache";
    public static final String METHOD_RECORD_DEXKIT_SCAN_FAILURE = "record_dexkit_scan_failure";
    public static final String METHOD_CLEAR_DEXKIT_CACHE = "clear_dexkit_cache";
    public static final String METHOD_CLAIM_DEXKIT_SCAN = "claim_dexkit_scan";
    public static final String METHOD_SETTINGS_STATE = "settings_state";
    public static final String METHOD_SAVE_SETTINGS = "save_settings";
    public static final String METHOD_RESTART_ZALO = "restart_zalo";
    public static final String METHOD_REQUEST_LSPOSED_SCOPE = "request_lsposed_scope";
    public static final String METHOD_RUNNING_TARGETS = "running_targets";
    public static final String METHOD_SYNC_PROPERTIES = "sync_properties";
    public static final String METHOD_APPLY_CONFIG = "apply_config";
    public static final String METHOD_CHECK_MODULE_UPDATE = "check_module_update";

    public static final String ACTION_SELF_CHECK_UPDATE = "com.ez.zalopatch.SELF_CHECK_UPDATE";
    public static final String ACTION_RECORD_NOTIFICATION_HISTORY =
            "com.ez.zalopatch.RECORD_NOTIFICATION_HISTORY";
    public static final String ACTION_COMPLETE_RUNTIME_DISCOVERY =
            "com.ez.zalopatch.COMPLETE_RUNTIME_DISCOVERY";
    public static final String ACTION_RECORD_RUNTIME_DISCOVERY_EVIDENCE =
            "com.ez.zalopatch.RECORD_RUNTIME_DISCOVERY_EVIDENCE";
    public static final String ACTION_RECORD_RUNTIME_ENVIRONMENT =
            "com.ez.zalopatch.RECORD_RUNTIME_ENVIRONMENT";
    public static final String ACTION_RECORD_CALL_RELIABILITY =
            "com.ez.zalopatch.RECORD_CALL_RELIABILITY";
    public static final String ACTION_RECORD_DEXKIT_CACHE =
            "com.ez.zalopatch.RECORD_DEXKIT_CACHE";
    public static final String ACTION_RECORD_DEXKIT_FAILURE =
            "com.ez.zalopatch.RECORD_DEXKIT_FAILURE";
    public static final String ACTION_CLEAR_DEXKIT_CACHE =
            "com.ez.zalopatch.CLEAR_DEXKIT_CACHE";
    public static final String EXTRA_VALUES = "values";

    private ModuleIpcContract() {
    }

    public static Uri providerUri() {
        return Uri.parse(PROVIDER_URI_STRING);
    }

    public static Uri prefsUri() {
        return Uri.parse(PREFS_URI_STRING);
    }

    public static Uri selfCheckUri() {
        return Uri.parse(SELF_CHECK_URI_STRING);
    }

    public static Uri symbolSchemaUri() {
        return Uri.parse(SYMBOL_SCHEMA_URI_STRING);
    }

    public static Uri notificationHistoryUri() {
        return Uri.parse(NOTIFICATION_HISTORY_URI_STRING);
    }

    public static Uri dexkitCacheUri() {
        return Uri.parse(DEXKIT_CACHE_URI_STRING);
    }

    public static Uri callRecordingsUri() {
        return Uri.parse(CALL_RECORDINGS_URI_STRING);
    }

    public static Uri callReliabilityUri() {
        return Uri.parse(CALL_RELIABILITY_URI_STRING);
    }

    public static Intent moduleBroadcastIntent(String action) {
        Intent intent = new Intent(action);
        intent.setComponent(new ComponentName(MODULE_PACKAGE, SELF_CHECK_RECEIVER_CLASS));
        intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        return intent;
    }

    public static boolean sendModuleBroadcast(Context context, String action, Bundle extras) {
        if (context == null || Build.VERSION.SDK_INT < 34) {
            return false;
        }
        Intent intent = moduleBroadcastIntent(action);
        if (extras != null) {
            intent.putExtras(extras);
        }
        return sendModuleBroadcast(context, intent);
    }

    public static boolean sendModuleBroadcast(Context context, Intent intent) {
        if (context == null || intent == null || Build.VERSION.SDK_INT < 34) {
            return false;
        }
        BroadcastOptions options = BroadcastOptions.makeBasic();
        options.setShareIdentityEnabled(true);
        context.sendBroadcast(intent, null, options.toBundle());
        return true;
    }
}
