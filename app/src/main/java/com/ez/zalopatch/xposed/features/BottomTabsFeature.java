package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.os.Handler;
import android.os.Looper;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.MessagesHomeLaunch;
import com.ez.zalopatch.BottomTabsArrays;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpReflect;

public final class BottomTabsFeature extends Feature {
    private static final String FEATURE_STATE = "bottom_tabs.state";
    private static final String FEATURE_CONSUMERS = "bottom_tabs.consumers";
    private static final String FEATURE_FORCE_HOME = "bottom_tabs.force_home";
    private static final String TAB_SYMBOLS_PATH = "symbols.bottom_tabs.current_tab_symbols";
    private static final String CURRENT_CUSTOM_MAIN_TAB_CLASS = "com.zing.zalo.ui.maintab.widget.CustomMainTab";
    private static final String CURRENT_MAIN_TAB_VIEW_CLASS = "com.zing.zalo.ui.maintab.MainTabView";
    private static final ThreadLocal<Integer> TAB_REBUILD_DEPTH = ThreadLocal.withInitial(() -> 0);
    private final AtomicBoolean installComplete = new AtomicBoolean(false);
    private final AtomicBoolean retryScheduled = new AtomicBoolean(false);
    private final AtomicBoolean classLoadWatchInstalled = new AtomicBoolean(false);
    // Set by the old generation in onHotReloading. Pending retry and class-load
    // callbacks must not install hooks after the framework froze old code.
    private static volatile boolean retiredForHotReload;

    /** Stops pending retry and watch callbacks from arming hooks after reload. */
    public static void retireForHotReload() {
        retiredForHotReload = true;
    }
    private final AtomicBoolean loggedOnce = new AtomicBoolean(false);
    private final AtomicBoolean currentConsumersLoggedOnce = new AtomicBoolean(false);
    private final Set<String> hookedConsumerAdapters = ConcurrentHashMap.newKeySet();
    private final CopyOnWriteArrayList<XpHooks.Handle> classLoadUnhooks = new CopyOnWriteArrayList<>();
    private static final SchemaSymbols SCHEMA = new SchemaSymbols("bottom_tabs.schema", "bottom-tab");
    private static final Set<String> staleSymbolsReported = ConcurrentHashMap.newKeySet();
    private CurrentTabSymbols currentSymbols;
    private boolean hideDiscovery;
    private boolean hideTimeline;
    private boolean keepGroupTab;
    private boolean forceMessagesAsHome;
    // Lifecycle and view callbacks run on the host main thread. Weak keys and values
    // must not retain a retired activity through its pager or native tab controller.
    private final WeakHashMap<Activity, LaunchHomeRequest> homeLaunches = new WeakHashMap<>();
    private final WeakHashMap<Activity, WeakReference<Object>> homeTabs = new WeakHashMap<>();

    /** Zalo's tab roles in the order its state class declares their index fields. */
    private enum TabSlot {
        MESSAGE, PHONEBOOK, GROUP, DISCOVERY, TIMELINE, MORE, ME;

        final String key = name().toLowerCase(Locale.ROOT);
    }

    /** Roles with an enabled flag, in the order the state class declares those flags. */
    private static final TabSlot[] FLAGGED_SLOTS = {
            TabSlot.GROUP, TabSlot.TIMELINE, TabSlot.DISCOVERY, TabSlot.MORE, TabSlot.ME};

    private interface TabResult {
        Object of(Object state) throws Throwable;
    }

    private static final class LaunchHomeRequest {
        boolean resumed;
        boolean queued;
    }

    public BottomTabsFeature(ClassLoader classLoader) {
        super(classLoader);
    }

    @Override
    public String getFeatureName() {
        return "BottomTabs";
    }

    @Override
    public void doHook() throws Throwable {
        hideDiscovery = HookConfig.isEnabled(Tweaks.KEY_HIDE_DISCOVERY_TAB);
        hideTimeline = HookConfig.isEnabled(Tweaks.KEY_HIDE_TIMELINE_TAB);
        keepGroupTab = HookConfig.isEnabled(Tweaks.KEY_KEEP_GROUP_TAB);
        forceMessagesAsHome = HookConfig.isEnabled(Tweaks.KEY_FORCE_MESSAGES_AS_HOME);

        if (!hideDiscovery && !hideTimeline && !keepGroupTab && !forceMessagesAsHome) {
            SelfCheckRegistry.markDisabled(FEATURE_STATE, "bottom tab settings");
            SelfCheckRegistry.markDisabled(FEATURE_CONSUMERS, "bottom tab consumers");
            SelfCheckRegistry.markDisabled(FEATURE_FORCE_HOME, "ZaloLauncherActivity launch");
            return;
        }
        if (!forceMessagesAsHome) {
            SelfCheckRegistry.markDisabled(FEATURE_FORCE_HOME, "ZaloLauncherActivity launch");
        }

        if (installMatchingHooks()) {
            return;
        }

        scheduleRetry();
        watchClassLoads();
        markUnmatched("no matching current tab state class");
    }

    private void markUnmatched(String reason) {
        String target = "symbol schema bottom_tabs.current_tab_symbols";
        SelfCheckRegistry.markStale(FEATURE_STATE, target, reason);
        SelfCheckRegistry.markStale(FEATURE_CONSUMERS, target, reason);
        if (forceMessagesAsHome) SelfCheckRegistry.markStale(FEATURE_FORCE_HOME, target, reason);
    }

