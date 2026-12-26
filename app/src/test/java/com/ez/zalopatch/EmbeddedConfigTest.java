package com.ez.zalopatch;

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class EmbeddedConfigTest {
    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    @After
    public void tearDown() {
        EmbeddedConfig.beforeMigrationLockForTest = null;
        RuntimeMode.resetForTests();
        HookConfig.identify("com.example.reset");
        HookConfig.identify(null);
    }

    /** Context modeling Application#attach(Context base) where getApplicationContext() is null. */
    private static final class AttachHostContext extends ContextWrapper {
        private final FrameworkConfigPublicationTest.TestContext prefsDelegate =
                new FrameworkConfigPublicationTest.TestContext();
        private final File noBackupDir;
        private final File filesDir;
        private final String packageName;
        private final ApplicationInfo appInfo;
        private final boolean returnNullAppContext;

        AttachHostContext(File hostRoot, String packageName, boolean returnNullAppContext) {
            this(hostRoot, packageName, returnNullAppContext, null);
        }

        AttachHostContext(File hostRoot, String packageName, boolean returnNullAppContext,
                          String sourceApkPath) {
            super(null);
            this.noBackupDir = new File(hostRoot, "no_backup");
            this.filesDir = new File(hostRoot, "files");
            this.packageName = packageName;
            this.returnNullAppContext = returnNullAppContext;
            this.appInfo = new ApplicationInfo();
            this.appInfo.packageName = packageName;
            this.appInfo.dataDir = hostRoot.getAbsolutePath();
            this.appInfo.sourceDir = sourceApkPath;
        }

        @Override
        public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
            return prefsDelegate.getSharedPreferences(name, mode);
        }

        @Override
        public Context getApplicationContext() {
            return returnNullAppContext ? null : this;
        }

        @Override
        public String getPackageName() {
            return packageName;
        }

        @Override
        public File getNoBackupFilesDir() {
            return noBackupDir;
        }

        @Override
        public File getFilesDir() {
            return filesDir;
        }

        @Override
        public ApplicationInfo getApplicationInfo() {
            return appInfo;
        }

        @Override
        public PackageManager getPackageManager() {
            return null;
        }

        @Override
        public AssetManager getAssets() {
            return null;
        }

        @Override
        public ClassLoader getClassLoader() {
            return EmbeddedConfigTest.class.getClassLoader();
        }

        @Override
        public ContentResolver getContentResolver() {
            return null;
        }

        @Override
        public Context createPackageContext(String packageName, int flags) {
            return null;
        }
    }

    private File writeFakeWrapperApk(String name, String configJson) throws Exception {
        File apk = tempFolder.newFile(name);
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(apk))) {
            out.putNextEntry(new ZipEntry("assets/" + RuntimeMode.LSPATCH_CONFIG_ASSET));
            out.write(configJson.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return apk;
    }

    @Test
    public void savesPublishesAtomicallyAndTracksPendingAgainstLoadedSnapshot() throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-pending");
        AttachHostContext context = new AttachHostContext(hostRoot, HostPackages.ZALO, false);

        assertEquals(0, EmbeddedConfig.pendingCount(context, Collections.emptyMap()));
        assertFalse(EmbeddedConfig.needsRestart(context, Collections.emptyMap(), 0));

        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_HIDE_DISCOVERY_TAB, true));
        assertTrue(EmbeddedConfig.putInt(context, Tweaks.KEY_PASSCODE_GRACE_MS, 120000));
        assertEquals(2, EmbeddedConfig.pendingCount(context, Collections.emptyMap()));
        assertTrue(EmbeddedConfig.needsRestart(context, Collections.emptyMap(), 0));

        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_HIDE_DISCOVERY_TAB, false));
        assertEquals(1, EmbeddedConfig.pendingCount(context, Collections.emptyMap()));

        assertTrue(EmbeddedConfig.publishSnapshot(context));
        File snapshotFile = new File(new File(hostRoot, "no_backup/zalopatch"),
                EmbeddedConfig.SNAPSHOT_FILE_NAME);
        assertTrue(snapshotFile.isFile());

        ConfigSnapshot published = EmbeddedConfig.readPublishedSnapshot(context);
        assertNotNull(published);
        assertEquals("false", published.values().get(Tweaks.KEY_HIDE_DISCOVERY_TAB));
        assertEquals("120000", published.values().get(Tweaks.KEY_PASSCODE_GRACE_MS));
        assertEquals(published.id(), EmbeddedConfig.publishedSnapshotId(context));

        assertEquals(0, EmbeddedConfig.pendingCount(context, published.values()));
        assertFalse(EmbeddedConfig.needsRestart(context, published.values(), published.moduleVersion()));
    }

    @Test
    public void jingMatrixIntegratedOverridesRemoteEvenWhenPropCapRemoteIsAdvertisedAndAttachAppContextIsNull()
            throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-integrated");
        String embeddedModuleApk = hostRoot.getAbsolutePath() + "/cache/lspatch/com.ez.zalopatch.apk";

        // 1. UI process saves & publishes atomic snapshot.
        AttachHostContext uiContext = new AttachHostContext(hostRoot, HostPackages.ZALO, false);
        assertTrue(EmbeddedConfig.putBoolean(uiContext, Tweaks.KEY_HIDE_DISCOVERY_TAB, true));
        assertTrue(EmbeddedConfig.putInt(uiContext, Tweaks.KEY_PASSCODE_GRACE_MS, 120000));
        assertTrue(EmbeddedConfig.publishSnapshot(uiContext));

        // 2. Fresh cold start in JingMatrix LSPatch Integrated mode:
        //    - LocalApplicationService advertises PROP_CAP_REMOTE (2L) and returns null (or even a stale remote)
        //    - Application#attach passes a base context whose getApplicationContext() is null
        //    - Fresh process has empty SharedPreferences (proving atomic file read works cross-process!)
        RuntimeMode.resetForTests();
        RuntimeMode.setModuleApkPath(embeddedModuleApk);
        HookConfig.identify("com.example.force.reset");
        HookConfig.identify(HostPackages.ZALO);
        HookConfig.initRemote(new HookConfig.RemoteConfig() {
            @Override public long properties() { return 2L; }
            @Override public String readSnapshot() { return null; }
        });
        assertEquals("remote-unavailable", HookConfig.snapshotSource());

        AttachHostContext attachBase = new AttachHostContext(hostRoot, HostPackages.ZALO, true);
        HookConfig.setAppContext(attachBase);

        assertEquals(RuntimeMode.Loader.LSPATCH_INTEGRATED, RuntimeMode.current().loader());
        assertEquals(RuntimeMode.ConfigOwner.HOST, RuntimeMode.current().owner());
        assertTrue(HookConfig.isStandaloneEmbedded());
        assertEquals("embedded-snapshot", HookConfig.snapshotSource());
        assertTrue(HookConfig.isEnabled(Tweaks.KEY_HIDE_DISCOVERY_TAB));
        assertEquals(120000, HookConfig.getLevel(Tweaks.KEY_PASSCODE_GRACE_MS));
    }

    @Test
    public void companionManagedModeStaysFailClosedAndNeverLoadsEmbeddedSnapshot() throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-companion");
        AttachHostContext writer = new AttachHostContext(hostRoot, HostPackages.ZALO, false);
        assertTrue(EmbeddedConfig.putBoolean(writer, Tweaks.KEY_HIDE_DISCOVERY_TAB, true));
        assertTrue(EmbeddedConfig.publishSnapshot(writer));

        RuntimeMode.resetForTests();
        RuntimeMode.setModuleApkPath("/data/app/~~xyz/com.ez.zalopatch-1/base.apk");
        HookConfig.identify("com.example.force.reset");
        HookConfig.identify(HostPackages.ZALO);
        HookConfig.initRemote(new HookConfig.RemoteConfig() {
            @Override public long properties() { return 2L; }
            @Override public String readSnapshot() { return null; }
        });

        AttachHostContext attachBase = new AttachHostContext(hostRoot, HostPackages.ZALO, true);
        HookConfig.setAppContext(attachBase);

        assertEquals(RuntimeMode.Loader.LSPOSED, RuntimeMode.current().loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, RuntimeMode.current().owner());
        assertFalse(HookConfig.isStandaloneEmbedded());
        assertEquals("remote-unavailable", HookConfig.snapshotSource());
        assertFalse(HookConfig.isEnabled(Tweaks.KEY_HIDE_DISCOVERY_TAB));
    }

    @Test
    public void lspatchManagerClearsUnavailableRemoteForProviderFallbackWithoutUsingEmbedded()
            throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-manager");
        File wrapperApk = writeFakeWrapperApk("manager-wrapper.apk", "{\"useManager\":true}");
        AttachHostContext writer = new AttachHostContext(
                hostRoot, HostPackages.ZALO, false, wrapperApk.getAbsolutePath());
        assertTrue(EmbeddedConfig.putBoolean(writer, Tweaks.KEY_HIDE_DISCOVERY_TAB, true));
        assertTrue(EmbeddedConfig.publishSnapshot(writer));

        RuntimeMode.resetForTests();
        RuntimeMode.setModuleApkPath("/data/app/~~xyz/com.ez.zalopatch-1/base.apk");
        HookConfig.identify("com.example.force.reset");
        HookConfig.identify(HostPackages.ZALO);
        HookConfig.initRemote(new HookConfig.RemoteConfig() {
            @Override public long properties() { return 2L; }
            @Override public String readSnapshot() { return null; }
        });
        assertTrue(HookConfig.hasAuthoritativeSnapshot());

        AttachHostContext attachBase = new AttachHostContext(
                hostRoot, HostPackages.ZALO, true, wrapperApk.getAbsolutePath());
        HookConfig.setAppContext(attachBase);

        assertEquals(RuntimeMode.Loader.LSPATCH_MANAGER, RuntimeMode.current().loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, RuntimeMode.current().owner());
        assertFalse(HookConfig.isStandaloneEmbedded());
        // With no published provider snapshot, Manager stays fail-closed (never activates
        // unpublished drafts via ConfigProvider individual setting rows).
        assertTrue(HookConfig.hasAuthoritativeSnapshot());
        assertEquals("remote-unavailable", HookConfig.snapshotSource());
        assertFalse(HookConfig.isEnabled(Tweaks.KEY_HIDE_DISCOVERY_TAB));
    }

    @Test
    public void failedCommitRollsBackAndBlocksSnapshotPublication() throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-failed-commit");
        AttachHostContext context = new AttachHostContext(hostRoot, HostPackages.ZALO, false);
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_HIDE_DISCOVERY_TAB, false));

        FrameworkConfigPublicationTest.Preferences rawPrefs =
                context.prefsDelegate.files.get(EmbeddedConfig.PREFS_TWEAKS);
        assertNotNull(rawPrefs);
        rawPrefs.commitResult = false;

        assertFalse(EmbeddedConfig.putBoolean(context, Tweaks.KEY_HIDE_DISCOVERY_TAB, true));
        assertFalse(EmbeddedConfig.canPublish(context));
        assertFalse(EmbeddedConfig.publishSnapshot(context));
        assertNull(EmbeddedConfig.readPublishedSnapshot(context));

        // Once disk writes succeed again, repair restores the prior value and never leaks the
        // rejected edit into a published snapshot.
        rawPrefs.commitResult = true;
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_HIDE_TIMELINE_TAB, true));
        assertTrue(EmbeddedConfig.canPublish(context));
        assertTrue(EmbeddedConfig.publishSnapshot(context));

        ConfigSnapshot published = EmbeddedConfig.readPublishedSnapshot(context);
        assertNotNull(published);
        assertEquals("false", published.values().get(Tweaks.KEY_HIDE_DISCOVERY_TAB));
        assertEquals("true", published.values().get(Tweaks.KEY_HIDE_TIMELINE_TAB));
    }

    @Test
    public void concurrentRepatchMigrationDoesNotRollBackNewerApplySnapshot() throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-migration-race");
        AttachHostContext uiContext = new AttachHostContext(hostRoot, HostPackages.ZALO, false);

        Map<String, String> priorValues = new TreeMap<>();
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            priorValues.put(setting.key(), String.valueOf(setting.defaultValue()));
        }
        priorValues.put(Tweaks.KEY_HIDE_DISCOVERY_TAB, "true");
        priorValues.put(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR,
                NotificationRuleStore.encode(NotificationRuleStore.RuleSet.empty()));
        ConfigSnapshot prior = new ConfigSnapshot(
                priorValues, "prior-id", 1L, BuildConfig.VERSION_CODE - 1);

        File storeDir = new File(hostRoot, "no_backup/zalopatch");
        assertTrue(storeDir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(
                new File(storeDir, EmbeddedConfig.SNAPSHOT_FILE_NAME))) {
            out.write(prior.encode().getBytes(StandardCharsets.UTF_8));
        }

        // Simulate the UI process publishing a newer Apply snapshot right while a secondary
        // process pauses between reading the old-version snapshot and acquiring snapshot.lock.
        EmbeddedConfig.beforeMigrationLockForTest = () -> {
            assertTrue(EmbeddedConfig.putBoolean(uiContext, Tweaks.KEY_HIDE_TIMELINE_TAB, true));
            assertTrue(EmbeddedConfig.publishSnapshot(uiContext));
        };

        AttachHostContext secondary = new AttachHostContext(hostRoot, HostPackages.ZALO, true);
        ConfigSnapshot loaded = EmbeddedConfig.readPublishedSnapshot(secondary);
        assertNotNull(loaded);
        assertEquals(BuildConfig.VERSION_CODE, loaded.moduleVersion());
        assertEquals("true", loaded.values().get(Tweaks.KEY_HIDE_TIMELINE_TAB));
        assertEquals("false", loaded.values().get(Tweaks.KEY_HIDE_DISCOVERY_TAB));
    }

    @Test
    public void importedCompanionOnlyToggleNeverShowsOnInEmbeddedMode() throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-import-companion");
        AttachHostContext context = new AttachHostContext(hostRoot, HostPackages.ZALO, false);
        String json = SettingsBackup.encodeSettings(
                Map.of(Tweaks.KEY_RECORD_NOTIFICATION_HISTORY, true,
                        Tweaks.KEY_HIDE_MESSAGE_ADS, true),
                1L, "0.5.11");
        assertTrue(EmbeddedConfig.importBackupJson(context, json) > 0);
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_AUTO_RECORD_CALLS, true));
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_CALL_RECORDING_NOTIFICATIONS, true));
        assertFalse(EmbeddedConfig.getBoolean(context, Tweaks.KEY_AUTO_RECORD_CALLS));
        assertFalse(EmbeddedConfig.getBoolean(context, Tweaks.KEY_CALL_RECORDING_NOTIFICATIONS));
        assertFalse(EmbeddedConfig.getBoolean(context, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY));
        assertTrue(EmbeddedConfig.getBoolean(context, Tweaks.KEY_HIDE_MESSAGE_ADS));
    }

    @Test
    public void repatchUpgradePreservesAppliedSnapshotWithoutActivatingUnpublishedDrafts()
            throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-upgrade");
        AttachHostContext context = new AttachHostContext(hostRoot, HostPackages.ZALO, false);

        // Simulate a prior module version (VERSION_CODE - 1) published with Discovery hidden.
        Map<String, String> priorValues = new TreeMap<>();
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            priorValues.put(setting.key(), String.valueOf(setting.defaultValue()));
        }
        priorValues.put(Tweaks.KEY_HIDE_DISCOVERY_TAB, "true");
        priorValues.put(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR,
                NotificationRuleStore.encode(NotificationRuleStore.RuleSet.empty()));
        ConfigSnapshot prior = new ConfigSnapshot(
                priorValues, "prior-id", 1L, BuildConfig.VERSION_CODE - 1);

        File storeDir = new File(hostRoot, "no_backup/zalopatch");
        assertTrue(storeDir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(
                new File(storeDir, EmbeddedConfig.SNAPSHOT_FILE_NAME))) {
            out.write(prior.encode().getBytes(StandardCharsets.UTF_8));
        }

        // User also had an un-applied draft edit (Timeline) saved before repatching.
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_HIDE_DISCOVERY_TAB, true));
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_HIDE_TIMELINE_TAB, true));

        // On first start of the newer module version, previously applied settings survive
        // while the unpublished Timeline draft stays pending!
        ConfigSnapshot migrated = EmbeddedConfig.readPublishedSnapshot(context);
        assertNotNull(migrated);
        assertEquals(BuildConfig.VERSION_CODE, migrated.moduleVersion());
        assertEquals("true", migrated.values().get(Tweaks.KEY_HIDE_DISCOVERY_TAB));
        assertEquals("false", migrated.values().get(Tweaks.KEY_HIDE_TIMELINE_TAB));
        assertEquals(1, EmbeddedConfig.pendingCount(context, migrated.values()));
    }

    @Test
    public void publishSnapshotForcesCompanionOnlyRecordingAndHistoryOff() throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-companion-only");
        AttachHostContext context = new AttachHostContext(hostRoot, HostPackages.ZALO, false);
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_AUTO_RECORD_CALLS, true));
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_CALL_RECORDING_NOTIFICATIONS, true));
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_RECORD_NOTIFICATION_HISTORY, true));
        assertTrue(EmbeddedConfig.publishSnapshot(context));

        ConfigSnapshot snapshot = EmbeddedConfig.readPublishedSnapshot(context);
        assertNotNull(snapshot);
        assertEquals("false", snapshot.values().get(Tweaks.KEY_AUTO_RECORD_CALLS));
        assertEquals("false", snapshot.values().get(Tweaks.KEY_CALL_RECORDING_NOTIFICATIONS));
        assertEquals("false", snapshot.values().get(Tweaks.KEY_RECORD_NOTIFICATION_HISTORY));
    }

    @Test
    public void customNotificationRulesRoundTripAndFlowIntoPublishedSnapshot() throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-rules");
        AttachHostContext context = new AttachHostContext(hostRoot, HostPackages.ZALO, false);

        NotificationRuleStore.RuleSet updated = EmbeddedConfig.loadRules(context)
                .with(NotificationRuleStore.Type.KEYWORD_BLOCKLIST, Arrays.asList("promo", "voucher"))
                .with(NotificationRuleStore.Type.ACCOUNT_EXCEPTIONS, Collections.singletonList("Bank"));
        assertTrue(EmbeddedConfig.saveRules(context, updated));
        assertEquals(1, EmbeddedConfig.pendingCount(context, Collections.emptyMap()));

        NotificationRuleStore.RuleSet loaded = EmbeddedConfig.loadRules(context);
        assertEquals(3, loaded.total());
        assertTrue(loaded.list(NotificationRuleStore.Type.KEYWORD_BLOCKLIST).contains("promo"));

        assertTrue(EmbeddedConfig.publishSnapshot(context));
        ConfigSnapshot snapshot = EmbeddedConfig.readPublishedSnapshot(context);
        assertNotNull(snapshot);
        NotificationRuleStore.RuleSet fromSnapshot = NotificationRuleStore.decode(
                snapshot.values().get(ModulePreferences.KEY_NOTIFICATION_RULES_MIRROR));
        assertEquals(3, fromSnapshot.total());
    }

    @Test
    public void portableBackupExportAndImportRoundTripsAndRejectsInvalidInput() throws Exception {
        FrameworkConfigPublicationTest.TestContext source =
                new FrameworkConfigPublicationTest.TestContext();
        assertTrue(EmbeddedConfig.putBoolean(source, Tweaks.KEY_HIDE_MESSAGE_ADS, true));
        assertTrue(EmbeddedConfig.putInt(source, Tweaks.KEY_DEFAULT_INBOX_FILTER, 2));
        assertTrue(EmbeddedConfig.saveRules(source,
                NotificationRuleStore.RuleSet.empty()
                        .with(NotificationRuleStore.Type.KEYWORD_BLOCKLIST,
                                Collections.singletonList("flash sale"))));

        String json = EmbeddedConfig.exportBackupJson(source);

        FrameworkConfigPublicationTest.TestContext target =
                new FrameworkConfigPublicationTest.TestContext();
        int imported = EmbeddedConfig.importBackupJson(target, json);
        assertTrue(imported > 0);
        assertTrue(EmbeddedConfig.getBoolean(target, Tweaks.KEY_HIDE_MESSAGE_ADS));
        assertEquals(2, EmbeddedConfig.getInt(target, Tweaks.KEY_DEFAULT_INBOX_FILTER));
        assertEquals(1, EmbeddedConfig.loadRules(target).total());

        assertThrows(Exception.class, () -> EmbeddedConfig.importBackupJson(target, "{not json"));
        assertThrows(IllegalArgumentException.class,
                () -> EmbeddedConfig.importBackupJson(target, "{\"format_version\":999,\"settings\":{}}"));
    }

    @Test
    public void rejectsUnknownKeysAndMismatchedValueTypes() {
        FrameworkConfigPublicationTest.TestContext context =
                new FrameworkConfigPublicationTest.TestContext();
        assertFalse(EmbeddedConfig.save(context, Map.of("unknown.key", true)));
        assertFalse(EmbeddedConfig.save(context, Map.of(Tweaks.KEY_HIDE_DISCOVERY_TAB, 42)));
        assertFalse(EmbeddedConfig.save(context, Map.of(Tweaks.KEY_DEFAULT_INBOX_FILTER, true)));
    }

    @Test
    public void languageDexKitAtomicFileLockAndResetWorkIsolatedInsideHostFiles() throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-dexkit");
        AttachHostContext context = new AttachHostContext(hostRoot, HostPackages.ZALO, true);
        assertEquals(EmbeddedConfig.LANGUAGE_SYSTEM, EmbeddedConfig.language(context));
        assertTrue(EmbeddedConfig.setLanguage(context, EmbeddedConfig.LANGUAGE_VI));
        assertEquals(EmbeddedConfig.LANGUAGE_VI, EmbeddedConfig.language(context));
        assertTrue(EmbeddedConfig.setLanguage(context, EmbeddedConfig.LANGUAGE_ZH));
        assertEquals(EmbeddedConfig.LANGUAGE_ZH, EmbeddedConfig.language(context));
        assertEquals("zh", EmbeddedConfig.localeForLanguage(EmbeddedConfig.LANGUAGE_ZH).getLanguage());
        assertNull(EmbeddedConfig.localeForLanguage(EmbeddedConfig.LANGUAGE_SYSTEM));
        assertTrue(EmbeddedConfig.setLanguage(context, "fr"));
        assertEquals(EmbeddedConfig.LANGUAGE_SYSTEM, EmbeddedConfig.language(context));

        try (EmbeddedConfig.ScanLease lease = EmbeddedConfig.tryClaimDexKitScanLock(context)) {
            assertNotNull(lease);
        }
        assertNull(EmbeddedConfig.tryClaimDexKitScanLock(null));

        assertEquals("", EmbeddedConfig.readDexKitCache(context));
        assertTrue(EmbeddedConfig.writeDexKitCache(context, "{\"version\":1}"));
        assertTrue(new File(new File(hostRoot, "no_backup/zalopatch"),
                EmbeddedConfig.DEXKIT_FILE_NAME).isFile());
        assertEquals("{\"version\":1}", EmbeddedConfig.readDexKitCache(context));
        assertTrue(EmbeddedConfig.clearDexKitCache(context));
        assertEquals("", EmbeddedConfig.readDexKitCache(context));

        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_HIDE_FEED_ADS, true));
        assertTrue(EmbeddedConfig.resetAll(context));
        assertFalse(EmbeddedConfig.getBoolean(context, Tweaks.KEY_HIDE_FEED_ADS));
        assertNull(EmbeddedConfig.readPublishedSnapshot(context));
    }

    @Test
    public void translationApiConfigRoundTripsThroughEmbeddedStoreAndPublishedSnapshot()
            throws Exception {
        File hostRoot = tempFolder.newFolder("zalo-translate-api");
        String embeddedModuleApk = hostRoot.getAbsolutePath() + "/cache/lspatch/com.ez.zalopatch.apk";
        RuntimeMode.resetForTests();
        RuntimeMode.setModuleApkPath(embeddedModuleApk);
        AttachHostContext context = new AttachHostContext(hostRoot, HostPackages.ZALO, false);
        assertEquals(RuntimeMode.ConfigOwner.HOST, RuntimeMode.resolve(context).owner());

        TranslationApiConfig configured = new TranslationApiConfig(
                "https://api.example.com/v1/chat/completions", "sk-test-123", "gpt-4o-mini", "Keep terse");
        assertTrue(TranslationApiStore.save(context, configured));
        assertEquals(configured, TranslationApiStore.load(context));
        assertEquals(1, EmbeddedConfig.pendingCount(context, Collections.emptyMap()));

        assertTrue(EmbeddedConfig.publishSnapshot(context));
        ConfigSnapshot snapshot = EmbeddedConfig.readPublishedSnapshot(context);
        assertNotNull(snapshot);
        assertEquals(configured, TranslationApiConfig.decode(
                snapshot.values().get(ModulePreferences.KEY_TRANSLATION_API_MIRROR)));
        assertEquals(0, EmbeddedConfig.pendingCount(context, snapshot.values()));

        assertTrue(EmbeddedConfig.resetAll(context));
        assertFalse(TranslationApiStore.load(context).isConfigured());

        // D5: live translation snapshot publishes and exempts non-master keys when master is active.
        Map<String, String> active = new TreeMap<>();
        for (Tweaks.SettingDef s : Tweaks.ALL) active.put(s.key(), String.valueOf(s.defaultValue()));
        active.put(Tweaks.KEY_AUTO_TRANSLATE, "true");
        assertTrue(EmbeddedConfig.putBoolean(context, Tweaks.KEY_AUTO_TRANSLATE, true));
        assertTrue(EmbeddedConfig.putString(context, Tweaks.KEY_TRANSLATE_READ_LANGS, "en,ja"));
        assertTrue(TranslationApiStore.save(context, configured));
        assertEquals(0, EmbeddedConfig.pendingCount(context, active));
        ConfigSnapshot live = EmbeddedConfig.readTranslationLiveSnapshot(context);
        assertNotNull(live);
        assertEquals("en,ja", live.values().get(Tweaks.KEY_TRANSLATE_READ_LANGS));
    }
}
