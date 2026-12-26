package com.ez.zalopatch.xposed.features;

import org.json.JSONObject;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.MeItemClassifier;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.ZinstantRenderedText;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.UiOutcomeObserver;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpReflect;

public final class MeCleanupFeature extends Feature {
    private static final String FEATURE_ITEMS = "me_cleanup.items";
    private static final String FEATURE_VISIBLE_ROWS = "me_cleanup.visible_rows";
    private static final String FEATURE_QR_WALLET = "me_cleanup.qr_wallet";
    private static final String FEATURE_ZCLOUD = "me_cleanup.zcloud";
    private static final String FEATURE_ZSTYLE = "me_cleanup.zstyle";
    private static final String FEATURE_ZBUSINESS = "me_cleanup.zbusiness";
    private static final String FEATURE_REFRESH = "me_cleanup.refresh";
    /** Debug-only host acceptance probe; never registered in a normal process. */
    private static final String FEATURE_E2E = "me_cleanup.e2e";
    static final String E2E_ACTION = "com.ez.zalopatch.behave.ME_E2E";
    private static final String TAB_ME_CLASS = "com.zing.zalo.ui.maintab.me.TabMeView";
    private final AtomicBoolean loggedOnce = new AtomicBoolean(false);
    private final AtomicBoolean debugLoggedOnce = new AtomicBoolean(false);
    /** One hideable Me entry; its position in {@link #targets} is its HIDE_* reason minus one. */
    private static final class Target {
        final String feature;
        final String label;
        final String key;
        final AtomicBoolean reported = new AtomicBoolean(false);
        final UiOutcomeObserver outcome = new UiOutcomeObserver();

        Target(String feature, String label, String key) {
            this.feature = feature;
            this.label = label;
            this.key = key;
        }
    }

    private final List<Target> targets = List.of(
            new Target(FEATURE_QR_WALLET, "QR Wallet", "qr"),
            new Target(FEATURE_ZCLOUD, "zCloud", "zcloud"),
            new Target(FEATURE_ZSTYLE, "zStyle", "zstyle"),
            new Target(FEATURE_ZBUSINESS, "zBusiness", "zbusiness"));

    private Target target(int reason) {
        return targets.get(reason - 1);
    }

    private final java.util.Map<View, int[]> collapsedTemplates =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private final java.util.Map<View, Object> templateBinds =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private final Object e2eLock = new Object();
    private final java.util.ArrayList<E2eTemplateEvent> e2eEvents = new java.util.ArrayList<>();
    private final java.util.Map<View, E2eNativeBind> e2eNativeBinds =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private final Pattern e2eRunIdPattern = Pattern.compile("[a-zA-Z0-9-]{1,60}");
    private final android.os.Handler e2eHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private volatile boolean e2eDelayNextCallback;
    private Runnable e2eDelayedCallback;
    private E2eTemplateEvent e2eDelayedEvent;
    private java.lang.ref.WeakReference<View> e2eExclusiveView;
    private E2eNativeLifecycle e2eLifecycle;
    private boolean e2eLifecycleComplete;
    private boolean e2eLifecyclePassed;
    private boolean e2eLateReleaseRejected;
    private String e2eLifecycleError = "";
    private String e2eLifecycleBlocker = "";
    private String e2eActiveRunId = "";
    private long e2eArmGeneration;
    private long e2eRunGeneration;
    private long e2eRunDeadline;
    private JSONObject e2eLifecycleEvidence = new JSONObject();
    private boolean hideQrWallet;
    private boolean hideZCloud;
    private boolean hideZStyle;
    private boolean hideZBusiness;

    public MeCleanupFeature(ClassLoader classLoader) {
        super(classLoader);
    }

    @Override
    public String getFeatureName() {
        return "MeCleanup";
    }

