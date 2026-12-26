package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.ez.zalopatch.BuildConfig;
import com.ez.zalopatch.CallReliability;
import com.ez.zalopatch.SelfCheckStatus;
import com.ez.zalopatch.EmbeddedConfig;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.ModuleUpdateStore;
import com.ez.zalopatch.ModuleUpdateUiCopy;
import com.ez.zalopatch.NotificationRuleStore;
import com.ez.zalopatch.R;
import com.ez.zalopatch.RuntimeMode;
import com.ez.zalopatch.SearchMatcher;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.ZpFlowLayout;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpLog;
import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fullscreen Material 3 settings wrapper hosted directly inside Zalo's Activity when the separate
 * {@code com.ez.zalopatch} app cannot be opened (e.g. standalone Integrated LSPatch).
 *
 * <p>Wraps dashboard, search, all tweak sections, notification filter and custom rules,
 * self-check status, compatibility catalog, backup/import, language, developer tools, and
 * in-process rootless Zalo restart using module resources over the host Activity window.
 */
final class InAppSettingsHost {
    private static final String TAG = "ZaloPatch";
    private static final String TAG_ROW_SUMMARY = "zp_row_summary";
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int[] ROW_BG = {
            R.drawable.zp_row_middle, R.drawable.zp_row_top,
            R.drawable.zp_row_bottom, R.drawable.zp_row_single};
    private static final int[] ROW_TOP_DP = {1, 2, 1, 2};
    private static final int[] ROW_BOTTOM_DP = {0, 0, 6, 6};
    private static final Map<RuntimeMode.Loader, Integer> FRAMEWORK_LABELS = Map.of(
            RuntimeMode.Loader.LSPOSED, R.string.zp_runtime_framework_lsposed,
            RuntimeMode.Loader.LSPATCH_MANAGER, R.string.zp_runtime_framework_lspatch,
            RuntimeMode.Loader.LSPATCH_INTEGRATED, R.string.zp_runtime_framework_lspatch);
    private static final Map<NotificationRuleStore.Type, Integer> RULE_ICONS = Map.of(
            NotificationRuleStore.Type.KEYWORD_BLOCKLIST, R.drawable.ic_zp_ban,
            NotificationRuleStore.Type.ACCOUNT_BLOCKLIST, R.drawable.ic_zp_ban,
            NotificationRuleStore.Type.KEYWORD_EXCEPTIONS, R.drawable.ic_zp_type,
            NotificationRuleStore.Type.ACCOUNT_EXCEPTIONS, R.drawable.ic_zp_at_sign);

    private enum PageKind {
        DASHBOARD, SEARCH, SECTION, NOTIFICATION_FILTER, RULE_LIST, SELF_CHECK, COMPATIBILITY,
        BACKUP, CALL_RELIABILITY
    }

    private record Page(PageKind kind, String arg, String title, String focusKey) {
        Page(PageKind kind, String arg, String title) { this(kind, arg, title, null); }
    }

    private static java.lang.ref.WeakReference<Dialog> activeDialog;
    private final Activity hostActivity;
    private Context themedContext;
    private Dialog dialog;
    private MaterialToolbar toolbar;
    private FrameLayout contentContainer;
    private LinearLayout applyBar;
    private TextView applyMessage;
    private MaterialButton applyButton;
    private int measuredApplyBarHeight;
    private final Deque<Page> backStack = new ArrayDeque<>();
    private String lastSearchQuery = "";

    /** Set by features that cache live settings; a listener keeps this host free of feature dependencies. */
    static volatile Runnable onEmbeddedClosed = () -> { };

    private InAppSettingsHost(Activity hostActivity) { this.hostActivity = hostActivity; }

