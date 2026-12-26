package com.ez.zalopatch;

import android.test.AndroidTestCase;

import org.json.JSONArray;
import org.json.JSONObject;

public final class DiagnosticReportingTest extends AndroidTestCase {
    private static final String CLONE_A = "vn.example.insta";
    private static final String CLONE_B = "vn.example.instb";

    public void testSelfCheckAndDiagnosticsNameTheSelectedScope() {
        android.content.Context module = getContext();
        android.content.Context cloneA = HostPackages.scoped(module, CLONE_A);
        android.content.Context cloneB = HostPackages.scoped(module, CLONE_B);
        android.content.Context originalScope = HostPackages.scoped(module, HostPackages.ZALO);

        assertEquals("", SelfCheckData.providerHost(module));
        assertEquals("", SelfCheckData.providerHost(originalScope));
        assertEquals(CLONE_A, SelfCheckData.providerHost(cloneA));
        assertEquals(CLONE_B, SelfCheckData.providerHost(cloneB));

        assertEquals(HostPackages.ZALO, DiagnosticReportFactory.reportPackage(module));
        assertEquals(CLONE_A, DiagnosticReportFactory.reportPackage(cloneA));
        assertEquals(CLONE_B, DiagnosticReportFactory.reportPackage(cloneB));

        assertFalse(DiagnosticCaptureManager.requiresScopedCapture(module));
        assertFalse(DiagnosticCaptureManager.requiresScopedCapture(originalScope));
        assertTrue(DiagnosticCaptureManager.requiresScopedCapture(cloneA));
        assertTrue(DiagnosticCaptureManager.requiresScopedCapture(cloneB));
    }

    public void testSelectedRestartIsOwnUserOnlyButLegacyUserIdsRemainValid() {
        assertTrue(ConfigProvider.selectedRestartUserValid(-1, 0));
        assertTrue(ConfigProvider.selectedRestartUserValid(0, 0));
        assertTrue(ConfigProvider.selectedRestartUserValid(10, 10));
        assertFalse(ConfigProvider.selectedRestartUserValid(10, 0));
        assertFalse(ConfigProvider.selectedRestartUserValid(0, 10));
        assertFalse(ConfigProvider.selectedRestartUserValid(-2, 0));
    }

    public void testModuleSideRowsDoNotMakeHostSetupReady() {
        java.util.List<SelfCheckData.Row> rows = java.util.Arrays.asList(
                selfCheckRow("notifications.listener", "active", "", ""),
                selfCheckRow("notifications.listener_observer", "active", "", ""),
                selfCheckRow("calls.auto_record.storage", "active", "", ""));

        assertFalse(SelfCheckData.hasHostRuntime(rows));
        assertEquals("warning", DiagnosticReportFactory.setupState(true, true,
                SelfCheckData.hasHostRuntime(rows), SelfCheckData.counts(rows)));
    }

    public void testHostSchemaEvidenceRequiresArtifactAndRunIdentity() {
        java.util.List<SelfCheckData.Row> legacy = java.util.Collections.singletonList(
                selfCheckRow("symbol_schema", "active", "", ""));
        assertFalse(SelfCheckData.hasHostRuntime(legacy));

        java.util.List<SelfCheckData.Row> admitted = java.util.Collections.singletonList(
                selfCheckRow("symbol_schema", "active", "artifact", "run"));
        assertTrue(SelfCheckData.hasHostRuntime(admitted));
        SelfCheckData.Counts counts = SelfCheckData.counts(admitted);
        assertEquals("ready", DiagnosticReportFactory.setupState(true, true, true, counts));
        // The report rejects a previous module/artifact epoch even if its rows remain stored.
        assertEquals("warning", DiagnosticReportFactory.setupState(true, true, false, counts));
        assertEquals("failed", DiagnosticReportFactory.setupState(false, true, true, counts));
        assertEquals("failed", DiagnosticReportFactory.setupState(true, false, true, counts));
        counts.add(selfCheckRow("inbox.rows", "failed", "artifact", "run"));
        assertEquals("failed", DiagnosticReportFactory.setupState(true, true, false, counts));
    }

    private static SelfCheckData.Row selfCheckRow(
            String feature, String status, String artifact, String run) {
        return new SelfCheckData.Row(feature, status, 1, 1, "fixture", "", "", 1L,
                artifact, run);
    }