    @Override
    public void doHook() throws Throwable {
        hideQrWallet = HookConfig.isEnabled(Tweaks.KEY_HIDE_QR_WALLET);
        hideZCloud = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZCLOUD);
        hideZStyle = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZSTYLE);
        hideZBusiness = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZBUSINESS);

        boolean[] hidden = {hideQrWallet, hideZCloud, hideZStyle, hideZBusiness};
        for (int i = 0; i < hidden.length; i++) {
            if (hidden[i]) SelfCheckRegistry.markInstalled(targets.get(i).feature, "TabMe cleanup rule", 1);
            else SelfCheckRegistry.markDisabled(targets.get(i).feature, targets.get(i).label);
        }

        boolean debugStarted = HookConfig.isDebugEnabled();
        if (!debugStarted) SelfCheckRegistry.markDisabled(FEATURE_E2E, "debug-only host acceptance");
        // Register before the all-toggles-off return so native OFF geometry is observable.
        boolean e2eProbeOk = debugStarted
                && runGuarded("Me E2E probe", FEATURE_E2E, E2E_ACTION, this::hookE2eProbe);
        if (hideZStyle || debugStarted) {
            String nativeLayoutMethod = schemaString("symbols.me.full_zinstant_predicate_method", "");
            TemplateInstall install = new TemplateInstall();
            if (hideZStyle && !nativeLayoutMethod.isEmpty()) {
                install.attempt("Native Me layout", tabMeClass() + "#" + nativeLayoutMethod,
                        () -> hookNativeMeLayout(nativeLayoutMethod));
            }
            if (!zStyleViewClass().isEmpty()) {
                install.attempt("zStyle TabMe view", zStyleViewClass(), this::hookZStyleView);
            } else if (!zStyleViewExclusive()) {
                install.attempt("Me template marker", "LayoutZinstantTabMe rendered marker",
                        this::hookGenericMeTemplate);
            }
            String owner = hideZStyle ? FEATURE_ZSTYLE : FEATURE_E2E;
            if (install.error != null) {
                SelfCheckRegistry.markStale(owner, install.errorTarget,
                        install.error.getClass().getSimpleName() + " " + install.error.getMessage());
            } else if (!install.target.isEmpty() && (hideZStyle || e2eProbeOk)) {
                SelfCheckRegistry.markInstalled(owner, install.target, 1);
            }
        }
        if (!hideQrWallet && !hideZCloud && !hideZStyle && !hideZBusiness) {
            SelfCheckRegistry.markDisabled(FEATURE_ITEMS, "TabMeView item filters");
            SelfCheckRegistry.markDisabled(FEATURE_REFRESH, "TabMe refresh hooks");
            SelfCheckRegistry.markDisabled(FEATURE_VISIBLE_ROWS, "TextView#setText");
            return;
        }
        runGuarded("Current TabMe builder", FEATURE_ITEMS, tabMeClass() + "#" + currentBuilderMethod(), this::hookCurrentTabMeBuilder);
        runGuarded("Visible TabMe rows", FEATURE_VISIBLE_ROWS,
                "TextView#setText", this::hookVisibleRowText);
        if (debugStarted) {
            runGuarded("Me behave replay", FEATURE_ITEMS, BEHAVE_ACTION, this::hookBehaveReplay);
        }
    }

    /** The zStyle routes share one self-check row: it shows the first failure, else the last success. */
    private final class TemplateInstall {
        Throwable error;
        String errorTarget = "";
        String target = "";

        void attempt(String label, String attempted, ThrowingRunnable hook) {
            try {
                hook.run();
                target = attempted;
                log(label + " installed");
            } catch (Throwable throwable) {
                if (error == null) {
                    error = throwable;
                    errorTarget = attempted;
                }
                log(label + " skipped: " + throwable.getClass().getSimpleName() + " " + throwable.getMessage());
            }
        }
    }

    /** Test-only replay action for debug-only headless TabMe verification. */
    static final String BEHAVE_ACTION = "com.ez.zalopatch.behave.ME_REPLAY";
    /** Last builder product, so the probe can replay classification without navigation. */
    private volatile java.util.List<?> lastBuiltItems;

    /**
     * Re-runs item classification on the cached builder product — the same pure path
     * the live hook drives — and reports kept/removed on the existing items row.
     * Session-only: no view or pref writes. Debug-started processes only, re-gated
     * per broadcast.
     */
    private void hookBehaveReplay() throws Throwable {
        onDebugBroadcast(BEHAVE_ACTION, intent -> {
            java.util.List<?> items = lastBuiltItems;
            if (items == null) {
                SelfCheckRegistry.markSuppressed(FEATURE_ITEMS, "behave:me", "items=none");
                return;
            }
            Object replayed = filterIfNeeded(new java.util.ArrayList<>(items));
            int kept = replayed instanceof java.util.List<?> list ? list.size() : 0;
            SelfCheckRegistry.markSuppressed(FEATURE_ITEMS, "behave:me",
                    "kept=" + kept + " removed=" + (items.size() - kept));
        });
    }

    /** Debug-only, bounded native observation. No host payload is persisted or fabricated. */
    private void hookE2eProbe() throws Throwable {
        onDebugBroadcast(E2E_ACTION, this::receiveE2e);
        // The runner restores this property. Read it once before Me observer hooks attach,
        // so eager native binds are recorded only for an explicit bounded debug run.
        String startupRunId = debugProperty("debug.zalopatch.e2e_run");
        if (debugPropertyEnabled() && e2eRunIdPattern.matcher(startupRunId).matches()) {
            e2eActiveRunId = startupRunId;
            touchE2eRun();
        }
    }

    private void receiveE2e(android.content.Intent intent) {
        String runId = intent.getStringExtra("run_id");
        String phase = intent.getStringExtra("phase");
        if (runId == null || !e2eRunIdPattern.matcher(runId).matches() || phase == null) return;
        if (!"snapshot".equals(phase) && !"arm_late_callback".equals(phase)
                && !"release_late_callback".equals(phase) && !"template_a_b_a".equals(phase)
                && !"reset".equals(phase) && !"cancel".equals(phase)) return;
        if (!e2eActiveRunId.isEmpty() && !e2eActiveRunId.equals(runId)) return;
        try {
            String detail;
            if ("reset".equals(phase)) {
                resetE2eState();
                e2eActiveRunId = runId;
                touchE2eRun();
                detail = "{\"reset\":true}";
            } else {
                if (!e2eObserving() || !runId.equals(e2eActiveRunId)) return;
                touchE2eRun();
                if ("cancel".equals(phase)) {
                    resetE2eState();
                    detail = "{\"cancelled\":true}";
                } else if ("arm_late_callback".equals(phase)) {
                    if (e2eLifecycle != null) return;
                    releaseE2eCallback();
                    final long generation = ++e2eArmGeneration;
                    e2eDelayNextCallback = true;
                    e2eLateReleaseRejected = false;
                    e2eHandler.postDelayed(() -> {
                        if (generation != e2eArmGeneration) return;
                        e2eDelayNextCallback = false;
                        releaseE2eCallback();
                    }, 8000);
                    detail = "{\"armed\":true}";
                } else if ("release_late_callback".equals(phase)) {
                    detail = releaseE2eCallback();
                } else if ("template_a_b_a".equals(phase)) {
                    startE2eNativeLifecycle(runId, phase);
                    return;
                } else {
                    detail = e2eSnapshot();
                }
            }
            SelfCheckRegistry.markSuppressed(FEATURE_E2E, "e2e:me:" + runId + ":" + phase, detail);
        } catch (Throwable failure) {
            SelfCheckRegistry.markStatus(FEATURE_E2E, "failed", "e2e:me:" + runId + ":" + phase,
                    "", failure.getClass().getSimpleName());
        }
    }

    private void touchE2eRun() {
        e2eRunDeadline = android.os.SystemClock.elapsedRealtime() + 60000;
        final long generation = ++e2eRunGeneration;
        e2eHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (generation != e2eRunGeneration) return;
                if (!debugPropertyEnabled() || android.os.SystemClock.elapsedRealtime() >= e2eRunDeadline) {
                    resetE2eState();
                } else {
                    e2eHandler.postDelayed(this, 500);
                }
            }
        }, 500);
    }

    private void resetE2eState() {
        e2eActiveRunId = "";
        e2eRunGeneration++;
        e2eArmGeneration++;
        e2eDelayNextCallback = false;
        E2eNativeLifecycle lifecycle = e2eLifecycle;
        e2eLifecycle = null;
        if (lifecycle != null) lifecycle.cancel();
        releaseE2eCallback();
        synchronized (e2eLock) {
            e2eEvents.clear();
            e2eNativeBinds.clear();
        }
        e2eExclusiveView = null;
        e2eLifecycleComplete = false;
        e2eLifecyclePassed = false;
        e2eLateReleaseRejected = false;
        e2eLifecycleError = "";
        e2eLifecycleBlocker = "";
        e2eLifecycleEvidence = new JSONObject();
    }

    private String releaseE2eCallback() {
        Runnable callback = e2eDelayedCallback;
        E2eTemplateEvent event = e2eDelayedEvent;
        e2eDelayedCallback = null;
        e2eDelayedEvent = null;
        if (callback == null || event == null) return "{\"pending\":false,\"guard_rejected\":false}";
        callback.run();
        e2eLateReleaseRejected = event.callbackCompleted && event.bindingRejected;
        return "{\"pending\":true,\"guard_rejected\":" + e2eLateReleaseRejected + "}";
    }

    private String e2eSnapshot() throws org.json.JSONException {
        View view = null;
        synchronized (e2eLock) {
            for (int i = e2eEvents.size() - 1; i >= 0; i--) {
                E2eTemplateEvent event = e2eEvents.get(i);
                if (event.zstyle && event.binding == templateBinds.get(event.template)
                        && (meTemplateWrapper(event.template) == event.wrapper
                            || event.template == event.wrapper && isFullMeSection(event.template))
                        && event.wrapper.isAttachedToWindow()) {
                    view = event.wrapper;
                    break;
                }
            }
        }
        if (e2eExclusiveView != null && e2eExclusiveView.get() != null
                && e2eExclusiveView.get().isAttachedToWindow()) view = e2eExclusiveView.get();
        JSONObject result = new JSONObject();
        result.put("zstyle_marker", view != null);
        result.put("hide_zstyle", hideZStyle);
        result.put("collapsed", view != null && view.getVisibility() == View.GONE && height(view) == 0);
        result.put("height", height(view));
        result.put("measured_height", view == null ? -1 : view.getHeight());
        result.put("visibility", view == null ? -1 : view.getVisibility());
        result.put("shown", view != null && view.isShown());
        result.put("attached", view != null && view.isAttachedToWindow());
        result.put("template_a_b_a", e2eLifecycleComplete && e2eLifecyclePassed);
        result.put("late_callback_rejected", e2eLateReleaseRejected);
        result.put("lifecycle_complete", e2eLifecycleComplete);
        result.put("lifecycle_passed", e2eLifecyclePassed);
        result.put("lifecycle_error", e2eLifecycleError);
        result.put("lifecycle_blocker", e2eLifecycleBlocker);
        result.put("evidence", e2eLifecycleEvidence);
        return result.toString();
    }

    private static int height(View view) {
        return view == null || view.getLayoutParams() == null ? Integer.MIN_VALUE : view.getLayoutParams().height;
    }

    private static final class E2eTemplateEvent {
        final View template;
        final View wrapper;
        final boolean zstyle;
        final String knownMarker;
        final E2eNativeBind nativeBind;
        final Object binding;
        final int nativeVisibility;
        final int nativeHeight;
        boolean callbackCompleted;
        boolean bindingRejected;
        boolean currentCallbackApplied;

        E2eTemplateEvent(View template, View wrapper, String rendered, E2eNativeBind nativeBind, Object binding) {
            this.template = template;
            this.wrapper = wrapper;
            this.zstyle = containsZStyleMarker(rendered);
            this.knownMarker = knownNonZstyleMarker(rendered);
            this.nativeBind = nativeBind;
            this.binding = binding;
            nativeVisibility = wrapper.getVisibility();
            nativeHeight = height(wrapper);
        }
    }

    private static String knownNonZstyleMarker(String rendered) {
        return MeItemClassifier.knownNonZstyleMarker(meAnchors().rules, rendered);
    }

    private static final class E2eNativeBind {
        final Method method;
        final Object[] args;
        final int priorVisibility;
        final int priorHeight;
        final int restoredVisibility;
        final int restoredHeight;
        final boolean restoredCollapse;

        E2eNativeBind(Method method, Object[] args, View wrapper, int[] prior) {
            this.method = method;
            this.args = args.clone();
            priorVisibility = prior == null ? -1 : prior[0];
            priorHeight = prior == null ? Integer.MIN_VALUE : prior[1];
            restoredVisibility = wrapper.getVisibility();
            restoredHeight = height(wrapper);
            restoredCollapse = prior != null;
        }

        void replay(View template) throws ReflectiveOperationException {
            if (!method.getDeclaringClass().isInstance(template)) throw new IllegalArgumentException("incompatible_native_payload");
            method.setAccessible(true);
            method.invoke(template, args.clone());
        }
    }

    /** Replays captured native F payloads on A's real wrapper. B must have a known non-zStyle marker. */
    private void startE2eNativeLifecycle(String runId, String phase) throws org.json.JSONException {
        if (e2eLifecycle != null) return;
        E2eTemplateEvent a = null;
        E2eTemplateEvent b = null;
        synchronized (e2eLock) {
            for (E2eTemplateEvent event : e2eEvents) {
                if (event.nativeBind == null) continue;
                if (event.zstyle && event.binding == templateBinds.get(event.template)
                        && meTemplateWrapper(event.template) == event.wrapper) a = event;
                else if (!event.knownMarker.isEmpty()) b = event;
            }
        }
        String target = "e2e:me:" + runId + ":" + phase;
        e2eLifecycleComplete = false;
        e2eLifecyclePassed = false;
        e2eLifecycleError = "";
        e2eLifecycleBlocker = "";
        e2eLifecycleEvidence = new JSONObject();
        if (!hideZStyle || a == null || b == null || !a.wrapper.isAttachedToWindow()) {
            e2eLifecycleComplete = true;
            e2eLifecycleBlocker = !hideZStyle ? "hide_zstyle_required" :
                    a == null ? "native_zstyle_payload_unavailable" :
                    b == null ? "known_non_zstyle_native_payload_unavailable" : "native_a_wrapper_detached";
            SelfCheckRegistry.markSuppressed(FEATURE_E2E, target, e2eSnapshot());
            return;
        }
        releaseE2eCallback();
        e2eDelayNextCallback = false;
        e2eLifecycle = new E2eNativeLifecycle(a, b, runId, target);
        e2eLifecycle.run();
    }

    private final class E2eNativeLifecycle implements Runnable {
        final E2eTemplateEvent originalA;
        final E2eTemplateEvent originalB;
        final String runId;
        final String target;
        final long deadline = android.os.SystemClock.elapsedRealtime() + 8000;
        int step;
        Object priorBinding;
        E2eTemplateEvent currentA;
        E2eTemplateEvent heldA;
        E2eTemplateEvent currentB;
        E2eNativeBind directRestoration;
        int bVisibility;
        int bHeight;
        int bMeasuredHeight;
        boolean changed;
        boolean finished;

        E2eNativeLifecycle(E2eTemplateEvent a, E2eTemplateEvent b, String runId, String target) {
            originalA = a;
            originalB = b;
            this.runId = runId;
            this.target = target;
        }

        @Override public void run() {
            if (finished) return;
            if (!e2eObserving() || !runId.equals(e2eActiveRunId)) { cancel(); return; }
            try {
                if (!originalA.wrapper.isAttachedToWindow()
                        || meTemplateWrapper(originalA.template) != originalA.wrapper) {
                    finish("native_a_wrapper_changed"); return;
                }
                if (step == 0) {
                    priorBinding = templateBinds.get(originalA.template);
                    changed = true;
                    originalA.nativeBind.replay(originalA.template);
                    step = 1;
                } else if (step == 1) {
                    currentA = freshEvent(true, priorBinding);
                    if (currentA != null && currentA.callbackCompleted) {
                        if (!currentA.currentCallbackApplied || originalA.wrapper.getVisibility() != View.GONE
                                || height(originalA.wrapper) != 0) { finish("current_a_callback_did_not_collapse"); return; }
                        priorBinding = currentA.binding;
                        // First exercise B directly from collapsed A. Holding another A first
                        // would restore A-to-A geometry and leave A-to-B restoration untested.
                        originalB.nativeBind.replay(originalA.template);
                        step = 2;
                    }
                } else if (step == 2) {
                    E2eTemplateEvent directB = freshEvent(false, priorBinding);
                    if (directB != null && directB.callbackCompleted && originalA.wrapper.getHeight() > 0) {
                        directRestoration = directB.nativeBind;
                        if (directRestoration == null || !directRestoration.restoredCollapse
                                || directRestoration.priorVisibility != View.VISIBLE
                                || directRestoration.priorHeight == 0 || directRestoration.priorHeight == Integer.MIN_VALUE
                                || directRestoration.restoredVisibility != directRestoration.priorVisibility
                                || directRestoration.restoredHeight != directRestoration.priorHeight
                                || !directB.knownMarker.equals(originalB.knownMarker)
                                || originalA.wrapper.getVisibility() != View.VISIBLE || height(originalA.wrapper) == 0) {
                            finish("direct_a_to_b_geometry_restore_mismatch"); return;
                        }
                        priorBinding = directB.binding;
                        originalA.nativeBind.replay(originalA.template);
                        step = 3;
                    }
                } else if (step == 3) {
                    currentA = freshEvent(true, priorBinding);
                    if (currentA != null && currentA.callbackCompleted) {
                        if (!currentA.currentCallbackApplied || originalA.wrapper.getVisibility() != View.GONE
                                || height(originalA.wrapper) != 0) { finish("reused_a_callback_did_not_collapse"); return; }
                        priorBinding = currentA.binding;
                        e2eDelayNextCallback = true;
                        originalA.nativeBind.replay(originalA.template);
                        step = 4;
                    }
                } else if (step == 4) {
                    if (e2eDelayedEvent != null && e2eDelayedEvent.template == originalA.template) {
                        heldA = e2eDelayedEvent;
                        if (heldA.binding == priorBinding || heldA.callbackCompleted) { finish("native_a_callback_not_held"); return; }
                        priorBinding = heldA.binding;
                        originalB.nativeBind.replay(originalA.template);
                        step = 5;
                    }
                } else if (step == 5) {
                    currentB = freshEvent(false, priorBinding);
                    if (currentB != null && currentB.callbackCompleted && originalA.wrapper.getHeight() > 0) {
                        E2eNativeBind bind = heldA.nativeBind;
                        if (bind == null || !bind.restoredCollapse || bind.priorVisibility != View.VISIBLE
                                || bind.priorHeight == 0 || bind.priorHeight == Integer.MIN_VALUE
                                || bind.restoredVisibility != bind.priorVisibility || bind.restoredHeight != bind.priorHeight) {
                            finish("native_a_geometry_restore_mismatch"); return;
                        }
                        bVisibility = originalA.wrapper.getVisibility();
                        bHeight = height(originalA.wrapper);
                        bMeasuredHeight = originalA.wrapper.getHeight();
                        if (!currentB.knownMarker.equals(originalB.knownMarker) || currentB.bindingRejected
                                || bVisibility != View.VISIBLE || bHeight == 0
                                || bVisibility != currentB.nativeVisibility || bHeight != currentB.nativeHeight) {
                            finish("native_b_geometry_restore_mismatch"); return;
                        }
                        releaseE2eCallback();
                        if (!heldA.callbackCompleted || !heldA.bindingRejected
                                || originalA.wrapper.getVisibility() != bVisibility || height(originalA.wrapper) != bHeight) {
                            finish("stale_a_callback_changed_native_b"); return;
                        }
                        priorBinding = currentB.binding;
                        originalA.nativeBind.replay(originalA.template);
                        step = 6;
                    }
                } else if (step == 6) {
                    E2eTemplateEvent finalA = freshEvent(true, priorBinding);
                    if (finalA != null && finalA.callbackCompleted) {
                        if (!finalA.currentCallbackApplied || originalA.wrapper.getVisibility() != View.GONE
                                || height(originalA.wrapper) != 0) { finish("final_a_callback_did_not_collapse"); return; }
                        e2eLifecycleEvidence.put("same_wrapper", true);
                        e2eLifecycleEvidence.put("b_marker", currentB.knownMarker);
                        e2eLifecycleEvidence.put("native_visibility", directRestoration.priorVisibility);
                        e2eLifecycleEvidence.put("native_height", directRestoration.priorHeight);
                        e2eLifecycleEvidence.put("restored_visibility", directRestoration.restoredVisibility);
                        e2eLifecycleEvidence.put("restored_height", directRestoration.restoredHeight);
                        e2eLifecycleEvidence.put("b_visibility", bVisibility);
                        e2eLifecycleEvidence.put("b_height", bHeight);
                        e2eLifecycleEvidence.put("b_measured_height", bMeasuredHeight);
                        e2eLifecycleEvidence.put("native_restoration_verified", true);
                        e2eLifecycleEvidence.put("direct_a_to_b_verified", true);
                        e2eLifecycleEvidence.put("current_callback_applied", true);
                        e2eLifecycleEvidence.put("stale_callback_rejected", true);
                        e2eLifecyclePassed = true;
                        finish(""); return;
                    }
                }
                if (android.os.SystemClock.elapsedRealtime() >= deadline) { finish("native_rebind_timeout_step_" + step); return; }
                e2eHandler.postDelayed(this, 50);
            } catch (Throwable failure) {
                finish("native_rebind_exception_" + failure.getClass().getSimpleName());
            }
        }

        private E2eTemplateEvent freshEvent(boolean zstyle, Object previous) {
            synchronized (e2eLock) {
                for (int i = e2eEvents.size() - 1; i >= 0; i--) {
                    E2eTemplateEvent event = e2eEvents.get(i);
                    if (event.template == originalA.template && event.wrapper == originalA.wrapper
                            && event.binding != previous && event.binding == templateBinds.get(event.template)) {
                        return event.zstyle == zstyle ? event : null;
                    }
                }
            }
            return null;
        }

        void cancel() {
            if (finished) return;
            finished = true;
            e2eHandler.removeCallbacks(this);
            e2eDelayNextCallback = false;
            if (changed) {
                try { originalA.nativeBind.replay(originalA.template); }
                catch (Throwable ignored) { /* Recovery restarts Zalo after probe cancellation. */ }
            }
            releaseE2eCallback();
            if (e2eLifecycle == this) e2eLifecycle = null;
        }

        private void finish(String error) {
            if (finished) return;
            if (!error.isEmpty()) cancel();
            else {
                finished = true;
                e2eHandler.removeCallbacks(this);
                e2eDelayNextCallback = false;
                releaseE2eCallback();
                e2eLifecycle = null;
            }
            e2eLifecycleError = error;
            e2eLifecycleComplete = true;
            try { SelfCheckRegistry.markSuppressed(FEATURE_E2E, target, e2eSnapshot()); }
            catch (org.json.JSONException ignored) { }
        }
    }

    private static boolean debugPropertyEnabled() {
        return com.ez.zalopatch.SystemProps.getBooleanFlag("debug.zalopatch");
    }

    private static String debugProperty(String key) {
        return com.ez.zalopatch.SystemProps.get(key, "");
    }

    private void hookCurrentTabMeBuilder() throws Throwable {
        Class<?> tabMeClass = XpReflect.findClass(tabMeClass(), classLoader);
        int hooked = XpHooks.hookAllMethods(FEATURE_ITEMS, tabMeClass, currentBuilderMethod(),
                (XpHooks.After) param -> {
                if (param.getResult() instanceof java.util.List) {
                    lastBuiltItems = (java.util.List<?>) param.getResult();
                }
                Object filtered = filterIfNeeded(param.getResult());
                if (filtered != param.getResult()) {
                    param.setResult(filtered);
                }
                }).size();
        if (hooked == 0) {
            throw new NoSuchMethodError(tabMeClass() + "#" + currentBuilderMethod());
        }
        if (hideQrWallet || hideZCloud || hideZStyle || hideZBusiness) {
            SelfCheckRegistry.markInstalled(FEATURE_REFRESH,
                    tabMeClass() + "#" + currentBuilderMethod(), hooked);
        }
    }

    private void hookVisibleRowText() {
        XpHooks.hookAllMethods(FEATURE_VISIBLE_ROWS, TextView.class, "setText",
                (XpHooks.After) param -> {
                if (!(param.thisObject instanceof TextView)) {
                    return;
                }
                TextView textView = (TextView) param.thisObject;
                int reason = visibleTextHideReason(String.valueOf(textView.getText()));
                if (reason == HIDE_NONE) {
                    return;
                }
                hideVisibleTextRow(textView, reason);
                textView.post(() -> hideVisibleTextRow(textView, reason));
                });
    }

    private void hookZStyleView() throws Throwable {
        Class<?> viewClass = XpReflect.findClass(zStyleViewClass(), classLoader);
        int hooked = XpHooks.hookAllConstructors(hideZStyle ? FEATURE_ZSTYLE : FEATURE_E2E, viewClass, null,
                param -> {
                if (!(param.thisObject instanceof View)) return;
                View view = (View) param.thisObject;
                if (hideZStyle) {
                    target(HIDE_ZSTYLE).outcome.afterBind(FEATURE_ZSTYLE, "me_exclusive", view, () -> true);
                    collapseZStyleView(view);
                }
                view.post(() -> {
                    if (hideZStyle) collapseZStyleView(view);
                    if (e2eObserving()) e2eExclusiveView = new java.lang.ref.WeakReference<>(view);
                });
                }).size();
        if (hooked == 0) throw new NoSuchMethodError(zStyleViewClass() + "#<init>");
    }

    /**
     * Resolves the rotated two-argument Zinstant template bind method on
     * {@code ZaloZinstantCommonLayout}. Excludes exception callbacks, setters,
     * synthetic/bridge methods, and primitive/String parameters; zero or multiple
     * matches fail closed.
     */
    static Method findTemplateBindMethod(Class<?> layoutClass) throws NoSuchMethodException {
        if (layoutClass == null) {
            throw new NoSuchMethodException("ZaloZinstantCommonLayout missing");
        }
        Method found = null;
        for (Method candidate : layoutClass.getDeclaredMethods()) {
            int modifiers = candidate.getModifiers();
            if (java.lang.reflect.Modifier.isStatic(modifiers)
                    || candidate.isSynthetic() || candidate.isBridge()
                    || candidate.getReturnType() != Void.TYPE
                    || candidate.getName().startsWith("set")) {
                continue;
            }
            Class<?>[] params = candidate.getParameterTypes();
            if (params.length != 2) {
                continue;
            }
            if (!isTemplateBindParam(params[0]) || !isTemplateBindParam(params[1])) {
                continue;
            }
            if (found != null) {
                throw new NoSuchMethodException("ambiguous template bind method on "
                        + layoutClass.getName() + ": " + found.getName()
                        + ", " + candidate.getName());
            }
            found = candidate;
        }
        if (found == null) {
            throw new NoSuchMethodException("template bind method missing on "
                    + layoutClass.getName());
        }
        return found;
    }

    private static boolean isTemplateBindParam(Class<?> type) {
        return type != null && !type.isPrimitive() && !type.isArray()
                && type != String.class && type != Object.class
                && !Throwable.class.isAssignableFrom(type);
    }

    private void hookGenericMeTemplate() throws Throwable {
        Class<?> layout = XpReflect.findClass("com.zing.zalo.zinstant.ZaloZinstantCommonLayout", classLoader);
        String owner = hideZStyle ? FEATURE_ZSTYLE : FEATURE_E2E;
        Method bindMethod = findTemplateBindMethod(layout);
        XpHooks.hookMethod(owner, bindMethod, (XpHooks.Before) param -> {
            View wrapper = meTemplateWrapper(param.thisObject);
            if (wrapper == null) return;
            templateBinds.put((View) param.thisObject, new Object());
            int[] prior = e2eObserving() ? collapsedTemplates.get(wrapper) : null;
            if (prior != null) prior = prior.clone();
            restoreMeTemplate(wrapper);
            if (e2eObserving() && param.method instanceof Method) {
                e2eNativeBinds.put((View) param.thisObject,
                        new E2eNativeBind((Method) param.method, param.args, wrapper, prior));
            }
        });
        int rootHooked = XpHooks.hookAllMethods(owner, layout, "setZinstantRootView", (XpHooks.After) param -> {
            // The full-screen canvas contains the profile as well as promotions. Observe
            // it for OFF acceptance, but never collapse it as a dedicated zStyle card.
            if (param.thisObject instanceof View && isFullMeSection((View) param.thisObject)) {
                if (hideZStyle && param.args.length > 0 && param.args[0] != null) {
                    observeZstyleTemplate((View) param.thisObject, (View) param.thisObject,
                            param.args[0], "me_full_zinstant");
                }
                if (e2eObserving() && param.args.length > 0 && param.args[0] != null) {
                    View section = (View) param.thisObject;
                    Object binding = new Object();
                    templateBinds.put(section, binding);
                    E2eTemplateEvent event = new E2eTemplateEvent(section, section,
                            ZinstantRenderedText.read(param.args[0]), null, binding);
                    event.callbackCompleted = true;
                    synchronized (e2eLock) {
                        e2eEvents.add(event);
                        while (e2eEvents.size() > 32) e2eEvents.remove(0);
                    }
                }
                return;
            }
            View wrapper = meTemplateWrapper(param.thisObject);
            if (wrapper == null || param.args.length == 0 || param.args[0] == null) return;
            View template = (View) param.thisObject;
            Object renderedRoot = param.args[0];
            if (hideZStyle) observeZstyleTemplate(template, wrapper, renderedRoot, "me_template");
            Object binding = templateBinds.get(template);
            E2eTemplateEvent captured = null;
            if (e2eObserving()) {
                String rendered = "";
                try { rendered = ZinstantRenderedText.read(renderedRoot); }
                catch (RuntimeException ignored) { }
                captured = new E2eTemplateEvent(template, wrapper, rendered, e2eNativeBinds.get(template), binding);
                synchronized (e2eLock) {
                    e2eEvents.add(captured);
                    while (e2eEvents.size() > 32) e2eEvents.remove(0);
                }
            }
            final E2eTemplateEvent event = captured;
            // OFF mode adds only a bounded debug observation and never changes geometry.
            Runnable callback = () -> {
                try {
                    if (templateBinds.get(template) != binding || meTemplateWrapper(template) != wrapper) {
                        if (event != null && e2eObserving()) event.bindingRejected = true;
                        return;
                    }
                    if (!hideZStyle) return;
                    String rendered = "";
                    try {
                        Object tree = template.getClass().getMethod("getZinstantRootTree").invoke(template);
                        if (tree != renderedRoot) return;
                        rendered = ZinstantRenderedText.read(tree);
                    } catch (ReflectiveOperationException | RuntimeException ignored) {
                        // A changed host tree leaves the shared template visible.
                    }
                    if (!containsZStyleMarker(visibleText(wrapper)) && !containsZStyleMarker(rendered)) {
                        restoreMeTemplate(wrapper);
                        return;
                    }
                    ViewGroup.LayoutParams params = wrapper.getLayoutParams();
                    if (!collapsedTemplates.containsKey(wrapper)) {
                        collapsedTemplates.put(wrapper, new int[]{wrapper.getVisibility(),
                                params == null ? ViewGroup.LayoutParams.WRAP_CONTENT : params.height});
                    }
                    HostViews.collapse(wrapper);
                    if (event != null && e2eObserving()) event.currentCallbackApplied = true;
                    reportSuppressed(HIDE_ZSTYLE, "LayoutZinstantTabMe rendered marker", "zstyle=1");
                } finally {
                    if (event != null && e2eObserving()) event.callbackCompleted = true;
                }
            };
            if (event != null && event.zstyle && hideZStyle && e2eObserving() && e2eDelayNextCallback) {
                e2eDelayNextCallback = false;
                e2eDelayedCallback = callback;
                e2eDelayedEvent = event;
                return;
            }
            if (hideZStyle || event != null) wrapper.post(callback);
        }).size();
        if (rootHooked == 0) {
            throw new NoSuchMethodException(layout.getName() + "#setZinstantRootView");
        }
    }

    private void observeZstyleTemplate(View template, View wrapper, Object root, String route) {
        target(HIDE_ZSTYLE).outcome.afterBind(FEATURE_ZSTYLE, route, wrapper, () -> {
            if (!(isFullMeSection(template) && template == wrapper)
                    && meTemplateWrapper(template) != wrapper) return false;
            try {
                Object current = template.getClass().getMethod("getZinstantRootTree").invoke(template);
                return current == root && containsZStyleMarker(ZinstantRenderedText.read(current));
            } catch (ReflectiveOperationException | RuntimeException unavailable) { return false; }
        });
    }

    private void hookNativeMeLayout(String methodName) throws Throwable {
        Class<?> tabMe = XpReflect.findClass(tabMeClass(), classLoader);
        Method predicate = tabMe.getDeclaredMethod(methodName);
        if (predicate.getReturnType() != boolean.class
                || java.lang.reflect.Modifier.isStatic(predicate.getModifiers())) {
            throw new NoSuchMethodException("native Me layout predicate shape");
        }
        // The host's native renderer keeps separate promotional cards and ordinary rows.
        // Existing item and rendered-marker filters then remove only their requested targets.
        XpHooks.hookMethod(FEATURE_ZSTYLE, predicate, (XpHooks.After) param -> {
            if (Boolean.TRUE.equals(param.getResult())) param.setResult(false);
        });
    }

    private static boolean isFullMeSection(View view) {
        return "com.zing.zalo.ui.maintab.tabmefullzinstant.TabMeZinstantSection"
                .equals(view.getClass().getName());
    }

    private void restoreMeTemplate(View wrapper) {
        int[] prior = wrapper == null ? null : collapsedTemplates.remove(wrapper);
        if (prior == null) return;
        wrapper.setVisibility(prior[0]);
        ViewGroup.LayoutParams params = wrapper.getLayoutParams();
        if (params != null) {
            params.height = prior[1];
            wrapper.setLayoutParams(params);
        }
    }

    private static View meTemplateWrapper(Object value) {
        if (!(value instanceof View) || !"com.zing.zalo.uicontrol.zinstant.ZinstantTabMeItem"
                .equals(value.getClass().getName())) return null;
        return HostViews.ancestor((View) value, 8, parent ->
                "com.zing.zalo.ui.maintab.me.LayoutZinstantTabMe".equals(parent.getClass().getName()));
    }

    private void collapseZStyleView(View view) {
        HostViews.collapse(view);
        if (e2eObserving()) e2eExclusiveView = new java.lang.ref.WeakReference<>(view);
        reportSuppressed(HIDE_ZSTYLE, zStyleViewClass(), "zstyle=1");
    }

    private boolean e2eObserving() {
        return !e2eActiveRunId.isEmpty() && debugPropertyEnabled()
                && android.os.SystemClock.elapsedRealtime() < e2eRunDeadline;
    }

    private void hideVisibleTextRow(TextView textView, int reason) {
        if (!hasAncestorClass(textView, tabMeClass())) {
            return;
        }
        View row = findClickableAncestor(textView);
        if (row == null) return;
        target(reason).outcome.afterBind(target(reason).feature, "me_text_row", row,
                () -> hasAncestorClass(textView, tabMeClass()) && findClickableAncestor(textView) == row
                        && visibleTextHideReason(String.valueOf(textView.getText())) == reason);
        if (row.getVisibility() == View.GONE) return;
        HostViews.collapse(row);
        reportSuppressed(reason, "TabMe visible text", target(reason).key + "=1");
    }

    private static boolean hasAncestorClass(View view, String className) {
        return view != null && className != null && !className.isEmpty() && HostViews.ancestor(
                view, 24, parent -> className.equals(parent.getClass().getName())) != null;
    }

    /**
     * Item identity without a mapped item class: classes observed as products of the
     * hooked builder are exact; otherwise an item-shape predicate (Zalo class with a
     * String field plus an int/enum field, matching id+title+summary structure).
     */
    private static final java.util.Set<String> OBSERVED_ITEM_CLASSES =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    /**
     * Per-process Me anchors + resolved handles. Schema names, ids, and marker lists are
     * read once; per-item reflection then uses cached handles. The overlay is adopted
     * before features hook, so these are stable for the process.
     */
    private static final Object ME_ANCHORS_LOCK = new Object();
    private static volatile MeAnchors ME_ANCHORS;
    private static final java.util.Map<String, Boolean> ME_SHAPES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, Field[]> ME_STRING_FIELDS =
            new java.util.concurrent.ConcurrentHashMap<>();

    private record MeAnchors(String idField, String idValueField, String titleField, String summaryField,
            MeItemClassifier.Rules rules) {
        static MeAnchors read() {
            return new MeAnchors(
                    schemaString("symbols.me.setting_id_field"),
                    schemaString("symbols.me.setting_id_value_field"),
                    schemaString("symbols.me.setting_title_field"),
                    schemaString("symbols.me.setting_summary_field"),
                    new MeItemClassifier.Rules(
                            itemId("symbols.me.qr_wallet_item_id"), itemId("symbols.me.zcloud_item_id"),
                            markers("zstyle", MeItemClassifier.DEFAULT_ZSTYLE_MARKERS),
                            markers("qr_wallet", MeItemClassifier.DEFAULT_QR_WALLET_MARKERS),
                            markers("zcloud", MeItemClassifier.DEFAULT_ZCLOUD_MARKERS),
                            markers("zbusiness", MeItemClassifier.DEFAULT_ZBUSINESS_MARKERS)));
        }

        private static int itemId(String path) {
            return SymbolSchema.integer(HookConfig.resolveModuleContextForHooks(), path, -1);
        }

        private static List<String> markers(String target, String... fallback) {
            return SymbolSchema.strings(HookConfig.resolveModuleContextForHooks(),
                    "features.me_cleanup." + target + ".text_markers", fallback);
        }
    }

    private static MeAnchors meAnchors() {
        MeAnchors cached = ME_ANCHORS;
        if (cached == null) {
            synchronized (ME_ANCHORS_LOCK) {
                cached = ME_ANCHORS;
                if (cached == null) {
                    cached = MeAnchors.read();
                    ME_ANCHORS = cached;
                }
            }
        }
        return cached;
    }

    private static boolean meShape(Class<?> clazz) {
        return clazz != null && ME_SHAPES.computeIfAbsent(clazz.getName(), name -> hasItemShape(clazz));
    }

    private static Field[] meStringFields(Class<?> clazz) {
        if (clazz == null) {
            return new Field[0];
        }
        return ME_STRING_FIELDS.computeIfAbsent(clazz.getName(), name -> {
            List<Field> strings = new ArrayList<>();
            XpReflect.anyInstanceField(clazz, field -> {
                if (field.getType() == String.class) {
                    field.setAccessible(true);
                    strings.add(field);
                }
                return false;
            });
            return strings.toArray(new Field[0]);
        });
    }

    private static void recordObservedItems(List<?> items) {
        if (items == null) {
            return;
        }
        for (Object item : items) {
            if (item != null) {
                OBSERVED_ITEM_CLASSES.add(item.getClass().getName());
            }
        }
    }

    private static boolean isObservedOrShapedItem(Object item) {
        if (item == null) {
            return false;
        }
        if (OBSERVED_ITEM_CLASSES.contains(item.getClass().getName())) {
            return true;
        }
        return meShape(item.getClass());
    }

    private static boolean hasItemShape(Class<?> clazz) {
        if (clazz == null || clazz.isPrimitive() || clazz.isArray()) {
            return false;
        }
        String name = clazz.getName();
        if (name.startsWith("java.") || name.startsWith("javax.")
                || name.startsWith("android.") || name.startsWith("androidx.")
                || name.startsWith("kotlin.")) {
            return false;
        }
        boolean[] seen = new boolean[2];
        XpReflect.anyInstanceField(clazz, field -> {
            Class<?> type = field.getType();
            if (type == String.class) seen[0] = true;
            else if (type == Integer.TYPE || type == Integer.class || type.isEnum()) seen[1] = true;
            return false;
        });
        return seen[0] && seen[1];
    }

    /**
     * All String field values of an item, for marker matching when the title and
     * summary field names are unmapped. Reads are fail-soft per field.
     */
    private static String allItemStrings(Object item) {
        if (item == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (Field field : meStringFields(item.getClass())) {
            try {
                Object value = field.get(item);
                if (value != null) {
                    text.append(value).append(' ');
                }
            } catch (Throwable ignored) {
            }
        }
        return text.toString();
    }

    private Object filterIfNeeded(Object value) {
        if (!(value instanceof List)) {
            return value;
        }
        List<?> originalItems = (List<?>) value;
        recordObservedItems(originalItems);
        logDebugItems(originalItems);
        List<Object> filteredItems = new ArrayList<>(originalItems.size());
        int[] removedByTarget = new int[targets.size()];
        for (Object item : originalItems) {
            int reason = hideReason(item, hideQrWallet, hideZCloud, hideZStyle, hideZBusiness);
            if (reason == HIDE_NONE) filteredItems.add(item);
            else removedByTarget[reason - 1]++;
        }
        int removed = originalItems.size() - filteredItems.size();
        if (removed > 0 && loggedOnce.compareAndSet(false, true)) {
            log("TabMe items filtered -> kept=" + filteredItems.size() + ", removed=" + removed);
        }
        for (int i = 0; i < removedByTarget.length; i++) {
            if (removedByTarget[i] > 0) {
                reportSuppressed(i + 1, "TabMe item list", "kept=" + filteredItems.size() + " removed=" + removed
                        + " " + targets.get(i).key + "=" + removedByTarget[i]);
            }
        }
        return removed > 0 ? filteredItems : value;
    }

    private void reportSuppressed(int reason, String target, String detail) {
        if (target(reason).reported.compareAndSet(false, true)) {
            SelfCheckRegistry.markSuppressed(target(reason).feature, target, detail);
        }
    }

    private int visibleTextHideReason(String text) {
        return MeItemClassifier.classifyVisibleText(
                meAnchors().rules, text, hideQrWallet, hideZCloud, hideZStyle, hideZBusiness);
    }

    private static View findClickableAncestor(View view) {
        return HostViews.ancestor(view, 8, View::isClickable);
    }

    private static String visibleText(View view) {
        StringBuilder builder = new StringBuilder();
        collectVisibleText(view, builder);
        return builder.toString();
    }

    private static void collectVisibleText(View view, StringBuilder builder) {
        if (view.getVisibility() != View.VISIBLE) {
            return;
        }
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null && text.length() > 0) {
                if (builder.length() > 0) {
                    builder.append(' ');
                }
                builder.append(text);
            }
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectVisibleText(group.getChildAt(i), builder);
            }
        }
    }

    private void logDebugItems(List<?> items) {
        if (!HookConfig.isDebugEnabled() || !debugLoggedOnce.compareAndSet(false, true)) {
            return;
        }
        StringBuilder builder = new StringBuilder();
        builder.append("TabMe item snapshot count=").append(items.size());
        int index = 0;
        for (Object item : items) {
            builder.append(" | ").append(index++).append(":").append(describeItem(item));
        }
        log(builder.toString());
    }

    private static final int HIDE_NONE = MeItemClassifier.HIDE_NONE;
    private static final int HIDE_ZSTYLE = MeItemClassifier.HIDE_ZSTYLE;
    private static final int ID_UNKNOWN = MeItemClassifier.ID_UNKNOWN;

    private static int hideReason(Object item, boolean hideQrWallet, boolean hideZCloud, boolean hideZStyle, boolean hideZBusiness) {
        if (item == null) {
            return HIDE_NONE;
        }
        // Runtime-derived route only: observed builder products or item-shaped
        // classes are classified by markers/ids. Pinned item classes and the
        // legacy branch for unsupported releases are retired.
        if (isObservedOrShapedItem(item)) {
            return currentSettingHideReason(item, hideQrWallet, hideZCloud, hideZStyle, hideZBusiness);
        }
        return HIDE_NONE;
    }

    private static int currentSettingHideReason(Object item, boolean hideQrWallet, boolean hideZCloud, boolean hideZStyle, boolean hideZBusiness) {
        try {
            MeItemClassifier.Rules rules = meAnchors().rules;
            int id = currentSettingIdOrSentinel(item);
            int byId = MeItemClassifier.classifyById(rules, id, hideQrWallet, hideZCloud);
            if (byId != HIDE_NONE) {
                return byId;
            }
            String title = titleOrScanned(item);
            String desc = summaryOrScanned(item);
            return MeItemClassifier.classifyByMarkers(
                    rules, title, desc,
                    hideQrWallet, hideZCloud, hideZStyle, hideZBusiness);
        } catch (Throwable throwable) {
            return HIDE_NONE;
        }
    }

    private static int currentSettingIdOrSentinel(Object item) {
        try {
            return settingId(item, ID_UNKNOWN);
        } catch (Throwable ignored) {
            return ID_UNKNOWN;
        }
    }

    /**
     * Title/summary through mapped fields when present, otherwise a scan of every
     * String field. Id-based hiding still runs first when the id fields resolve.
     */
    private static String titleOrScanned(Object item) {
        String field = meAnchors().titleField;
        if (field != null && !field.isEmpty()) {
            try {
                return stringField(item, field);
            } catch (Throwable ignored) {
            }
        }
        return allItemStrings(item);
    }

    private static String summaryOrScanned(Object item) {
        String field = meAnchors().summaryField;
        if (field != null && !field.isEmpty()) {
            try {
                return stringField(item, field);
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    private static String describeItem(Object item) {
        if (item == null) {
            return "null";
        }
        String className = item.getClass().getName();
        if (isObservedOrShapedItem(item)) {
            try {
                MeAnchors anchors = meAnchors();
                return className + "{id=" + settingId(item, -1)
                        + ",title=" + compact(stringField(item, anchors.titleField))
                        + ",desc=" + compact(stringField(item, anchors.summaryField)) + "}";
            } catch (Throwable ignored) {
                return className + "{unreadable}";
            }
        }
        return className;
    }

    private static String compact(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.replace('\n', ' ').trim();
        return trimmed.length() > 32 ? trimmed.substring(0, 32) : trimmed;
    }

    private static int settingId(Object item, int fallback) throws Throwable {
        MeAnchors anchors = meAnchors();
        Object idValue = objectField(objectField(item, anchors.idField), anchors.idValueField);
        return idValue instanceof Integer ? (Integer) idValue : fallback;
    }

    private static boolean containsZStyleMarker(String value) {
        return MeItemClassifier.containsZStyleMarker(meAnchors().rules, value);
    }

    private static String stringField(Object target, String fieldName) throws Throwable {
        Object value = objectField(target, fieldName);
        return value == null ? null : String.valueOf(value);
    }

    private static Object objectField(Object target, String fieldName) throws Throwable {
        if (target == null) {
            return null;
        }
        Field field = XpReflect.cachedField(target.getClass(), fieldName);
        if (field == null) {
            throw new NoSuchFieldException(fieldName);
        }
        return field.get(target);
    }

    private static String tabMeClass() {
        return schemaString("symbols.me.tab_me_class", TAB_ME_CLASS);
    }

    private static String zStyleViewClass() {
        if (!zStyleViewExclusive()) return "";
        return schemaString("symbols.me.zstyle_view_class", "");
    }

    private static boolean zStyleViewExclusive() {
        return zStyleViewExclusive(SymbolSchema.activeForHooks(HookConfig.resolveModuleContextForHooks()));
    }

    static boolean zStyleViewExclusive(SymbolProfile active) {
        JSONObject symbols = active == null || active.root() == null ? null : active.root().optJSONObject("symbols");
        JSONObject me = symbols == null ? null : symbols.optJSONObject("me");
        // Constructor-wide collapse requires an explicit exclusive zStyle view class;
        // shared or overlay-only Me templates must use rendered-marker filtering.
        return me != null
                && !me.optString("zstyle_view_class", "").isEmpty()
                && me.optBoolean("zstyle_view_exclusive", true);
    }

    private static String currentBuilderMethod() {
        return schemaString("symbols.me.current_builder_method");
    }
}
