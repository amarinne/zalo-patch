package com.ez.zalopatch;

import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

public final class CallReliabilityActivity {
    private CallReliabilityActivity() {
    }

    public static final class ReliabilityFragment extends ZpPreferenceFragment {
        private PreferenceCategory deviceCategory;
        private PreferenceCategory appCategory;
        private PreferenceCategory rootCategory;
        private ZpRowPreference focusRow;
        private AlertDialog focusDialog;
        private CallFocusAccess.Mode focusMode = CallFocusAccess.Mode.UNKNOWN;
        private boolean focusCanUndo;
        private boolean focusBusy;
        private boolean rootProbeStarted;

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            Context context = requireContext();
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
            deviceCategory = PreferenceUi.category(screen,
                    getString(R.string.zp_reliability_group_device));
            appCategory = PreferenceUi.category(screen,
                    getString(R.string.zp_reliability_group_app));
            rootCategory = PreferenceUi.category(screen,
                    getString(R.string.zp_reliability_group_root));
            rootCategory.setVisible(false);
            setPreferenceScreen(screen);
        }

        @Override
        public void onResume() {
            super.onResume();
            refresh();
        }

        @Override
        public void onDestroyView() {
            dismissFocusDialog();
            super.onDestroyView();
        }

        private void dismissFocusDialog() {
            if (focusDialog != null) {
                focusDialog.dismiss();
                focusDialog = null;
            }
        }

        void refreshRootAccess() {
            if (!isAdded()) return;
            refreshRootCategory();
        }

        private void refresh() {
            if (!isAdded() || deviceCategory == null || appCategory == null) return;
            Context context = requireContext();
            Context target = targetContext();
            String hostPackage = HostPackages.target(target);

            deviceCategory.removeAll();
            ZpSection deviceSection = ZpSection.in(deviceCategory);
            CallReliability.DeviceInputs deviceInputs = CallReliability.readDevice(context, hostPackage);
            for (CallReliability.Check check : CallReliability.evaluateDevice(deviceInputs)) {
                deviceSection.add(buildCheckRow(context, hostPackage, check));
            }

            appCategory.removeAll();
            ZpSection appSection = ZpSection.in(appCategory);
            CallReliability.HostSnapshot hostSnapshot = CallReliabilityStore.current(target);
            appSection.add(buildCheckRow(context, hostPackage,
                    CallReliability.evaluateBattery(
                            deviceInputs.batteryIgnoringOptimizations(), hostSnapshot)));
            List<CallReliability.Check> hostChecks = CallReliability.evaluateHost(hostSnapshot);
            if (hostChecks.isEmpty()) {
                ZpRowPreference pending = PreferenceUi.nav(context,
                        getString(R.string.zp_reliability_app_status_title),
                        getString(R.string.zp_reliability_not_checked_summary));
                pending.chips(new ZpRowStyle.Chip(
                        getString(R.string.zp_reliability_state_not_checked),
                        R.color.zp_status_neutral));
                pending.setOnPreferenceClickListener(pref -> {
                    openHostApp(hostPackage);
                    return true;
                });
                appSection.add(pending);
            } else {
                for (CallReliability.Check check : hostChecks) {
                    appSection.add(buildCheckRow(context, hostPackage, check));
                }
                if (hostSnapshot.updatedAtMs() > 0L) {
                    ZpRowPreference updated = PreferenceUi.nav(context,
                            getString(R.string.zp_reliability_last_checked),
                            getString(R.string.zp_reliability_reopen_to_refresh));
                    updated.value(RelativeTime.ago(getResources(), hostSnapshot.updatedAtMs()));
                    updated.setOnPreferenceClickListener(pref -> {
                        openHostApp(hostPackage);
                        return true;
                    });
                    appSection.add(updated);
                }
            }
            if (CallReliability.isXiaomiDevice()) {
                ZpRowPreference autostart = PreferenceUi.nav(context,
                        getString(R.string.zp_reliability_autostart_title),
                        getString(R.string.zp_reliability_autostart_summary));
                autostart.setOnPreferenceClickListener(pref -> {
                    openReliabilityAction(hostPackage, CallReliability.Action.OPEN_XIAOMI_AUTOSTART);
                    return true;
                });
                appSection.add(autostart);
            }

            refreshRootCategory();
        }

