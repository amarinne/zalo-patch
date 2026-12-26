package com.ez.zalopatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public final class SettingsModelTest {
    @Test
    public void settingKeysAreUniqueAndResolvable() {
        Set<String> keys = new HashSet<>();
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            assertTrue("Duplicate setting: " + setting.key(), keys.add(setting.key()));
            assertEquals(setting, Tweaks.find(setting.key()));
        }
    }

    /** Release installs accept a newly added row only when it matches this file. */
    @Test
    public void declaredDefaultsMatchTheInstallContract() throws Exception {
        TreeSet<String> declared = new TreeSet<>();
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            Object value = setting.defaultValue();
            declared.add("key=" + setting.key() + ", type=" + value.getClass().getSimpleName()
                    + ", value=" + value);
        }
        assertEquals("Update src/test/resources/settings-defaults.txt", String.join("\n", declared),
                Files.readString(Paths.get("src/test/resources/settings-defaults.txt")).stripTrailing());
    }

    @Test
    public void visibleSettingsFollowSectionAndGroupOrder() {
        int previous = -1;
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            if (!setting.visible()) continue;
            int ordinal = setting.group().ordinal();
            assertTrue("Out of page order: " + setting.key(), ordinal >= previous);
            previous = ordinal;
        }
    }

    @Test
    public void notificationRetentionRejectsUnsupportedValues() {
        for (int value : new int[]{100, 250, 500, 1000, 5000,
                NotificationHistoryStore.RETENTION_UNLIMITED}) {
            assertEquals(value, Tweaks.coerceInt(Tweaks.KEY_NOTIFICATION_HISTORY_RETENTION, value));
        }
        assertEquals(500, Tweaks.coerceInt(Tweaks.KEY_NOTIFICATION_HISTORY_RETENTION, 999));
    }

    @Test
    public void defaultInboxFilterRejectsUnsupportedValues() {
        for (int value = 0; value <= 4; value++) {
            assertEquals(value, Tweaks.coerceInt(Tweaks.KEY_DEFAULT_INBOX_FILTER, value));
        }
        assertEquals(0, Tweaks.coerceInt(Tweaks.KEY_DEFAULT_INBOX_FILTER, 99));
    }

    @Test
    public void passcodeGraceDefaultsToNativeMaximumAndRejectsUnsupportedValues() {
        assertEquals(30000, Tweaks.defaultInt(Tweaks.KEY_PASSCODE_GRACE_MS));
        for (int value : new int[]{30000, 60000, 120000, 300000, 600000, 3600000}) {
            assertEquals(value, Tweaks.coerceInt(Tweaks.KEY_PASSCODE_GRACE_MS, value));
        }
        assertEquals(30000, Tweaks.coerceInt(Tweaks.KEY_PASSCODE_GRACE_MS, 90000));
        assertEquals(Tweaks.KEY_PASSCODE_GRACE, Tweaks.find(Tweaks.KEY_PASSCODE_GRACE_MS).dependsOn());
    }

    @Test
    public void schemaVersionIsHiddenAndUnconstrained() {
        Tweaks.SettingDef schema = Tweaks.find(Tweaks.KEY_PREFS_SCHEMA_VERSION);
        assertFalse(schema.visible());
        assertFalse(schema.requiresRestart());
        assertFalse(SettingsBackup.portable(schema));
        assertEquals(Tweaks.PREFS_SCHEMA_VERSION, Tweaks.defaultInt(Tweaks.KEY_PREFS_SCHEMA_VERSION));
        assertEquals(12345, Tweaks.coerceInt(Tweaks.KEY_PREFS_SCHEMA_VERSION, 12345));
        assertFalse(Tweaks.find(Tweaks.KEY_NOTIFICATION_HISTORY_RETENTION).requiresRestart());
        assertTrue(Tweaks.find(Tweaks.KEY_BACKUP_PUSH_INTERVAL).requiresRestart());
    }

    @Test
    public void integratedCandidatesArePortableToggles() {
        for (String key : new String[]{Tweaks.KEY_DISABLE_SPONSORED_PLACEMENTS,
                Tweaks.KEY_VIEW_STORIES_ANONYMOUSLY, Tweaks.KEY_PREFER_ORIGINAL_PHOTO,
                Tweaks.KEY_DISABLE_ADTIMA_OFFLINE_TRACKING, Tweaks.KEY_HIDE_STORY_ADS,
                Tweaks.KEY_HIDE_VIDEO_ADS, Tweaks.KEY_CUSTOM_REACTION,
                Tweaks.KEY_KEEP_RECALLED_TEXT, Tweaks.KEY_KEEP_RECALLED_GROUPS,
                Tweaks.KEY_KEEP_RECALLED_MEDIA, Tweaks.KEY_BLOCK_DELIVERY_STATUS,
                Tweaks.KEY_MANUAL_MARK_READ_BUTTON, Tweaks.KEY_VIEW_ONLINE_PRIVATELY,
                Tweaks.KEY_HIDE_PROMO_SERVICES}) {
            Tweaks.SettingDef setting = Tweaks.find(key);
            assertTrue(key, setting instanceof Tweaks.Toggle);
            assertEquals(key, Boolean.FALSE, setting.defaultValue());
            assertTrue(key, SettingsBackup.portable(setting));
        }
        assertFalse(SettingsBackup.portable(Tweaks.find(Tweaks.KEY_AUTO_RECORD_CALLS)));
    }

    @Test
    public void requirementsGateByOwnerAndSdk() {
        for (RuntimeMode.ConfigOwner owner : RuntimeMode.ConfigOwner.values()) {
            assertTrue(Tweaks.Requirement.NONE.isMet(owner, 26));
        }
        assertTrue(Tweaks.Requirement.COMPANION.isMet(RuntimeMode.ConfigOwner.COMPANION, 26));
        assertFalse(Tweaks.Requirement.COMPANION.isMet(RuntimeMode.ConfigOwner.HOST, 34));
        assertFalse(Tweaks.Requirement.SHARED_RECORDINGS.isMet(RuntimeMode.ConfigOwner.COMPANION, 26));
        assertFalse(Tweaks.Requirement.SHARED_RECORDINGS.isMet(RuntimeMode.ConfigOwner.COMPANION, 28));
        assertTrue(Tweaks.Requirement.SHARED_RECORDINGS.isMet(RuntimeMode.ConfigOwner.COMPANION, 29));
        assertTrue(Tweaks.Requirement.SHARED_RECORDINGS.isMet(RuntimeMode.ConfigOwner.COMPANION, 34));
        assertFalse(Tweaks.Requirement.SHARED_RECORDINGS.isMet(RuntimeMode.ConfigOwner.HOST, 34));
    }

    @Test
    public void registryDeclaresFeatureRequirementsAndDependencies() {
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            Tweaks.Requirement expected = Tweaks.Requirement.NONE;
            if (setting.key().equals(Tweaks.KEY_AUTO_RECORD_CALLS)) {
                expected = Tweaks.Requirement.SHARED_RECORDINGS;
            } else if (setting.key().equals(Tweaks.KEY_CALL_RECORDING_NOTIFICATIONS)
                    || setting.key().equals(Tweaks.KEY_RECORD_NOTIFICATION_HISTORY)
                    || setting.key().equals(Tweaks.KEY_NOTIFICATION_HISTORY_RETENTION)) {
                expected = Tweaks.Requirement.COMPANION;
            }
            assertEquals("Requirement mismatch for " + setting.key(), expected, setting.requirement());
        }

        Map<String, Boolean> values = new HashMap<>();
        assertFalse(Tweaks.isRowEnabled(Tweaks.KEY_ASK_LINK_HANDLER, k -> values.getOrDefault(k, false)));
        assertFalse(Tweaks.isRowEnabled(Tweaks.KEY_BACKUP_PUSH_INTERVAL, k -> values.getOrDefault(k, false)));
        assertFalse(Tweaks.isRowEnabled(Tweaks.KEY_MANUAL_MARK_READ_BUTTON, k -> values.getOrDefault(k, false)));
        assertFalse(Tweaks.isRowEnabled(Tweaks.KEY_KEEP_RECALLED_GROUPS, k -> values.getOrDefault(k, false)));
        assertFalse(Tweaks.isRowEnabled(Tweaks.KEY_KEEP_RECALLED_MEDIA, k -> values.getOrDefault(k, false)));
        assertTrue(Tweaks.isRowEnabled(Tweaks.KEY_BLOCK_DELIVERY_STATUS, k -> values.getOrDefault(k, false)));
        assertTrue(Tweaks.isRowEnabled(Tweaks.KEY_VIEW_ONLINE_PRIVATELY, k -> values.getOrDefault(k, false)));
        values.put(Tweaks.KEY_OPEN_LINKS_EXTERNALLY, true);
        values.put(Tweaks.KEY_BACKUP_FREQUENT_PUSH, true);
        values.put(Tweaks.KEY_BLOCK_SEEN_STATUS, true);
        values.put(Tweaks.KEY_KEEP_RECALLED_TEXT, true);
        assertTrue(Tweaks.isRowEnabled(Tweaks.KEY_ASK_LINK_HANDLER, k -> values.getOrDefault(k, false)));
        assertTrue(Tweaks.isRowEnabled(Tweaks.KEY_BACKUP_PUSH_INTERVAL, k -> values.getOrDefault(k, false)));
        assertTrue(Tweaks.isRowEnabled(Tweaks.KEY_MANUAL_MARK_READ_BUTTON, k -> values.getOrDefault(k, false)));
        assertTrue(Tweaks.isRowEnabled(Tweaks.KEY_KEEP_RECALLED_GROUPS, k -> values.getOrDefault(k, false)));
        assertTrue(Tweaks.isRowEnabled(Tweaks.KEY_KEEP_RECALLED_MEDIA, k -> values.getOrDefault(k, false)));

        values.put(Tweaks.KEY_HIDE_REACTION_ROW, true);
        assertFalse(Tweaks.isRowEnabled(Tweaks.KEY_CUSTOM_REACTION, k -> values.getOrDefault(k, false)));
        assertTrue(Tweaks.isRowEnabled(Tweaks.KEY_HIDE_REACTION_ROW, k -> values.getOrDefault(k, false)));
        values.put(Tweaks.KEY_CUSTOM_REACTION, true);
        assertTrue(Tweaks.isRowEnabled(Tweaks.KEY_CUSTOM_REACTION, k -> values.getOrDefault(k, false)));
    }

    @Test
    public void everyToggleHasDisplayableHookMetadata() throws Exception {
        JSONArray profiles = new JSONObject(BundledSymbolSchemaJson.json()).getJSONArray("profiles");
        for (int i = 0; i <= profiles.length(); i++) {
            long code = i < profiles.length()
                    ? profiles.getJSONObject(i).getJSONObject("zalo_version").getLong("min_code") : 1L;
            SymbolProfile schema = SymbolSchema.select(BundledSymbolSchemaJson.json(), "Test", code);
            for (Tweaks.SettingDef setting : Tweaks.ALL) {
                if (!(setting instanceof Tweaks.Toggle toggle)) continue;
                Tweaks.HookPath hook = toggle.hookPath(schema);
                assertFalse(setting.key(), hook.path().isEmpty());
                if (Tweaks.KEY_HIDE_VIDEO_ADS.equals(setting.key())
                        && schema.string(DexKitVideoAdsFingerprint.Route.OUTSTREAM.anchor("view_class"), "").isEmpty()) {
                    assertEquals("Qualified Zalo Video ad roots: constructor and native bind after-hooks", hook.path());
                    assertEquals(DexKitVideoAdsFingerprint.Route.values().length * 2, hook.driftSymbols().size());
                    continue;
                }
                for (String symbol : hook.driftSymbols()) {
                    assertFalse(setting.key(), symbol.isEmpty());
                    assertTrue(setting.key() + " " + symbol, hook.path().contains(symbol));
                }
            }
        }
        SymbolProfile unmapped = SymbolSchema.select(BundledSymbolSchemaJson.json(), "Test", 1L);
        assertNotNull(unmapped);
        Tweaks.Toggle crashlytics = (Tweaks.Toggle) Tweaks.find(Tweaks.KEY_DISABLE_CRASHLYTICS);
        assertFalse(crashlytics.hookPath(unmapped).driftProne());
        Tweaks.Toggle video = (Tweaks.Toggle) Tweaks.find(Tweaks.KEY_HIDE_VIDEO_ADS);
        assertTrue(video.hookPath(unmapped).driftProne());
    }

    @Test
    public void translationGroupOrderAndDynamicGating() {
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (Tweaks.SettingDef def : Tweaks.Group.TRANSLATION.defs()) {
            keys.add(def.key());
        }
        assertEquals(java.util.Arrays.asList(
                Tweaks.KEY_AUTO_TRANSLATE,
                Tweaks.KEY_TRANSLATE_TARGET_LANG,
                Tweaks.KEY_TRANSLATE_READ_LANGS,
                Tweaks.KEY_TRANSLATE_TRIGGER_MODE,
                Tweaks.KEY_TRANSLATE_DISPLAY_MODE,
                Tweaks.KEY_TRANSLATE_HIDE_ATTRIBUTION,
                Tweaks.KEY_TRANSLATE_ENGINE_MODE,
                Tweaks.KEY_TRANSLATE_OUTGOING_MODE,
                Tweaks.KEY_TRANSLATE_OUTGOING_LANG), keys);

        assertFalse(Tweaks.isTranslationRowEnabled(Tweaks.ROW_TRANSLATE_API,
                false, TranslationModes.ENGINE_CUSTOM_AI, TranslationModes.OUTGOING_NATIVE_PREVIEW));
        assertFalse(Tweaks.isTranslationRowEnabled(Tweaks.ROW_TRANSLATE_API,
                true, TranslationModes.ENGINE_GOOGLE_FREE, TranslationModes.OUTGOING_OFF));
        assertTrue(Tweaks.isTranslationRowEnabled(Tweaks.ROW_TRANSLATE_API,
                true, TranslationModes.ENGINE_CUSTOM_AI, TranslationModes.OUTGOING_OFF));
        assertTrue(Tweaks.isTranslationRowEnabled(Tweaks.ROW_TRANSLATE_API,
                true, TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK, TranslationModes.OUTGOING_OFF));

        assertFalse(Tweaks.isTranslationRowEnabled(Tweaks.KEY_TRANSLATE_OUTGOING_LANG,
                false, TranslationModes.ENGINE_GOOGLE_FREE, TranslationModes.OUTGOING_NATIVE_PREVIEW));
        assertFalse(Tweaks.isTranslationRowEnabled(Tweaks.KEY_TRANSLATE_OUTGOING_LANG,
                true, TranslationModes.ENGINE_CUSTOM_AI, TranslationModes.OUTGOING_OFF));
        assertTrue(Tweaks.isTranslationRowEnabled(Tweaks.KEY_TRANSLATE_OUTGOING_LANG,
                true, TranslationModes.ENGINE_GOOGLE_FREE, TranslationModes.OUTGOING_NATIVE_PREVIEW));
        assertTrue(Tweaks.isTranslationRowEnabled(Tweaks.KEY_TRANSLATE_OUTGOING_LANG,
                true, TranslationModes.ENGINE_GOOGLE_FREE, TranslationModes.OUTGOING_BUTTON));
    }

    @Test
    public void everyTopLevelToggleHasTrackedSelfCheckFeatures() {
        for (Tweaks.SettingDef def : Tweaks.ALL) {
            if (!(def instanceof Tweaks.Toggle) || !def.visible() || def.dependsOn() != null
                    || def.group() == Tweaks.Group.BOTTOM_TABS
                    || Tweaks.TELEMETRY_KEYS.contains(def.key())) {
                continue;
            }
            String[] features = SectionActivity.RELATED_FEATURES.get(def.key());
            assertNotNull("No tracking chip features for " + def.key(), features);
            assertTrue("Empty tracking chip features for " + def.key(), features.length > 0);
        }
    }
}
