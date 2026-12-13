package com.ez.zalopatch.xposed.features;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/** Pure decision logic for removing Google Drive media backup and retention age limits. */
@NullMarked
public final class BackupMediaAgeDecision {
    /** Local media upload cutoff in days; {@code <= 0} means no cutoff ({@code timeInMillis = 0}). */
    public static final String KEY_BACKUP_MEDIA_LIMIT_DAY = "BACKUP_MEDIA_LIMIT_TIME_DAY";
    /** Drive retention window in days; {@code -1} means keep forever ({@code timeInMillis = 0}). */
    public static final String KEY_DRIVE_MEDIA_EXIST_DAYS =
            "SETTING_BACKUP_MEDIA_EXIST_TIME_ON_DRIVE";

    public static final int UNLIMITED_UPLOAD_AGE_VALUE = 0;
    public static final int UNLIMITED_DRIVE_RETENTION_VALUE = -1;

    private BackupMediaAgeDecision() {
    }

    public static boolean isManagedKey(@Nullable String key) {
        return KEY_BACKUP_MEDIA_LIMIT_DAY.equals(key)
                || KEY_DRIVE_MEDIA_EXIST_DAYS.equals(key);
    }

    public static int effectiveInt(boolean enabled, @Nullable String key, int nativeValue) {
        if (!enabled || key == null) {
            return nativeValue;
        }
        if (KEY_BACKUP_MEDIA_LIMIT_DAY.equals(key)) {
            return UNLIMITED_UPLOAD_AGE_VALUE;
        }
        if (KEY_DRIVE_MEDIA_EXIST_DAYS.equals(key)) {
            return UNLIMITED_DRIVE_RETENTION_VALUE;
        }
        return nativeValue;
    }
}