        private void refreshRootCategory() {
            if (rootCategory == null || !isAdded()) return;
            Context context = requireContext();
            if (CallFocusAccess.supported(Build.VERSION.SDK_INT)
                    && !RootAccess.hasFreshCache(context) && !rootProbeStarted) {
                rootProbeStarted = true;
                RootAccess.recheck(context, state -> {
                    if (isAdded()) refreshRootCategory();
                });
            }
            boolean showRoot = CallFocusAccess.supported(Build.VERSION.SDK_INT)
                    && RootAccess.cached(context) == RootAccess.State.GRANTED;
            rootCategory.setVisible(showRoot);
            if (!showRoot) {
                dismissFocusDialog();
                rootCategory.removeAll();
                focusRow = null;
                return;
            }
            if (focusRow == null) {
                rootCategory.removeAll();
                ZpSection rootSection = ZpSection.in(rootCategory);
                focusRow = PreferenceUi.action(context,
                        getString(R.string.zp_reliability_focus_title),
                        getString(R.string.zp_reliability_focus_summary));
                focusRow.setKey("reliability.call_focus");
                focusRow.setOnPreferenceClickListener(pref -> {
                    if (!focusBusy) showFocusDialog();
                    return true;
                });
                rootSection.add(focusRow);
            }
            loadFocusState();
        }

        private void loadFocusState() {
            if (focusRow == null || focusBusy || !isAdded()) return;
            ZaloRestart.InstanceTarget captured = ZaloRestart.captureTarget(
                    requireContext(), settingsHost().selectedPackageName());
            if (captured == null) {
                focusMode = CallFocusAccess.Mode.UNKNOWN;
                focusCanUndo = false;
                renderFocusRow();
                return;
            }
            focusBusy = true;
            renderFocusRow();
            String expectedPkg = captured.selection.packageName();
            CallFocusAccess.readAsync(captured, status -> {
                focusBusy = false;
                if (!isAdded() || focusRow == null) return;
                if (!expectedPkg.equals(settingsHost().selectedPackageName())) return;
                focusMode = status.mode();
                focusCanUndo = status.canUndo();
                renderFocusRow();
            });
        }

        private void renderFocusRow() {
            if (focusRow == null || !isAdded()) return;
            boolean showUndo = focusMode == CallFocusAccess.Mode.ALLOW && focusCanUndo;
            boolean actionable = focusMode != CallFocusAccess.Mode.ALLOW || showUndo;
            focusRow.setEnabled(!focusBusy);
            focusRow.setSelectable(!focusBusy && actionable);
            focusRow.chevron(actionable);
            focusRow.value(null);
            if (focusBusy && focusMode == CallFocusAccess.Mode.UNKNOWN) {
                focusRow.chips(new ZpRowStyle.Chip(
                        getString(R.string.zp_reliability_focus_state_checking),
                        R.color.zp_status_neutral));
            } else if (showUndo) {
                focusRow.chips(
                        new ZpRowStyle.Chip(getString(R.string.zp_reliability_state_allowed),
                                R.color.zp_status_active),
                        new ZpRowStyle.Chip(getString(R.string.zp_reliability_focus_undo_action),
                                R.color.zp_primary));
            } else {
                int labelRes;
                int colorRes;
                if (focusMode == CallFocusAccess.Mode.ALLOW) {
                    labelRes = R.string.zp_reliability_state_allowed;
                    colorRes = R.color.zp_status_active;
                } else if (focusMode == CallFocusAccess.Mode.FOREGROUND) {
                    labelRes = R.string.zp_reliability_focus_state_not_allowed;
                    colorRes = R.color.zp_status_warn;
                } else if (focusMode.isBlockedInForeground()) {
                    labelRes = R.string.zp_reliability_state_blocked;
                    colorRes = R.color.zp_status_warn;
                } else {
                    labelRes = R.string.zp_reliability_state_unknown;
                    colorRes = R.color.zp_status_neutral;
                }
                focusRow.chips(new ZpRowStyle.Chip(getString(labelRes), colorRes));
            }
            focusRow.refreshStyle();
        }

