package com.ez.zalopatch;

import android.os.Bundle;
import android.content.res.Configuration;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.FrameLayout;
import android.widget.Toast;
import android.content.SharedPreferences;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

/** Shared navigation behavior for settings destinations. */
abstract class ZpSettingsActivity extends AppCompatActivity {
    private View applyBar;
    private TextView applyMessage;
    private View applyButton;
    private View settingsContent;
    private View restartBlocker;
    private TextView restartStageTitle;
    private TextView restartStageSub;
    private final View[] restartStageSteps = new View[3];
    private boolean restartInFlight;
    private boolean applyBarShown;
    private boolean restartBlocking;
    private SettingsRestart restart;
    private androidx.appcompat.app.AlertDialog targetDialog;
    private SharedPreferences observedChanges;
    private SharedPreferences observedSettings;
    private boolean listenersBound;
    private final SharedPreferences.OnSharedPreferenceChangeListener changeListener =
            (preferences, key) -> {
                if (preferences == observedChanges || ModulePreferences.KEY_SETTINGS_GENERATION.equals(key)
                        || ConfigSnapshot.KEY.equals(key)) refreshApplyBar(true);
            };

    /** Selected scoped settings context. The activity itself stays module-wide for locale/theme. */
    Context settingsContext() {
        return getApplicationContext();
    }

    /** Package whose settings and restart the actions address. */
    String selectedPackageName() {
        return HostPackages.ZALO;
    }

