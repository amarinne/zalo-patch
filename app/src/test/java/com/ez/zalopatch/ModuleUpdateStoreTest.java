package com.ez.zalopatch;

import org.junit.Test;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ModuleUpdateStoreTest {
    @Test
    public void clientRejectsNonHttpsOrUntrustedEndpointsAndDownloads() {
        ModuleUpdateClient.CheckResult httpCheck = ModuleUpdateClient.checkLatest(
                "http://api.github.com/repos/amarinne/zalo-patch/releases/latest", "", false);
        assertEquals("invalid_endpoint", httpCheck.status);

        ModuleUpdateClient.CheckResult queryCheck = ModuleUpdateClient.checkLatest(
                "https://api.github.com/repos/amarinne/zalo-patch/releases/latest?foo=bar", "", false);
        assertEquals("invalid_endpoint", queryCheck.status);

        ModuleUpdateClient.DownloadResult badDownload = ModuleUpdateClient.downloadApk(
                "https://evil.example/zalo-patch.apk", new File("/tmp/nonexistent.apk"), "", null);
        assertFalse(badDownload.ok);
        assertEquals("invalid_download_url", badDownload.error);
    }

    @Test
    public void resolveCompanionModeUsesServiceNameBeforeHostReports() {
        FrameworkConfigPublicationTest.TestContext context =
                new FrameworkConfigPublicationTest.TestContext();
        ModuleUpdatePolicy.ModeInfo vector = ModuleUpdateStore.resolveCompanionMode(context, "Vector");
        ModuleUpdatePolicy.ModeInfo lsposed = ModuleUpdateStore.resolveCompanionMode(context, "LSPosed");
        ModuleUpdatePolicy.ModeInfo unobserved = ModuleUpdateStore.resolveCompanionMode(context, "");
        if (BuildConfig.LSPATCH) {
            assertEquals(ModuleUpdatePolicy.Mode.LSPATCH_LEGACY, vector.mode());
            assertEquals(ModuleUpdatePolicy.Mode.LSPATCH_LEGACY, lsposed.mode());
            assertEquals(ModuleUpdatePolicy.Mode.LSPATCH_LEGACY, unobserved.mode());
            return;
        }
        assertEquals(ModuleUpdatePolicy.Mode.VECTOR, vector.mode());
        assertEquals("Vector", vector.detectedFrameworkName());
        assertEquals(ModuleUpdatePolicy.Mode.LSPOSED, lsposed.mode());
        assertEquals(ModuleUpdatePolicy.Mode.UNOBSERVED, unobserved.mode());
    }

    @Test
    public void resolveHostModeReflectsFrozenRuntimeDecision() {
        RuntimeMode.resetForTests();
        try {
            RuntimeMode.setFrameworkEvidence("LSPatch", 102);
            RuntimeMode.Decision decision = RuntimeMode.classify(new RuntimeMode.Signals(
                    Boolean.FALSE, null, true, false, true, false, false, true, 102));
            assertEquals(RuntimeMode.Loader.LSPATCH_INTEGRATED, decision.loader());
            ModuleUpdatePolicy.ModeInfo info = ModuleUpdatePolicy.classifyMode(
                    false, true, decision.loader().wireValue, decision.owner().wireValue,
                    RuntimeMode.frameworkName(), "");
            assertEquals(ModuleUpdatePolicy.Mode.LSPATCH_INTEGRATED, info.mode());
            assertEquals(ModuleUpdatePolicy.InstallStrategy.REPATCH_HOST, info.installStrategy());
            assertTrue(ModuleUpdatePolicy.canDownloadForRepatch(info,
                    new ModuleUpdatePolicy.ReleaseInfo("0.6.0", 410, "v0.6.0",
                            "https://github.com/amarinne/zalo-patch/releases/tag/v0.6.0",
                            "zalo-patch-0.6.0-B410.apk",
                            "https://github.com/amarinne/zalo-patch/releases/download/v0.6.0/zalo-patch-0.6.0-B410.apk",
                            "", 1024L, "", false)));
        } finally {
            RuntimeMode.resetForTests();
        }
    }
}