    private boolean installMatchingHooks() {
        return installMatchingHooks(null);
    }

    private boolean installMatchingHooks(ClassLoader preferredLoader) {
        if (installComplete.get()) {
            return true;
        }
        for (CurrentTabSymbols symbols : currentTabSymbols()) {
            Class<?> currentMainTabClass = findClassIfExists(symbols.stateClassName, preferredLoader);
            if (currentMainTabClass != null) {
                currentSymbols = symbols;
                hookCurrentBottomTabs(currentMainTabClass);
                hookCurrentTabConsumers(currentMainTabClass);
                hookCurrentForceMessagesAsHome(currentMainTabClass);
                installComplete.set(true);
                unhookClassLoadWatch();
                SelfCheckRegistry.markInstalled(FEATURE_STATE, symbols.stateClassName, 1);
                SelfCheckRegistry.markInstalled(FEATURE_CONSUMERS, "CustomMainTab/PagerAdapter", 1);
                log("Current bottom tab hooks installed for " + symbols.stateClassName);
                return true;
            }
        }

        // Legacy bottom-tab route retired: supported releases expose current tab
        // symbols (or the DexKit overlay), and the legacy letters are unmapped.
        return false;
    }

    private void scheduleRetry() {
        if (!retryScheduled.compareAndSet(false, true)) {
            return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (retiredForHotReload) {
                return;
            }
            try {
                if (installMatchingHooks()) {
                    return;
                }
            } catch (Throwable retryFailure) {
                log("Bottom tab retry failed: "
                        + retryFailure.getClass().getSimpleName());
                return;
            }
            markUnmatched("retry found no matching class");
        }, 2000L);
    }

    private void watchClassLoads() {
        if (!classLoadWatchInstalled.compareAndSet(false, true)) {
            return;
        }
        ArrayList<String> watched = new ArrayList<>();
        for (CurrentTabSymbols symbols : currentTabSymbols()) {
            if (symbols.stateClassName != null && !symbols.stateClassName.isEmpty()) {
                watched.add(symbols.stateClassName);
            }
        }
        if (watched.isEmpty()) {
            return;
        }
        List<XpHooks.Handle> hooks = XpHooks.hookAllMethods(FEATURE_STATE, ClassLoader.class, "loadClass", (XpHooks.After) param -> {
            if (retiredForHotReload) {
                return;
            }
            if (installComplete.get() || !(param.getResult() instanceof Class<?>)) {
                return;
            }
            Class<?> loadedClass = (Class<?>) param.getResult();
            if (!watched.contains(loadedClass.getName())) {
                return;
            }
            if (installMatchingHooks(loadedClass.getClassLoader())) {
                log("Bottom tab hooks installed after class load " + loadedClass.getName());
            }
        });
        classLoadUnhooks.addAll(hooks);
        log("Watching bottom tab class loads -> " + watched);
    }

    private void unhookClassLoadWatch() {
        for (XpHooks.Handle unhook : classLoadUnhooks) {
            try {
                unhook.unhook();
            } catch (Throwable ignored) {
            }
        }
        classLoadUnhooks.clear();
    }

    private ClassLoader liveClassLoader() {
        android.content.Context context = HookConfig.resolveFallbackContextForHooks();
        ClassLoader loader = context == null ? null : context.getClassLoader();
        return loader != null ? loader : classLoader;
    }

    private Class<?> findClassIfExists(String className) {
        return findClassIfExists(className, null);
    }

    private Class<?> findClassIfExists(String className, ClassLoader preferredLoader) {
        if (className == null || className.isEmpty()) {
            return null;
        }
        for (ClassLoader loader : new ClassLoader[]{preferredLoader, liveClassLoader(), classLoader,
                Thread.currentThread().getContextClassLoader()}) {
            Class<?> clazz = XpReflect.findClassIfExists(className, loader);
            if (clazz != null) {
                return clazz;
            }
        }
        try {
            return Class.forName(className, false, liveClassLoader());
        } catch (Throwable throwable) {
            logSymbolFailure("class", className, throwable);
            return null;
        }
    }

    private void hookCurrentBottomTabs(Class<?> mainTabClass) {
        XpHooks.Before rebuildBefore = param -> TAB_REBUILD_DEPTH.set(TAB_REBUILD_DEPTH.get() + 1);
        XpHooks.After rebuildAfter = param -> {
            try {
                applyCurrentTabState(param.thisObject);
            } finally {
                TAB_REBUILD_DEPTH.set(Math.max(0, TAB_REBUILD_DEPTH.get() - 1));
            }
        };
        XpHooks.hookAllMethods(FEATURE_STATE, mainTabClass, currentMethod("rebuild"),
                rebuildBefore, rebuildAfter);

        if (!currentMethod("refresh").isEmpty()) XpHooks.hookAllMethods(FEATURE_STATE, mainTabClass, currentMethod("refresh"),
                (XpHooks.After) param -> applyCurrentTabState(param.thisObject));

        XpHooks.hookAllMethods(FEATURE_STATE, mainTabClass, currentMethod("singleton"),
                (XpHooks.After) param -> {
                    if (param.getResult() != null) applyCurrentTabState(param.getResult());
                });

        if (hideDiscovery || !currentSymbols.preserveIconArrays) {
            hookTabResult(mainTabClass, "hide_discovery", state -> !hideDiscovery);
        }
        if (keepGroupTab) {
            hookTabResult(mainTabClass, "group_flag", state -> true);
        }
        for (TabSlot slot : TabSlot.values()) {
            hookTabResult(mainTabClass, slot.key + "_index", state -> indexOf(getFilteredTabs(state), slot.name()));
        }
        hookTabResult(mainTabClass, "size", state -> getFilteredTabs(state).size());
    }

    /** Overrides one host getter, except while Zalo rebuilds the tabs and needs its own values. */
    private void hookTabResult(Class<?> mainTabClass, String role, TabResult result) {
        String methodName = currentMethod(role);
        if (methodName == null || methodName.isEmpty()) return;
        XpHooks.hookAllMethods(FEATURE_STATE, mainTabClass, methodName, (XpHooks.After) param -> {
            if (TAB_REBUILD_DEPTH.get() == 0) param.setResult(result.of(param.thisObject));
        });
    }

    private void hookCurrentTabConsumers(Class<?> mainTabClass) {
        Class<?> customMainTabClass = findClassIfExists(CURRENT_CUSTOM_MAIN_TAB_CLASS);
        if (customMainTabClass != null) {
            XpHooks.Before customTabBefore = param -> applyCurrentSingletonState(mainTabClass);
            XpHooks.After customTabAfter = param -> {
                applyCurrentSingletonState(mainTabClass);
                if (HookConfig.isDebugEnabled()) {
                    logCurrentTabArrays("CustomMainTab init", mainTabClass);
                }
            };
            XpHooks.hookAllConstructors(FEATURE_CONSUMERS, customMainTabClass,
                    customTabBefore, customTabAfter);
        }

        for (String adapterClass : SymbolSchema.strings(HookConfig.resolveModuleContextForHooks(),
                "symbols.bottom_tabs.consumer_adapter_classes")) {
            hookCurrentPagerAdapter(mainTabClass, adapterClass);
        }
        hookDiscoveredConsumers(mainTabClass);
    }

    /**
     * Consumer adapters without mapping: MainTabView field types in the state
     * class's package that hold icon/preloaded arrays. Package co-rotation keeps
     * this aligned across releases; the array shape keeps it precise. The state
     * class itself is excluded. Hook effects are idempotent with the schema path
     * (same Before/After), so overlap is harmless.
     */
    private void hookDiscoveredConsumers(Class<?> mainTabClass) {
        if (currentSymbols == null || currentSymbols.stateClassName == null
                || currentSymbols.stateClassName.isEmpty()) {
            return;
        }
        Class<?> mainTabViewClass = findClassIfExists(CURRENT_MAIN_TAB_VIEW_CLASS);
        if (mainTabViewClass == null) {
            return;
        }
        int hooked = 0;
        for (Field field : mainTabViewClass.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            Class<?> type = field.getType();
            if (!looksLikeConsumerAdapter(type, currentSymbols.stateClassName)) {
                continue;
            }
            hookCurrentPagerAdapter(mainTabClass, type.getName());
            hooked++;
        }
        if (hooked > 0) {
            log("Discovered bottom tab consumers -> " + hooked);
        }
    }

    /** Package co-location (including default package) plus icon/preloaded array shape, minus the state class. */
    static boolean looksLikeConsumerAdapter(Class<?> type, String stateClassName) {
        if (type == null || type.isPrimitive() || type.isArray()
                || type.isInterface() || type.isEnum()) {
            return false;
        }
        String name = type.getName();
        if (name.startsWith("java.") || name.startsWith("javax.")
                || name.startsWith("android.") || name.startsWith("androidx.")
                || name.startsWith("kotlin.")) {
            return false;
        }
        if (stateClassName == null || stateClassName.isEmpty() || name.equals(stateClassName)) {
            return false;
        }
        if (!packageOf(name).equals(packageOf(stateClassName))) {
            return false;
        }
        return BottomTabsArrays.hasTabArrayFields(type);
    }

    private static String packageOf(String className) {
        int lastDot = className.lastIndexOf('.');
        return lastDot < 0 ? "" : className.substring(0, lastDot);
    }

    private void hookCurrentForceMessagesAsHome(Class<?> mainTabClass) {
        if (!forceMessagesAsHome) return;
        Class<?> tabType = findClassIfExists(CURRENT_MAIN_TAB_VIEW_CLASS);
        Class<?> launcherType = findClassIfExists("com.zing.zalo.ui.ZaloLauncherActivity");
        if (tabType == null || launcherType == null) {
            SelfCheckRegistry.markStale(FEATURE_FORCE_HOME, "launcher startup", "launcher or MainTabView unavailable");
            return;
        }
        Method createView = null;
        for (Method method : tabType.getDeclaredMethods()) {
            Class<?>[] args = method.getParameterTypes();
            if (!Modifier.isStatic(method.getModifiers()) && method.getReturnType() == View.class
                    && args.length == 3 && args[0] == LayoutInflater.class
                    && args[1] == ViewGroup.class && args[2] == Bundle.class) {
                if (createView != null) {
                    SelfCheckRegistry.markStale(FEATURE_FORCE_HOME, "launcher startup", "ambiguous MainTabView creation shape");
                    return;
                }
                createView = method;
            }
        }
        if (createView == null) {
            SelfCheckRegistry.markStale(FEATURE_FORCE_HOME, "launcher startup", "MainTabView creation shape unavailable");
            return;
        }
        XpHooks.hookMethod(FEATURE_FORCE_HOME, createView, (XpHooks.After) param -> {
            if (!(param.getResult() instanceof View)) return;
            Activity activity = activityOf(((View) param.getResult()).getContext());
            if (activity == null || !launcherType.isInstance(activity)) return;
            homeTabs.put(activity, new WeakReference<>(param.thisObject));
            queueLaunchHome(mainTabClass, activity);
        });
        List<XpHooks.Handle> creates = XpHooks.hookAllMethods(FEATURE_FORCE_HOME, launcherType, "onCreate", (XpHooks.Before) param -> {
            Activity activity = (Activity) param.thisObject;
            armLaunchHome(activity, activity.getIntent(), true, param.args.length > 0 && param.args[0] != null);
        });
        List<XpHooks.Handle> intents = XpHooks.hookAllMethods(FEATURE_FORCE_HOME, launcherType, "onNewIntent",
                param -> {
                    if (param.args.length == 1 && param.args[0] instanceof Intent)
                        armLaunchHome((Activity) param.thisObject, (Intent) param.args[0], false, false);
                }, param -> {
                    Activity activity = (Activity) param.thisObject;
                    LaunchHomeRequest request = homeLaunches.get(activity);
                    if (request != null) request.resumed = true;
                    queueLaunchHome(mainTabClass, activity);
                });
        List<XpHooks.Handle> resumes = XpHooks.hookAllMethods(FEATURE_FORCE_HOME, launcherType, "onResume", (XpHooks.After) param -> {
            Activity activity = (Activity) param.thisObject;
            LaunchHomeRequest request = homeLaunches.get(activity);
            if (request != null) request.resumed = true;
            queueLaunchHome(mainTabClass, activity);
        });
        if (creates.isEmpty() || intents.isEmpty() || resumes.isEmpty()) {
            SelfCheckRegistry.markStale(FEATURE_FORCE_HOME, "launcher startup", "launcher lifecycle unavailable");
            return;
        }
        SelfCheckRegistry.markInstalled(FEATURE_FORCE_HOME, "ZaloLauncherActivity launch", creates.size() + intents.size() + resumes.size() + 1);
    }

    private void armLaunchHome(Activity activity, Intent intent, boolean cold, boolean restored) {
        // A new routed intent invalidates an older queued launcher callback. Warm
        // launches use the incoming argument: Zalo may return before setIntent().
        homeLaunches.remove(activity);
        if (retiredForHotReload || intent == null) return;
        boolean routed = intent.getData() != null || (intent.getExtras() != null && !intent.getExtras().isEmpty());
        if (MessagesHomeLaunch.accepts(intent.getAction(), intent.hasCategory(Intent.CATEGORY_LAUNCHER), routed, cold, restored))
            homeLaunches.put(activity, new LaunchHomeRequest());
    }

    private Activity activityOf(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            Context next = ((ContextWrapper) context).getBaseContext();
            if (next == context) break;
            context = next;
        }
        return null;
    }

    private void queueLaunchHome(Class<?> mainTabClass, Activity activity) {
        LaunchHomeRequest request = homeLaunches.get(activity);
        WeakReference<Object> tabRef = homeTabs.get(activity);
        Object tab = tabRef == null ? null : tabRef.get();
        if (request == null || !request.resumed || request.queued || tab == null) return;
        try {
            Object pager = getPagerByShape(tab, "setCurrentItem");
            if (!(pager instanceof View) || activityOf(((View) pager).getContext()) != activity) return;
            Object state = applyCurrentSingletonState(mainTabClass);
            int messageIndex = getIntFieldOr(state, currentSymbols.indexFields.get(TabSlot.MESSAGE), -1);
            if (messageIndex < 0) return;
            int sourcePage = (Integer) XpReflect.callMethod(pager, "getCurrentItem");
            // Consume even when the host already selected Messages. No subsequent
            // tab choice or ordinary resume can re-arm this launch request.
            request.queued = true;
            WeakReference<Activity> ownerRef = new WeakReference<>(activity);
            WeakReference<View> pagerRef = new WeakReference<>((View) pager);
            ((View) pager).post(() -> {
                Activity owner = ownerRef.get();
                View currentPager = pagerRef.get();
                if (retiredForHotReload || owner == null || currentPager == null
                        || owner.isFinishing() || owner.isDestroyed() || !currentPager.isAttachedToWindow()
                        || homeLaunches.get(owner) != request || homeTabs.get(owner) != tabRef) return;
                try {
                    Object currentTab = tabRef.get();
                    if (currentTab == null || getPagerByShape(currentTab, "setCurrentItem") != currentPager
                            || !Integer.valueOf(sourcePage).equals(XpReflect.callMethod(currentPager, "getCurrentItem"))) return;
                    if (sourcePage != messageIndex) {
                        XpReflect.callMethod(currentPager, "setCurrentItem", messageIndex, false);
                        SelfCheckRegistry.markSuppressed(FEATURE_FORCE_HOME, "ZaloLauncherActivity launch",
                                "launch from=" + sourcePage + " to=" + messageIndex);
                    }
                } catch (Throwable throwable) {
                    SelfCheckRegistry.markFailed(FEATURE_FORCE_HOME, "launcher startup", throwable);
                }
            });
        } catch (Throwable throwable) {
            SelfCheckRegistry.markFailed(FEATURE_FORCE_HOME, "launcher startup", throwable);
        }
    }

    /**
     * Pager by stable shape: the first MainTabView instance field whose value
     * carries the named method (the swipeable pager's setCurrentItem). The
     * per-release pager field letter is retired.
     */
    private Object getPagerByShape(Object mainTabView, String methodName) {
        if (mainTabView == null) {
            return null;
        }
        for (Field field : mainTabView.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            try {
                field.setAccessible(true);
                Object value = field.get(mainTabView);
                if (value != null && hasMethod(value.getClass(), methodName)) {
                    return value;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private boolean hasMethod(Class<?> clazz, String methodName) {
        for (Method method : clazz.getMethods()) {
            if (methodName.equals(method.getName())) {
                return true;
            }
        }
        return false;
    }

    private void hookCurrentPagerAdapter(Class<?> mainTabClass, String adapterClassName) {
        Class<?> adapterClass = findClassIfExists(adapterClassName);
        if (adapterClass == null || !BottomTabsArrays.hasTabArrayFields(adapterClass)) {
            return;
        }
        if (!hookedConsumerAdapters.add(adapterClass.getName())) {
            return;
        }
        XpHooks.Before pagerBefore = param -> applyCurrentSingletonState(mainTabClass);
        XpHooks.After pagerAfter = param -> {
            try {
                Object state = applyCurrentSingletonState(mainTabClass);
                if (state == null) {
                    return;
                }
                Object icons = getObjectFieldOrFirstArray(state, currentSymbols.iconsField, int[].class);
                Object preloaded = getObjectFieldOrFirstArray(state, currentSymbols.preloadedField, boolean[].class);
                setArrayField(param.thisObject, "", icons);
                setArrayField(param.thisObject, "", preloaded);
                if (currentConsumersLoggedOnce.compareAndSet(false, true)) {
                    log("Current bottom tab consumers hooked -> " + adapterClassName);
                }
                SelfCheckRegistry.markSuppressed(FEATURE_CONSUMERS, adapterClassName,
                        "icons/preloaded refreshed");
                if (HookConfig.isDebugEnabled()) {
                    logCurrentTabArrays("PagerAdapter init " + adapterClassName, mainTabClass);
                }
            } catch (Throwable throwable) {
                SelfCheckRegistry.markFailed(FEATURE_CONSUMERS, adapterClassName, throwable);
                log("Current pager adapter refresh failed: " + throwable.getClass().getSimpleName());
            }
        };
        XpHooks.hookAllConstructors(FEATURE_CONSUMERS, adapterClass, pagerBefore, pagerAfter);
    }

    /** Writes the mapped array field, or the first declared field of the same array type. */
    private void setArrayField(Object object, String fieldName, Object value) {
        if (setFieldIfExists(object, fieldName, () -> XpReflect.setObjectField(object, fieldName, value))
                || object == null || value == null || !value.getClass().isArray()) {
            return;
        }
        for (Field field : object.getClass().getDeclaredFields()) {
            if (field.getType() != value.getClass()) continue;
            try {
                field.setAccessible(true);
                field.set(object, value);
                return;
            } catch (Throwable ignored) {
            }
        }
    }

    private Object getObjectFieldOrFirstArray(Object object, String fieldName, Class<?> arrayType) {
        try {
            return XpReflect.getObjectField(object, fieldName);
        } catch (Throwable throwable) {
            logSymbolFailure("field", classNameOf(object) + "#" + fieldName, throwable);
        }
        if (object == null) {
            return null;
        }
        for (Field field : object.getClass().getDeclaredFields()) {
            if (field.getType() != arrayType || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            try {
                field.setAccessible(true);
                return field.get(object);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private Object applyCurrentSingletonState(Class<?> mainTabClass) {
        try {
            Object state = XpReflect.callStaticMethod(
                    mainTabClass, currentMethod("singleton"));
            if (state != null) {
                applyCurrentTabState(state);
            }
            return state;
        } catch (Throwable throwable) {
            markSymbolStale(FEATURE_STATE,
                    mainTabClass.getName() + "#" + currentMethod("singleton"), throwable);
            logSymbolFailure("method",
                    mainTabClass.getName() + "#" + currentMethod("singleton"), throwable);
            return null;
        }
    }

    private void logCurrentTabArrays(String source, Class<?> mainTabClass) {
        try {
            Object state = XpReflect.callStaticMethod(
                    mainTabClass, currentMethod("singleton"));
            if (state == null) {
                return;
            }
            StringBuilder indexes = new StringBuilder();
            currentSymbols.indexFields.forEach((slot, field) ->
                    indexes.append(' ').append(slot.key).append('=').append(getIntFieldOr(state, field, -99)));
            log(source + " tabs=" + stringifyTabs(getOriginalTabs(state)) + indexes
                    + " size=" + getIntFieldOr(state, currentSymbols.sizeField, -99));
        } catch (Throwable throwable) {
            log("Current tab debug snapshot failed: " + throwable.getClass().getSimpleName());
        }
    }

    private int getIntFieldOr(Object object, String fieldName, int fallback) {
        try {
            return XpReflect.getIntField(object, fieldName);
        } catch (Throwable throwable) {
            logSymbolFailure("field", classNameOf(object) + "#" + fieldName, throwable);
            return fallback;
        }
    }

    private void setCurrentStatePrimitiveFieldsByShape(Object state, int[] indexValues, boolean[] enabledValues) {
        int intIndex = 0;
        int booleanIndex = 0;
        for (Field field : state.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            try {
                field.setAccessible(true);
                if (field.getType() == int.class && intIndex < indexValues.length) {
                    field.setInt(state, indexValues[intIndex++]);
                } else if (field.getType() == boolean.class && booleanIndex < enabledValues.length) {
                    field.setBoolean(state, enabledValues[booleanIndex++]);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void applyCurrentTabState(Object mainTabState) {
        try {
            List<Object> tabs = getOriginalTabs(mainTabState);
            int[] hostIcons = (int[]) getObjectFieldOrFirstArray(
                    mainTabState, currentSymbols.iconsField, int[].class);
            boolean[] hostPreloaded = (boolean[]) getObjectFieldOrFirstArray(
                    mainTabState, currentSymbols.preloadedField, boolean[].class);
            boolean preserveArrays = shouldPreserveHostIcons(mainTabState, tabs, hostIcons, hostPreloaded);
            if (preserveArrays
                    && (hostIcons == null || hostPreloaded == null
                    || (!tabs.isEmpty() && (hostIcons.length == 0 || hostPreloaded.length == 0)))) {
                return;
            }
            if (keepGroupTab && !preserveArrays) {
                Object groupTab = getCurrentTab(currentSymbols.groupTabField);
                if (groupTab != null && indexOf(tabs, "GROUP") < 0) {
                    tabs.add(Math.min(2, tabs.size()), groupTab);
                }
            }
            List<Object> filteredTabs = getFilteredTabs(mainTabState);
            int[] filteredIcons;
            boolean[] filteredPreloaded;
            if (preserveArrays) {
                // The surviving enum-to-int method returns labels/ids, not icons. Keep
                // the host's actual icon and preload values paired with each enum.
                boolean restoreGroup = keepGroupTab && indexOf(tabs, "GROUP") < 0;
                BottomTabsArrays.Result arrays = BottomTabsArrays.configure(tabs, hostIcons, hostPreloaded,
                        hideDiscovery, hideTimeline, keepGroupTab,
                        restoreGroup ? getCurrentTab(currentSymbols.groupTabField) : null,
                        restoreGroup ? nativeGroupIcon() : 0);
                filteredTabs = arrays.tabs;
                filteredIcons = arrays.icons;
                filteredPreloaded = arrays.preloaded;
            } else {
                filteredIcons = buildCurrentIconArray(mainTabState, filteredTabs);
                filteredPreloaded = filterBooleanArray(tabs, findBooleanArray(mainTabState, tabs.size()));
            }

            tabs.clear();
            tabs.addAll(filteredTabs);

            int[] indexes = new int[TabSlot.values().length + 1]; // The state class declares the size last.
            for (TabSlot slot : TabSlot.values()) indexes[slot.ordinal()] = indexOf(filteredTabs, slot.name());
            indexes[indexes.length - 1] = filteredTabs.size();
            boolean[] enabled = new boolean[FLAGGED_SLOTS.length];
            boolean mappedFieldsWritten = true;
            for (int i = 0; i < enabled.length; i++) {
                boolean shown = enabled[i] = indexes[FLAGGED_SLOTS[i].ordinal()] >= 0;
                String field = currentSymbols.enabledFields.get(FLAGGED_SLOTS[i]);
                mappedFieldsWritten &= setFieldIfExists(mainTabState, field,
                        () -> XpReflect.setBooleanField(mainTabState, field, shown));
            }
            for (TabSlot slot : TabSlot.values()) {
                mappedFieldsWritten &= setIntFieldIfExists(
                        mainTabState, currentSymbols.indexFields.get(slot), indexes[slot.ordinal()]);
            }
            mappedFieldsWritten &= setIntFieldIfExists(
                    mainTabState, currentSymbols.sizeField, filteredTabs.size());
            if (!mappedFieldsWritten) {
                setCurrentStatePrimitiveFieldsByShape(mainTabState, indexes, enabled);
            }

            setArrayField(mainTabState, currentSymbols.iconsField, filteredIcons);
            setArrayField(mainTabState, currentSymbols.preloadedField, filteredPreloaded);

            if (loggedOnce.compareAndSet(false, true)) {
                log("Current bottom tabs -> " + stringifyTabs(filteredTabs)
                        + " flags discoveryHidden=" + hideDiscovery
                        + " timelineHidden=" + hideTimeline
                        + " keepGroup=" + keepGroupTab);
            }
            SelfCheckRegistry.markSuppressed(FEATURE_STATE, mainTabState.getClass().getName(),
                    stringifyTabs(filteredTabs));
        } catch (Throwable throwable) {
            SelfCheckRegistry.markFailed(FEATURE_STATE, currentSymbols == null ? "current tabs" : currentSymbols.stateClassName, throwable);
            log("Current tab state apply failed: " + throwable.getClass().getSimpleName());
        }
    }

    private Object getCurrentTab(String fieldName) {
        try {
            Class<?> tabClass = findClassIfExists(currentSymbols.enumClassName);
            return tabClass == null ? null : XpReflect.getStaticObjectField(tabClass, fieldName);
        } catch (Throwable throwable) {
            logSymbolFailure("field", currentSymbols.enumClassName + "#" + fieldName, throwable);
            return null;
        }
    }

    private int nativeGroupIcon() {
        if (findClassIfExists("com.zing.zalo.ui.maintab.group.GroupTabParentView") == null) {
            return 0;
        }
        android.content.Context context = HookConfig.resolveFallbackContextForHooks();
        if (context == null) return 0;
        int id = context.getResources().getIdentifier(
                "stencils_ic_tab_groups", "drawable", context.getPackageName());
        return id != 0 ? id : context.getResources().getIdentifier(
                "stencils_ic_tab_groups", "drawable", "com.zing.zalo");
    }

    private boolean shouldPreserveHostIcons(Object mainTabState, List<Object> tabs,
                                            int[] hostIcons, boolean[] hostPreloaded) {
        if (currentSymbols.preserveIconArrays) {
            return true;
        }
        if (tabs == null || tabs.isEmpty()) {
            return true;
        }
        boolean hostArraysReady = hostIcons != null && hostPreloaded != null
                && hostIcons.length == tabs.size() && hostPreloaded.length == tabs.size();
        int firstHostIcon = hostArraysReady ? hostIcons[0] : 0;
        String iconResolver = currentMethod("icon_resolver");
        if (iconResolver == null || iconResolver.isEmpty()) {
            return true;
        }
        try {
            int resolved = (Integer) XpReflect.callStaticMethod(
                    mainTabState.getClass(), iconResolver, tabs.get(0));
            String resourceType = resolveResourceTypeName(resolved);
            return !shouldUseIconResolver(false, hostArraysReady, firstHostIcon, resolved, resourceType);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private String resolveResourceTypeName(int resId) {
        if (resId == 0) {
            return null;
        }
        try {
            android.content.Context context = HookConfig.resolveFallbackContextForHooks();
            return context == null || context.getResources() == null
                    ? null : context.getResources().getResourceTypeName(resId);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * Decides whether {@code icon_resolver} is safe to rebuild the host icon array.
     * Returns {@code false} whenever the profile requests array preservation, the
     * resolver returns zero or a non-drawable resource (e.g. {@code R.id} on 26.12+),
     * or a populated host icon disagrees with the resolver.
     */
    static boolean shouldUseIconResolver(boolean preserveConfigured, boolean hostArraysReady,
                                         int firstHostIcon, int resolved,
                                         String resolvedResourceType) {
        if (preserveConfigured || resolved == 0) {
            return false;
        }
        if (resolvedResourceType != null) {
            if (!"drawable".equals(resolvedResourceType)) {
                return false;
            }
        } else if (!hostArraysReady || firstHostIcon == 0) {
            return false;
        }
        if (hostArraysReady && firstHostIcon != 0 && resolved != firstHostIcon) {
            return false;
        }
        return true;
    }

    private int[] buildCurrentIconArray(Object mainTabState, List<Object> tabs) {
        int[] result = new int[tabs.size()];
        for (int i = 0; i < tabs.size(); i++) {
            try {
                result[i] = (Integer) XpReflect.callStaticMethod(
                        mainTabState.getClass(), currentMethod("icon_resolver"), tabs.get(i));
            } catch (Throwable throwable) {
                logSymbolFailure("method", mainTabState.getClass().getName() + "#" + currentMethod("icon_resolver"), throwable);
                result[i] = 0;
            }
        }
        return result;
    }

    private boolean[] findBooleanArray(Object object, int expectedLength) {
        for (Field field : object.getClass().getDeclaredFields()) {
            if (field.getType() != boolean[].class) {
                continue;
            }
            try {
                field.setAccessible(true);
                boolean[] value = (boolean[]) field.get(object);
                if (value != null && value.length == expectedLength) {
                    return value;
                }
            } catch (Throwable ignored) {
            }
        }
        return new boolean[expectedLength];
    }

    private boolean setIntFieldIfExists(Object object, String fieldName, int value) {
        return setFieldIfExists(object, fieldName, () -> XpReflect.setIntField(object, fieldName, value));
    }

    private boolean setFieldIfExists(Object object, String fieldName, ThrowingRunnable write) {
        try {
            write.run();
            return true;
        } catch (Throwable throwable) {
            logSymbolFailure("field", classNameOf(object) + "#" + fieldName, throwable);
            return false;
        }
    }

    private void markSymbolStale(String feature, String symbol, Throwable throwable) {
        String key = feature + ":" + symbol;
        if (throwable != null && staleSymbolsReported.add(key)) {
            SelfCheckRegistry.markStale(feature, symbol,
                    throwable.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("unchecked")
    private List<Object> getOriginalTabs(Object mainTabState) throws Throwable {
        if (currentSymbols != null && !currentSymbols.tabsField.isEmpty()) {
            Object tabs = XpReflect.getObjectField(mainTabState, currentSymbols.tabsField);
            if (tabs instanceof List) return (List<Object>) tabs;
            throw new IllegalStateException("mapped tabs field is not a list");
        }
        for (Field field : mainTabState.getClass().getDeclaredFields()) {
            if (List.class.isAssignableFrom(field.getType())) {
                field.setAccessible(true);
                Object value = field.get(mainTabState);
                if (value instanceof List) {
                    return (List<Object>) value;
                }
            }
        }
        throw new NoSuchFieldError(mainTabState.getClass().getName() + "#<List>");
    }

    private List<Object> getFilteredTabs(Object mainTabState) throws Throwable {
        List<Object> filteredTabs = new ArrayList<>(getOriginalTabs(mainTabState));
        filteredTabs.removeIf(this::isHidden);
        return filteredTabs;
    }

    private boolean isHidden(Object tab) {
        String name = String.valueOf(tab);
        return (hideDiscovery && "DISCOVERY".equals(name)) || (hideTimeline && "TIMELINE".equals(name));
    }

    private int indexOf(List<Object> tabs, String name) {
        if (isHidden(name)) return -1;
        for (int i = 0; i < tabs.size(); i++) {
            if (name.equals(String.valueOf(tabs.get(i)))) return i;
        }
        return -1;
    }

    private boolean[] filterBooleanArray(List<Object> originalTabs, boolean[] original) {
        boolean[] kept = new boolean[original.length];
        int count = 0;
        for (int i = 0; i < originalTabs.size() && i < original.length; i++) {
            if (!isHidden(originalTabs.get(i))) kept[count++] = original[i];
        }
        return Arrays.copyOf(kept, count);
    }

    private static String stringifyTabs(List<Object> tabs) {
        return tabs.stream().map(String::valueOf).collect(Collectors.joining(", "));
    }

    private static List<CurrentTabSymbols> currentTabSymbols() {
        try {
            SymbolProfile active = SymbolSchema.activeForHooks(HookConfig.resolveModuleContextForHooks());
            JSONObject root = active.root();
            JSONObject symbols = root.optJSONObject("symbols");
            JSONObject bottomTabs = symbols == null ? null : symbols.optJSONObject("bottom_tabs");
            JSONArray array = bottomTabs == null ? null : bottomTabs.optJSONArray("current_tab_symbols");
            if (array == null || array.length() == 0) {
                SCHEMA.record(TAB_SYMBOLS_PATH, "schema_missing", "", true);
                return java.util.Collections.emptyList();
            }
            ArrayList<CurrentTabSymbols> result = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                JSONObject enabled = item.optJSONObject("enabled_fields");
                JSONObject index = item.optJSONObject("index_fields");
                if (enabled == null || index == null) {
                    continue;
                }
                Map<TabSlot, String> enabledFields = new EnumMap<>(TabSlot.class);
                for (TabSlot slot : FLAGGED_SLOTS) enabledFields.put(slot, enabled.optString(slot.key, ""));
                Map<TabSlot, String> indexFields = new EnumMap<>(TabSlot.class);
                for (TabSlot slot : TabSlot.values()) indexFields.put(slot, index.optString(slot.key, ""));
                result.add(new CurrentTabSymbols(
                        item.optString("state_class", ""), item.optString("enum_class", ""),
                        item.optString("group_tab_field", ""), enabledFields, indexFields,
                        index.optString("size", ""), item.optString("icons_field", ""),
                        item.optString("preloaded_field", ""), item.optString("tabs_field", ""),
                        item.optBoolean("preserve_icon_arrays", false)));
            }
            if (result.isEmpty()) {
                SCHEMA.record(TAB_SYMBOLS_PATH, "schema_invalid", "", true);
                return java.util.Collections.emptyList();
            }
            SCHEMA.record(TAB_SYMBOLS_PATH,
                    SymbolSchema.sourceKey(active.source()), result.get(0).stateClassName, false);
            return result;
        } catch (Throwable ignored) {
            SCHEMA.record(TAB_SYMBOLS_PATH, "schema_error", "", true);
            return java.util.Collections.emptyList();
        }
    }

    private static final Set<String> COMPACT_ROUTE_REMOVED = Set.of(
            "refresh", "group_flag", "phonebook_index", "more_index", "me_index", "size");

    private static String currentMethod(String role) {
        SymbolProfile active = SymbolSchema.activeForHooks(HookConfig.resolveModuleContextForHooks());
        JSONObject symbols = active == null || active.root() == null ? null : active.root().optJSONObject("symbols");
        JSONObject bottom = symbols == null ? null : symbols.optJSONObject("bottom_tabs");
        JSONObject methods = bottom == null ? null : bottom.optJSONObject("current_methods");
        JSONArray definitions = bottom == null ? null : bottom.optJSONArray("current_tab_symbols");
        JSONObject definition = definitions == null ? null : definitions.optJSONObject(0);
        if (definition != null && definition.optBoolean("preserve_icon_arrays", false)
                && methods != null && !methods.has(role)
                && COMPACT_ROUTE_REMOVED.contains(role)) {
            // These methods were removed from the compact host route. Do not fall
            // through to neighbouring names or report intentional absence as stale.
            return "";
        }
        return SCHEMA.string("symbols.bottom_tabs.current_methods." + role);
    }

    private record CurrentTabSymbols(String stateClassName, String enumClassName, String groupTabField,
            Map<TabSlot, String> enabledFields, Map<TabSlot, String> indexFields, String sizeField,
            String iconsField, String preloadedField, String tabsField, boolean preserveIconArrays) {}
}
