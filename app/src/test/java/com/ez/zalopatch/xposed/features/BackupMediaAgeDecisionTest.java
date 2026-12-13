package com.ez.zalopatch.xposed.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ez.zalopatch.Tweaks;

import org.junit.Test;

public final class BackupMediaAgeDecisionTest {
    @Test
    public void disablesLocalUploadCutoffWhenEnabled() {
        assertTrue(BackupMediaAgeDecision.isManagedKey(BackupMediaAgeDecision.KEY_BACKUP_MEDIA_LIMIT_DAY));
        assertEquals(0, BackupMediaAgeDecision.effectiveInt(
                true, BackupMediaAgeDecision.KEY_BACKUP_MEDIA_LIMIT_DAY, 30));
        assertEquals(30, BackupMediaAgeDecision.effectiveInt(
                false, BackupMediaAgeDecision.KEY_BACKUP_MEDIA_LIMIT_DAY, 30));
    }

    @Test
    public void disablesDriveRetentionPruningWithMinusOneSentinelNeverZero() {
        assertTrue(BackupMediaAgeDecision.isManagedKey(BackupMediaAgeDecision.KEY_DRIVE_MEDIA_EXIST_DAYS));
        int effective = BackupMediaAgeDecision.effectiveInt(
                true, BackupMediaAgeDecision.KEY_DRIVE_MEDIA_EXIST_DAYS, 365);
        assertEquals(-1, effective);
        assertNotEquals("Zero would prune all Drive media because host checks iR != -1", 0, effective);
        assertEquals(365, BackupMediaAgeDecision.effectiveInt(
                false, BackupMediaAgeDecision.KEY_DRIVE_MEDIA_EXIST_DAYS, 365));
    }

    @Test
    public void leavesUnrelatedKeysUntouchedAndDefaultsOff() {
        assertFalse(BackupMediaAgeDecision.isManagedKey("SaveActiveTimePasscodeSetting"));
        assertFalse(BackupMediaAgeDecision.isManagedKey(null));
        assertEquals(30000, BackupMediaAgeDecision.effectiveInt(
                true, "SaveActiveTimePasscodeSetting", 30000));
        assertEquals(64000, BackupMediaAgeDecision.effectiveInt(
                true, VoiceNoteQualityDecision.KEY_BIT_RATE, 64000));

        Tweaks.SettingDef setting = Tweaks.find(Tweaks.KEY_BACKUP_UNLIMITED_MEDIA_AGE);
        assertNotNull(setting);
        assertEquals(Boolean.FALSE, setting.defaultValue());
    }
}