    final Context moduleContext() {
        return getApplicationContext();
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ZaloArtifactState.schedule(settingsContext());
        TweakStore.initialize(settingsContext());
        setContentView(R.layout.zp_settings_activity);
        setSupportActionBar((MaterialToolbar) findViewById(R.id.zp_toolbar));
        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
                .setAppearanceLightNavigationBars(!night);
        applyBar = findViewById(R.id.zp_apply_bar);
        applyMessage = findViewById(R.id.zp_apply_message);
        applyButton = findViewById(R.id.zp_apply_button);
        applyButton.setOnClickListener(view -> restartOrOpenZaloAppInfo());
        settingsContent = findViewById(R.id.zp_settings_content);
        FrameLayout settingsStack = findViewById(R.id.zp_settings_stack);
        restartBlocker = buildRestartBlocker();
        updateRestartStage(SettingsRestart.Phase.ROOT);
        settingsStack.addView(restartBlocker, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        refreshApplyBar(false);
        onRootAccessChanged(RootAccess.cached(this));
        restart = new androidx.lifecycle.ViewModelProvider(this).get(SettingsRestart.class);
        restart.state.observe(this, this::renderRestart);
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindSettingsPreferences();
        refreshApplyBar(false);
    }

    @Override
    protected void onStop() {
        unbindSettingsPreferences();
        super.onStop();
    }

    final void bindSettingsPreferences() {
        if (listenersBound) return;
        observedChanges = SettingsChanges.preferences(settingsContext());
        observedSettings = TweakStore.preferences(settingsContext());
        observedChanges.registerOnSharedPreferenceChangeListener(changeListener);
        observedSettings.registerOnSharedPreferenceChangeListener(changeListener);
        listenersBound = true;
    }

    final void unbindSettingsPreferences() {
        if (!listenersBound) return;
        if (observedChanges != null) {
            observedChanges.unregisterOnSharedPreferenceChangeListener(changeListener);
        }
        if (observedSettings != null) {
            observedSettings.unregisterOnSharedPreferenceChangeListener(changeListener);
        }
        observedChanges = null;
        observedSettings = null;
        listenersBound = false;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    final void refreshApplyBar(boolean animate) {
        if (applyBar == null) {
            return;
        }
        Context target = settingsContext();
        int count = SettingsChanges.pendingCount(target);
        boolean prepare = SettingsChanges.active(target) == null
                || SettingsChanges.active(target).moduleVersion() != BuildConfig.VERSION_CODE;
        applyMessage.setText(prepare ? getString(R.string.zp_config_prepare_required)
                : getResources().getQuantityString(R.plurals.zp_pending_changes, count, count));
        applyButton.setEnabled(!restartInFlight);
        boolean show = count > 0 || prepare;
        // The bar stays opaque so rows never bleed through it; only its position animates.
        applyBar.animate().cancel();
        applyBar.setAlpha(1f);
        applyBarShown = show;
        if (show == (applyBar.getVisibility() == View.VISIBLE)) {
            applyBar.setTranslationY(0f);
            return;
        }
        if (show) {
            applyBar.setVisibility(View.VISIBLE);
            if (!animate) {
                applyBar.setTranslationY(0f);
            } else if (applyBar.getHeight() == 0) {
                OneShotPreDrawListener.add(applyBar, this::slideApplyBarIn);
            } else {
                slideApplyBarIn();
            }
        } else if (animate) {
            applyBar.animate().translationY(applyBar.getHeight())
                    .setDuration(UiMotion.SHORT_MS)
                    .setInterpolator(UiMotion.FAST_OUT_SLOW_IN)
                    .withEndAction(() -> {
                        applyBar.setVisibility(View.GONE);
                        applyBar.setTranslationY(0f);
                    })
                    .start();
        } else {
            applyBar.setVisibility(View.GONE);
        }
    }

    private void slideApplyBarIn() {
        if (!applyBarShown) return;
        applyBar.setTranslationY(applyBar.getHeight());
        applyBar.animate().translationY(0f).setDuration(UiMotion.SHORT_MS)
                .setInterpolator(UiMotion.FAST_OUT_SLOW_IN).start();
    }

    /**
     * Keeps the last row of {@code list} above the overlaid apply bar. Clearance is retained when
     * the bar hides, so a reversal cannot move the row underneath the user's next tap.
     */
    final void reserveApplyBarSpace(RecyclerView list) {
        if (applyBar == null) return;
        int clearance = Math.round(16 * getResources().getDisplayMetrics().density);
        Runnable reserve = () -> list.setPadding(list.getPaddingLeft(), list.getPaddingTop(),
                list.getPaddingRight(), Math.max(list.getPaddingBottom(),
                        applyBar.getHeight() + clearance));
        View.OnLayoutChangeListener listener = (v, l, t, r, b, ol, ot, or, ob) -> reserve.run();
        applyBar.addOnLayoutChangeListener(listener);
        list.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
            }

            @Override public void onViewDetachedFromWindow(View view) {
                applyBar.removeOnLayoutChangeListener(listener);
                list.removeOnAttachStateChangeListener(this);
            }
        });
        reserve.run();
    }

    public final void restartZalo() {
        restartOrOpenZaloAppInfo();
    }

    final boolean restartInFlight() {
        return restartInFlight;
    }

    protected final void restartOrOpenZaloAppInfo() {
        if (!isFinishing() && !isDestroyed()) {
            restart.start(moduleContext(), selectedPackageName());
        }
    }

    private void renderRestart(SettingsRestart.State state) {
        boolean busy = state.phase() != SettingsRestart.Phase.IDLE
                && state.phase() != SettingsRestart.Phase.DONE;
        restartInFlight = busy;
        applyButton.setEnabled(!busy);
        updateRestartStage(state.phase());
        setRestartBlockerVisible(busy && state.phase() != SettingsRestart.Phase.SELECT);
        onRestartStateChanged(busy);
        if (state.phase() == SettingsRestart.Phase.SELECT && targetDialog == null) {
            showRestartTargetDialog(state.instances());
        }
        if (state.phase() == SettingsRestart.Phase.DONE) {
            restart.consumeResult();
            finishRestart(state.result());
        }
    }

    // The root status continuation does not itself authorize an App info launch.
    final void finishRestartRootCheck(RootAccess.State state) {
        if (isFinishing() || isDestroyed()) return;
        refreshApplyBar(false);
        onRootAccessChanged(state);
    }

    private void showRestartTargetDialog(List<ZaloInstance> instances) {
        CharSequence[] labels = new CharSequence[instances.size() + 1];
        for (int index = 0; index < instances.size(); index++) labels[index] = instanceLabel(instances.get(index));
        labels[instances.size()] = getString(R.string.zp_restart_all_instances);
        targetDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.zp_restart_target_title)
                .setItems(labels, (dialog, which) -> restart.select(which == instances.size()
                        ? ZaloRestart.Target.all(ZaloInstance.userIds(instances))
                        : ZaloRestart.Target.single(instances.get(which).userId())))
                .setNegativeButton(R.string.zp_cancel, (dialog, which) -> restart.cancelSelection())
                .setOnCancelListener(dialog -> restart.cancelSelection())
                .create();
        targetDialog.setOnDismissListener(dialog -> targetDialog = null);
        targetDialog.show();
    }

    @Override protected void onDestroy() {
        if (targetDialog != null) targetDialog.dismiss();
        super.onDestroy();
    }

    private String instanceLabel(ZaloInstance instance) {
        String name = instance.label() != null ? instance.label()
                : instance.userId() == 0 ? getString(R.string.zp_restart_owner_label)
                : getString(R.string.zp_restart_user_label, instance.userId());
        if (instance.foreground()) {
            return getString(R.string.zp_restart_instance_row_active,
                    name, instance.userId(), instance.mainPid(),
                    getString(R.string.zp_restart_instance_active));
        }
        return getString(R.string.zp_restart_instance_row,
                name, instance.userId(), instance.mainPid());
    }

    private void finishRestart(ZaloRestart.Result result) {
        restartInFlight = false;
        setRestartBlockerVisible(false);
        onRestartStateChanged(false);
        int message = result == ZaloRestart.Result.SENT
                ? R.string.zp_restart_sent
                : result == ZaloRestart.Result.APPLIED_NEXT_LAUNCH
                ? R.string.zp_config_applied_next_launch
                : result == ZaloRestart.Result.MANUAL ? R.string.zp_config_manual_restart
                : result == ZaloRestart.Result.ROOT_DENIED
                ? R.string.zp_restart_root_denied
                : R.string.zp_restart_failed;
        if (isFinishing() || isDestroyed()) return;
        Toast.makeText(this, message, result == ZaloRestart.Result.MANUAL
                ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
        refreshApplyBar(true);
        onRestartResult(result);
    }

    private View buildRestartBlocker() {
        float d = getResources().getDisplayMetrics().density;
        int dp16 = Math.round(16 * d), dp12 = Math.round(12 * d), dp4 = Math.round(4 * d);
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(ContextCompat.getColor(this, R.color.zp_restart_scrim));
        scrim.setAlpha(0f);
        scrim.setClickable(true);
        scrim.setFocusable(true);
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        scrim.setContentDescription(getString(R.string.zp_restart_in_progress));
        scrim.setOnClickListener(view -> { });
        scrim.setVisibility(View.GONE);

        android.widget.LinearLayout card = new android.widget.LinearLayout(this);
        card.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.setPadding(dp16, dp16, dp16, dp16);
        card.setElevation(Math.round(8 * d));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ContextCompat.getColor(this, R.color.zp_row_surface));
        bg.setCornerRadius(dp16);
        card.setBackground(bg);

        android.widget.ProgressBar spin = new android.widget.ProgressBar(
                this, null, android.R.attr.progressBarStyleSmall);
        spin.setIndeterminate(true);
        spin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.zp_primary)));
        android.widget.LinearLayout.LayoutParams spinLp =
                new android.widget.LinearLayout.LayoutParams(Math.round(22 * d), Math.round(22 * d));
        spinLp.setMarginEnd(dp12);
        card.addView(spin, spinLp);

        android.widget.LinearLayout col = new android.widget.LinearLayout(this);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        restartStageTitle = new TextView(this);
        restartStageTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        restartStageTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        restartStageTitle.setTextColor(ContextCompat.getColor(this, R.color.zp_on_surface));
        restartStageSub = new TextView(this);
        restartStageSub.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f);
        restartStageSub.setTextColor(ContextCompat.getColor(this, R.color.zp_text_secondary));
        col.addView(restartStageTitle);
        col.addView(restartStageSub);

        android.widget.LinearLayout steps = new android.widget.LinearLayout(this);
        steps.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        android.widget.LinearLayout.LayoutParams stepsLp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stepsLp.topMargin = Math.round(8 * d);
        for (int i = 0; i < restartStageSteps.length; i++) {
            View seg = new View(this);
            android.widget.LinearLayout.LayoutParams lp =
                    new android.widget.LinearLayout.LayoutParams(0, dp4, 1f);
            if (i > 0) lp.setMarginStart(dp4);
            steps.addView(seg, lp);
            restartStageSteps[i] = seg;
        }
        col.addView(steps, stepsLp);
        card.addView(col, new android.widget.LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        int width = Math.min(Math.round(300 * d),
                getResources().getDisplayMetrics().widthPixels - Math.round(48 * d));
        scrim.addView(card, new FrameLayout.LayoutParams(
                width, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER));
        return scrim;
    }

    private void updateRestartStage(SettingsRestart.Phase phase) {
        if (restartStageTitle == null) return;
        int step = phase == SettingsRestart.Phase.ROOT ? 1
                : phase == SettingsRestart.Phase.PROBE ? 2 : 3;
        int titleRes = step == 1 ? R.string.zp_restart_stage_root
                : step == 2 ? R.string.zp_restart_stage_probe : R.string.zp_restart_stage_restart;
        int subRes = step == 1 ? R.string.zp_restart_stage_root_sub
                : step == 2 ? R.string.zp_restart_stage_probe_sub : R.string.zp_restart_stage_restart_sub;
        restartStageTitle.setText(titleRes);
        restartStageSub.setText(subRes);
        if (restartBlocker != null) restartBlocker.setContentDescription(getString(titleRes));
        int on = ContextCompat.getColor(this, R.color.zp_primary);
        int off = ContextCompat.getColor(this, R.color.zp_row_divider);
        float radius = 2 * getResources().getDisplayMetrics().density;
        for (int i = 0; i < restartStageSteps.length; i++) {
            android.graphics.drawable.GradientDrawable bar = new android.graphics.drawable.GradientDrawable();
            bar.setCornerRadius(radius);
            bar.setColor(i < step ? on : off);
            restartStageSteps[i].setBackground(bar);
        }
    }

    private void setRestartBlockerVisible(boolean visible) {
        restartBlocking = visible;
        restartBlocker.animate().cancel();
        ((ViewGroup) settingsContent).setDescendantFocusability(visible
                ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (visible) {
            settingsContent.clearFocus();
            restartBlocker.requestFocus();
        }
        settingsContent.setImportantForAccessibility(visible
                ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        // Fade the scrim instead of popping it. The end action refuses to hide the view when a
        // restart started again mid-fade, so a quick cancel/restart cycle cannot blank it.
        if (visible) {
            restartBlocker.setVisibility(View.VISIBLE);
            restartBlocker.animate().alpha(1f).setDuration(UiMotion.SHORT_MS)
                    .setInterpolator(UiMotion.FAST_OUT_SLOW_IN).start();
            restartBlocker.announceForAccessibility(restartBlocker.getContentDescription());
        } else {
            restartBlocker.animate().alpha(0f).setDuration(UiMotion.SHORT_MS)
                    .setInterpolator(UiMotion.FAST_OUT_SLOW_IN)
                    .withEndAction(() -> {
                        if (!restartBlocking) {
                            restartBlocker.setVisibility(View.GONE);
                        }
                    })
                    .start();
        }
    }

    protected void onRestartResult(ZaloRestart.Result result) {
    }

    protected void onRestartStateChanged(boolean inFlight) {
    }

    protected void onRootAccessChanged(RootAccess.State state) {
    }

    public final void recheckRootAccess() {
        RootAccess.recheck(this, state -> {
            refreshApplyBar(false);
            onRootAccessChanged(state);
        });
    }

    public final void openZaloAppInfo() {
        openAppInfo(selectedPackageName());
    }

    protected final void openAppInfo(String packageName) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + packageName)));
        } catch (RuntimeException exception) {
            Toast.makeText(this, R.string.zp_open_zalo_app_info_failed,
                    Toast.LENGTH_SHORT).show();
        }
    }
}
