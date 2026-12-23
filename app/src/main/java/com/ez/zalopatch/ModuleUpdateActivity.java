package com.ez.zalopatch;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateUtils;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import java.io.File;

public final class ModuleUpdateActivity {
    private ModuleUpdateActivity() {
    }

    public static final class UpdateFragment extends ZpPreferenceFragment {
        static final String KEY_STATUS = "internal.update_status";
        static final String KEY_MODE = "internal.update_mode";
        static final String KEY_CHECK = "internal.update_check";
        static final String KEY_ACTION = "internal.update_action";
        static final String KEY_OPEN_RELEASE = "internal.update_open_release";
        static final String KEY_NOTES = "internal.update_notes";

        private boolean checking;
        private boolean downloading;
        private boolean verifying;
        private int downloadPercent = -1;
        private String downloadProgress = "";
        private String downloadError = "";
        private ZpRowPreference actionRow;

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            ModuleUpdateStore.cleanupStaleDownloads(requireContext(), null);
            buildScreen();
        }

        @Override
        public void onResume() {
            super.onResume();
            checking = ModuleUpdateStore.isCheckInFlight();
            buildScreen();
            Context context = requireContext();
            if (!checking && ModuleUpdateStore.shouldAutoCheck(
                    context, UiSettings.autoUpdateCheckEnabled(context))) {
                startCheck(false);
            }
        }

        private void buildScreen() {
            if (!isAdded()) return;
            Context context = requireContext();
            Context target = targetContext();
            ModuleUpdateStore.Snapshot snapshot = ModuleUpdateStore.load(context);
            ModuleUpdatePolicy.ModeInfo mode = ModuleUpdateStore.resolveCompanionMode(
                    target, FrameworkConfig.serviceFrameworkName(context));
            ModuleUpdatePolicy.ReleaseInfo release = snapshot.release;
            boolean updateAvailable = snapshot.isUpdateAvailable();

            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
            PreferenceCategory statusCategory = PreferenceUi.category(screen,
                    getString(R.string.zp_section_status));
            ZpSection statusSection = ZpSection.in(statusCategory);
            actionRow = null;

            ZpRowPreference statusRow = PreferenceUi.info(context,
                    getString(R.string.zp_about_version, BuildConfig.VERSION_NAME),
                    statusSummary(snapshot, updateAvailable));
            statusRow.setKey(KEY_STATUS);
            ZpRowStyle.Chip chip = statusChip(snapshot, updateAvailable);
            if (chip != null) {
                statusRow.chips(chip);
            }
            statusSection.add(statusRow);

            ZpRowPreference modeRow = PreferenceUi.info(context,
                    getString(R.string.zp_update_running_mode_title),
                    null);
            modeRow.setKey(KEY_MODE);
            modeRow.value(ModuleUpdateUiCopy.modeLabel(getResources(), mode));
            statusSection.add(modeRow);

            if (release != null && ModuleUpdatePolicy.isAllowedReleaseUrl(release.releaseUrl)) {
                ZpRowPreference openRelease = PreferenceUi.action(context,
                        getString(R.string.zp_update_open_release),
                        release.tagName.isEmpty() ? null : release.tagName);
                openRelease.setKey(KEY_OPEN_RELEASE);
                openRelease.setOnPreferenceClickListener(preference -> {
                    openExternalUrl(release.releaseUrl);
                    return true;
                });
                statusSection.add(openRelease);
            }

            // Actions carry icons, so they form their own card below the status rows.
            ZpSection actionSection = nextCard(statusCategory);
            ZpRowPreference checkRow = PreferenceUi.action(context,
                    getString(R.string.zp_update_check_now), null);
            checkRow.setKey(KEY_CHECK);
            checkRow.setIcon(R.drawable.ic_zp_refresh_cw);
            checkRow.setEnabled(!checking && !downloading);
            checkRow.setOnPreferenceClickListener(preference -> {
                startCheck(true);
                return true;
            });
            actionSection.add(checkRow);

            if (updateAvailable && release != null) {
                if (ModuleUpdatePolicy.canDirectInstall(mode, release)) {
                    File apk = ModuleUpdateStore.downloadTarget(context, release);
                    boolean downloaded = apk != null && apk.isFile()
                            && release.assetSizeBytes > 0L && apk.length() == release.assetSizeBytes;
                    ZpRowPreference installRow = PreferenceUi.action(context,
                            getString(downloaded ? R.string.zp_update_install
                                    : R.string.zp_update_download_install),
                            downloading
                                    ? (verifying ? getString(R.string.zp_update_verifying) : downloadProgress)
                                    : (downloadError.isEmpty()
                                            ? ModuleUpdateUiCopy.versionLabel(release)
                                            : downloadError));
                    installRow.setKey(KEY_ACTION);
                    installRow.setIcon(R.drawable.ic_zp_download);
                    installRow.setEnabled(!downloading);
                    if (downloading) installRow.progress(verifying ? -1 : downloadPercent);
                    installRow.setOnPreferenceClickListener(preference -> {
                        startDownloadAndInstall(release);
                        return true;
                    });
                    actionSection.add(installRow);
                    actionRow = installRow;
                } else if (ModuleUpdatePolicy.canDownloadForRepatch(mode, release)) {
                    ZpRowPreference downloadRow = PreferenceUi.action(context,
                            getString(R.string.zp_update_download_apk),
                            ModuleUpdateUiCopy.versionLabel(release));
                    downloadRow.setKey(KEY_ACTION);
                    downloadRow.setIcon(R.drawable.ic_zp_download);
                    downloadRow.setOnPreferenceClickListener(preference -> {
                        openExternalUrl(release.downloadUrl);
                        return true;
                    });
                    actionSection.add(downloadRow);
                }
            }

            if (release != null && !release.notes.isEmpty()) {
                String notesHeading = updateAvailable
                        ? getString(R.string.zp_update_release_notes_title)
                        : getString(R.string.zp_update_what_changed,
                                ModuleUpdateUiCopy.versionLabel(release));
                PreferenceCategory notesCategory = PreferenceUi.category(screen, notesHeading);
                ZpSection notesSection = ZpSection.in(notesCategory);
                ZpRowPreference notesRow = PreferenceUi.info(context,
                        ModuleUpdateUiCopy.versionLabel(release), release.notes);
                notesRow.setKey(KEY_NOTES);
                notesSection.add(notesRow);
            }

            PreferenceCategory prefsCategory = PreferenceUi.category(screen,
                    getString(R.string.zp_section_module));
            ZpSection prefsSection = ZpSection.in(prefsCategory);
            ZpSwitchPreference autoCheck = PreferenceUi.toggle(context,
                    UiSettings.KEY_AUTO_UPDATE_CHECK,
                    getString(R.string.zp_update_auto_check_title),
                    getString(R.string.zp_update_auto_check_summary));
            autoCheck.setChecked(UiSettings.autoUpdateCheckEnabled(context));
            autoCheck.setOnPreferenceChangeListener((preference, value) -> {
                UiSettings.setAutoUpdateCheckEnabled(context, (Boolean) value);
                return true;
            });
            prefsSection.add(autoCheck);

            setPreferenceScreen(screen);
        }

