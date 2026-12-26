package com.ez.zalopatch;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class DiagnosticReportContractTest {
    @Test
    public void descriptionValidationBlocksShortGibberishAndSecrets() {
        assertEquals(DiagnosticReportContract.DescriptionIssue.TOO_SHORT,
                DiagnosticReportContract.validateDescription(""));
        assertEquals(DiagnosticReportContract.DescriptionIssue.TOO_SHORT,
                DiagnosticReportContract.validateDescription("Ff"));
        assertEquals(DiagnosticReportContract.DescriptionIssue.TOO_SHORT,
                DiagnosticReportContract.validateDescription("Mmms"));
        assertEquals(DiagnosticReportContract.DescriptionIssue.TOO_SHORT,
                DiagnosticReportContract.validateDescription("aaaaaaaaaa"));
        assertEquals(DiagnosticReportContract.DescriptionIssue.CONTAINS_SECRET,
                DiagnosticReportContract.validateDescription("token sk-abcdefghijklmnopqrstuvwxyz123456"));
        assertEquals(DiagnosticReportContract.DescriptionIssue.CONTAINS_SECRET,
                DiagnosticReportContract.validateDescription("OPENAI_API_KEY=rawvalue_1234567890abcdef"));
        assertEquals(DiagnosticReportContract.DescriptionIssue.CONTAINS_SECRET,
                DiagnosticReportContract.validateDescription("X-API-KEY: rawvalue_1234567890abcdef"));
        assertEquals(DiagnosticReportContract.DescriptionIssue.VALID,
                DiagnosticReportContract.validateDescription("Authorization: none when opening chat settings."));
        assertEquals(DiagnosticReportContract.DescriptionIssue.VALID,
                DiagnosticReportContract.validateDescription("Bearer token expired after updating Zalo."));
        assertEquals(DiagnosticReportContract.DescriptionIssue.VALID,
                DiagnosticReportContract.validateDescription("无法使用"));
        assertEquals(DiagnosticReportContract.DescriptionIssue.VALID,
                DiagnosticReportContract.validateDescription("New Zalo 26.11.02 update broke inbox hooks."));
    }

    @Test
    public void reportIdUsesCrockfordEncodingOf128Bits() {
        byte[] bytes = new byte[16];
        bytes[15] = 1;
        String reportId = DiagnosticReportContract.reportIdFromBytes(bytes);

        assertEquals("R1-00000000000000000000000001", reportId);
        assertTrue(DiagnosticReportContract.validReportId(reportId));
        assertFalse(DiagnosticReportContract.validReportId(
                "R1-0000000000000000000000000I"));
    }

    @Test
    public void utf8DescriptionBoundNeverSplitsCodePoint() {
        String bounded = DiagnosticReportContract.utf8Prefix("a🙂b", 5);

        assertEquals("a🙂", bounded);
        assertEquals(5, bounded.getBytes(StandardCharsets.UTF_8).length);
    }

    @Test
    public void truncationKeepsOldestPrefixAndNewestWholeLines() {
        StringBuilder value = new StringBuilder();
        for (int index = 0; index < 40; index++) {
            value.append("line-").append(index).append('\n');
        }

        DiagnosticReportContract.BoundedText result =
                DiagnosticReportContract.truncateLines(value.toString(), 96);

        assertTrue(result.truncated());
        assertTrue(result.text().contains("TRUNCATED"));
        assertTrue(DiagnosticReportContract.utf8Bytes(result.text()) <= 96);
        assertFalse(result.text().endsWith("line-3"));
    }

    @Test
    public void sanitizerRedactsUrisCredentialsAndThrowableMessages() {
        String value = "url=https://example.test/private token=secret "
                + "java.lang.IllegalStateException: private text";

        String sanitized = DiagnosticReportContract.redactLine(value);

        assertFalse(sanitized.contains("example.test"));
        assertFalse(sanitized.contains("secret"));
        assertFalse(sanitized.contains("private text"));
        assertTrue(sanitized.contains("<uri redacted>"));
        assertTrue(sanitized.contains("token=<redacted>"));
        assertTrue(sanitized.contains("IllegalStateException: <message redacted>"));
    }

    @Test
    public void crashFilterKeepsOnlyAllowedProcessesAndDropsMessages() {
        String crash = "FATAL EXCEPTION: main\n"
                + "Process: com.other.app, PID: 1\n"
                + "java.lang.IllegalStateException: other private\n"
                + "FATAL EXCEPTION: main\n"
                + "Process: com.zing.zalo, PID: 2\n"
                + "java.lang.IllegalStateException: zalo private\n"
                + "    at com.zing.zalo.Example.run(Example.java:1)\n";

        String filtered = DiagnosticCaptureCollector.filterAllowedCrashBlocks(crash);

        assertFalse(filtered.contains("com.other.app"));
        assertFalse(filtered.contains("zalo private"));
        assertTrue(filtered.contains("Process: com.zing.zalo"));
        assertTrue(filtered.contains("IllegalStateException: <message redacted>"));
    }

    @Test
    public void moduleLogFilterDropsKnownIdentityAndTitleSnapshots() {
        String logs = "ZaloPatch: [Inbox] ROW uid=123 | title=Private chat\n"
                + "ZaloPatch: [Inbox] Tap row -> uid=123 title=Private chat\n"
                + "ZaloPatch: [MeCleanup] TabMe item snapshot title=Private\n"
                + "ZaloPatch: [Inbox] Category histogram: group=4\n";

        String filtered = DiagnosticCaptureCollector.filterSafeModuleLines(logs);

        assertFalse(filtered.contains("Private"));
        assertFalse(filtered.contains("uid=123"));
        assertTrue(filtered.contains("Category histogram"));
    }

    @Test
    public void moduleLogFilterKeepsRemapShapesButDropsLiveDiscoveryValues() {
        String logs = "ZaloPatch: [RuntimeDiscovery] CANDIDATE inbox_adapter=ab.c\n"
                + "ZaloPatch: [RuntimeDiscovery] VIEW com.zing.zalo.ui.maintab.MainTabView\n"
                + "ZaloPatch: [RuntimeDiscovery]   fields -> A:int, B:ab.c\n"
                + "ZaloPatch: [RuntimeDiscovery]     field x -> ab.c ints=[a=4, b=12345]\n";

        String filtered = DiagnosticCaptureCollector.filterSafeModuleLines(logs);

        assertTrue(filtered.contains("CANDIDATE inbox_adapter=ab.c"));
        assertTrue(filtered.contains("fields -> A:int"));
        assertFalse(filtered.contains("b=12345"));
    }

    @Test
    public void uploaderPreservesDistinctFailureClasses() {
        assertEquals(DiagnosticUploader.Kind.INVALID_REPORT,
                DiagnosticUploader.mapStatus(400));
        assertEquals(DiagnosticUploader.Kind.REPORT_ID_COLLISION,
                DiagnosticUploader.mapStatus(409));
        assertEquals(DiagnosticUploader.Kind.REQUEST_TOO_LARGE,
                DiagnosticUploader.mapStatus(413));
        assertEquals(DiagnosticUploader.Kind.RATE_LIMITED,
                DiagnosticUploader.mapStatus(429));
        assertEquals(DiagnosticUploader.Kind.STORAGE_UNAVAILABLE,
                DiagnosticUploader.mapStatus(503));
        assertEquals(DiagnosticUploader.Kind.REDIRECT_REJECTED,
                DiagnosticUploader.mapStatus(302));
        assertEquals(DiagnosticUploader.Kind.SERVER_ERROR,
                DiagnosticUploader.mapStatus(500));
    }

    @Test
    public void mappedHealthyCompatibilityReportDoesNotRequireGuidedCapture() {
        assertFalse(DiagnosticReportActivity.requiresGuidedCapture(
                "compatibility", true, true, true, 0, 0));
    }

    @Test
    public void unhealthyCompatibilityReportRequiresGuidedCapture() {
        assertTrue(DiagnosticReportActivity.requiresGuidedCapture(
                "compatibility", true, true, true, 0, 1));
        assertTrue(DiagnosticReportActivity.requiresGuidedCapture(
                "compatibility", false, true, true, 0, 0));
    }

    @Test
    public void behaviorReportRecommendsGuidedCapture() {
        assertTrue(DiagnosticReportActivity.requiresGuidedCapture(
                "hook_behavior", true, true, true, 0, 0));
    }

    @Test
    public void remapLogExtractionKeepsMetadataOnlyDiscoveryLines() {
        java.util.LinkedHashSet<String> candidates = new java.util.LinkedHashSet<>();
        java.util.LinkedHashSet<String> surfaces = new java.util.LinkedHashSet<>();

        DiagnosticReportFactory.collectRemapLinesForTest(
                "ZaloPatch: [RuntimeDiscovery] CANDIDATE inbox_adapter=ab.c\n"
                        + "ZaloPatch: [RuntimeDiscovery] VIEW com.zing.zalo.ui.maintab.MainTabView\n"
                        + "ZaloPatch: [Inbox] ROW uid=private title=private",
                candidates, surfaces);

        assertEquals(1, candidates.size());
        assertEquals(1, surfaces.size());
        assertFalse(candidates.toString().contains("private"));
    }

    @Test
    public void uploadRequiresReviewOfTheExactDraft() {
        assertFalse(DiagnosticReportActivity.canUpload("R1-A", null));
        assertFalse(DiagnosticReportActivity.canUpload("R1-A", "R1-B"));
        assertTrue(DiagnosticReportActivity.canUpload("R1-A", "R1-A"));
    }

    @Test
    public void rootlessCaptureProducesExplicitMetadataOnlyEnvelope() {
        DiagnosticCaptureCollector.CapturedData data =
                new DiagnosticCaptureCollector(new DiagnosticRootProcessRunner())
                        .collect(123L, RootAccess.State.ABSENT);

        assertEquals("metadata_only_root_denied", data.outcome());
        assertEquals("error", data.rootAccessStatus());
        assertEquals(java.util.Collections.singletonList("root_access"),
                data.commandFailures());
        assertEquals("", data.logs());
        assertEquals("", data.crashExcerpt());
        assertEquals("", data.lsposedLines());
    }

    @Test
    public void processAndCrashFiltersIncludeRegisteredClonesAndRejectUnregisteredOrMalformed() {
        java.util.Set<String> extras = new java.util.LinkedHashSet<>(java.util.Arrays.asList(
                "vn.example.zalo2", "com.zing.zalo;id", "bad pkg"));
        String command = DiagnosticCaptureCollector.buildProcessCommand(extras);
        assertTrue(command.contains("vn\\.example\\.zalo2"));
        assertFalse(command.contains(";id"));
        assertFalse(command.contains("bad pkg"));

        String ps = "USER UID PID ETIME NAME\n"
                + "u0_a248 10248 7617 07:48:45 com.zing.zalo\n"
                + "u999_a248 99910248 9001 00:05:10 com.zing.zalo:push\n"
                + "u0_a300 10300 8100 00:12:00 vn.example.zalo2\n"
                + "u0_a301 10301 8101 00:12:00 com.zing.zalo2\n"
                + "u0_a302 10302 8102 00:12:00 com.other.app\n";
        String filteredPs = DiagnosticCaptureCollector.filterProcessLines(ps, extras);
        assertTrue(filteredPs.contains("com.zing.zalo\n"));
        assertTrue(filteredPs.contains("u999_a248"));
        assertTrue(filteredPs.contains("vn.example.zalo2"));
        assertFalse(filteredPs.contains("com.zing.zalo2"));
        assertFalse(filteredPs.contains("com.other.app"));

        String crash = "FATAL EXCEPTION: main\n"
                + "Process: vn.example.zalo2, PID: 8100\n"
                + "java.lang.IllegalStateException: clone secret\n"
                + "FATAL EXCEPTION: main\n"
                + "Process: com.zing.zalo2, PID: 8101\n"
                + "java.lang.IllegalStateException: unregistered\n";
        String filteredCrash = DiagnosticCaptureCollector.filterAllowedCrashBlocks(crash, extras);
        assertTrue(filteredCrash.contains("Process: vn.example.zalo2"));
        assertFalse(filteredCrash.contains("clone secret"));
        assertFalse(filteredCrash.contains("com.zing.zalo2"));
    }

    @Test
    public void lsposedFilterPreservesByteHeadersWithoutFalselyMarkingMatched() {
        String emptyLog = "lsposed_log=present\n"
                + "lsposed_log_bytes=819200\n"
                + "lsposed_all_log_bytes=2048\n";
        assertEquals("empty", DiagnosticCaptureCollector.readLsposedStatus(emptyLog));
        String headerOnly = DiagnosticCaptureCollector.filterLsposedLines(emptyLog);
        assertTrue(headerOnly.contains("lsposed_log_bytes=819200"));
        assertTrue(headerOnly.contains("lsposed_all_log_bytes=2048"));

        String matchedLog = emptyLog + "I/ZaloPatch: loaded into com.zing.zalo\n";
        assertEquals("matched", DiagnosticCaptureCollector.readLsposedStatus(matchedLog));
        assertTrue(DiagnosticCaptureCollector.filterLsposedLines(matchedLog)
                .contains("loaded into com.zing.zalo"));
    }

    @Test
    public void scopeAndRunningTargetsMetadataSanitizeUnrelatedApps() throws Exception {
        LsposedScopeHelper.Snapshot scope = new LsposedScopeHelper.Snapshot(
                LsposedScopeHelper.Status.MISSING,
                java.util.Arrays.asList(HostPackages.ZALO, "vn.example.zalo2"),
                java.util.Arrays.asList("vn.example.zalo2", "com.private.bank"),
                java.util.Collections.singletonList(HostPackages.ZALO),
                true, "SecurityException: hidden detail", false);
        org.json.JSONObject scopeJson = DiagnosticReportFactory.buildLsposedScopeJson(
                scope, HostPackages.ZALO, true);
        assertEquals("missing", scopeJson.getString("status"));
        assertTrue(scopeJson.getBoolean("scopeReadable"));
        assertTrue(scopeJson.getBoolean("multiUserProfiles"));
        assertFalse(scopeJson.getBoolean("selectedTargetInScope"));
        assertEquals(2, scopeJson.getInt("installedTargetCount"));
        assertEquals(1, scopeJson.getInt("inScopeTargetCount"));
        assertEquals(1, scopeJson.getInt("missingTargetCount"));
        assertEquals(HostPackages.ZALO, scopeJson.getJSONArray("missingTargets").getString(0));
        assertTrue(scopeJson.getString("error").startsWith("SecurityException"));
        assertFalse(scopeJson.toString().contains("com.private.bank"));
        assertFalse(scopeJson.toString().contains("hidden detail"));

        RunningTargetStatus.QueryResult query = RunningTargetStatus.QueryResult.available(
                java.util.Arrays.asList(
                        new RunningTargetStatus.Target(99910248, 9001, HostPackages.ZALO,
                                RunningTargetStatus.TargetState.UP_TO_DATE, 462L),
                        new RunningTargetStatus.Target(10300, 8100, "vn.example.zalo2:push",
                                RunningTargetStatus.TargetState.STALE, 447L),
                        new RunningTargetStatus.Target(10400, 8200, "com.private.bank",
                                RunningTargetStatus.TargetState.UP_TO_DATE, 462L)));
        org.json.JSONObject runningJson = DiagnosticReportFactory.buildRunningTargetsJson(
                query, HostPackages.ZALO, 462,
                java.util.Collections.singleton("vn.example.zalo2"));
        assertTrue(runningJson.getBoolean("available"));
        assertEquals("up_to_date", runningJson.getString("status"));
        assertEquals(1, runningJson.getInt("matchingCount"));
        assertEquals(999, runningJson.getJSONArray("matchingUserIds").getInt(0));
        assertEquals(3, runningJson.getInt("allHookedCount"));
        assertEquals(2, runningJson.getJSONArray("allHookedUserIds").length());
        assertEquals(0, runningJson.getJSONArray("allHookedUserIds").getInt(0));
        assertEquals(999, runningJson.getJSONArray("allHookedUserIds").getInt(1));
        assertEquals("vn.example.zalo2:push",
                runningJson.getJSONArray("targets").getJSONObject(1).getString("processName"));
        assertEquals("<other>",
                runningJson.getJSONArray("targets").getJSONObject(2).getString("processName"));
        assertFalse(runningJson.toString().contains("com.private.bank"));

        org.json.JSONObject configJson = DiagnosticReportFactory.buildConfigStateJson(
                null, true, true);
        assertEquals(0, configJson.getInt("activeSnapshotModuleVersion"));
        assertTrue(configJson.getBoolean("publishedSnapshotPresent"));
        assertTrue(configJson.getBoolean("usesRemoteTransport"));
    }

    @Test
    public void lsposedScopeErrorNeverLeaksRawExceptionMessage() throws Exception {
        LsposedScopeHelper.Snapshot typed = new LsposedScopeHelper.Snapshot(
                LsposedScopeHelper.Status.UNKNOWN,
                java.util.Collections.emptyList(), java.util.Collections.emptyList(),
                java.util.Collections.emptyList(), false,
                "SecurityException: uid 10331 path /data/secret", false);
        org.json.JSONObject typedJson = DiagnosticReportFactory.buildLsposedScopeJson(
                typed, HostPackages.ZALO, false);
        assertTrue(typedJson.getString("error").startsWith("SecurityException"));
        assertFalse(typedJson.toString().contains("/data/secret"));

        LsposedScopeHelper.Snapshot rawFreeText = new LsposedScopeHelper.Snapshot(
                LsposedScopeHelper.Status.UNKNOWN,
                java.util.Collections.emptyList(), java.util.Collections.emptyList(),
                java.util.Collections.emptyList(), false, "binder call failed for uid 10331", false);
        org.json.JSONObject rawFreeTextJson = DiagnosticReportFactory.buildLsposedScopeJson(
                rawFreeText, HostPackages.ZALO, false);
        assertEquals("", rawFreeTextJson.getString("error"));
        assertFalse(rawFreeTextJson.toString().contains("10331"));

        LsposedScopeHelper.Snapshot oneWordSecret = new LsposedScopeHelper.Snapshot(
                LsposedScopeHelper.Status.UNKNOWN,
                java.util.Collections.emptyList(), java.util.Collections.emptyList(),
                java.util.Collections.emptyList(), false, "com.private.clone", false);
        org.json.JSONObject oneWordJson = DiagnosticReportFactory.buildLsposedScopeJson(
                oneWordSecret, HostPackages.ZALO, false);
        assertEquals("", oneWordJson.getString("error"));
        assertFalse(oneWordJson.toString().contains("com.private.clone"));
    }

    @Test
    public void rootAccessReadsBaseModulePrefsThroughScopedCloneContext() {
        FrameworkConfigPublicationTest.TestContext base =
                new FrameworkConfigPublicationTest.TestContext();
        base.getSharedPreferences(UiSettings.PREFS_NAME, android.content.Context.MODE_PRIVATE)
                .edit()
                .putString("capability.root_access.state", RootAccess.State.GRANTED.name())
                .putInt("capability.root_access.module_version", BuildConfig.VERSION_CODE)
                .commit();
        android.content.Context scopedClone = HostPackages.scoped(base, "vn.example.zalo2");
        assertTrue(RootAccess.hasFreshCache(scopedClone));
        assertEquals(RootAccess.State.GRANTED, RootAccess.cached(scopedClone));
    }
}
