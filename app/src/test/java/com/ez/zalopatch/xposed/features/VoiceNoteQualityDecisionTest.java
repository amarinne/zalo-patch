package com.ez.zalopatch.xposed.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.ez.zalopatch.Tweaks;

import org.junit.Test;

public final class VoiceNoteQualityDecisionTest {
    @Test
    public void upgradesSamplingRateAndBitRateWhenEnabled() {
        assertTrue(VoiceNoteQualityDecision.isManagedKey(VoiceNoteQualityDecision.KEY_SAMPLING_RATE));
        assertTrue(VoiceNoteQualityDecision.isManagedKey(VoiceNoteQualityDecision.KEY_BIT_RATE));

        assertEquals(44100, VoiceNoteQualityDecision.effectiveInt(
                true, VoiceNoteQualityDecision.KEY_SAMPLING_RATE, 16000));
        assertEquals(128000, VoiceNoteQualityDecision.effectiveInt(
                true, VoiceNoteQualityDecision.KEY_BIT_RATE, 64000));
    }

    @Test
    public void preservesNativeDefaultsWhenDisabledOrUnrelated() {
        assertEquals(16000, VoiceNoteQualityDecision.effectiveInt(
                false, VoiceNoteQualityDecision.KEY_SAMPLING_RATE, 16000));
        assertEquals(64000, VoiceNoteQualityDecision.effectiveInt(
                false, VoiceNoteQualityDecision.KEY_BIT_RATE, 64000));
        assertFalse(VoiceNoteQualityDecision.isManagedKey("CHANNEL_VOICE_MSG"));
        assertFalse(VoiceNoteQualityDecision.isManagedKey(null));
        assertEquals(2, VoiceNoteQualityDecision.effectiveInt(true, "CHANNEL_VOICE_MSG", 2));

        Tweaks.SettingDef setting = Tweaks.find(Tweaks.KEY_HQ_VOICE_NOTES);
        assertNotNull(setting);
        assertEquals(Boolean.FALSE, setting.defaultValue());
    }
}
