package com.ez.zalopatch;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Set;

final class HostPackagesDialog {
    private HostPackagesDialog() {}

    static String summary(Context context) {
        String packages = String.join(", ", HostPackages.additional(context));
        return packages.isEmpty() ? context.getString(R.string.zp_host_packages_none) : packages;
    }

    static void show(Context context, ZpRowPreference row, Runnable registrationChanged) {
        EditText input = new EditText(context);
        input.setHint("com.zing.zalo.clone");
        input.setText(String.join("\n", HostPackages.additional(context)));
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int padding = Math.round(24 * context.getResources().getDisplayMetrics().density);
        android.widget.FrameLayout container = new android.widget.FrameLayout(context);
        container.setPadding(padding, 0, padding, 0);
        container.addView(input);
        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.zp_host_packages_title)
                .setMessage(R.string.zp_host_packages_explanation)
                .setView(container)
                .setNegativeButton(R.string.zp_cancel, null)
                .setPositiveButton(R.string.zp_save, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(button -> {
                    Bundle result = context.getContentResolver().call(ModuleIpcContract.prefsUri(),
                            ModuleIpcContract.METHOD_SET_HOST_PACKAGES,
                            input.getText().toString(), null);
                    if (result == null || !result.getBoolean("saved", false)) {
                        input.setError(context.getString(R.string.zp_host_packages_invalid));
                        return;
                    }
                    row.setSummary(summary(context));
                    if (registrationChanged != null) registrationChanged.run();
                    Set<String> savedClones = HostPackages.additional(context);
                    dialog.dismiss();
                    promptScopeForClonesIfNeeded(context, savedClones);
                }));
        dialog.show();
    }

    private static void promptScopeForClonesIfNeeded(Context context, Set<String> clones) {
        if (clones.isEmpty() || !FrameworkConfig.supportsScopeRequests(context)) {
            return;
        }
        Context appContext = context.getApplicationContext();
        WeakReference<Context> weakUi = new WeakReference<>(context);
        new Thread(() -> {
            List<String> missing = LsposedScopeHelper.missingFromCandidates(appContext, clones);
            if (missing.isEmpty()) return;
            new Handler(Looper.getMainLooper()).post(() -> {
                Context ui = weakUi.get();
                if (ui == null) return;
                if (ui instanceof Activity) {
                    Activity activity = (Activity) ui;
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                }
                new MaterialAlertDialogBuilder(ui)
                        .setTitle(R.string.zp_lsposed_scope_title)
                        .setMessage(ui.getString(R.string.zp_lsposed_scope_clone_prompt,
                                String.join(", ", missing)))
                        .setNegativeButton(R.string.zp_cancel, null)
                        .setPositiveButton(R.string.zp_lsposed_scope_request_action,
                                (d, which) -> LsposedScopeHelper.requestAsync(
                                        appContext, missing, false, outcome -> {
                                            String message = LsposedScopeHelper.outcomeMessage(
                                                    appContext, outcome);
                                            if (message != null) {
                                                Toast.makeText(appContext, message,
                                                        Toast.LENGTH_SHORT).show();
                                            }
                                        }))
                        .show();
            });
        }, "clone-scope-check").start();
    }
}
