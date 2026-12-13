package com.ez.zalopatch.xposed.features;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/** Pure decision logic for upgrading AAC voice-note sampling rate and bitrate. */
@NullMarked
public final class VoiceNoteQualityDecision {
    public static final String KEY_SAMPLING_RATE = "SAMPLING_RATE_VOICE_MSG";
    public static final String KEY_BIT_RATE = "BIT_RATE_VOICE_MSG";

    public static final int HQ_SAMPLING_RATE_HZ = 44100;
    public static final int HQ_BIT_RATE_BPS = 128000;

    private VoiceNoteQualityDecision() {
    }

    public static boolean isManagedKey(@Nullable String key) {
        return KEY_SAMPLING_RATE.equals(key) || KEY_BIT_RATE.equals(key);
    }

    public static int effectiveInt(boolean enabled, @Nullable String key, int nativeValue) {
        if (!enabled || key == null) {
            return nativeValue;
        }
        if (KEY_SAMPLING_RATE.equals(key)) {
            return HQ_SAMPLING_RATE_HZ;
        }
        if (KEY_BIT_RATE.equals(key)) {
            return HQ_BIT_RATE_BPS;
        }
        return nativeValue;
    }
}
