package com.ez.zalopatch;

import androidx.annotation.ColorRes;
import androidx.annotation.StringRes;

/** How each self-check wire status reads on screen, worst first. */
public enum SelfCheckStatus {
    FAILED("failed", R.string.zp_state_failed, R.string.zp_status_failed, R.color.zp_status_error),
    STALE("stale", R.string.zp_state_stale, R.string.zp_status_stale, R.color.zp_status_warn),
    ACTIVE("active", R.string.zp_state_active, R.string.zp_status_active, R.color.zp_status_active),
    INSTALLED_NO_HITS("installed_no_hits", R.string.zp_state_installed_no_hits,
            R.string.zp_status_installed, R.color.zp_status_neutral),
    DISABLED("disabled", R.string.zp_state_disabled, R.string.zp_status_disabled, R.color.zp_status_neutral),
    /** Any status without a bucket of its own, such as {@code ok}. */
    OTHER("", R.string.zp_state_unknown, R.string.zp_status_other, R.color.zp_status_neutral);

    private final String wire;
    /** Status name alone. */
    @StringRes public final int titleRes;
    /** Status name with a row count. */
    @StringRes public final int countRes;
    @ColorRes public final int colorRes;

    SelfCheckStatus(String wire, int titleRes, int countRes, int colorRes) {
        this.wire = wire;
        this.titleRes = titleRes;
        this.countRes = countRes;
        this.colorRes = colorRes;
    }

    public static SelfCheckStatus of(String wire) {
        for (SelfCheckStatus status : values()) if (status.wire.equals(wire)) return status;
        return OTHER;
    }

    boolean needsAttention() {
        return this == FAILED || this == STALE;
    }
}