        private void showFocusDialog() {
            boolean undo = focusMode == CallFocusAccess.Mode.ALLOW;
            if (undo && !focusCanUndo) return;
            dismissFocusDialog();
            focusDialog = new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.zp_reliability_focus_title)
                    .setMessage(undo
                            ? R.string.zp_reliability_focus_dialog_undo
                            : R.string.zp_reliability_focus_dialog_allow)
                    .setNegativeButton(R.string.zp_cancel, null)
                    .setPositiveButton(undo
                                    ? R.string.zp_reliability_focus_undo_action
                                    : R.string.zp_reliability_focus_allow_action,
                            (dialog, which) -> applyFocusAction(undo))
                    .setOnDismissListener(dialog -> {
                        if (focusDialog == dialog) focusDialog = null;
                    })
                    .show();
        }

        private void applyFocusAction(boolean undo) {
            if (!isAdded() || focusBusy || focusRow == null) return;
            if (undo && (focusMode != CallFocusAccess.Mode.ALLOW || !focusCanUndo)) return;
            if (!undo && focusMode == CallFocusAccess.Mode.ALLOW) return;
            ZaloRestart.InstanceTarget captured = ZaloRestart.captureTarget(
                    requireContext(), settingsHost().selectedPackageName());
            if (captured == null) {
                Toast.makeText(requireContext(), R.string.zp_reliability_focus_failed,
                        Toast.LENGTH_SHORT).show();
                return;
            }
            focusBusy = true;
            renderFocusRow();
            String expectedPkg = captured.selection.packageName();
            CallFocusAccess.Callback callback = status -> {
                focusBusy = false;
                if (!isAdded() || focusRow == null) return;
                if (!expectedPkg.equals(settingsHost().selectedPackageName())) return;
                if (status.mode() != CallFocusAccess.Mode.UNKNOWN) {
                    focusMode = status.mode();
                }
                focusCanUndo = status.canUndo();
                renderFocusRow();
                int message = status.ok()
                        ? R.string.zp_reliability_focus_updated
                        : status.rootDenied()
                        ? R.string.zp_restart_root_denied
                        : R.string.zp_reliability_focus_failed;
                Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
            };
            if (undo) CallFocusAccess.undoAsync(captured, callback);
            else CallFocusAccess.allowAsync(captured, callback);
        }

        private ZpRowPreference buildCheckRow(
                Context context, String hostPackage, CallReliability.Check check) {
            ZpRowPreference row = PreferenceUi.nav(context,
                    getString(check.titleRes()),
                    CallReliability.formatSummary(context, check));
            row.setKey("reliability." + check.id().name().toLowerCase(java.util.Locale.US));
            row.chips(new ZpRowStyle.Chip(
                    getString(check.badgeRes()),
                    CallReliability.statusColorRes(check.state())));
            row.setOnPreferenceClickListener(pref -> {
                openReliabilityAction(hostPackage, check.action());
                return true;
            });
            return row;
        }

        private void openReliabilityAction(String hostPackage, CallReliability.Action action) {
            if (!CallReliability.launchAction(requireContext(), hostPackage, action)) {
                Toast.makeText(requireContext(), R.string.zp_reliability_open_settings_failed,
                        Toast.LENGTH_SHORT).show();
            }
        }

        private void openHostApp(String hostPackage) {
            if (!CallReliability.launchHostApp(requireContext(), hostPackage)) {
                Toast.makeText(requireContext(), R.string.zp_reliability_open_settings_failed,
                        Toast.LENGTH_SHORT).show();
            }
        }
    }
}