        private String statusSummary(
                ModuleUpdateStore.Snapshot snapshot, boolean updateAvailable) {
            if (updateAvailable && snapshot.release != null) {
                return getString(R.string.zp_update_latest_summary,
                        ModuleUpdateUiCopy.versionLabel(snapshot.release));
            }
            if ("error".equals(snapshot.status) || "rate_limited".equals(snapshot.status)) {
                return ModuleUpdateUiCopy.errorMessage(getResources(), snapshot.error);
            }
            if ("up_to_date".equals(snapshot.status) && snapshot.checkedAtMs > 0L) {
                CharSequence ago = DateUtils.getRelativeTimeSpanString(
                        snapshot.checkedAtMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
                return getString(R.string.zp_update_checked_at, ago);
            }
            return getString(R.string.zp_update_not_checked);
        }

        private ZpRowStyle.Chip statusChip(
                ModuleUpdateStore.Snapshot snapshot, boolean updateAvailable) {
            if (checking) {
                return new ZpRowStyle.Chip(getString(R.string.zp_update_checking),
                        R.color.zp_status_neutral);
            }
            if (updateAvailable && snapshot.release != null) {
                return new ZpRowStyle.Chip(
                        getString(R.string.zp_update_available_chip, snapshot.release.versionName),
                        R.color.zp_status_active);
            }
            if ("up_to_date".equals(snapshot.status)) {
                return new ZpRowStyle.Chip(getString(R.string.zp_update_up_to_date),
                        R.color.zp_status_neutral);
            }
            if ("error".equals(snapshot.status) || "rate_limited".equals(snapshot.status)) {
                return new ZpRowStyle.Chip(getString(R.string.zp_update_check_failed_chip),
                        R.color.zp_status_warn);
            }
            return null;
        }

        private void startCheck(boolean forced) {
            Context context = getContext();
            if (context == null) return;
            downloadError = "";
            boolean started = ModuleUpdateStore.checkAsync(
                    context, forced, UiSettings.autoUpdateCheckEnabled(context), updated -> {
                        checking = false;
                        if (isAdded()) {
                            buildScreen();
                        }
                    });
            if (started) {
                checking = true;
                buildScreen();
            }
        }

        private void startDownloadAndInstall(ModuleUpdatePolicy.ReleaseInfo release) {
            Context context = getContext();
            if (context == null || downloading) return;
            if (!context.getPackageManager().canRequestPackageInstalls()) {
                Toast.makeText(context, R.string.zp_update_install_permission_needed,
                        Toast.LENGTH_SHORT).show();
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + context.getPackageName())));
                } catch (RuntimeException ignored) {
                    openExternalUrl(release.downloadUrl);
                }
                return;
            }
            File target = ModuleUpdateStore.downloadTarget(context, release);
            if (target != null && target.isFile() && isVerifiedDownload(context, target, release)) {
                launchInstaller(context, target);
                return;
            }
            downloading = true;
            verifying = false;
            downloadPercent = -1;
            downloadError = "";
            downloadProgress = getString(R.string.zp_update_downloading);
            buildScreen();

            Context app = context.getApplicationContext();
            Handler main = new Handler(Looper.getMainLooper());
            new Thread(() -> {
                ModuleUpdateStore.cleanupStaleDownloads(app, target);
                ModuleUpdateClient.DownloadResult result = ModuleUpdateClient.downloadApk(
                        release.downloadUrl, target, release.assetSha256,
                        (done, total) -> main.post(() -> {
                            if (!isAdded() || !downloading || verifying) return;
                            int pct = total > 0L ? (int) Math.min(100L, (done * 100L) / total) : -1;
                            downloadPercent = pct;
                            String base = ModuleUpdateUiCopy.formatProgress(getResources(), done, total);
                            downloadProgress = pct >= 0 ? base + " (" + pct + "%)" : base;
                            if (actionRow != null) {
                                actionRow.setSummary(downloadProgress);
                                actionRow.progress(pct);
                                actionRow.refreshStyle();
                            }
                        }));
                if (result.ok) {
                    main.post(() -> {
                        if (!isAdded() || !downloading) return;
                        verifying = true;
                        downloadPercent = -1;
                        if (actionRow != null) {
                            actionRow.setSummary(R.string.zp_update_verifying);
                            actionRow.progress(-1);
                            actionRow.refreshStyle();
                        }
                    });
                }
                String verifyError = result.ok
                        ? ModuleUpdateStore.verifyDownloadedApk(app, result.file) : result.error;
                if (!verifyError.isEmpty() && result.file != null) {
                    result.file.delete();
                }
                main.post(() -> {
                    downloading = false;
                    verifying = false;
                    downloadPercent = -1;
                    downloadProgress = "";
                    if (!isAdded()) return;
                    if (!verifyError.isEmpty()) {
                        downloadError = ModuleUpdateUiCopy.errorMessage(getResources(), verifyError);
                        buildScreen();
                        return;
                    }
                    buildScreen();
                    launchInstaller(requireContext(), result.file);
                });
            }, "module-update-download").start();
        }

        private boolean isVerifiedDownload(
                Context context, File file, ModuleUpdatePolicy.ReleaseInfo release) {
            if (!release.assetSha256.isEmpty()) {
                try {
                    if (!release.assetSha256.equalsIgnoreCase(HashUtils.sha256(file))) {
                        file.delete();
                        return false;
                    }
                } catch (Exception ignored) {
                    file.delete();
                    return false;
                }
            }
            if (!ModuleUpdateStore.verifyDownloadedApk(context, file).isEmpty()) {
                file.delete();
                return false;
            }
            return true;
        }

        private void launchInstaller(Context context, File apkFile) {
            try {
                Uri uri = FileProvider.getUriForFile(
                        context, BuildConfig.APPLICATION_ID + ".updates", apkFile);
                Intent intent = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (RuntimeException ignored) {
                Toast.makeText(context, R.string.zp_update_install_failed, Toast.LENGTH_SHORT).show();
            }
        }

        private void openExternalUrl(String url) {
            Context context = getContext();
            if (context == null || url == null || url.isEmpty()) return;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException ignored) {
                Toast.makeText(context, R.string.zp_update_open_url_failed,
                        Toast.LENGTH_SHORT).show();
            }
        }
    }
}
