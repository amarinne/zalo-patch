package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class ModuleUpdatePolicyTest {

    @Test
    public void classifiesAllRunningModesAndInstallStrategies() {
        ModuleUpdatePolicy.ModeInfo lsposed = ModuleUpdatePolicy.classifyMode(
                false, true, "lsposed", "companion", "LSPosed", "");
        assertEquals(ModuleUpdatePolicy.Mode.LSPOSED, lsposed.mode());
        assertEquals(ModuleUpdatePolicy.InstallStrategy.DIRECT_INSTALL, lsposed.installStrategy());

        ModuleUpdatePolicy.ModeInfo vectorFromService = ModuleUpdatePolicy.classifyMode(
                false, false, "unknown", "companion", "", "Vector");
        assertEquals(ModuleUpdatePolicy.Mode.VECTOR, vectorFromService.mode());
        assertEquals("Vector", vectorFromService.detectedFrameworkName());
        assertEquals(ModuleUpdatePolicy.InstallStrategy.DIRECT_INSTALL,
                vectorFromService.installStrategy());

        ModuleUpdatePolicy.ModeInfo genericLsposed = ModuleUpdatePolicy.classifyMode(
                false, true, "lsposed", "companion", "", "");
        assertEquals(ModuleUpdatePolicy.Mode.LSPOSED_OR_VECTOR, genericLsposed.mode());

        ModuleUpdatePolicy.ModeInfo lspatchManager = ModuleUpdatePolicy.classifyMode(
                false, true, "lspatch_manager", "companion", "LSPatch", "");
        assertEquals(ModuleUpdatePolicy.Mode.LSPATCH_MANAGER, lspatchManager.mode());
        assertEquals(ModuleUpdatePolicy.InstallStrategy.DIRECT_INSTALL,
                lspatchManager.installStrategy());

        ModuleUpdatePolicy.ModeInfo lspatchIntegrated = ModuleUpdatePolicy.classifyMode(
                false, true, "lspatch_integrated", "host", "LSPatch", "");
        assertEquals(ModuleUpdatePolicy.Mode.LSPATCH_INTEGRATED, lspatchIntegrated.mode());
        assertEquals(ModuleUpdatePolicy.InstallStrategy.REPATCH_HOST,
                lspatchIntegrated.installStrategy());

        ModuleUpdatePolicy.ModeInfo npatchFromService = ModuleUpdatePolicy.classifyMode(
                false, false, "unknown", "companion", "", "NPatch");
        assertEquals(ModuleUpdatePolicy.Mode.LSPATCH_MANAGER, npatchFromService.mode());
        assertEquals("NPatch", npatchFromService.detectedFrameworkName());
        assertEquals(ModuleUpdatePolicy.InstallStrategy.DIRECT_INSTALL,
                npatchFromService.installStrategy());

        ModuleUpdatePolicy.ModeInfo npatchIntegrated = ModuleUpdatePolicy.classifyMode(
                false, true, "lspatch_integrated", "host", "NPatch", "");
        assertEquals(ModuleUpdatePolicy.Mode.LSPATCH_INTEGRATED, npatchIntegrated.mode());
        assertEquals("NPatch", npatchIntegrated.detectedFrameworkName());
        assertEquals(ModuleUpdatePolicy.InstallStrategy.REPATCH_HOST,
                npatchIntegrated.installStrategy());

        ModuleUpdatePolicy.ModeInfo legacyBuild = ModuleUpdatePolicy.classifyMode(
                true, true, "lspatch_manager", "companion", "LSPatch", "");
        assertEquals(ModuleUpdatePolicy.Mode.LSPATCH_LEGACY, legacyBuild.mode());
        assertEquals(ModuleUpdatePolicy.InstallStrategy.MANUAL_COMPATIBILITY_CHECK,
                legacyBuild.installStrategy());

        ModuleUpdatePolicy.ModeInfo otherFramework = ModuleUpdatePolicy.classifyMode(
                false, true, "lsposed", "companion", "EdXposed", "");
        assertEquals(ModuleUpdatePolicy.Mode.OTHER, otherFramework.mode());
        assertEquals("EdXposed", otherFramework.detectedFrameworkName());
        assertEquals(ModuleUpdatePolicy.InstallStrategy.DIRECT_INSTALL,
                otherFramework.installStrategy());

        ModuleUpdatePolicy.ModeInfo otherUnknown = ModuleUpdatePolicy.classifyMode(
                false, true, "unknown", "companion", "", "");
        assertEquals(ModuleUpdatePolicy.Mode.OTHER, otherUnknown.mode());
        assertEquals("", otherUnknown.detectedFrameworkName());

        ModuleUpdatePolicy.ModeInfo unobserved = ModuleUpdatePolicy.classifyMode(
                false, false, "unknown", "companion", "", "");
        assertEquals(ModuleUpdatePolicy.Mode.UNOBSERVED, unobserved.mode());
        assertEquals(ModuleUpdatePolicy.InstallStrategy.DIRECT_INSTALL,
                unobserved.installStrategy());
    }

    @Test
    public void parsesGitHubReleaseAndSelectsModeMatchingAsset() {
        String sha = "3b4c68d03760e754983ec68e78d568d0b26ebd6abd2e897823c514344b6733bf";
        String json = "{"
                + "\"tag_name\":\"v0.6.0\","
                + "\"name\":\"0.6.0\","
                + "\"draft\":false,"
                + "\"prerelease\":false,"
                + "\"html_url\":\"https://github.com/amarinne/zalo-patch/releases/tag/v0.6.0\","
                + "\"body\":\"- New update checker\","
                + "\"assets\":["
                + "  {\"name\":\"zalo-patch-0.6.0-B410.apk\","
                + "   \"size\":8351872,"
                + "   \"digest\":\"sha256:" + sha + "\","
                + "   \"browser_download_url\":\"https://github.com/amarinne/zalo-patch/releases/download/v0.6.0/zalo-patch-0.6.0-B410.apk\"}"
                + "]}";

        ModuleUpdatePolicy.ReleaseInfo modern = ModuleUpdatePolicy.parseGitHubRelease(json, false);
        assertNotNull(modern);
        assertEquals("0.6.0", modern.versionName());
        assertEquals(410, modern.versionCode());
        assertEquals("zalo-patch-0.6.0-B410.apk", modern.assetName());
        assertEquals(sha, modern.assetSha256());
        assertFalse(modern.legacyAsset());

        ModuleUpdatePolicy.ReleaseInfo legacy = ModuleUpdatePolicy.parseGitHubRelease(json, true);
        assertNotNull(legacy);
        assertEquals(410, legacy.versionCode());
        assertEquals("", legacy.downloadUrl());

        ModuleUpdatePolicy.ModeInfo lsposed = new ModuleUpdatePolicy.ModeInfo(
                ModuleUpdatePolicy.Mode.LSPOSED, "LSPosed");
        ModuleUpdatePolicy.ModeInfo integrated = new ModuleUpdatePolicy.ModeInfo(
                ModuleUpdatePolicy.Mode.LSPATCH_INTEGRATED, "LSPatch");
        ModuleUpdatePolicy.ModeInfo legacyMode = new ModuleUpdatePolicy.ModeInfo(
                ModuleUpdatePolicy.Mode.LSPATCH_LEGACY, "LSPatch");

        assertTrue(ModuleUpdatePolicy.canDirectInstall(lsposed, modern));
        assertFalse(ModuleUpdatePolicy.canDirectInstall(integrated, modern));
        assertTrue(ModuleUpdatePolicy.canDownloadForRepatch(integrated, modern));
        assertFalse(ModuleUpdatePolicy.canDirectInstall(legacyMode, legacy));
        assertFalse(ModuleUpdatePolicy.canDirectInstall(legacyMode, modern));
    }

    @Test
    public void rejectsDraftPrereleaseAndUntrustedUrls() {
        String draft = "{\"tag_name\":\"v0.9.0\",\"draft\":true,\"assets\":[]}";
        String pre = "{\"tag_name\":\"v0.9.0-rc1\",\"prerelease\":true,\"assets\":[]}";
        assertNull(ModuleUpdatePolicy.parseGitHubRelease(draft, false));
        assertNull(ModuleUpdatePolicy.parseGitHubRelease(pre, false));

        String untrusted = "{"
                + "\"tag_name\":\"v0.6.0\","
                + "\"html_url\":\"https://evil.example/release\","
                + "\"assets\":[{"
                + "  \"name\":\"zalo-patch-0.6.0-B410.apk\","
                + "  \"browser_download_url\":\"http://github.com/amarinne/zalo-patch/releases/download/v0.6.0/zalo-patch-0.6.0-B410.apk\""
                + "}]}";
        ModuleUpdatePolicy.ReleaseInfo parsed = ModuleUpdatePolicy.parseGitHubRelease(untrusted, false);
        assertNotNull(parsed);
        assertEquals("", parsed.releaseUrl());
        assertEquals("", parsed.downloadUrl());
        assertFalse(ModuleUpdatePolicy.isAllowedDownloadUrl("https://evil.example/a.apk"));
        assertTrue(ModuleUpdatePolicy.isAllowedDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/foo.apk"));
    }

    @Test
    public void comparesBuildCodesAndSemverWithoutDowngrade() {
        ModuleUpdatePolicy.ReleaseInfo newerBuild = new ModuleUpdatePolicy.ReleaseInfo(
                "0.5.18", 404, "v0.5.18", "", "", "", "", 0L, "", false);
        ModuleUpdatePolicy.ReleaseInfo olderBuild = new ModuleUpdatePolicy.ReleaseInfo(
                "0.5.9", 395, "v0.5.9", "", "", "", "", 0L, "", false);
        ModuleUpdatePolicy.ReleaseInfo sameBuild = new ModuleUpdatePolicy.ReleaseInfo(
                "0.5.17", 403, "v0.5.17", "", "", "", "", 0L, "", false);
        ModuleUpdatePolicy.ReleaseInfo semverOnlyNewer = new ModuleUpdatePolicy.ReleaseInfo(
                "0.6.0", 0, "v0.6.0", "", "", "", "", 0L, "", false);
        ModuleUpdatePolicy.ReleaseInfo semverOnlyOlder = new ModuleUpdatePolicy.ReleaseInfo(
                "0.5.9", 0, "v0.5.9", "", "", "", "", 0L, "", false);

        assertTrue(ModuleUpdatePolicy.isUpdateAvailable(403, "0.5.17", newerBuild));
        assertFalse(ModuleUpdatePolicy.isUpdateAvailable(403, "0.5.17", olderBuild));
        assertFalse(ModuleUpdatePolicy.isUpdateAvailable(403, "0.5.17", sameBuild));
        assertTrue(ModuleUpdatePolicy.isUpdateAvailable(403, "0.5.17", semverOnlyNewer));
        assertFalse(ModuleUpdatePolicy.isUpdateAvailable(403, "0.5.17", semverOnlyOlder));
    }

    @Test
    public void enforcesAutoCheckIntervalInstrumentationAndRateLimits() {
        long now = 1_700_000_000_000L;
        long interval = ModuleUpdatePolicy.DEFAULT_AUTO_CHECK_INTERVAL_MS;
        assertFalse(ModuleUpdatePolicy.shouldAutoCheck(false, false, now, 0L, 0L, interval));
        assertFalse(ModuleUpdatePolicy.shouldAutoCheck(true, true, now, 0L, 0L, interval));
        assertTrue(ModuleUpdatePolicy.shouldAutoCheck(true, false, now, 0L, 0L, interval));
        assertFalse(ModuleUpdatePolicy.shouldAutoCheck(true, false, now, now - 60_000L, 0L, interval));
        assertTrue(ModuleUpdatePolicy.shouldAutoCheck(true, false, now, now - interval, 0L, interval));
        assertFalse(ModuleUpdatePolicy.shouldAutoCheck(true, false, now, 0L, now + 10_000L, interval));

        long fromRetryAfter = ModuleUpdatePolicy.parseRateLimitRetryAfterMs(
                now, "300", null, ModuleUpdatePolicy.DEFAULT_RATE_LIMIT_COOLDOWN_MS);
        assertEquals(now + 300_000L, fromRetryAfter);

        long resetSeconds = (now / 1000L) + 600L;
        long fromReset = ModuleUpdatePolicy.parseRateLimitRetryAfterMs(
                now, null, String.valueOf(resetSeconds),
                ModuleUpdatePolicy.DEFAULT_RATE_LIMIT_COOLDOWN_MS);
        assertEquals(now + 600_000L, fromReset);
    }
}