    static boolean show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        if (activeDialog != null && activeDialog.get() != null && activeDialog.get().isShowing()) return true;
        try {
            return new InAppSettingsHost(activity).open();
        } catch (Throwable throwable) {
            XpLog.e(TAG + ": InAppSettingsHost failed to open", throwable);
            return false;
        }
    }

    /**
     * Read-only status sheet shown in COMPANION mode when launching the external Zalo Patch app
     * fails. Never exposes a writable embedded editor whose edits companion-mode hooks ignore.
     */
    static boolean showCompanionStatusFallback(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        try {
            InAppSettingsHost host = new InAppSettingsHost(activity);
            Context themed = host.buildThemedContext(false);
            if (themed == null) return false;
            host.themedContext = themed;
            RuntimeMode.Decision mode = RuntimeMode.current();
            String body = themed.getString(R.string.zp_embedded_companion_open_failed) + "\n\n"
                    + "Mode: " + host.runtimeModeLabel() + "\n"
                    + "Evidence: " + mode.evidence() + "\n"
                    + "Config source: " + HookConfig.snapshotSource()
                    + (TextUtils.isEmpty(HookConfig.snapshotId()) ? ""
                            : "\nSnapshot: " + HookConfig.snapshotId());
            new MaterialAlertDialogBuilder(themed)
                    .setTitle(R.string.zp_app_name)
                    .setMessage(body)
                    .setNegativeButton(R.string.zp_close, null)
                    .setPositiveButton(R.string.zp_open_zalo_app_info, (d, w) -> host.openHostAppInfo())
                    .show();
            return true;
        } catch (Throwable throwable) {
            XpLog.e(TAG + ": companion status fallback failed", throwable);
            return false;
        }
    }

    private boolean open() {
        themedContext = buildThemedContext(true);
        if (themedContext == null) {
            Toast.makeText(hostActivity, "Zalo Patch resources unavailable", Toast.LENGTH_SHORT).show();
            return false;
        }
        dialog = new Dialog(themedContext, R.style.Theme_ZaloPatch);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);
        dialog.setContentView(buildRootLayout());

        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(MATCH, MATCH);
            window.setBackgroundDrawable(new ColorDrawable(color(R.color.zp_page_background)));
        }

        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                navigateBackOrDismiss();
                return true;
            }
            return false;
        });

        if (Build.VERSION.SDK_INT >= 33) {
            try {
                dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::navigateBackOrDismiss);
            } catch (Throwable ignored) {
            }
        }

        backStack.clear();
        backStack.push(new Page(PageKind.DASHBOARD, null, str(R.string.zp_app_name)));
        renderCurrentPage(false);
        dialog.setOnDismissListener(d -> {
            if (activeDialog != null && activeDialog.get() == d) activeDialog = null;
            onEmbeddedClosed.run();
        });
        activeDialog = new java.lang.ref.WeakReference<>(dialog);
        dialog.show();
        InAppUpdateSheet.maybeAutoCheck(hostActivity, () -> {
            if (dialog != null && dialog.isShowing() && backStack.size() == 1) renderCurrentPage(true);
        });
        return true;
    }

    private Context buildThemedContext(boolean useEmbeddedLanguage) {
        try {
            Locale override = useEmbeddedLanguage
                    ? EmbeddedConfig.localeForLanguage(EmbeddedConfig.language(hostActivity)) : null;
            Resources moduleResources = ReactionEmojiResources.load(hostActivity, override);
            return moduleResources == null ? null
                    : new EmbeddedThemedContext(hostActivity, moduleResources, R.style.Theme_ZaloPatch);
        } catch (Throwable throwable) {
            XpLog.e(TAG + ": failed to create module themed context", throwable);
            return null;
        }
    }

    private View buildRootLayout() {
        LinearLayout root = new LinearLayout(themedContext);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(color(R.color.zp_page_background));
        root.setLayoutParams(new ViewGroup.LayoutParams(MATCH, MATCH));

        AppBarLayout appBar = new AppBarLayout(themedContext);
        appBar.setBackgroundColor(color(R.color.zp_row_surface));
        appBar.setLayoutParams(lp(MATCH, WRAP));

        toolbar = new MaterialToolbar(themedContext);
        toolbar.setBackgroundColor(color(R.color.zp_row_surface));
        toolbar.setTitleTextColor(color(R.color.zp_on_surface));
        toolbar.setNavigationIconTint(color(R.color.zp_on_surface));
        toolbar.setLayoutParams(new AppBarLayout.LayoutParams(MATCH, actionBarHeight()));
        toolbar.setNavigationOnClickListener(v -> navigateBackOrDismiss());
        appBar.addView(toolbar);
        appBar.addView(hairlineView());
        root.addView(appBar);

        FrameLayout stack = new FrameLayout(themedContext);
        stack.setLayoutParams(lp(MATCH, 0, 1f));

        contentContainer = new FrameLayout(themedContext);
        contentContainer.setLayoutParams(new FrameLayout.LayoutParams(MATCH, MATCH));
        contentContainer.getViewTreeObserver().addOnWindowFocusChangeListener(hasFocus -> {
            if (!hasFocus || dialog == null || !dialog.isShowing()) return;
            Page current = backStack.peek();
            if (current != null && current.kind == PageKind.CALL_RELIABILITY) {
                renderCurrentPage(true);
            }
        });
        stack.addView(contentContainer);

        applyBar = new LinearLayout(themedContext);
        applyBar.setOrientation(LinearLayout.VERTICAL);
        applyBar.setBackgroundColor(color(R.color.zp_row_surface));
        applyBar.setElevation(dp(8));
        applyBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
        applyBar.setLayoutParams(barParams);
        applyBar.addView(hairlineView());

        LinearLayout applyContent = new LinearLayout(themedContext);
        applyContent.setOrientation(LinearLayout.HORIZONTAL);
        applyContent.setGravity(Gravity.CENTER_VERTICAL);
        applyContent.setPadding(dp(16), dp(8), dp(8), dp(8));

        applyMessage = makeText("", 14, R.color.zp_on_surface);
        applyMessage.setLayoutParams(lp(0, WRAP, 1f));
        applyContent.addView(applyMessage);

        applyButton = new MaterialButton(
                themedContext, null, com.google.android.material.R.attr.borderlessButtonStyle);
        applyButton.setText(R.string.zp_embedded_close_zalo);
        applyButton.setTextColor(color(R.color.zp_primary));
        applyButton.setOnClickListener(v -> closeZaloToApply());
        applyContent.addView(applyButton);
        applyBar.addView(applyContent);
        applyBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
            int h = b - t;
            if (h > 0 && h != measuredApplyBarHeight) {
                measuredApplyBarHeight = h;
                updateScrollBottomPadding(applyBar.getVisibility() == View.VISIBLE);
            }
        });

        stack.addView(applyBar);
        root.addView(stack);

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            appBar.setPadding(bars.left, bars.top, bars.right, 0);
            applyContent.setPadding(dp(16) + bars.left, dp(8), dp(8) + bars.right, dp(8) + bars.bottom);
            contentContainer.setPadding(bars.left, 0, bars.right, bars.bottom);
            return windowInsets;
        });

        return root;
    }

    private View hairlineView() {
        View line = new View(themedContext);
        line.setBackgroundColor(color(R.color.zp_row_divider));
        line.setLayoutParams(lp(MATCH, Math.max(1, dp(1))));
        return line;
    }

    private void navigateTo(Page page) {
        backStack.push(page);
        renderCurrentPage(false);
    }

    private void navigateBackOrDismiss() {
        if (backStack.size() > 1) {
            backStack.pop();
            renderCurrentPage(false);
        } else if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    private void reopenForLocaleChange() {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        activeDialog = null;
        open();
    }

    private void renderCurrentPage() {
        renderCurrentPage(true);
    }

    private void renderCurrentPage(boolean preserveScroll) {
        Page current = backStack.peek();
        if (current == null) return;
        int priorScrollY = 0;
        if (preserveScroll && contentContainer.getChildCount() > 0
                && contentContainer.getChildAt(0) instanceof ScrollView existingScroll) {
            priorScrollY = existingScroll.getScrollY();
        }
        toolbar.setTitle(current.title);
        if (backStack.size() > 1) {
            toolbar.setNavigationIcon(backArrowDrawable());
            toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description);
        } else {
            toolbar.setNavigationIcon(closeDrawable());
            toolbar.setNavigationContentDescription(R.string.zp_close);
        }
        contentContainer.removeAllViews();
        View pageView = switch (current.kind) {
            case SEARCH -> buildSearchPage();
            case SECTION -> buildSectionPage(current.arg);
            case NOTIFICATION_FILTER -> buildNotificationFilterPage();
            case RULE_LIST -> buildRuleListPage(NotificationRuleStore.Type.fromName(current.arg));
            case SELF_CHECK -> buildSelfCheckPage();
            case COMPATIBILITY -> buildCompatibilityPage();
            case BACKUP -> buildBackupPage();
            case CALL_RELIABILITY -> buildCallReliabilityPage();
            case DASHBOARD -> buildDashboardPage();
        };
        contentContainer.addView(pageView);
        refreshApplyBar();
        if (pageView instanceof ScrollView newScroll) {
            View focusRow = current.focusKey == null ? null : newScroll.findViewWithTag(current.focusKey);
            if (focusRow == null && current.focusKey != null) {
                Tweaks.SettingDef def = Tweaks.find(current.focusKey);
                if (def != null && def.dependsOn() != null) {
                    focusRow = newScroll.findViewWithTag(def.dependsOn());
                }
            }
            if (focusRow != null) {
                View targetRow = focusRow;
                backStack.pop();
                backStack.push(new Page(current.kind, current.arg, current.title, null));
                runBeforeDraw(newScroll, () -> newScroll.scrollTo(
                        0, Math.max(0, relativeTop(targetRow, newScroll) - dp(16))));
            } else if (priorScrollY > 0) {
                int targetY = priorScrollY;
                runBeforeDraw(newScroll, () -> newScroll.scrollTo(0, targetY));
            }
        }
    }

    private static void runBeforeDraw(View view, Runnable action) {
        view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                view.getViewTreeObserver().removeOnPreDrawListener(this);
                action.run();
                return true;
            }
        });
    }

    private static int relativeTop(View view, View ancestor) {
        int top = 0;
        for (Object cur = view; cur instanceof View v && v != ancestor; cur = v.getParent()) {
            top += v.getTop();
        }
        return top;
    }

    private static int toInt(boolean flag) { return flag ? 1 : 0; }

    static int computeApplyBarBottomPadding(
            int existingBottom, int barHeight, boolean visible, int minVisiblePx, int marginPx) {
        int needed = barHeight > 0 ? barHeight + marginPx : toInt(visible) * minVisiblePx;
        return Math.max(existingBottom, needed);
    }

    private ScrollView currentPageScrollView() {
        View child = contentContainer.getChildAt(0);
        if (child instanceof ScrollView scroll) return scroll;
        return child instanceof ViewGroup vg ? java.util.stream.IntStream.range(0, vg.getChildCount())
                .mapToObj(vg::getChildAt).filter(ScrollView.class::isInstance)
                .map(ScrollView.class::cast).findFirst().orElse(null) : null;
    }

    private void updateScrollBottomPadding(boolean visible) {
        ScrollView scroll = currentPageScrollView();
        if (scroll == null) return;
        int barHeight = Math.max(measuredApplyBarHeight, applyBar.getHeight());
        int targetBottom = computeApplyBarBottomPadding(
                scroll.getPaddingBottom(), barHeight, visible, dp(72), dp(16));
        if (scroll.getPaddingBottom() != targetBottom) {
            scroll.setPadding(scroll.getPaddingLeft(), scroll.getPaddingTop(),
                    scroll.getPaddingRight(), targetBottom);
            scroll.setClipToPadding(false);
        }
    }

    private void refreshApplyBar() {
        Map<String, String> loadedValues = loadedValuesForPending();
        int pending = EmbeddedConfig.pendingCount(hostActivity, loadedValues);
        boolean publishedNotLoaded = isPublishedNotLoaded();
        boolean needsRestart = publishedNotLoaded
                || EmbeddedConfig.needsRestart(hostActivity, loadedValues, loadedSnapshotVersion());
        boolean wasVisible = applyBar.getVisibility() == View.VISIBLE;
        if (needsRestart) {
            applyBar.setVisibility(View.VISIBLE);
            if (pending > 0) {
                applyMessage.setText(themedContext.getResources().getQuantityString(
                        R.plurals.zp_pending_changes, pending, pending));
            } else {
                applyMessage.setText(publishedNotLoaded
                        ? R.string.zp_embedded_status_not_applied : R.string.zp_config_prepare_required);
            }
            contentContainer.setClipToPadding(false);
            updateScrollBottomPadding(true);
        } else {
            applyBar.setVisibility(View.GONE);
            if (wasVisible) updateScrollBottomPadding(false);
        }
    }

    // -------------------------------------------------------------------------
    // Dashboard
    // -------------------------------------------------------------------------

    private View buildDashboardPage() {
        LinearLayout list = createPageColumn();
        addCategoryHeader(list, str(R.string.zp_section_status));
        Map<String, String> loadedValues = loadedValuesForPending();
        int loadedVersion = loadedSnapshotVersion();
        int pending = EmbeddedConfig.pendingCount(hostActivity, loadedValues);
        boolean prepare = loadedVersion > 0 && loadedVersion != BuildConfig.VERSION_CODE;
        String chipLabel;
        int chipColor;
        if (prepare || isPublishedNotLoaded()) {
            chipLabel = str(R.string.zp_embedded_status_not_applied);
            chipColor = R.color.zp_status_warn;
        } else if (pending > 0) {
            chipLabel = themedContext.getResources().getQuantityString(
                    R.plurals.zp_dashboard_pending_chip, pending, pending);
            chipColor = R.color.zp_status_warn;
        } else {
            chipLabel = str(R.string.zp_embedded_status_applied);
            chipColor = R.color.zp_status_active;
        }
        long zaloVersion = SymbolSchema.installedZaloVersionCode(hostActivity);
        String modeLabel = frameworkDisplayName() + " · " + str(R.string.zp_embedded_mode_label);
        String identitySummary = zaloVersion > 0L
                ? str(R.string.zp_dashboard_identity_summary, zaloVersion, modeLabel) : modeLabel;
        List<SelfCheckRegistry.SnapshotRow> checkRows = SelfCheckRegistry.snapshotRows();
        addCardGroup(list, List.of(
                buildRow(0, str(R.string.zp_about_version, BuildConfig.VERSION_NAME), identitySummary, null,
                        Collections.singletonList(new ChipSpec(chipLabel, chipColor)), false, null),
                buildRow(0, str(R.string.zp_runtime_status_title),
                        checkRows.isEmpty() ? str(R.string.zp_runtime_status_empty) : null,
                        null, buildStatusChips(checkRows), true,
                        () -> navigateTo(new Page(PageKind.SELF_CHECK, null, str(R.string.zp_self_check_page_title)))),
                buildRow(0, str(R.string.zp_embedded_close_zalo),
                        str(R.string.zp_embedded_restart_summary), null, null, false, this::closeZaloToApply),
                buildRow(0, str(R.string.zp_open_zalo_app_info),
                        str(R.string.zp_open_zalo_app_info_summary), null, null, false, this::openHostAppInfo)));

        addCategoryHeader(list, str(R.string.zp_section_tweaks));

        LinearLayout searchPill = new LinearLayout(themedContext);
        searchPill.setOrientation(LinearLayout.HORIZONTAL);
        searchPill.setGravity(Gravity.CENTER_VERTICAL);
        searchPill.setBackground(drawable(R.drawable.zp_search_background));
        searchPill.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams searchParams = lp(MATCH, WRAP);
        searchParams.setMargins(dp(16), dp(2), dp(16), dp(10));
        searchPill.setLayoutParams(searchParams);
        searchPill.addView(createRowIcon(R.drawable.ic_zp_search, color(R.color.zp_text_secondary)));
        TextView searchText = makeText(str(R.string.zp_search_title), 15, R.color.zp_text_secondary);
        LinearLayout.LayoutParams stParams = lp(0, WRAP, 1f);
        stParams.setMarginStart(dp(12));
        searchText.setLayoutParams(stParams);
        searchPill.addView(searchText);
        searchPill.setOnClickListener(v -> navigateTo(
                new Page(PageKind.SEARCH, null, str(R.string.zp_search_title))));
        list.addView(searchPill);

        List<View> tweakRows = new ArrayList<>();
        int ruleTotal = EmbeddedConfig.loadRules(hostActivity).total();
        String ruleCount = ruleTotal == 1 ? str(R.string.zp_custom_rule_count_one)
                : str(R.string.zp_custom_rules_count, ruleTotal);
        for (Tweaks.Section section : Tweaks.Section.values()) {
            if (section == Tweaks.Section.NOTIFICATIONS) {
                tweakRows.add(buildRow(section.iconRes, str(section.titleRes), null, ruleCount, null, true,
                        () -> navigateTo(new Page(PageKind.NOTIFICATION_FILTER, null, str(section.titleRes)))));
            } else if (section != Tweaks.Section.DEVELOPER) {
                tweakRows.add(sectionNavRow(section));
            }
        }
        addCardGroup(list, tweakRows);

        addCategoryHeader(list, str(R.string.zp_section_module));
        addCardGroup(list, List.of(
                buildRow(R.drawable.ic_zp_languages, str(R.string.zp_language_title),
                        currentLanguageLabel(), null, null, true, this::showLanguageDialog),
                buildRow(R.drawable.ic_zp_download, str(R.string.zp_updates_title),
                        InAppUpdateSheet.dashboardSummary(themedContext, hostActivity), null, null, true,
                        () -> InAppUpdateSheet.show(hostActivity, themedContext,
                                () -> dialog != null && dialog.isShowing(), this::renderCurrentPage)),
                buildRow(R.drawable.ic_zp_save, str(R.string.zp_backup_title), null, null, null, true,
                        () -> navigateTo(new Page(PageKind.BACKUP, null, str(R.string.zp_backup_title)))),
                sectionNavRow(Tweaks.Section.DEVELOPER)));

        return wrapScroll(list);
    }

    private View sectionNavRow(Tweaks.Section section) {
        String title = str(section.titleRes);
        String summary = section == Tweaks.Section.SYSTEM ? str(R.string.zp_system_summary) : null;
        return buildRow(section.iconRes, title, summary, null, null, true,
                () -> navigateTo(new Page(PageKind.SECTION, section.id, title)));
    }

    // -------------------------------------------------------------------------
    // Section pages
    // -------------------------------------------------------------------------

    private View buildSectionPage(String section) {
        LinearLayout list = createPageColumn();
        if (Tweaks.Section.CALLS.id.equals(section)) {
            String title = str(R.string.zp_call_reliability_title);
            addCardGroup(list, Collections.singletonList(buildRow(R.drawable.ic_zp_bell_ring, title,
                    str(R.string.zp_call_reliability_nav_summary), null, null, true,
                    () -> navigateTo(new Page(PageKind.CALL_RELIABILITY, null, title)))));
        }
        Map<String, SelfCheckRegistry.SnapshotRow> liveRows = liveRowMap();
        for (Tweaks.Group group : Tweaks.Group.in(section)) {
            addCategoryHeader(list, str(group.titleRes));
            if (group == Tweaks.Group.ALL_SINKS) {
                View master = buildTelemetryMasterRow();
                LinearLayout.LayoutParams mp = lp(MATCH, WRAP);
                mp.setMargins(dp(16), dp(2), dp(16), dp(8));
                master.setLayoutParams(mp);
                list.addView(master);
            }
            List<View> rows = new ArrayList<>();
            if (!group.statusFeatures.isEmpty()) {
                rows.add(buildFeatureStatusRow(str(R.string.zp_runtime_status_title), liveRows,
                        group.statusFeatures.toArray(new String[0])));
            }
            if (group == Tweaks.Group.DEVELOPER_TOOLS) addDeveloperToolRows(rows);
            boolean translateOn = EmbeddedConfig.getBoolean(hostActivity, Tweaks.KEY_AUTO_TRANSLATE);
            int engineMode = EmbeddedConfig.getInt(hostActivity, Tweaks.KEY_TRANSLATE_ENGINE_MODE);
            int outgoingMode = EmbeddedConfig.getInt(hostActivity, Tweaks.KEY_TRANSLATE_OUTGOING_MODE);
            for (Tweaks.SettingDef def : group.defs()) {
                if (!isEmbeddedRowVisible(def, translateOn, engineMode, outgoingMode)) continue;
                View settingRow = buildSettingRow(def);
                settingRow.setTag(def.key());
                rows.add(settingRow);
                if (Tweaks.KEY_TRANSLATE_ENGINE_MODE.equals(def.key())
                        && Tweaks.isTranslationRowEnabled(
                                Tweaks.ROW_TRANSLATE_API, translateOn, engineMode, outgoingMode)) {
                    rows.add(buildRow(0, str(R.string.zp_translate_api_title),
                            com.ez.zalopatch.TranslationApiDialog.summary(hostActivity, themedContext),
                            null, null, true,
                            () -> com.ez.zalopatch.TranslationApiDialog.show(
                                    hostActivity, hostActivity, themedContext, this::renderCurrentPage),
                            true));
                }
            }
            if (!rows.isEmpty()) addCardGroup(list, rows);
        }
        return wrapScroll(list);
    }

    private View buildTelemetryMasterRow() {
        boolean allOn = Tweaks.TELEMETRY_KEYS.stream()
                .allMatch(key -> EmbeddedConfig.getBoolean(hostActivity, key));
        LinearLayout container = new LinearLayout(themedContext);
        container.setOrientation(LinearLayout.HORIZONTAL);
        container.setGravity(Gravity.CENTER_VERTICAL);
        container.setBackground(drawable(R.drawable.zp_main_switch_background));
        container.setPadding(dp(16), dp(14), dp(16), dp(14));

        TextView title = makeText(str(R.string.zp_telemetry_master_title), 16, R.color.zp_main_switch_text);
        title.setTypeface(null, Typeface.BOLD);
        title.setLayoutParams(lp(0, WRAP, 1f));
        container.addView(title);

        MaterialSwitch toggle = new MaterialSwitch(themedContext);
        toggle.setChecked(allOn);
        toggle.setOnCheckedChangeListener((buttonView, checked) -> {
            Map<String, Object> batch = new HashMap<>();
            for (String key : Tweaks.TELEMETRY_KEYS) batch.put(key, checked);
            if (!EmbeddedConfig.save(hostActivity, batch)) toast(R.string.zp_settings_save_failed);
            renderCurrentPage();
        });
        container.addView(toggle);
        container.setOnClickListener(v -> toggle.toggle());
        return container;
    }

    private View buildFeatureStatusRow(String title,
            Map<String, SelfCheckRegistry.SnapshotRow> liveRows, String... features) {
        List<SelfCheckRegistry.SnapshotRow> matched = Arrays.stream(features)
                .map(liveRows::get).filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toList());
        return buildRow(0, title, null, null, buildStatusChips(matched), true,
                () -> navigateTo(new Page(PageKind.SELF_CHECK, null, str(R.string.zp_self_check_page_title))));
    }

    private void addDeveloperToolRows(List<View> rows) {
        rows.add(buildRow(0, str(R.string.zp_runtime_status_title), null, null,
                buildStatusChips(SelfCheckRegistry.snapshotRows()), true,
                () -> navigateTo(new Page(PageKind.SELF_CHECK, null, str(R.string.zp_self_check_page_title)))));
        SymbolProfile active = SymbolSchema.activeForHooks(hostActivity);
        rows.add(buildRow(0, str(R.string.zp_compatibility_catalog_title),
                active != null && active.valid() ? active.source() + " · r" + active.schemaRevision()
                        : str(R.string.zp_state_not_observed),
                null, null, true,
                () -> navigateTo(new Page(PageKind.COMPATIBILITY, null, str(R.string.zp_compatibility_catalog_title)))));
        RuntimeMode.Decision mode = RuntimeMode.current();
        rows.add(buildRow(0, str(R.string.zp_runtime_environment_title),
                joinLines(runtimeModeLabel() + " · " + HookConfig.snapshotSource(), mode.evidence()),
                null, null, false, null));
        String dexkitCache = EmbeddedConfig.readDexKitCache(hostActivity);
        rows.add(buildRow(0, str(R.string.zp_embedded_dexkit_clear),
                dexkitCache.isEmpty() ? str(R.string.zp_state_not_observed) : str(R.string.zp_dexkit_cached),
                null, null, false, () -> {
                    EmbeddedConfig.clearDexKitCache(hostActivity);
                    toast(R.string.zp_embedded_dexkit_cleared);
                    renderCurrentPage();
                }));
        rows.add(buildRow(0, str(R.string.zp_embedded_reset_title), null, null, null, false,
                this::confirmResetEmbedded));
    }

    private boolean isEmbeddedRowVisible(
            Tweaks.SettingDef def, boolean translateOn, int engineMode, int outgoingMode) {
        String parent = def.dependsOn();
        if (parent == null) return true;
        if (!EmbeddedConfig.getBoolean(hostActivity, parent)) return false;
        return !Tweaks.KEY_AUTO_TRANSLATE.equals(parent)
                || Tweaks.isTranslationRowEnabled(def.key(), translateOn, engineMode, outgoingMode);
    }

    static boolean hasCoupledRows(String key) {
        return Tweaks.TELEMETRY_KEYS.contains(key)
                || Tweaks.KEY_TRANSLATE_ENGINE_MODE.equals(key)
                || Tweaks.KEY_TRANSLATE_OUTGOING_MODE.equals(key)
                || Tweaks.KEY_TRANSLATE_TARGET_LANG.equals(key)
                || Tweaks.ALL.stream().anyMatch(def -> key.equals(def.dependsOn())
                        || (def instanceof Tweaks.Toggle t && key.equals(t.exclusiveWith())));
    }

    private View buildSettingRow(Tweaks.SettingDef def) {
        if (def instanceof Tweaks.IntChoice choice) return buildIntSelectorRow(choice);
        if (def instanceof Tweaks.StringSetting str) return buildStringSettingRow(str);
        String key = def.key();
        String title = str(def.titleRes());
        String summary = def.summaryRes() != 0 ? str(def.summaryRes()) : null;
        if (EmbeddedConfig.isCompanionOnlyKey(key)) {
            return buildRow(0, title, joinLines(summary, str(R.string.zp_embedded_companion_required)),
                    null, null, false, null, false);
        }
        boolean checked = EmbeddedConfig.getBoolean(hostActivity, key);
        boolean enabled = Tweaks.isRowEnabled(key, k -> EmbeddedConfig.getBoolean(hostActivity, k));
        if (!enabled && !checked && def instanceof Tweaks.Toggle toggle && toggle.exclusiveWith() != null) {
            Tweaks.SettingDef blocker = Tweaks.find(toggle.exclusiveWith());
            if (blocker != null) {
                summary = joinLines(str(R.string.zp_reaction_setting_blocked, str(blocker.titleRes())), summary);
            }
        }
        final MaterialSwitch[] swRef = new MaterialSwitch[1];
        return buildSwitchRow(title, summary, checked, enabled, swRef, newValue -> {
            if (newValue && Tweaks.KEY_HIDE_PROMO_SERVICES.equals(key)) {
                confirmExperimentalPromoServices(swRef[0]);
                return false;
            }
            if (!EmbeddedConfig.putBoolean(hostActivity, key, newValue)) {
                toast(R.string.zp_settings_save_failed);
                return false;
            }
            if (hasCoupledRows(key)) renderCurrentPage();
            else refreshApplyBar();
            return true;
        });
    }

    private View buildStringSettingRow(Tweaks.StringSetting str) {
        String key = str.key();
        String title = str(str.titleRes());
        boolean enabled = Tweaks.isRowEnabled(key, k -> EmbeddedConfig.getBoolean(hostActivity, k));
        String summary = com.ez.zalopatch.TranslationModes.readLangsSummary(
                EmbeddedConfig.getString(hostActivity, key), str(R.string.zp_translate_read_langs_none));
        final View[] rowRef = new View[1];
        View row = buildRow(0, title, summary, null, null, true,
                enabled ? () -> com.ez.zalopatch.TranslationReadLangsDialog.show(
                        themedContext, title, EmbeddedConfig.getString(hostActivity, key), next -> {
                            if (!EmbeddedConfig.putString(hostActivity, key, next)) {
                                toast(R.string.zp_settings_save_failed);
                                return;
                            }
                            TextView sumView = rowRef[0].findViewWithTag(TAG_ROW_SUMMARY);
                            if (sumView != null) {
                                sumView.setText(com.ez.zalopatch.TranslationModes.readLangsSummary(
                                        EmbeddedConfig.getString(hostActivity, key),
                                        str(R.string.zp_translate_read_langs_none)));
                            }
                            refreshApplyBar();
                        }) : null,
                enabled);
        rowRef[0] = row;
        return row;
    }

    private View buildIntSelectorRow(Tweaks.IntChoice choice) {
        String key = choice.key();
        int titleRes = choice.titleRes();
        String[] entries = themedContext.getResources().getStringArray(choice.entriesRes());
        if (Tweaks.KEY_TRANSLATE_OUTGOING_LANG.equals(key)) {
            entries[0] = com.ez.zalopatch.TranslationModes.autoReplyLabel(str(R.string.zp_translate_reply_auto),
                    EmbeddedConfig.getInt(hostActivity, Tweaks.KEY_TRANSLATE_TARGET_LANG), Locale.getDefault());
        }
        String[] values = themedContext.getResources().getStringArray(choice.valuesRes());
        String current = String.valueOf(EmbeddedConfig.getInt(hostActivity, key));
        int matched = Arrays.asList(values).indexOf(current);
        String currentLabel = matched >= 0 && matched < entries.length ? entries[matched] : current;
        boolean enabled = Tweaks.isRowEnabled(key, k -> EmbeddedConfig.getBoolean(hostActivity, k))
                && (!Tweaks.KEY_TRANSLATE_OUTGOING_LANG.equals(key) || Tweaks.isTranslationRowEnabled(
                        key, true, EmbeddedConfig.getInt(hostActivity, Tweaks.KEY_TRANSLATE_ENGINE_MODE),
                        EmbeddedConfig.getInt(hostActivity, Tweaks.KEY_TRANSLATE_OUTGOING_MODE)));
        final int[] selected = {Math.max(0, matched)};
        final View[] rowRef = new View[1];
        boolean isLangChoice = Tweaks.KEY_TRANSLATE_TARGET_LANG.equals(key)
                || Tweaks.KEY_TRANSLATE_OUTGOING_LANG.equals(key);
        Runnable openPicker = () -> {
            if (isLangChoice) {
                com.ez.zalopatch.TranslationLanguagePicker.showSingle(
                        themedContext, str(titleRes),
                        com.ez.zalopatch.TranslationLanguagePicker.optionsForChoicePref(
                                entries[0], Locale.getDefault()),
                        values[selected[0]], newValue -> {
                            int which = Arrays.asList(values).indexOf(newValue);
                            if (which < 0 || which >= values.length) return;
                            if (!EmbeddedConfig.putInt(hostActivity, key, Integer.parseInt(values[which]))) {
                                toast(R.string.zp_settings_save_failed);
                                return;
                            }
                            if (hasCoupledRows(key)) {
                                renderCurrentPage();
                            } else {
                                selected[0] = which;
                                TextView sumView = rowRef[0].findViewWithTag(TAG_ROW_SUMMARY);
                                if (sumView != null) sumView.setText(entries[which]);
                                refreshApplyBar();
                            }
                        });
                return;
            }
            new MaterialAlertDialogBuilder(themedContext)
                    .setTitle(titleRes)
                    .setSingleChoiceItems(entries, selected[0], (d, which) -> {
                        d.dismiss();
                        if (which < 0 || which >= values.length) return;
                        if (!EmbeddedConfig.putInt(hostActivity, key, Integer.parseInt(values[which]))) {
                            toast(R.string.zp_settings_save_failed);
                            return;
                        }
                        if (hasCoupledRows(key)) {
                            renderCurrentPage();
                        } else {
                            selected[0] = which;
                            TextView sumView = rowRef[0].findViewWithTag(TAG_ROW_SUMMARY);
                            if (sumView != null) sumView.setText(entries[which]);
                            refreshApplyBar();
                        }
                    })
                    .setNegativeButton(R.string.zp_cancel, null)
                    .show();
        };
        View row = buildRow(0, str(titleRes), currentLabel, null, null, true,
                enabled ? openPicker : null, enabled);
        rowRef[0] = row;
        return row;
    }

    private void confirmExperimentalPromoServices(MaterialSwitch sw) {
        new MaterialAlertDialogBuilder(themedContext)
                .setTitle(R.string.zp_tweak_hide_promo_services)
                .setMessage(R.string.zp_tweak_hide_promo_services_summary)
                .setNegativeButton(R.string.zp_cancel, null)
                .setPositiveButton(R.string.zp_enable, (d, w) -> {
                    if (!EmbeddedConfig.putBoolean(hostActivity, Tweaks.KEY_HIDE_PROMO_SERVICES, true)) {
                        toast(R.string.zp_settings_save_failed);
                        return;
                    }
                    setSwitchCheckedQuietly(sw, true);
                    refreshApplyBar();
                })
                .show();
    }

    // -------------------------------------------------------------------------
    // Notification filter & custom rules
    // -------------------------------------------------------------------------

    private View buildNotificationFilterPage() {
        LinearLayout list = createPageColumn();
        addNoticeBanner(list, str(R.string.zp_filter_scope_notice));
        addCategoryHeader(list, str(R.string.zp_filter_controls));
        View promoRow = buildSwitchRow(
                str(R.string.zp_tweak_hide_promo_notifications),
                str(R.string.zp_tweak_hide_promo_notifications_summary),
                EmbeddedConfig.getBoolean(hostActivity, Tweaks.KEY_HIDE_PROMO_NOTIFICATIONS),
                true, null,
                value -> {
                    if (!EmbeddedConfig.putBoolean(hostActivity,
                            Tweaks.KEY_HIDE_PROMO_NOTIFICATIONS, value)) {
                        toast(R.string.zp_settings_save_failed);
                        return false;
                    }
                    refreshApplyBar();
                    return true;
                });
        promoRow.setTag(Tweaks.KEY_HIDE_PROMO_NOTIFICATIONS);
        addCardGroup(list, List.of(promoRow, buildRow(0,
                str(R.string.zp_notification_history_title),
                str(R.string.zp_embedded_companion_required),
                null, null, false, null, false)));

        addCategoryHeader(list, str(R.string.zp_group_notification_alerts));
        List<View> alertRows = new ArrayList<>();
        for (Tweaks.SettingDef def : Tweaks.Group.NOTIFICATION_BEHAVIOR.defs()) {
            if (def.dependsOn() != null && !EmbeddedConfig.getBoolean(hostActivity, def.dependsOn())) continue;
            View row = buildSettingRow(def);
            row.setTag(def.key());
            alertRows.add(row);
        }
        addCardGroup(list, alertRows);

        addCategoryHeader(list, str(R.string.zp_filter_custom_lists));
        NotificationRuleStore.RuleSet rules = EmbeddedConfig.loadRules(hostActivity);
        List<View> ruleRows = new ArrayList<>();
        for (NotificationRuleStore.Type type : NotificationRuleStore.Type.values()) {
            int count = rules.list(type).size();
            String countLabel = themedContext.getResources().getQuantityString(
                    R.plurals.zp_rule_items_count, count, count);
            String title = type.title(themedContext);
            int iconRes = RULE_ICONS.getOrDefault(type, 0);
            ruleRows.add(buildRow(iconRes, title, null, countLabel, null, true,
                    () -> navigateTo(new Page(PageKind.RULE_LIST, type.name(), title))));
        }
        addCardGroup(list, ruleRows);

        addCategoryHeader(list, str(R.string.zp_filter_built_in));
        addCardGroup(list, Collections.singletonList(buildRow(0,
                str(R.string.zp_filter_built_in_title),
                str(R.string.zp_filter_built_in_summary),
                null, null, false, null)));
        return wrapScroll(list);
    }

    private View buildRuleListPage(NotificationRuleStore.Type type) {
        LinearLayout list = createPageColumn();
        if (type == null) return wrapScroll(list);
        boolean isAccount = type == NotificationRuleStore.Type.ACCOUNT_BLOCKLIST
                || type == NotificationRuleStore.Type.ACCOUNT_EXCEPTIONS;
        addNoticeBanner(list, str(isAccount
                ? R.string.zp_rule_account_notice : R.string.zp_rule_keyword_notice));
        List<String> values = EmbeddedConfig.loadRules(hostActivity).list(type);
        addCategoryHeader(list, themedContext.getResources().getQuantityString(
                R.plurals.zp_rule_items_count, values.size(), values.size()));
        List<View> rows = new ArrayList<>();
        for (String item : values) {
            rows.add(buildRow(0, item, null, null, null, false, () -> showEditRuleDialog(type, item)));
        }
        if (!rows.isEmpty()) addCardGroup(list, rows);
        addCardGroup(list, Collections.singletonList(buildRow(R.drawable.ic_zp_plus,
                str(R.string.zp_rule_add_item), str(R.string.zp_rule_add_summary),
                null, null, false, () -> showAddRuleDialog(type))));
        return wrapScroll(list);
    }

    private void saveRuleUpdate(NotificationRuleStore.Type type, NotificationRuleStore.RuleSet current,
                                List<String> updated) {
        if (!EmbeddedConfig.saveRules(hostActivity, current.with(type, updated))) {
            toast(R.string.zp_rule_save_failed);
        }
        renderCurrentPage();
    }

    private void showAddRuleDialog(NotificationRuleStore.Type type) {
        EditText input = createRuleEditText("");
        new MaterialAlertDialogBuilder(themedContext)
                .setTitle(str(R.string.zp_rule_add_to, type.title(themedContext).toLowerCase(Locale.US)))
                .setView(input)
                .setNegativeButton(R.string.zp_cancel, null)
                .setPositiveButton(R.string.zp_add, (d, w) -> {
                    NotificationRuleStore.RuleSet current = EmbeddedConfig.loadRules(hostActivity);
                    ArrayList<String> updated = new ArrayList<>(current.list(type));
                    updated.addAll(Arrays.asList(input.getText().toString().split("[,\\n]")));
                    saveRuleUpdate(type, current, updated);
                })
                .show();
    }

    private void showEditRuleDialog(NotificationRuleStore.Type type, String oldValue) {
        EditText input = createRuleEditText(oldValue);
        new MaterialAlertDialogBuilder(themedContext)
                .setTitle(R.string.zp_rule_edit_item)
                .setView(input)
                .setNeutralButton(R.string.zp_cancel, null)
                .setNegativeButton(R.string.zp_delete, (d, w) -> {
                    NotificationRuleStore.RuleSet current = EmbeddedConfig.loadRules(hostActivity);
                    ArrayList<String> updated = new ArrayList<>(current.list(type));
                    updated.remove(oldValue);
                    saveRuleUpdate(type, current, updated);
                })
                .setPositiveButton(R.string.zp_save, (d, w) -> {
                    NotificationRuleStore.RuleSet current = EmbeddedConfig.loadRules(hostActivity);
                    ArrayList<String> updated = new ArrayList<>(current.list(type));
                    int idx = updated.indexOf(oldValue);
                    if (idx >= 0) updated.set(idx, input.getText().toString());
                    saveRuleUpdate(type, current, updated);
                })
                .show();
    }

    private EditText createRuleEditText(String initial) {
        EditText input = new EditText(themedContext);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setSingleLine(false);
        input.setText(initial);
        input.setSelection(input.length());
        input.setPadding(dp(24), dp(12), dp(24), dp(12));
        return input;
    }

    // -------------------------------------------------------------------------
    // Search page
    // -------------------------------------------------------------------------

    private View buildSearchPage() {
        LinearLayout outer = new LinearLayout(themedContext);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setLayoutParams(new FrameLayout.LayoutParams(MATCH, MATCH));

        EditText input = new EditText(themedContext);
        input.setHint(R.string.zp_search_hint);
        input.setText(lastSearchQuery);
        input.setSingleLine(true);
        input.setBackground(drawable(R.drawable.zp_search_background));
        input.setTextColor(color(R.color.zp_on_surface));
        input.setHintTextColor(color(R.color.zp_text_secondary));
        input.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams inputParams = lp(MATCH, WRAP);
        inputParams.setMargins(dp(16), dp(12), dp(16), dp(8));
        input.setLayoutParams(inputParams);
        outer.addView(input);

        ScrollView scroll = createScroll();
        scroll.setLayoutParams(lp(MATCH, 0, 1f));
        LinearLayout resultsColumn = createPageColumn();
        scroll.addView(resultsColumn);
        outer.addView(scroll);

        Runnable renderResults = () -> {
            resultsColumn.removeAllViews();
            String q = java.util.Objects.requireNonNullElse(lastSearchQuery, "").trim();
            List<View> rows = new ArrayList<>();
            String relTitle = str(R.string.zp_call_reliability_title);
            String relSummary = str(R.string.zp_call_reliability_nav_summary);
            if (SearchMatcher.matches(q, relTitle, relSummary,
                    str(R.string.zp_calls_title), str(R.string.zp_notification_filter_title))) {
                rows.add(buildRow(0, relTitle, str(R.string.zp_calls_title) + " · " + relSummary,
                        null, null, true, () -> {
                            InputMethodManager imm = (InputMethodManager) hostActivity.getSystemService(
                                    Context.INPUT_METHOD_SERVICE);
                            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
                            navigateTo(new Page(PageKind.CALL_RELIABILITY, null, relTitle));
                        }));
            }
            for (Tweaks.SettingDef item : Tweaks.ALL) {
                if (!isSearchableInEmbedded(item)) continue;
                String title = str(item.titleRes());
                String summary = item.summaryRes() != 0 ? str(item.summaryRes()) : "";
                String sectionTitle = str(item.section().titleRes);
                if (!SearchMatcher.matches(q, title, summary, sectionTitle)) continue;
                String subtitle = sectionTitle + (summary.isEmpty() ? "" : " · " + summary);
                rows.add(buildRow(0, title, subtitle, null, null, true, () -> {
                    InputMethodManager imm = (InputMethodManager) hostActivity.getSystemService(
                            Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
                    openSectionForItem(item.section(), item.key());
                }));
            }
            if (rows.isEmpty()) {
                addNoticeBanner(resultsColumn, str(R.string.zp_search_no_results));
            } else {
                addCategoryHeader(resultsColumn, str(q.isEmpty()
                        ? R.string.zp_search_all_tweaks : R.string.zp_search_results));
                addCardGroup(resultsColumn, rows);
            }
        };

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                lastSearchQuery = java.util.Objects.toString(s, "");
                renderResults.run();
            }
        });
        renderResults.run();
        return outer;
    }

    static boolean isSearchableInEmbedded(Tweaks.SettingDef item) {
        return item != null && item.visible() && item.section() != null
                && !Tweaks.KEY_RECORD_NOTIFICATION_HISTORY.equals(item.key())
                && !Tweaks.KEY_NOTIFICATION_HISTORY_RETENTION.equals(item.key());
    }

    private void openSectionForItem(Tweaks.Section section, String focusKey) {
        if (section == Tweaks.Section.NOTIFICATIONS) {
            navigateTo(new Page(PageKind.NOTIFICATION_FILTER, null, str(section.titleRes), focusKey));
        } else {
            navigateTo(new Page(PageKind.SECTION, section.id, str(section.titleRes), focusKey));
        }
    }

    // -------------------------------------------------------------------------
    // Self-check page
    // -------------------------------------------------------------------------

    private View buildSelfCheckPage() {
        LinearLayout list = createPageColumn();
        SymbolProfile schema = SymbolSchema.activeForHooks(hostActivity);
        List<SelfCheckRegistry.SnapshotRow> rows = SelfCheckRegistry.snapshotRows();
        String aboutMeta = schema != null && schema.valid()
                ? str(R.string.zp_about_meta, BuildConfig.VERSION_CODE,
                        schema.schemaVersion(), schema.schemaRevision(), schema.source())
                : str(R.string.zp_about_meta_unmapped, BuildConfig.VERSION_CODE);
        String env = joinLines(joinLines(runtimeModeLabel() + " · " + HookConfig.snapshotSource(),
                HookConfig.snapshotId()), RuntimeMode.current().evidence());
        addCardGroup(list, List.of(
                buildRow(0, str(R.string.zp_about_version, BuildConfig.VERSION_NAME),
                        aboutMeta, null, null, false, null),
                buildRow(0, str(R.string.zp_runtime_environment_title), env, null, null, false, null),
                buildRow(0, str(R.string.zp_self_check_heading),
                        rows.isEmpty() ? str(R.string.zp_self_check_empty_summary)
                                : str(R.string.zp_status_total, rows.size()),
                        null, buildStatusChips(rows), false, null)));
        for (SelfCheckStatus status : SelfCheckStatus.values()) {
            if (status != SelfCheckStatus.OTHER) addSelfCheckBucket(list, rows, status);
        }
        return wrapScroll(list);
    }

    private void addSelfCheckBucket(LinearLayout list, List<SelfCheckRegistry.SnapshotRow> all,
            SelfCheckStatus status) {
        List<View> bucket = all.stream().filter(r -> status == SelfCheckStatus.of(r.status())).map(row -> {
            String summary = firstNonEmpty(row.error(), row.detail(), row.target());
            String value = row.hitCount() > 0 ? str(R.string.zp_hits_value, row.hitCount()) : null;
            return buildRow(0, row.feature(), summary, value, null, false, () -> showSelfCheckDetail(row));
        }).collect(java.util.stream.Collectors.toList());
        if (!bucket.isEmpty()) {
            addCategoryHeader(list, str(status.titleRes) + " (" + bucket.size() + ")");
            addCardGroup(list, bucket);
        }
    }

    private void showSelfCheckDetail(SelfCheckRegistry.SnapshotRow row) {
        StringBuilder details = new StringBuilder()
                .append(str(R.string.zp_feature_value, row.feature())).append('\n')
                .append(str(R.string.zp_status_value,
                        str(SelfCheckStatus.of(row.status()).titleRes))).append('\n')
                .append(str(R.string.zp_installed_value, row.installCount())).append('\n')
                .append(str(R.string.zp_hits_label_value, row.hitCount())).append('\n');
        appendLine(details, R.string.zp_target_value, row.target());
        appendLine(details, R.string.zp_detail_value, row.detail());
        appendLine(details, R.string.zp_error_value, row.error());
        showMonospaceDialog(row.feature(), details.toString().trim());
    }

    private void appendLine(StringBuilder out, int resId, String value) {
        if (!TextUtils.isEmpty(value)) out.append(str(resId, value)).append('\n');
    }

    private static String firstNonEmpty(String... values) {
        return Arrays.stream(values).filter(v -> !TextUtils.isEmpty(v)).findFirst().orElse("");
    }

    private View buildCompatibilityPage() {
        LinearLayout list = createPageColumn();
        long installed = SymbolSchema.installedZaloVersionCode(hostActivity);
        SymbolProfile active = SymbolSchema.activeForHooks(hostActivity);
        addNoticeBanner(list, active != null && active.valid()
                ? str(R.string.zp_compatibility_catalog_mapped, installed, active.source())
                : str(R.string.zp_compatibility_catalog_unmapped, installed));

        addCategoryHeader(list, str(R.string.zp_compatibility_catalog_profiles));
        List<View> rows = new ArrayList<>();
        for (SymbolSchema.ProfileInfo profile : SymbolSchema.catalog(hostActivity)) {
            String title = str(R.string.zp_compatibility_catalog_version, profile.versionCode());
            String summary = str(R.string.zp_compatibility_catalog_profile_summary,
                    profile.source(), profile.schemaRevision());
            List<ChipSpec> chips = profile.versionCode() == installed
                    ? Collections.singletonList(new ChipSpec(str(R.string.zp_state_installed), R.color.zp_status_active))
                    : null;
            rows.add(buildRow(0, title, summary, null, chips, false, () -> showMonospaceDialog(title,
                    "versionCode: " + profile.versionCode() + "\nsource: " + profile.source()
                            + "\nschemaRevision: " + profile.schemaRevision()
                            + "\nverification: " + profile.verification()
                            + "\nsymbols: " + profile.symbolPaths().size()
                            + (TextUtils.isEmpty(profile.notes()) ? "" : "\nnotes: " + profile.notes()))));
        }
        if (!rows.isEmpty()) addCardGroup(list, rows);
        return wrapScroll(list);
    }

    private View buildBackupPage() {
        LinearLayout list = createPageColumn();
        addCategoryHeader(list, str(R.string.zp_backup_actions));
        addCardGroup(list, List.of(
                buildRow(R.drawable.ic_zp_upload, str(R.string.zp_backup_export),
                        null, null, null, false, this::exportEmbeddedSettings),
                buildRow(R.drawable.ic_zp_download, str(R.string.zp_backup_import),
                        null, null, null, false, this::showImportDialog)));
        addNoticeBanner(list, str(R.string.zp_backup_footer));
        return wrapScroll(list);
    }

    private View buildCallReliabilityPage() {
        LinearLayout list = createPageColumn();
        String hostPackage = hostActivity.getPackageName();
        CallReliability.DeviceInputs deviceInputs = CallReliability.readDevice(hostActivity, hostPackage);
        addCategoryHeader(list, str(R.string.zp_reliability_group_device));
        List<View> deviceRows = new ArrayList<>();
        for (CallReliability.Check check : CallReliability.evaluateDevice(deviceInputs)) {
            deviceRows.add(buildReliabilityRow(hostPackage, check));
        }
        if (!deviceRows.isEmpty()) addCardGroup(list, deviceRows);
        addCategoryHeader(list, str(R.string.zp_reliability_group_app));
        CallReliability.HostSnapshot liveHost = CallReliability.readHostLive(
                hostActivity, BuildConfig.VERSION_CODE, SymbolSchema.installedZaloVersionCode(hostActivity));
        List<View> appRows = new ArrayList<>();
        appRows.add(buildReliabilityRow(hostPackage,
                CallReliability.evaluateBattery(deviceInputs.batteryIgnoringOptimizations(), liveHost)));
        for (CallReliability.Check check : CallReliability.evaluateHost(liveHost)) {
            appRows.add(buildReliabilityRow(hostPackage, check));
        }
        if (CallReliability.isXiaomiDevice()) {
            appRows.add(buildRow(0, str(R.string.zp_reliability_autostart_title),
                    str(R.string.zp_reliability_autostart_summary), null, null, true,
                    () -> openReliabilityAction(hostPackage, CallReliability.Action.OPEN_XIAOMI_AUTOSTART)));
        }
        if (!appRows.isEmpty()) addCardGroup(list, appRows);
        return wrapScroll(list);
    }

    private View buildReliabilityRow(String hostPackage, CallReliability.Check check) {
        return buildRow(0, str(check.titleRes()), CallReliability.formatSummary(themedContext, check), null,
                Collections.singletonList(new ChipSpec(str(check.badgeRes()),
                        CallReliability.statusColorRes(check.state()))),
                true, () -> openReliabilityAction(hostPackage, check.action()));
    }

    private void openReliabilityAction(String hostPackage, CallReliability.Action action) {
        if (!CallReliability.launchAction(hostActivity, hostPackage, action)) {
            toast(R.string.zp_reliability_open_settings_failed);
        }
    }

    private void exportEmbeddedSettings() {
        try {
            String json = EmbeddedConfig.exportBackupJson(hostActivity);
            ClipboardManager clipboard = (ClipboardManager) hostActivity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("zalo-patch-settings.json", json));
            }
            String filename = "zalo-patch-settings.json";
            toast(saveToDownloads(filename, json)
                    ? str(R.string.zp_embedded_backup_saved_downloads, filename)
                    : str(R.string.zp_embedded_backup_copied));
        } catch (Exception e) {
            toast(str(R.string.zp_operation_failed, e.getMessage()));
        }
    }

    private boolean saveToDownloads(String filename, String content) {
        if (Build.VERSION.SDK_INT < 29) return false;
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
            values.put(MediaStore.Downloads.MIME_TYPE, "application/json");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = hostActivity.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) return false;
            try (OutputStream out = hostActivity.getContentResolver().openOutputStream(uri, "w")) {
                if (out == null) return false;
                out.write(content.getBytes(StandardCharsets.UTF_8));
                return true;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void showImportDialog() {
        EditText input = new EditText(themedContext);
        input.setHint(R.string.zp_embedded_backup_import_hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(4);
        input.setMaxLines(10);
        input.setPadding(dp(20), dp(12), dp(20), dp(12));

        androidx.appcompat.app.AlertDialog importDialog = new MaterialAlertDialogBuilder(themedContext)
                .setTitle(R.string.zp_backup_import_dialog_title)
                .setMessage(R.string.zp_backup_import_dialog_message)
                .setView(input)
                .setNeutralButton(R.string.zp_embedded_backup_paste, null)
                .setNegativeButton(R.string.zp_cancel, null)
                .setPositiveButton(R.string.zp_backup_import, (d, w) -> {
                    try {
                        int count = EmbeddedConfig.importBackupJson(hostActivity, input.getText().toString());
                        toast(str(R.string.zp_backup_imported, count));
                        renderCurrentPage();
                    } catch (Exception e) {
                        toast(str(R.string.zp_operation_failed, e.getMessage()));
                    }
                })
                .show();
        android.widget.Button pasteBtn = importDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL);
        if (pasteBtn != null) {
            pasteBtn.setOnClickListener(v -> {
                ClipboardManager cm = (ClipboardManager) hostActivity.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                        && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence text = cm.getPrimaryClip().getItemAt(0).coerceToText(hostActivity);
                    if (text != null) input.setText(text);
                }
            });
        }
    }

    private void showLanguageDialog() {
        String[] entryLabels = themedContext.getResources().getStringArray(R.array.zp_language_entries);
        String[] entryValues = themedContext.getResources().getStringArray(R.array.zp_language_values);
        int count = Math.min(entryLabels.length, entryValues.length);
        String[] labels = new String[count + 1];
        String[] values = new String[count + 1];
        labels[0] = str(R.string.zp_embedded_language_system);
        values[0] = EmbeddedConfig.LANGUAGE_SYSTEM;
        System.arraycopy(entryLabels, 0, labels, 1, count);
        System.arraycopy(entryValues, 0, values, 1, count);
        int checked = Math.max(0, Arrays.asList(values).indexOf(EmbeddedConfig.language(hostActivity)));
        new MaterialAlertDialogBuilder(themedContext)
                .setTitle(R.string.zp_language_title)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    EmbeddedConfig.setLanguage(hostActivity, values[which]);
                    reopenForLocaleChange();
                })
                .setNegativeButton(R.string.zp_cancel, null)
                .show();
    }

    private String currentLanguageLabel() {
        String[] entryLabels = themedContext.getResources().getStringArray(R.array.zp_language_entries);
        String[] entryValues = themedContext.getResources().getStringArray(R.array.zp_language_values);
        int index = Arrays.asList(entryValues).indexOf(EmbeddedConfig.language(hostActivity));
        return index >= 0 && index < entryLabels.length
                ? entryLabels[index] : str(R.string.zp_embedded_language_system);
    }

    private void confirmResetEmbedded() {
        new MaterialAlertDialogBuilder(themedContext)
                .setTitle(R.string.zp_embedded_reset_title)
                .setMessage(R.string.zp_embedded_reset_confirm)
                .setNegativeButton(R.string.zp_cancel, null)
                .setPositiveButton(R.string.zp_reset, (d, w) -> {
                    toast(EmbeddedConfig.resetAll(hostActivity)
                            ? R.string.zp_embedded_reset_done : R.string.zp_settings_save_failed);
                    renderCurrentPage();
                })
                .show();
    }

    private void closeZaloToApply() {
        CloseToApplyController.execute(CloseToApplyController.forActivity(
                hostActivity,
                () -> toast(R.string.zp_settings_save_failed),
                () -> toast(R.string.zp_embedded_close_reopen_toast),
                () -> { if (dialog != null && dialog.isShowing()) dialog.dismiss(); }));
    }

    private void openHostAppInfo() {
        try {
            Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", hostActivity.getPackageName(), null));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            hostActivity.startActivity(intent);
        } catch (Throwable throwable) {
            XpLog.w(TAG + ": failed to open host App info: " + throwable.getMessage());
            toast(R.string.zp_open_zalo_app_info_failed);
        }
    }

    // -------------------------------------------------------------------------
    // UI primitives
    // -------------------------------------------------------------------------

    private interface SwitchCallback { boolean onChanged(boolean newValue); }
    private record ChipSpec(String label, int colorRes) {}

    private ScrollView wrapScroll(LinearLayout col) {
        ScrollView scroll = createScroll();
        scroll.addView(col);
        return scroll;
    }

    private ScrollView createScroll() {
        ScrollView scroll = new ScrollView(themedContext);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(MATCH, MATCH));
        scroll.setFillViewport(true);
        scroll.setPadding(0, 0, 0, dp(16));
        scroll.setClipToPadding(false);
        return scroll;
    }

    private LinearLayout createPageColumn() {
        LinearLayout col = new LinearLayout(themedContext);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new ViewGroup.LayoutParams(MATCH, WRAP));
        col.setPadding(0, dp(8), 0, dp(16));
        return col;
    }

    private void addCategoryHeader(LinearLayout parent, String title) {
        TextView header = makeText(title, 13, R.color.zp_primary);
        header.setTypeface(null, Typeface.BOLD);
        header.setPadding(dp(20), dp(14), dp(20), dp(6));
        parent.addView(header);
    }

    private void addNoticeBanner(LinearLayout parent, String text) {
        TextView notice = makeText(text, 13, R.color.zp_text_secondary);
        notice.setBackground(drawable(R.drawable.zp_notice_background));
        notice.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams params = lp(MATCH, WRAP);
        params.setMargins(dp(16), dp(8), dp(16), dp(4));
        notice.setLayoutParams(params);
        parent.addView(notice);
    }

    private void addCardGroup(LinearLayout parent, List<View> rows) {
        int count = rows.size();
        for (int i = 0; i < count; i++) {
            View row = rows.get(i);
            int idx = toInt(i == 0) + 2 * toInt(i == count - 1);
            if (row.getBackground() == null) row.setBackground(drawable(ROW_BG[idx]));
            LinearLayout.LayoutParams params = lp(MATCH, WRAP);
            params.setMargins(dp(16), dp(ROW_TOP_DP[idx]), dp(16), dp(ROW_BOTTOM_DP[idx]));
            row.setLayoutParams(params);
            parent.addView(row);
        }
    }

    private LinearLayout buildTextColumn(String title, String summary, List<ChipSpec> chips, int endPadDp) {
        LinearLayout textCol = new LinearLayout(themedContext);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(lp(0, WRAP, 1f));
        if (endPadDp > 0) textCol.setPadding(0, 0, dp(endPadDp), 0);
        textCol.addView(makeText(title, 15, R.color.zp_on_surface));
        if (!TextUtils.isEmpty(summary)) {
            TextView summaryView = makeText(summary, 13, R.color.zp_text_secondary);
            summaryView.setTag(TAG_ROW_SUMMARY);
            summaryView.setPadding(0, dp(2), 0, 0);
            textCol.addView(summaryView);
        }
        if (chips != null && !chips.isEmpty()) {
            ZpFlowLayout chipRow = new ZpFlowLayout(themedContext);
            chipRow.setPadding(0, dp(6), 0, 0);
            for (ChipSpec spec : chips) {
                TextView chip = makeText(spec.label, 11, spec.colorRes);
                chip.setTypeface(null, Typeface.BOLD);
                chip.setBackground(drawable(R.drawable.zp_chip_background));
                chip.setPadding(dp(8), dp(3), dp(8), dp(3));
                chipRow.addView(chip, new ViewGroup.LayoutParams(WRAP, WRAP));
            }
            textCol.addView(chipRow);
        }
        return textCol;
    }

    private LinearLayout createRowBase(int verticalPadDp, boolean enabled) {
        LinearLayout row = new LinearLayout(themedContext);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(verticalPadDp), dp(16), dp(verticalPadDp));
        row.setMinimumHeight(dp(56));
        row.setAlpha(enabled ? 1f : 0.55f);
        return row;
    }

    private View buildRow(int iconRes, String title, String summary, String value,
            List<ChipSpec> chips, boolean chevron, Runnable onClick) {
        return buildRow(iconRes, title, summary, value, chips, chevron, onClick, true);
    }

    private View buildRow(int iconRes, String title, String summary, String value,
            List<ChipSpec> chips, boolean chevron, Runnable onClick, boolean enabled) {
        LinearLayout row = createRowBase(14, enabled);
        if (iconRes != 0) {
            ImageView icon = createRowIcon(iconRes, color(R.color.zp_on_surface));
            LinearLayout.LayoutParams ip = lp(dp(24), dp(24));
            ip.setMarginEnd(dp(14));
            icon.setLayoutParams(ip);
            row.addView(icon);
        }
        row.addView(buildTextColumn(title, summary, chips, 0));
        if (!TextUtils.isEmpty(value)) {
            TextView valView = makeText(value, 13, R.color.zp_text_secondary);
            LinearLayout.LayoutParams vp = lp(WRAP, WRAP);
            vp.setMarginStart(dp(8));
            valView.setLayoutParams(vp);
            row.addView(valView);
        }
        if (chevron) {
            ImageView arrow = createRowIcon(R.drawable.ic_zp_chevron, color(R.color.zp_text_secondary));
            LinearLayout.LayoutParams ap = lp(dp(18), dp(18));
            ap.setMarginStart(dp(6));
            arrow.setLayoutParams(ap);
            row.addView(arrow);
        }
        if (enabled && onClick != null) {
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> onClick.run());
        }
        return row;
    }

    private View buildSwitchRow(String title, String summary, boolean checked, boolean enabled,
            MaterialSwitch[] outSwitch, SwitchCallback callback) {
        LinearLayout row = createRowBase(12, enabled);
        row.addView(buildTextColumn(title, summary, null, 12));
        MaterialSwitch sw = new MaterialSwitch(themedContext);
        sw.setChecked(checked);
        sw.setEnabled(enabled);
        if (outSwitch != null) outSwitch[0] = sw;
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (Boolean.TRUE.equals(sw.getTag())) return;
            if (!callback.onChanged(isChecked)) setSwitchCheckedQuietly(sw, !isChecked);
        });
        row.addView(sw);
        if (enabled) {
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> sw.toggle());
        }
        return row;
    }

    private static void setSwitchCheckedQuietly(MaterialSwitch sw, boolean checked) {
        if (sw == null) return;
        sw.setTag(Boolean.TRUE);
        sw.setChecked(checked);
        sw.setTag(null);
    }

    private ImageView createRowIcon(int resId, int tintColor) {
        ImageView icon = new ImageView(themedContext);
        icon.setImageDrawable(drawable(resId));
        icon.setImageTintList(ColorStateList.valueOf(tintColor));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return icon;
    }

    private void showMonospaceDialog(String title, String body) {
        TextView tv = makeText(body, 12, R.color.zp_on_surface);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(20), dp(12), dp(20), dp(12));
        ScrollView scroll = new ScrollView(themedContext);
        scroll.addView(tv);
        new MaterialAlertDialogBuilder(themedContext)
                .setTitle(title).setView(scroll).setPositiveButton(R.string.zp_close, null).show();
    }

    private List<ChipSpec> buildStatusChips(List<SelfCheckRegistry.SnapshotRow> rows) {
        Map<SelfCheckStatus, Integer> counts = new EnumMap<>(SelfCheckStatus.class);
        for (SelfCheckRegistry.SnapshotRow row : rows) counts.merge(SelfCheckStatus.of(row.status()), 1, Integer::sum);
        counts.remove(SelfCheckStatus.OTHER);
        List<ChipSpec> chips = new ArrayList<>();
        counts.forEach((status, count) -> {
            // Disabled is the least useful count, so it yields when the row is already full.
            if (status == SelfCheckStatus.DISABLED && chips.size() >= 3) return;
            chips.add(new ChipSpec(str(status.countRes, count), status.colorRes));
        });
        if (chips.isEmpty()) chips.add(new ChipSpec(str(R.string.zp_state_not_observed), R.color.zp_status_neutral));
        return chips;
    }

    private Map<String, SelfCheckRegistry.SnapshotRow> liveRowMap() {
        Map<String, SelfCheckRegistry.SnapshotRow> map = new HashMap<>();
        for (SelfCheckRegistry.SnapshotRow row : SelfCheckRegistry.snapshotRows()) map.put(row.feature(), row);
        return map;
    }

    private String runtimeModeLabel() {
        return ModuleUpdateUiCopy.modeLabel(themedContext.getResources(), ModuleUpdateStore.resolveHostMode());
    }

    private String frameworkDisplayName() {
        return str(FRAMEWORK_LABELS.getOrDefault(RuntimeMode.current().loader(), R.string.zp_runtime_framework_unknown));
    }

    private int loadedSnapshotVersion() {
        return HookConfig.isStandaloneEmbedded() ? HookConfig.loadedSnapshotModuleVersion() : 0;
    }

    private boolean isPublishedNotLoaded() {
        String publishedId = EmbeddedConfig.publishedSnapshotId(hostActivity);
        return HookConfig.isStandaloneEmbedded() && !publishedId.isEmpty() && !publishedId.equals(HookConfig.snapshotId());
    }

    private Map<String, String> loadedValuesForPending() {
        return HookConfig.isStandaloneEmbedded() ? HookConfig.loadedSnapshotValues() : Collections.emptyMap();
    }

    private static String joinLines(String first, String second) {
        return TextUtils.isEmpty(first) ? java.util.Objects.requireNonNullElse(second, "")
                : TextUtils.isEmpty(second) ? first : first + "\n" + second;
    }

    private TextView makeText(CharSequence text, int sp, int colorRes) {
        TextView tv = new TextView(themedContext);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color(colorRes));
        return tv;
    }

    private static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    private static LinearLayout.LayoutParams lp(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }
    private void toast(int resId) { Toast.makeText(themedContext, resId, Toast.LENGTH_SHORT).show(); }
    private void toast(String msg) { Toast.makeText(themedContext, msg, Toast.LENGTH_SHORT).show(); }

    private String str(int resId) { return themedContext.getString(resId); }
    private String str(int resId, Object... args) { return themedContext.getString(resId, args); }
    private int color(int resId) { return ContextCompat.getColor(themedContext, resId); }
    private Drawable drawable(int resId) { return ContextCompat.getDrawable(themedContext, resId); }
    private int dp(int value) { return Math.round(value * themedContext.getResources().getDisplayMetrics().density); }

    private int actionBarHeight() {
        TypedValue tv = new TypedValue();
        return themedContext.getTheme().resolveAttribute(android.R.attr.actionBarSize, tv, true)
                ? TypedValue.complexToDimensionPixelSize(tv.data, themedContext.getResources().getDisplayMetrics())
                : dp(56);
    }

    private Drawable backArrowDrawable() { return tintedNavDrawable(androidx.appcompat.R.drawable.abc_ic_ab_back_material); }
    private Drawable closeDrawable() { return tintedNavDrawable(androidx.appcompat.R.drawable.abc_ic_clear_material); }

    private Drawable tintedNavDrawable(int resId) {
        Drawable d = ContextCompat.getDrawable(themedContext, resId);
        if (d != null) {
            d = d.mutate();
            d.setTint(color(R.color.zp_on_surface));
        }
        return d;
    }

    /** Host Activity as base context with module resources/assets/loader layered on top. */
    private static final class EmbeddedThemedContext extends ContextThemeWrapper {
        private final Resources module;
        private Resources.Theme moduleTheme;
        private LayoutInflater inflater;

        EmbeddedThemedContext(Context host, Resources module, int themeResId) {
            super(host, themeResId);
            this.module = module;
        }

        @Override public Resources getResources() { return module; }
        @Override public AssetManager getAssets() { return module.getAssets(); }
        @Override public ClassLoader getClassLoader() { return InAppSettingsHost.class.getClassLoader(); }

        @Override
        public Resources.Theme getTheme() {
            if (moduleTheme == null) {
                moduleTheme = module.newTheme();
                moduleTheme.applyStyle(R.style.Theme_ZaloPatch, true);
            }
            return moduleTheme;
        }

        @Override
        public void setTheme(int resId) {
            moduleTheme = null;
            if (resId != 0 && resId != R.style.Theme_ZaloPatch) getTheme().applyStyle(resId, true);
        }

        @Override protected void onApplyThemeResource(Resources.Theme theme, int resId, boolean first) {}

        @Override
        public Object getSystemService(String name) {
            if (Context.LAYOUT_INFLATER_SERVICE.equals(name)) {
                if (inflater == null) {
                    LayoutInflater base = (LayoutInflater) super.getSystemService(name);
                    if (base == null) return null;
                    inflater = base.getContext() == this ? base : base.cloneInContext(this);
                }
                return inflater;
            }
            return super.getSystemService(name);
        }
    }
}
