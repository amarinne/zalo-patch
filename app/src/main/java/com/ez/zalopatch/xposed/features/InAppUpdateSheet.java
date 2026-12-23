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
        ModuleUpdateStore.Snapshot initial = ModuleUpdateStore.load(hostActivity);
        ModuleUpdatePolicy.ModeInfo mode = ModuleUpdateStore.resolveHostMode();
        ModuleUpdatePolicy.ReleaseInfo initialRelease = initial.release;
        boolean initialAvailable = initial.isUpdateAvailable();

        LinearLayout body = new LinearLayout(themedContext);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * res.getDisplayMetrics().density);
        body.setPadding(pad, Math.round(12 * res.getDisplayMetrics().density), pad, 0);

        LinearLayout busyRow = new LinearLayout(themedContext);
        busyRow.setOrientation(LinearLayout.HORIZONTAL);
        busyRow.setGravity(Gravity.CENTER_VERTICAL);
        busyRow.setPadding(0, 0, 0, Math.round(8 * res.getDisplayMetrics().density));
        android.widget.ProgressBar spin = new android.widget.ProgressBar(
                themedContext, null, android.R.attr.progressBarStyleSmall);
        spin.setIndeterminate(true);
        TextView busyLabel = new TextView(themedContext);
        busyLabel.setText(R.string.zp_update_checking);
        busyLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        busyLabel.setTextColor(ContextCompat.getColor(themedContext, R.color.zp_text_secondary));
        busyLabel.setPadding(Math.round(8 * res.getDisplayMetrics().density), 0, 0, 0);
        int spinPx = Math.round(16 * res.getDisplayMetrics().density);
        busyRow.addView(spin, new LinearLayout.LayoutParams(spinPx, spinPx));
        busyRow.addView(busyLabel);
        busyRow.setVisibility(ModuleUpdateStore.isCheckInFlight() ? android.view.View.VISIBLE : android.view.View.GONE);
        body.addView(busyRow);

        TextView text = new TextView(themedContext);
        text.setText(buildMessage(res, initial, mode, ModuleUpdateStore.isCheckInFlight()));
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
                .setNegativeButton(R.string.zp_close, null)
                .setPositiveButton(initialAvailable && initialRelease != null
                        && ModuleUpdatePolicy.canDownloadForRepatch(mode, initialRelease)
                        ? R.string.zp_update_download_apk : R.string.zp_update_check_now, null);
        if (initialAvailable && initialRelease != null
                && ModuleUpdatePolicy.canDownloadForRepatch(mode, initialRelease)) {
            builder.setNeutralButton(R.string.zp_update_check_now, null);
        } else if (initialRelease != null && ModuleUpdatePolicy.isAllowedReleaseUrl(initialRelease.releaseUrl)) {
            builder.setNeutralButton(R.string.zp_update_open_release, null);
        }
        androidx.appcompat.app.AlertDialog dialog = builder.create();
        dialog.setOnShowListener(shown -> bindButtons(
                dialog, hostActivity, themedContext, res, mode, busyRow, text, isHostOpen, onChanged));
        dialog.show();
    }

    private static void bindButtons(
            androidx.appcompat.app.AlertDialog dialog, Activity hostActivity, Context themedContext,
            Resources res, ModuleUpdatePolicy.ModeInfo mode, LinearLayout busyRow, TextView text,
            BooleanSupplier isHostOpen, Runnable onChanged) {
        ModuleUpdateStore.Snapshot snap = ModuleUpdateStore.load(hostActivity);
        ModuleUpdatePolicy.ReleaseInfo release = snap.release;
        boolean available = snap.isUpdateAvailable();
        boolean inFlight = ModuleUpdateStore.isCheckInFlight();
        boolean canDownload = available && release != null
                && ModuleUpdatePolicy.canDownloadForRepatch(mode, release);
        busyRow.setVisibility(inFlight ? android.view.View.VISIBLE : android.view.View.GONE);
        text.setText(buildMessage(res, snap, mode, inFlight));

        Runnable triggerCheck = () -> {
            if (ModuleUpdateStore.isCheckInFlight()) return;
            boolean started = ModuleUpdateStore.checkAsync(hostActivity, true, true, updated -> {
                boolean hostOpen = isHostOpen == null || isHostOpen.getAsBoolean();
                if (!shouldReopenAfterCheck(
                        hostActivity.isFinishing(), hostActivity.isDestroyed(), hostOpen)) {
                    return;
                }
                if (onChanged != null) onChanged.run();
                if (dialog.isShowing()) {
                    bindButtons(dialog, hostActivity, themedContext, res, mode,
                            busyRow, text, isHostOpen, onChanged);
                }
            });
            if (started) {
                bindButtons(dialog, hostActivity, themedContext, res, mode,
                        busyRow, text, isHostOpen, onChanged);
            }
        };

        android.widget.Button pos = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE);
        android.widget.Button neu = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL);
        if (pos != null) {
            if (canDownload) {
                pos.setText(R.string.zp_update_download_apk);
                pos.setEnabled(true);
                pos.setOnClickListener(v -> openUrl(hostActivity, themedContext, release.downloadUrl));
            } else {
                pos.setText(R.string.zp_update_check_now);
                pos.setEnabled(!inFlight);
                pos.setOnClickListener(v -> triggerCheck.run());
            }
        }
        if (neu != null) {
            if (canDownload) {
                neu.setVisibility(android.view.View.VISIBLE);
                neu.setText(R.string.zp_update_check_now);
                neu.setEnabled(!inFlight);
                neu.setOnClickListener(v -> triggerCheck.run());
            } else if (release != null && ModuleUpdatePolicy.isAllowedReleaseUrl(release.releaseUrl)) {
                neu.setVisibility(android.view.View.VISIBLE);
                neu.setText(R.string.zp_update_open_release);
                neu.setEnabled(true);
                neu.setOnClickListener(v -> openUrl(hostActivity, themedContext, release.releaseUrl));
            } else {
                neu.setVisibility(android.view.View.GONE);
            }
        }
    }

    private static String buildMessage(
            Resources res, ModuleUpdateStore.Snapshot snapshot,
            ModuleUpdatePolicy.ModeInfo mode, boolean inFlight) {
        ModuleUpdatePolicy.ReleaseInfo release = snapshot.release;
        boolean available = snapshot.isUpdateAvailable();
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
        if (release != null && !release.notes.isEmpty()) {
            message.append("\n\n")
                    .append(available
                            ? res.getString(R.string.zp_update_release_notes_title)
                            : res.getString(R.string.zp_update_what_changed,
                                    ModuleUpdateUiCopy.versionLabel(release)))
                    .append('\n')
                    .append(release.notes);
        }
        return message.toString();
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
