package com.ez.zalopatch;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class RuntimeModeTest {
    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();
    @Test
    public void classifiesExplicitWrapperMetadataFirst() {
        RuntimeMode.Decision integrated = RuntimeMode.classify(
                new RuntimeMode.Signals(false, null, true, false, false, true));
        assertEquals(RuntimeMode.Loader.LSPATCH_INTEGRATED, integrated.loader());
        assertEquals(RuntimeMode.ConfigOwner.HOST, integrated.owner());
        assertTrue(integrated.isHostOwned());

        RuntimeMode.Decision manager = RuntimeMode.classify(
                new RuntimeMode.Signals(true, null, true, false, true, false));
        assertEquals(RuntimeMode.Loader.LSPATCH_MANAGER, manager.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, manager.owner());
        assertFalse(manager.isHostOwned());
    }

    @Test
    public void conflictingWrapperAndAssetSignalsFailClosedToUnknownCompanion() {
        RuntimeMode.Decision conflict = RuntimeMode.classify(
                new RuntimeMode.Signals(false, true, true, false, true, false));
        assertEquals(RuntimeMode.Loader.UNKNOWN, conflict.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, conflict.owner());
        assertFalse(conflict.isHostOwned());
    }

    @Test
    public void fallsBackToAssetConfigThenLspatchMarkersAndModulePath() {
        RuntimeMode.Decision assetIntegrated = RuntimeMode.classify(
                new RuntimeMode.Signals(null, false, false, false, false, false));
        assertEquals(RuntimeMode.Loader.LSPATCH_INTEGRATED, assetIntegrated.loader());
        assertEquals(RuntimeMode.ConfigOwner.HOST, assetIntegrated.owner());

        RuntimeMode.Decision assetManager = RuntimeMode.classify(
                new RuntimeMode.Signals(null, true, false, false, false, false));
        assertEquals(RuntimeMode.Loader.LSPATCH_MANAGER, assetManager.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, assetManager.owner());

        RuntimeMode.Decision markerIntegrated = RuntimeMode.classify(
                new RuntimeMode.Signals(null, null, true, false, true, false));
        assertEquals(RuntimeMode.Loader.LSPATCH_INTEGRATED, markerIntegrated.loader());
        assertEquals(RuntimeMode.ConfigOwner.HOST, markerIntegrated.owner());

        RuntimeMode.Decision markerManager = RuntimeMode.classify(
                new RuntimeMode.Signals(null, null, true, false, false, true));
        assertEquals(RuntimeMode.Loader.LSPATCH_MANAGER, markerManager.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, markerManager.owner());

        RuntimeMode.Decision markerUnknown = RuntimeMode.classify(
                new RuntimeMode.Signals(null, null, true, false, false, false));
        assertEquals(RuntimeMode.Loader.UNKNOWN, markerUnknown.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, markerUnknown.owner());
    }

    @Test
    public void lsposedAndEmptySignalsSelectCompanionOwner() {
        RuntimeMode.Decision lsposed = RuntimeMode.classify(
                new RuntimeMode.Signals(null, null, false, true, false, true));
        assertEquals(RuntimeMode.Loader.LSPOSED, lsposed.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, lsposed.owner());

        RuntimeMode.Decision none = RuntimeMode.classify(
                new RuntimeMode.Signals(null, null, false, false, false, false));
        assertEquals(RuntimeMode.Loader.UNKNOWN, none.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, none.owner());
    }

    @Test
    public void decodesBase64LspatchMetadataAndEnforcesDataDirBoundary() {
        String encodedFalse = Base64.getEncoder().encodeToString(
                "{\"patchVersion\":1,\"useManager\":false}".getBytes(StandardCharsets.UTF_8));
        String encodedTrue = Base64.getEncoder().encodeToString(
                "{\"patchVersion\":1,\"useManager\":true}".getBytes(StandardCharsets.UTF_8));

        assertEquals(Boolean.FALSE, RuntimeMode.decodeLspatchMetadataUseManager(encodedFalse));
        assertEquals(Boolean.TRUE, RuntimeMode.decodeLspatchMetadataUseManager(encodedTrue));
        assertNull(RuntimeMode.decodeLspatchMetadataUseManager("not-valid-base64!!!"));
        assertNull(RuntimeMode.decodeLspatchMetadataUseManager(""));

        assertTrue(RuntimeMode.isModulePathInsideHostDataDir(
                "/data/user/0/com.zing.zalo/cache/lspatch/mod.apk",
                "/data/user/0/com.zing.zalo"));
        assertTrue(RuntimeMode.isModulePathInsideHostDataDir(
                "/data/data/com.zing.zalo/cache/lspatch/mod.apk",
                "/data/user/0/com.zing.zalo"));
        assertTrue(RuntimeMode.isModulePathInsideHostDataDir(
                "/data/user/0/com.zing.zalo/cache/lspatch/mod.apk",
                "/data/data/com.zing.zalo"));
        assertFalse(RuntimeMode.isModulePathInsideHostDataDir(
                "/data/user/0/com.zing.zalo2/cache/lspatch/mod.apk",
                "/data/user/0/com.zing.zalo"));
        assertFalse(RuntimeMode.isModulePathInsideHostDataDir(
                "/data/app/~~abc/com.ez.zalopatch-1/base.apk",
                "/data/user/0/com.zing.zalo"));
    }

    @Test
    public void parsesLspModuleClassLoaderAndPreservesAuthoritativeFrameworkPath() {
        assertEquals("/data/app/~~xyz/com.ez.zalopatch-1/base.apk",
                RuntimeMode.parseApkPathFromClassLoaderText(
                        "LspModuleClassLoader[module=/data/app/~~xyz/com.ez.zalopatch-1/base.apk, dex=inmemory]"));
        assertEquals("/data/app/~~abc/com.ez.zalopatch-2/base.apk",
                RuntimeMode.parseApkPathFromClassLoaderText(
                        "dalvik.system.PathClassLoader[DexPathList[[zip file \"/data/app/~~abc/com.ez.zalopatch-2/base.apk\"]]]"));
        assertEquals("", RuntimeMode.parseApkPathFromClassLoaderText(
                "LspModuleClassLoader[module=relative/com.ez.zalopatch/base.apk]"));

        RuntimeMode.resetForTests();
        assertTrue(RuntimeMode.setModuleApkPath("/data/app/~~good/com.ez.zalopatch-1/base.apk"));
        ClassLoader fakeLspLoader = new ClassLoader() {
            @Override public String toString() {
                return "LspModuleClassLoader[module=/tmp/other/com.ez.zalopatch/base.apk]";
            }
        };
        assertFalse(RuntimeMode.setModuleApkPathFallbackFromClassLoader(fakeLspLoader));
        assertEquals("/data/app/~~good/com.ez.zalopatch-1/base.apk", RuntimeMode.moduleApkPath());
        RuntimeMode.resetForTests();
    }

    @Test
    public void api102WithObfuscatedLsposedClassesResolvesLsposedConsistently() {
        RuntimeMode.Decision decision = RuntimeMode.classify(new RuntimeMode.Signals(
                null, null, false, false, false, false, true, false, 102));
        assertEquals(RuntimeMode.Loader.LSPOSED, decision.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, decision.owner());
        assertEquals(RuntimeEnvironment.Framework.LSPOSED,
                RuntimeEnvironment.Framework.fromLoader(decision.loader()));
        assertFalse(decision.hasLspatchEvidence());

        RuntimeMode.Decision apiOnly = RuntimeMode.classify(new RuntimeMode.Signals(
                null, null, false, false, false, false, false, false, 102));
        assertEquals(RuntimeMode.Loader.LSPOSED, apiOnly.loader());
        assertEquals("libxposed_api_102", apiOnly.evidence());

        RuntimeMode.Decision conflict = RuntimeMode.classify(new RuntimeMode.Signals(
                false, true, true, false, false, false, false, true, 102));
        assertEquals(RuntimeMode.Loader.UNKNOWN, conflict.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, conflict.owner());
        assertTrue(conflict.hasLspatchEvidence());
    }

    @Test
    public void resolvesExtractedOriginApkForLspatchDexKitScansAndPreservesRootedBaseApk()
            throws Exception {
        File wrapperApk = tempFolder.newFile("wrapper-base.apk");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(wrapperApk))) {
            out.putNextEntry(new ZipEntry("assets/lspatch/origin.apk"));
            out.write("stub-origin".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        File extractedOrigin = new File(tempFolder.newFolder("lspatch-origin"), "origin-123.apk");
        try (FileOutputStream out = new FileOutputStream(extractedOrigin)) {
            out.write("real-dex".getBytes(StandardCharsets.UTF_8));
        }

        // Rooted LSPosed: identical live/PM path stays untouched.
        assertEquals(wrapperApk.getAbsolutePath(), RuntimeMode.resolveHostDexApkPath(
                wrapperApk.getAbsolutePath(), wrapperApk.getAbsolutePath(), "", false));

        // LSPatch with live ApplicationInfo.sourceDir redirected to extracted origin.apk.
        assertEquals(extractedOrigin.getAbsolutePath(), RuntimeMode.resolveHostDexApkPath(
                wrapperApk.getAbsolutePath(), extractedOrigin.getAbsolutePath(), "", true));

        // LSPatch wrapper where live sourceDir wasn't updated: falls back to ClassLoader origin path.
        String loaderText = "dalvik.system.PathClassLoader[DexPathList[[zip file \""
                + wrapperApk.getAbsolutePath() + "\", zip file \""
                + extractedOrigin.getAbsolutePath() + "\"]]]";
        assertEquals(extractedOrigin.getAbsolutePath(), RuntimeMode.resolveHostDexApkPath(
                wrapperApk.getAbsolutePath(), wrapperApk.getAbsolutePath(), loaderText, true));

        // Missing extracted file safely falls back to pmSourceDir.
        assertEquals(wrapperApk.getAbsolutePath(), RuntimeMode.resolveHostDexApkPath(
                wrapperApk.getAbsolutePath(), "/nonexistent/lspatch/origin.apk", "", true));

        // Parser skips module APK and wrapper APK, preferring origin/lspatch path.
        assertEquals("/data/user/0/com.zing.zalo/cache/lspatch/origin/abc.apk",
                RuntimeMode.parseOriginApkPathFromClassLoaderText(
                        "PathClassLoader[zip file \"/data/app/com.ez.zalopatch/base.apk\", "
                                + "zip file \"/data/app/com.zing.zalo/base.apk\", "
                                + "zip file \"/data/user/0/com.zing.zalo/cache/lspatch/origin/abc.apk\"]",
                        "/data/app/com.zing.zalo/base.apk"));
    }

    @Test
    public void recognizesNpatchFrameworkNamesMarkersConfigAndOriginApk() throws Exception {
        assertTrue(RuntimeMode.isLspatchFrameworkName("NPatch"));
        assertTrue(RuntimeMode.isLspatchFrameworkName("NPatch v1.1.0"));
        assertFalse(RuntimeMode.hasStrongLsposedEvidence("NPatch"));
        assertFalse(RuntimeMode.hasStrongLsposedEvidence("NPatch Vector"));
        assertTrue(RuntimeMode.startsWithLspatch("top.nkbe.npatch.metaloader.LSPAppComponentFactoryStub"));
        assertFalse(RuntimeMode.startsWithLspatch("com.zing.zalo.MainApplication"));

        File wrapperApk = tempFolder.newFile("npatch-wrapper-base.apk");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(wrapperApk))) {
            out.putNextEntry(new ZipEntry("assets/npatch/config.json"));
            out.write("{\"useManager\":true}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("assets/npatch/origin.apk"));
            out.write("stub-origin".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        assertEquals(Boolean.TRUE, RuntimeMode.readAssetFromApkZip(wrapperApk.getAbsolutePath()));

        File codeCacheDir = new File(tempFolder.newFolder("host-data"), "cache/code_cache");
        assertTrue(codeCacheDir.mkdirs());
        File extractedOrigin = new File(codeCacheDir, "123456789.apk");
        try (FileOutputStream out = new FileOutputStream(extractedOrigin)) {
            out.write("real-dex".getBytes(StandardCharsets.UTF_8));
        }

        assertEquals(extractedOrigin.getAbsolutePath(), RuntimeMode.resolveHostDexApkPath(
                wrapperApk.getAbsolutePath(), extractedOrigin.getAbsolutePath(), "", false));

        String loaderText = "dalvik.system.PathClassLoader[DexPathList[[zip file \""
                + wrapperApk.getAbsolutePath() + "\", zip file \""
                + "/data/app/~~abc/com.zing.zalo/split_config.arm64_v8a.apk\", zip file \""
                + extractedOrigin.getAbsolutePath() + "\"]]]";
        assertEquals(extractedOrigin.getAbsolutePath(), RuntimeMode.resolveHostDexApkPath(
                wrapperApk.getAbsolutePath(), wrapperApk.getAbsolutePath(), loaderText, true));

        assertEquals("/data/user/0/com.zing.zalo/cache/code_cache/987654321.apk",
                RuntimeMode.parseOriginApkPathFromClassLoaderText(
                        "PathClassLoader[zip file \"/data/app/com.zing.zalo/base.apk\", "
                                + "zip file \"/data/app/com.zing.zalo/split_config.arm64_v8a.apk\", "
                                + "zip file \"/data/user/0/com.zing.zalo/cache/code_cache/987654321.apk\"]",
                        "/data/app/com.zing.zalo/base.apk"));
        assertEquals("/data/user/0/com.zing.zalo/cache/npatch/cached.apk",
                RuntimeMode.parseOriginApkPathFromClassLoaderText(
                        "PathClassLoader[zip file \"/data/app/com.zing.zalo/split_config.xxhdpi.apk\", "
                                + "zip file \"/data/user/0/com.zing.zalo/cache/npatch/cached.apk\"]",
                        "/data/app/com.zing.zalo/base.apk"));

        RuntimeMode.Decision npatchManager = RuntimeMode.classify(new RuntimeMode.Signals(
                null, null, false, false, false, true, false, true, 102));
        assertEquals(RuntimeMode.Loader.LSPATCH_MANAGER, npatchManager.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, npatchManager.owner());
        assertTrue(npatchManager.hasLspatchEvidence());

        RuntimeMode.Decision npatchIntegrated = RuntimeMode.classify(new RuntimeMode.Signals(
                null, null, false, false, true, false, false, true, 102));
        assertEquals(RuntimeMode.Loader.LSPATCH_INTEGRATED, npatchIntegrated.loader());
        assertEquals(RuntimeMode.ConfigOwner.HOST, npatchIntegrated.owner());
        assertTrue(npatchIntegrated.isHostOwned());
    }
}
