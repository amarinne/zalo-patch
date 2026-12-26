package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public final class ModuleIpcContractTest {
    @Test
    public void urisPreservePublishedProviderContract() {
        assertEquals("com.ez.zalopatch.config", ModuleIpcContract.AUTHORITY);
        assertEquals("content://com.ez.zalopatch.config", ModuleIpcContract.PROVIDER_URI_STRING);
        assertEquals("content://com.ez.zalopatch.config/prefs", ModuleIpcContract.PREFS_URI_STRING);
        assertEquals("content://com.ez.zalopatch.config/self_check",
                ModuleIpcContract.SELF_CHECK_URI_STRING);
        assertEquals("content://com.ez.zalopatch.config/symbol_schema",
                ModuleIpcContract.SYMBOL_SCHEMA_URI_STRING);
        assertEquals("content://com.ez.zalopatch.config/notification_history",
                ModuleIpcContract.NOTIFICATION_HISTORY_URI_STRING);
        assertEquals("content://com.ez.zalopatch.config/dexkit_cache",
                ModuleIpcContract.DEXKIT_CACHE_URI_STRING);
        assertEquals("content://com.ez.zalopatch.config/call_recordings",
                ModuleIpcContract.CALL_RECORDINGS_URI_STRING);
        assertEquals("content://com.ez.zalopatch.config/call_reliability",
                ModuleIpcContract.CALL_RELIABILITY_URI_STRING);
        assertEquals("com.ez.zalopatch.SelfCheckReceiver",
                ModuleIpcContract.SELF_CHECK_RECEIVER_CLASS);
    }

    @Test
    public void actionsAndMethodsPreserveWireNames() {
        assertEquals("com.ez.zalopatch.SELF_CHECK_UPDATE",
                ModuleIpcContract.ACTION_SELF_CHECK_UPDATE);
        assertEquals("com.ez.zalopatch.RECORD_NOTIFICATION_HISTORY",
                ModuleIpcContract.ACTION_RECORD_NOTIFICATION_HISTORY);
        assertEquals("com.ez.zalopatch.COMPLETE_RUNTIME_DISCOVERY",
                ModuleIpcContract.ACTION_COMPLETE_RUNTIME_DISCOVERY);
        assertEquals("com.ez.zalopatch.RECORD_RUNTIME_DISCOVERY_EVIDENCE",
                ModuleIpcContract.ACTION_RECORD_RUNTIME_DISCOVERY_EVIDENCE);
        assertEquals("com.ez.zalopatch.RECORD_RUNTIME_ENVIRONMENT",
                ModuleIpcContract.ACTION_RECORD_RUNTIME_ENVIRONMENT);
        assertEquals("com.ez.zalopatch.RECORD_CALL_RELIABILITY",
                ModuleIpcContract.ACTION_RECORD_CALL_RELIABILITY);
        assertEquals("com.ez.zalopatch.RECORD_DEXKIT_CACHE",
                ModuleIpcContract.ACTION_RECORD_DEXKIT_CACHE);
        assertEquals("com.ez.zalopatch.RECORD_DEXKIT_FAILURE",
                ModuleIpcContract.ACTION_RECORD_DEXKIT_FAILURE);
        assertEquals("com.ez.zalopatch.CLEAR_DEXKIT_CACHE",
                ModuleIpcContract.ACTION_CLEAR_DEXKIT_CACHE);
        assertEquals("report_call_recording_finalization",
                ModuleIpcContract.METHOD_REPORT_CALL_FINALIZATION);
        assertEquals("is_host_allowed", ModuleIpcContract.METHOD_IS_HOST_ALLOWED);
        assertEquals("set_host_packages", ModuleIpcContract.METHOD_SET_HOST_PACKAGES);
        assertEquals("record_self_check", ModuleIpcContract.METHOD_RECORD_SELF_CHECK);
        assertEquals("record_notification_history",
                ModuleIpcContract.METHOD_RECORD_NOTIFICATION_HISTORY);
        assertEquals("reconcile_zalo_artifact", ModuleIpcContract.METHOD_RECONCILE_ZALO_ARTIFACT);
        assertEquals("record_runtime_discovery_evidence",
                ModuleIpcContract.METHOD_RECORD_RUNTIME_DISCOVERY_EVIDENCE);
        assertEquals("record_runtime_environment",
                ModuleIpcContract.METHOD_RECORD_RUNTIME_ENVIRONMENT);
        assertEquals("record_call_reliability",
                ModuleIpcContract.METHOD_RECORD_CALL_RELIABILITY);
        assertEquals("set_call_focus",
                ModuleIpcContract.METHOD_SET_CALL_FOCUS);
        assertEquals("complete_runtime_discovery",
                ModuleIpcContract.METHOD_COMPLETE_RUNTIME_DISCOVERY);
        assertEquals("record_dexkit_cache", ModuleIpcContract.METHOD_RECORD_DEXKIT_CACHE);
        assertEquals("record_dexkit_scan_failure",
                ModuleIpcContract.METHOD_RECORD_DEXKIT_SCAN_FAILURE);
        assertEquals("clear_dexkit_cache", ModuleIpcContract.METHOD_CLEAR_DEXKIT_CACHE);
        assertEquals("claim_dexkit_scan", ModuleIpcContract.METHOD_CLAIM_DEXKIT_SCAN);
        assertEquals("settings_state", ModuleIpcContract.METHOD_SETTINGS_STATE);
        assertEquals("save_settings", ModuleIpcContract.METHOD_SAVE_SETTINGS);
        assertEquals("restart_zalo", ModuleIpcContract.METHOD_RESTART_ZALO);
        assertEquals("sync_properties", ModuleIpcContract.METHOD_SYNC_PROPERTIES);
        assertEquals("apply_config", ModuleIpcContract.METHOD_APPLY_CONFIG);
        assertEquals("values", ModuleIpcContract.EXTRA_VALUES);
        assertEquals("host_package", ModuleIpcContract.PARAM_HOST_PACKAGE);
        assertFalse(ModuleIpcContract.sendModuleBroadcast(null,
                ModuleIpcContract.ACTION_SELF_CHECK_UPDATE, null));
    }
}