    public void testFiniteReceiptDisplaysTheServiceExpiry() throws Exception {
        String expires = "2027-01-11T07:00:00Z";
        DiagnosticUploader.Receipt receipt = syntheticReceipt("finite", expires);

        String text = DiagnosticReportActivity.receiptRetentionSummary(getContext(), receipt);

        assertTrue(text.contains(expires));
        assertFalse(text.contains("indefinite"));
        assertTrue(text.contains("does not confirm deletion"));
    }

    public void testLegacyReceiptDisclosesIndefiniteRetention() throws Exception {
        DiagnosticUploader.Receipt receipt = syntheticReceipt("indefinite", JSONObject.NULL);

        String text = DiagnosticReportActivity.receiptRetentionSummary(getContext(), receipt);

        assertTrue(text.contains("indefinite retention"));
        assertTrue(text.contains("No automatic expiry"));
        assertFalse(text.contains("90"));
    }

    /** Uses a synthetic response without uploads or preference changes. */
    private static DiagnosticUploader.Receipt syntheticReceipt(String policy, Object expires)
            throws Exception {
        String reportId = "R1-00000000000000000000000001";
        JSONObject json = new JSONObject().put("reportId", reportId)
                .put("receivedAtUtc", "2026-10-13T07:00:00Z")
                .put("rawExpiresAtUtc", expires).put("retentionPolicy", policy);
        DiagnosticUploader.Result result = DiagnosticUploader.mapResponse(
                201, json.toString(), reportId);
        assertTrue(result.successful());
        return result.receipt;
    }

    public void testMetadataEnvelopeUsesSharedIntakeContractWithoutPrivatePayloadFields()
            throws Exception {
        DiagnosticReportDraft draft = DiagnosticReportFactory.createMetadataOnly(
                getContext(), "compatibility", "Metadata envelope test");
        JSONObject root = new JSONObject(draft.json());

        assertTrue(DiagnosticReportContract.validDraftJson(draft.json()));
        assertEquals(1, root.getInt("envelopeVersion"));
        assertEquals("zalo_patch", root.getString("product"));
        assertEquals(1, root.getInt("productReportVersion"));
        assertEquals("compatibility", root.getString("category"));
        assertTrue(BuildConfig.DIAGNOSTIC_INTAKE_URL.startsWith("https://"));
        assertTrue(BuildConfig.DIAGNOSTIC_INTAKE_URL.endsWith("/v1/reports"));

        JSONObject product = root.getJSONObject("productMetadata");
        assertTrue(product.has("runtimeFramework"));
        assertTrue(product.has("runtimeMode"));
        assertTrue(product.has("configOwner"));
        assertTrue(product.has("runtimeEvidence"));
        assertTrue(product.has("runtimeEnvironmentReported"));
        assertTrue(product.has("configState"));
        assertTrue(product.has("lsposedScope"));
        assertTrue(product.has("runningTargets"));
        assertTrue(product.has("registeredClones"));
        JSONObject remap = product.getJSONObject("remapEvidence");
        assertFalse(remap.getBoolean("requestedForReport"));
        assertTrue(remap.has("exactBundledProfileMapped"));
        assertTrue(remap.has("installedZaloVersionCode"));
        assertTrue(remap.has("artifact"));
        assertTrue(remap.has("candidates"));
        assertTrue(remap.has("stableSurfaceMetadata"));
        assertTrue(remap.has("structuredEvidenceTruncated"));
        JSONObject setup = product.getJSONObject("setupChecks");
        assertTrue(setup.has("zaloPackagePresent"));
        assertTrue(setup.has("symbolSchemaValid"));
        assertTrue(setup.has("runtimeSelfCheckPresent"));
        assertTrue(setup.has("internetPermissionGranted"));
        String rootStatus = setup.getString("rootAccessStatus");
        assertTrue("not_checked".equals(rootStatus)
                || "granted".equals(rootStatus)
                || "denied".equals(rootStatus)
                || "error".equals(rootStatus));

        JSONObject raw = root.getJSONObject("rawDiagnostics");
        assertEquals("", raw.getString("diagnosticEventsAndLogs"));
        assertEquals("", raw.getString("crashExcerpt"));
        assertEquals("", raw.getString("lsposedModuleLines"));
        assertNotNull(raw.getJSONObject("runtimeSettings"));

        JSONArray selfCheck = product.getJSONArray("selfCheckRows");
        for (int index = 0; index < selfCheck.length(); index++) {
            JSONObject row = selfCheck.getJSONObject(index);
            assertFalse(row.has("detail"));
            assertFalse(row.has("error"));
            assertFalse(row.has("uid"));
            assertFalse(row.has("title"));
        }
        assertNotNull(product.getJSONArray("runtimeStatusTrace"));

        String encoded = draft.json().toLowerCase(java.util.Locale.US);
        assertFalse(encoded.contains("notificationhistory"));
        assertFalse(encoded.contains("recallmessages"));
        assertFalse(encoded.contains("notificationrules"));
        assertFalse(encoded.contains("messagebody"));
        assertFalse(encoded.contains("callrecordings"));
    }

