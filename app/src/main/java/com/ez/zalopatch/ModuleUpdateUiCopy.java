package com.ez.zalopatch;

import android.content.res.Resources;

import java.util.Locale;

public final class ModuleUpdateUiCopy {
    private ModuleUpdateUiCopy() {
    }

    public static String modeLabel(Resources res, ModuleUpdatePolicy.ModeInfo info) {
        if (info == null) return res.getString(R.string.zp_update_mode_unobserved);
        switch (info.mode()) {
            case LSPOSED:
                return res.getString(R.string.zp_update_mode_lsposed);
            case VECTOR:
                return res.getString(R.string.zp_update_mode_vector);
            case LSPOSED_OR_VECTOR:
                return res.getString(R.string.zp_update_mode_lsposed_or_vector);
            case LSPATCH_MANAGER:
                return res.getString(R.string.zp_update_mode_lspatch_manager);
            case LSPATCH_INTEGRATED:
                return res.getString(R.string.zp_update_mode_lspatch_integrated);
            case LSPATCH_LEGACY:
                return res.getString(R.string.zp_update_mode_lspatch_legacy);
            case OTHER:
                return info.detectedFrameworkName().isEmpty()
                        ? res.getString(R.string.zp_update_mode_other)
                        : info.detectedFrameworkName();
            case UNOBSERVED:
            default:
                return res.getString(R.string.zp_update_mode_unobserved);
        }
    }

    public static String versionLabel(ModuleUpdatePolicy.ReleaseInfo release) {
        if (release == null || release.versionName().isEmpty()) return "";
        return release.versionCode() > 0
                ? release.versionName() + " (B" + release.versionCode() + ")"
                : release.versionName();
    }

    public static String errorMessage(Resources res, String error) {
        if ("rate_limited".equals(error)) {
            return res.getString(R.string.zp_update_error_rate_limited);
        }
        if ("no_release".equals(error)) {
            return res.getString(R.string.zp_update_error_no_release);
        }
        if ("checksum_mismatch".equals(error)) {
            return res.getString(R.string.zp_update_error_checksum);
        }
        if ("invalid_package".equals(error) || "downgrade_rejected".equals(error)) {
            return res.getString(R.string.zp_update_error_invalid_apk);
        }
        return res.getString(R.string.zp_update_error_network);
    }

    public static String formatProgress(Resources res, long downloadedBytes, long totalBytes) {
        String done = formatMegabytes(downloadedBytes);
        if (totalBytes > 0L) {
            return res.getString(R.string.zp_update_downloading_progress,
                    done, formatMegabytes(totalBytes));
        }
        return res.getString(R.string.zp_update_downloading_unknown, done);
    }

    private static String formatMegabytes(long bytes) {
        double mb = Math.max(0L, bytes) / (1024.0 * 1024.0);
        return String.format(Locale.US, "%.1f MB", mb);
    }
}
