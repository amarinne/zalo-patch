package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.net.Uri;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.ez.zalopatch.BuildConfig;
import com.ez.zalopatch.EmbeddedConfig;
import com.ez.zalopatch.ModuleUpdatePolicy;
import com.ez.zalopatch.ModuleUpdateStore;
import com.ez.zalopatch.ModuleUpdateUiCopy;
import com.ez.zalopatch.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.function.BooleanSupplier;

final class InAppUpdateSheet {
    private InAppUpdateSheet() {
    }

    static String dashboardSummary(Context themedContext, Context hostContext) {
        ModuleUpdateStore.Snapshot snapshot = ModuleUpdateStore.load(hostContext);
        if (snapshot.isUpdateAvailable() && snapshot.release != null) {
            return themedContext.getString(
                    R.string.zp_update_available_chip, snapshot.release.versionName);
        }
        if ("up_to_date".equals(snapshot.status)) {
            return themedContext.getString(R.string.zp_update_up_to_date);
        }
        return null;
    }

    static void maybeAutoCheck(Context hostContext, Runnable onDone) {
        boolean enabled = EmbeddedConfig.autoUpdateCheckEnabled(hostContext);
        if (!ModuleUpdateStore.shouldAutoCheck(hostContext, enabled)) {
            return;
        }
        ModuleUpdateStore.checkAsync(hostContext, false, enabled, updated -> {
            if (onDone != null) onDone.run();
        });
    }

    static boolean shouldReopenAfterCheck(boolean finishing, boolean destroyed, boolean hostOpen) {
        return !finishing && !destroyed && hostOpen;
    }

    static void show(Activity hostActivity, Context themedContext,
                     BooleanSupplier isHostOpen, Runnable onChanged) {
        if (hostActivity == null || hostActivity.isFinishing() || hostActivity.isDestroyed()) {
            return;
        }
        Resources res = themedContext.getResources();
        ModuleUpdateStore.Snapshot snapshot = ModuleUpdateStore.load(hostActivity);
        ModuleUpdatePolicy.ModeInfo mode = ModuleUpdateStore.resolveHostMode();
        ModuleUpdatePolicy.ReleaseInfo release = snapshot.release;
        boolean available = snapshot.isUpdateAvailable();
        boolean inFlight = ModuleUpdateStore.isCheckInFlight();

        StringBuilder message = new StringBuilder();
        message.append(res.getString(R.string.zp_about_version, BuildConfig.VERSION_NAME));
        message.append('\n');
        if (inFlight) {
            message.append(res.getString(R.string.zp_update_checking));
        } else if (available && release != null) {
            message.append(res.getString(R.string.zp_update_latest_summary,
                    ModuleUpdateUiCopy.versionLabel(release)));
        } else if ("error".equals(snapshot.status) || "rate_limited".equals(snapshot.status)) {
            message.append(ModuleUpdateUiCopy.errorMessage(res, snapshot.error));
        } else if ("up_to_date".equals(snapshot.status) && snapshot.checkedAtMs > 0L) {
            CharSequence ago = DateUtils.getRelativeTimeSpanString(
                    snapshot.checkedAtMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
            message.append(res.getString(R.string.zp_update_checked_at, ago));
        } else if ("up_to_date".equals(snapshot.status)) {
            message.append(res.getString(R.string.zp_update_up_to_date));
        } else {
            message.append(res.getString(R.string.zp_update_not_checked));
        }
        message.append("\n\n")
                .append(res.getString(R.string.zp_update_running_mode_title))
                .append(": ")
                .append(ModuleUpdateUiCopy.modeLabel(res, mode));
        if (available && release != null && !release.notes.isEmpty()) {
            message.append("\n\n")
                    .append(res.getString(R.string.zp_update_release_notes_title))
                    .append('\n')
                    .append(release.notes);
        }

        LinearLayout body = new LinearLayout(themedContext);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * res.getDisplayMetrics().density);
        body.setPadding(pad, Math.round(12 * res.getDisplayMetrics().density), pad, 0);

        TextView text = new TextView(themedContext);
        text.setText(message.toString());
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        text.setTextColor(ContextCompat.getColor(themedContext, R.color.zp_on_surface));
        body.addView(text);

        LinearLayout toggleRow = new LinearLayout(themedContext);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setPadding(0, Math.round(14 * res.getDisplayMetrics().density), 0, 0);
        TextView toggleLabel = new TextView(themedContext);
        toggleLabel.setText(R.string.zp_update_auto_check_title);
        toggleLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        toggleLabel.setTextColor(ContextCompat.getColor(themedContext, R.color.zp_on_surface));
        toggleLabel.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        toggleRow.addView(toggleLabel);
        MaterialSwitch autoSwitch = new MaterialSwitch(themedContext);
        autoSwitch.setChecked(EmbeddedConfig.autoUpdateCheckEnabled(hostActivity));
        autoSwitch.setOnCheckedChangeListener((btn, checked) ->
                EmbeddedConfig.setAutoUpdateCheckEnabled(hostActivity, checked));
        toggleRow.addView(autoSwitch);
        toggleRow.setClickable(true);
        toggleRow.setFocusable(true);
        toggleRow.setOnClickListener(v -> autoSwitch.toggle());
        body.addView(toggleRow);

        ScrollView scroll = new ScrollView(themedContext);
        scroll.addView(body);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(themedContext)
                .setTitle(R.string.zp_updates_title)
                .setView(scroll)
                .setNegativeButton(R.string.zp_close, null);

        Runnable triggerCheck = () -> {
            boolean started = ModuleUpdateStore.checkAsync(hostActivity, true, true, updated -> {
                boolean hostOpen = isHostOpen == null || isHostOpen.getAsBoolean();
                if (!shouldReopenAfterCheck(
                        hostActivity.isFinishing(), hostActivity.isDestroyed(), hostOpen)) {
                    return;
                }
                if (onChanged != null) onChanged.run();
                show(hostActivity, themedContext, isHostOpen, onChanged);
            });
            if (started) Toast.makeText(themedContext, R.string.zp_update_checking, Toast.LENGTH_SHORT).show();
        };
        if (available && release != null && ModuleUpdatePolicy.canDownloadForRepatch(mode, release)) {
            builder.setPositiveButton(R.string.zp_update_download_apk,
                    (d, w) -> openUrl(hostActivity, themedContext, release.downloadUrl));
            if (!inFlight) {
                builder.setNeutralButton(R.string.zp_update_check_now, (d, w) -> triggerCheck.run());
            }
        } else {
            if (!inFlight) {
                builder.setPositiveButton(R.string.zp_update_check_now, (d, w) -> triggerCheck.run());
            }
            if (release != null && ModuleUpdatePolicy.isAllowedReleaseUrl(release.releaseUrl)) {
                builder.setNeutralButton(R.string.zp_update_open_release,
                        (d, w) -> openUrl(hostActivity, themedContext, release.releaseUrl));
            }
        }
        builder.show();
    }

    private static void openUrl(Activity hostActivity, Context themedContext, String url) {
        try {
            hostActivity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException ignored) {
            Toast.makeText(themedContext, R.string.zp_update_open_url_failed,
                    Toast.LENGTH_SHORT).show();
        }
    }
}