    public void testRuntimeStatusTracePersistsSanitizedFailureMetadata() throws Exception {
        String previous = RuntimeStatusTraceStore.raw(getContext());
        try {
            RuntimeStatusTraceStore.restore(getContext(), "[]");
            android.content.ContentValues values = new android.content.ContentValues();
            values.put("status", "failed");
            values.put("target", "NotificationManager#notifyAsUser");
            values.put("error", "IllegalArgumentException: Unknown authority com.ez.zalopatch.config");
            values.put("updated_at", 123L);
            values.put("artifact_generation", "artifact");
            values.put("run_id", "run");
            RuntimeStatusTraceStore.record(getContext(), "notifications.history", values);

            java.util.List<JSONObject> events = RuntimeStatusTraceStore.load(getContext());
            assertEquals(1, events.size());
            JSONObject event = events.get(0);
            assertEquals("notifications.history", event.getString("feature"));
            assertEquals("IllegalArgumentException", event.getString("errorType"));
            assertEquals("unknown_authority", event.getString("errorCode"));
            assertFalse(event.toString().contains("com.ez.zalopatch.config"));
        } finally {
            RuntimeStatusTraceStore.restore(getContext(), previous);
        }
    }

    public void testOutcomeEvidenceSurvivesTraceWithoutPayloads() throws Exception {
        String previous = RuntimeStatusTraceStore.raw(getContext());
        try {
            RuntimeStatusTraceStore.restore(getContext(), "[]");
            android.content.ContentValues values = new android.content.ContentValues();
            values.put("status", "stale");
            values.put("target", "outcome:me_full_zinstant");
            values.put("detail", new JSONObject().put("outcome", "visible_after_hide")
                    .put("route", "me_full_zinstant").put("marker_present", true).put("samples", 2)
                    .put("width", 300).put("height", 100).put("message", "private-payload")
                    .put("contact", "private-contact").toString() + "\nconfig_source=fixture");
            values.put("error", "OutcomeDrift: visible_after_hide");
            values.put("artifact_generation", "artifact");
            values.put("profile_sha256", "schema");
            values.put("run_id", "run");
            RuntimeStatusTraceStore.record(getContext(), "me_cleanup.zstyle", values);
            JSONObject event = RuntimeStatusTraceStore.load(getContext()).get(0);
            assertEquals("visible_after_hide", event.getString("errorCode"));
            assertEquals(300, event.getJSONObject("outcomeEvidence").getInt("width"));
            assertEquals("schema", event.getString("profileSha256"));
            assertFalse(event.toString().contains("private-"));
            assertFalse(event.toString().contains("config_source"));
        } finally {
            RuntimeStatusTraceStore.restore(getContext(), previous);
        }
    }

    public void testRuntimeStatusTracePersistsSanitizedCallLifecycle() throws Exception {
        String previous = RuntimeStatusTraceStore.raw(getContext());
        try {
            RuntimeStatusTraceStore.restore(getContext(), "[]");
            android.content.ContentValues values = new android.content.ContentValues();
            values.put("status", "active");
            values.put("target", "PeerJNI#zrtc_peer_start_record_audio");
            values.put("detail", "start direction=incoming trigger=onCallAudioState "
                    + "media=audio_only display_name=Private phone_number=0123456789");
            values.put("updated_at", 123L);
            values.put("artifact_generation", "artifact");
            values.put("run_id", "run");
            RuntimeStatusTraceStore.record(getContext(), "calls.auto_record.native", values);
            RuntimeStatusTraceStore.record(getContext(), "calls.auto_record.native", values);

            java.util.List<JSONObject> events = RuntimeStatusTraceStore.load(getContext());
            assertEquals(2, events.size());
            JSONObject event = events.get(0);
            assertEquals("calls.auto_record.native", event.getString("feature"));
            assertEquals("direction=incoming trigger=onCallAudioState media=audio_only",
                    event.getString("detail"));
            String encoded = events.toString().toLowerCase(java.util.Locale.US);
            assertFalse(encoded.contains("private"));
            assertFalse(encoded.contains("0123456789"));
            assertFalse(encoded.contains("display_name"));
            assertFalse(encoded.contains("phone_number"));
        } finally {
            RuntimeStatusTraceStore.restore(getContext(), previous);
        }
    }

    public void testRuntimeDiscoveryEvidenceStorePersistsStructuredMetadata() {
        RemapEvidenceStore.clear(getContext());
        try {
            assertTrue(RemapEvidenceStore.record(getContext(), 260801903L,
                    "candidate", "CANDIDATE inbox_adapter=of1.h1"));
            assertTrue(RemapEvidenceStore.record(getContext(), 260801903L,
                    "surface", "VIEW com.zing.zalo.ui.maintab.msg.MessagesView"));

            RemapEvidenceStore.Snapshot snapshot = RemapEvidenceStore.load(getContext());
            assertEquals(260801903L, snapshot.versionCode());
            assertTrue(snapshot.candidates().contains("CANDIDATE inbox_adapter=of1.h1"));
            assertTrue(snapshot.surfaces().contains(
                    "VIEW com.zing.zalo.ui.maintab.msg.MessagesView"));
        } finally {
            RemapEvidenceStore.clear(getContext());
        }
    }

    public void testRuntimeDiscoveryReceiverFallbackPersistsEvidenceAndCompletion() {
        RemapEvidenceStore.clear(getContext());
        long previousCompleted = DiagnosticsState.runtimeDiscoveryLastVersionCode(getContext());
        try {
            android.content.Intent evidence = new android.content.Intent(
                    SelfCheckReceiver.ACTION_RECORD_RUNTIME_DISCOVERY_EVIDENCE)
                    .putExtra("version_code", 260801903L)
                    .putExtra("kind", "candidate")
                    .putExtra("value", "CANDIDATE inbox_adapter=of1.h1");
            SelfCheckReceiver.handleAllowed(getContext(), evidence);

            RemapEvidenceStore.Snapshot snapshot = RemapEvidenceStore.load(getContext());
            assertEquals(260801903L, snapshot.versionCode());
            assertTrue(snapshot.candidates().contains("CANDIDATE inbox_adapter=of1.h1"));

            android.content.Intent completion = new android.content.Intent(
                    SelfCheckReceiver.ACTION_COMPLETE_RUNTIME_DISCOVERY)
                    .putExtra("version_code", 260801903L);
            SelfCheckReceiver.handleAllowed(getContext(), completion);
            assertEquals(260801903L,
                    DiagnosticsState.runtimeDiscoveryLastVersionCode(getContext()));
        } finally {
            RemapEvidenceStore.clear(getContext());
            TweakStore.preferences(getContext()).edit()
                    .putLong(DiagnosticsState.KEY_RUNTIME_DISCOVERY_LAST_VERSION_CODE,
                            previousCompleted)
                    .commit();
            TweakStore.initialize(getContext());
        }
    }

    public void testRuntimeEnvironmentProviderAndReceiverFallbackPersistEvidence() {
        long zaloVersion = SymbolSchema.installedZaloVersionCode(getContext());
        java.util.Map<String, ?> previous = RuntimeEnvironment.snapshotForTest(getContext());
        RuntimeEnvironment.clearForTest(getContext());
        try {
            android.os.Bundle extras = new android.os.Bundle();
            extras.putString("framework", "lspatch");
            extras.putString("runtime_mode", RuntimeMode.Loader.LSPATCH_MANAGER.wireValue);
            extras.putString("config_owner", RuntimeMode.ConfigOwner.COMPANION.wireValue);
            extras.putString("runtime_evidence", "wrapper_metadata:useManager=true");
            extras.putInt("module_version_code", BuildConfig.VERSION_CODE);
            extras.putLong("zalo_version_code", zaloVersion);
            android.os.Bundle response = getContext().getContentResolver().call(
                    android.net.Uri.parse("content://com.ez.zalopatch.config"),
                    "record_runtime_environment", null, extras);
            assertNotNull(response);
            assertTrue(response.getBoolean("recorded", false));
            RuntimeEnvironment.Snapshot provider = RuntimeEnvironment.current(getContext());
            assertTrue(provider.reported());
            assertEquals(RuntimeEnvironment.Framework.LSPATCH, provider.framework());
            assertEquals(RuntimeMode.Loader.LSPATCH_MANAGER, provider.loader());
            assertEquals(RuntimeMode.ConfigOwner.COMPANION, provider.owner());
            assertEquals("wrapper_metadata:useManager=true", provider.evidence());

            // A delayed report must not become evidence for the newly installed target version.
            android.os.Bundle stale = new android.os.Bundle(extras);
            stale.putLong("zalo_version_code", zaloVersion + 1L);
            stale.putString("framework", "lsposed");
            stale.putString("runtime_mode", RuntimeMode.Loader.LSPOSED.wireValue);
            assertNull(getContext().getContentResolver().call(
                    android.net.Uri.parse("content://com.ez.zalopatch.config"),
                    "record_runtime_environment", null, stale));
            android.content.Intent staleFallback = new android.content.Intent(
                    SelfCheckReceiver.ACTION_RECORD_RUNTIME_ENVIRONMENT).putExtras(stale);
            SelfCheckReceiver.handleAllowed(getContext(), staleFallback);
            RuntimeEnvironment.Snapshot retained = RuntimeEnvironment.current(getContext());
            assertTrue(retained.reported());
            assertEquals(RuntimeEnvironment.Framework.LSPATCH, retained.framework());
            assertEquals(RuntimeMode.Loader.LSPATCH_MANAGER, retained.loader());
            assertEquals(provider.updatedAtMs(), retained.updatedAtMs());

            if (android.os.Build.VERSION.SDK_INT < 34) return;
            android.content.Intent fallback = new android.content.Intent(
                    SelfCheckReceiver.ACTION_RECORD_RUNTIME_ENVIRONMENT)
                    .setComponent(new android.content.ComponentName(getContext(),
                            SelfCheckReceiver.class))
                    .putExtra("framework", "lsposed")
                    .putExtra("runtime_mode", RuntimeMode.Loader.LSPOSED.wireValue)
                    .putExtra("config_owner", RuntimeMode.ConfigOwner.COMPANION.wireValue)
                    .putExtra("runtime_evidence", "module_in_data_app")
                    .putExtra("module_version_code", BuildConfig.VERSION_CODE)
                    .putExtra("zalo_version_code", zaloVersion);
            android.app.BroadcastOptions options = android.app.BroadcastOptions.makeBasic();
            options.setShareIdentityEnabled(true);
            getContext().sendBroadcast(fallback, null, options.toBundle());
            long deadline = android.os.SystemClock.uptimeMillis() + 2_000L;
            while (RuntimeEnvironment.current(getContext()).loader() != RuntimeMode.Loader.LSPOSED
                    && android.os.SystemClock.uptimeMillis() < deadline) {
                android.os.SystemClock.sleep(25L);
            }
            assertEquals(RuntimeMode.Loader.LSPOSED, RuntimeEnvironment.current(getContext()).loader());
        } finally {
            RuntimeEnvironment.restoreForTest(getContext(), previous);
        }
    }

    public void testNotificationRulesReachProviderWithoutPropertyMirror() throws Exception {
        android.content.SharedPreferences prefs = TweakStore.preferences(getContext());
        boolean hadValue = prefs.contains(NotificationRuleStore.PREF_KEY);
        String previous = prefs.getString(NotificationRuleStore.PREF_KEY, "");
        NotificationRuleStore.RuleSet rules = new NotificationRuleStore.RuleSet(
                java.util.Collections.singletonList("provider-only-rule"), null, null, null);
        String encoded = NotificationRuleStore.encode(rules);
        try {
            assertTrue(prefs.edit().putString(NotificationRuleStore.PREF_KEY, encoded).commit());
            android.database.Cursor cursor = getContext().getContentResolver().query(
                    android.net.Uri.withAppendedPath(
                            ConfigProvider.URI, NotificationRuleStore.PREF_KEY),
                    null, null, null, null);
            assertNotNull(cursor);
            String providerJson = null;
            try {
                assertTrue(cursor.moveToFirst());
                providerJson = cursor.getString(cursor.getColumnIndexOrThrow("value"));
            } finally {
                cursor.close();
            }
            NotificationRuleStore.RuleSet resolved =
                    NotificationRuleStore.resolve(null, providerJson);
            assertEquals(1, resolved.total());
            assertEquals("provider-only-rule", resolved.list(
                    NotificationRuleStore.Type.KEYWORD_BLOCKLIST).get(0));
        } finally {
            android.content.SharedPreferences.Editor editor = prefs.edit();
            if (hadValue) editor.putString(NotificationRuleStore.PREF_KEY, previous);
            else editor.remove(NotificationRuleStore.PREF_KEY);
            editor.commit();
        }
    }
}
