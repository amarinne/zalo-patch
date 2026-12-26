package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.TypedFieldAccess;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpReflect;

/**
 * Inbox conversation-list filtering + filter-popover categories.
 *
 * Inbox symbols drift between Zalo releases. The version-specific adapter, row, field, and
 * method names are resolved from the bundled/imported symbol schema; this class keeps behavior
 * and stable Android/Zalo anchors only.
 */
public final class InboxFeature extends Feature {
    private static final String FEATURE_FILTER = "inbox.filter";
    private static final String FEATURE_FILTER_BAR = "inbox.filter_bar";
    private static final String FEATURE_ROWS = "inbox.rows";
    private static final String FEATURE_MEDIA_BOX = "inbox.media_box";
    private static final String FEATURE_BUSINESS_BOX = "inbox.business_box";
    private static final String FEATURE_ZSTYLE_OA = "inbox.zstyle_oa";
    private static final String FEATURE_OA_CHATS = "inbox.oa_chats";
    private static final String FEATURE_TAP_DIAGNOSTICS = "inbox.tap_diagnostics";
    private static final String FEATURE_DELETED_GROUP = "inbox.deleted_group";
    private static final String MESSAGE_VIEW_CLASS = "com.zing.zalo.ui.maintab.msg.MessagesView";
    private static final String CONVERSATION_CLASS =
            "com.zing.zalo.data.chat.model.tabmessage.Conversation";
    // Native category integers. Field name is schema-provided and drifts between Zalo builds.
    private static final int CAT_OA = 4;

    private static final String CATEGORY_FOCUSED = "focused";
    private static final String CATEGORY_NORMAL = "normal";
    private static final String CATEGORY_GROUPS = "groups";
    private static final String CATEGORY_OA = "oa";
    private static final String CATEGORY_MEDIA = "media";
    private static final String CATEGORY_STRANGERS = "strangers";

    // Process default comes from restart-applied settings; chip taps remain session-only.
    private volatile String sessionSelectedCategory = CATEGORY_FOCUSED;
    private volatile InboxListUpdate lastInboxListUpdate;
    private java.lang.ref.WeakReference<android.view.View> e2eRecycler = new java.lang.ref.WeakReference<>(null);
    private java.lang.ref.WeakReference<android.view.View> e2eStrangers = new java.lang.ref.WeakReference<>(null);
    private volatile Object liveMessagesView;
    private InboxNativeRoute strangerRoute;
    private Class<?> strangerDestination;
    private boolean preferConversationUid;
    private boolean defaultStrangersPending;
    private boolean rowsCompatible = true;
    private String rowsCompatibilityError = "";
    private volatile Object deletedGroupRepository;
    private volatile boolean deletedGroupCheckUnavailable;
    private volatile boolean deletedGroupCheckInstalled;

    /** Adapter class discovered at runtime when the schema has no mapping. */
    private static volatile String discoveredAdapterClass = "";
    private static final java.util.Set<String> loggedAdapterNames =
            ConcurrentHashMap.newKeySet();
    private static final java.util.Set<String> hookedAdapterClasses = ConcurrentHashMap.newKeySet();
    private static final String MEDIA_BOX_LAYOUT = "item_channel_media_box";
    private static final String MEDIA_BOX_TARGET = "LayoutInflater#inflate(" + MEDIA_BOX_LAYOUT + ")";
    private static final SchemaSymbols SCHEMA = new SchemaSymbols("inbox.schema", "inbox");
    private final boolean mediaCompatible;
    private final String mediaCompatibilityError;
    private final boolean categoriesCompatible;
    private final String categoryCompatibilityError;
    private boolean hideMediaEnabled;
    private boolean hideBusinessBoxEnabled;
    private boolean hideZStyleOaEnabled;
    private boolean hideOaChatsEnabled;
    private boolean categoriesEnabled;
    private boolean categoriesConfigured;

    /**
     * Per-process row anchors + resolved handles. Schema names are read once through the
     * existing helpers (so {@code inbox.schema} source bookkeeping is unchanged); per-row
     * reflection then uses cached handles. The overlay is adopted before features hook, so
     * these are stable for the process. {@code messageAdapterClass()} stays dynamic:
     * runtime discovery can set {@code discoveredAdapterClass} after install.
     */
    private static final Object ROW_ANCHORS_LOCK = new Object();
    private static volatile RowAnchors ROW_ANCHORS;
    private static final XpReflect.MemberCache<Method> ROW_METHODS = new XpReflect.MemberCache<>();
    private static final XpReflect.MemberCache<Field> ROW_CONVERSATION_FIELDS = new XpReflect.MemberCache<>();
    private static volatile Class<?> DELETED_GROUP_CLASS;
    private static volatile boolean DELETED_GROUP_CLASS_MISS;

    // Debug diagnostics gate on debug.zalopatch at use time. Never gate permanent feature hooks on
    // diagnostics state.

    public InboxFeature(ClassLoader classLoader, boolean mediaCompatible,
                        String mediaCompatibilityError, boolean categoriesCompatible,
                        String categoryCompatibilityError, boolean rowsCompatible,
                        String rowsCompatibilityError) {
        super(classLoader);
        this.mediaCompatible = mediaCompatible;
        this.mediaCompatibilityError = mediaCompatibilityError;
        this.categoriesCompatible = categoriesCompatible;
        this.categoryCompatibilityError = categoryCompatibilityError;
        this.rowsCompatible = rowsCompatible;
        this.rowsCompatibilityError = rowsCompatibilityError;
    }

    @Override
    public String getFeatureName() {
        return "Inbox";
    }

    @Override
    public void doHook() {
        boolean configuredHideMedia = HookConfig.isEnabled(Tweaks.KEY_HIDE_MEDIA_BOX);
        boolean configuredHideBiz = HookConfig.isEnabled(Tweaks.KEY_HIDE_BUSINESS_BOX);
        boolean configuredHideZStyleOa = HookConfig.isEnabled(Tweaks.KEY_HIDE_ZSTYLE_OA);
        boolean configuredHideOaChats = HookConfig.isEnabled(Tweaks.KEY_HIDE_OA_CHATS);
        boolean configuredCategories = HookConfig.isEnabled(Tweaks.KEY_FILTER_POPOVER_CATEGORIES);
        boolean anyListFilter = configuredHideMedia || configuredHideBiz
                || configuredHideZStyleOa || configuredHideOaChats || configuredCategories;
        hideMediaEnabled = configuredHideMedia && mediaCompatible;
        hideBusinessBoxEnabled = configuredHideBiz && mediaCompatible;
        hideZStyleOaEnabled = configuredHideZStyleOa && categoriesCompatible;
        hideOaChatsEnabled = configuredHideOaChats && categoriesCompatible;
        categoriesEnabled = configuredCategories && categoriesCompatible;
        categoriesConfigured = configuredCategories;
        SymbolProfile selected = SymbolSchema.activeForHooks(HookConfig.resolveModuleContextForHooks());
        preferConversationUid = selected.source().startsWith("DexKit") || selected.source().startsWith("Fallback");
        if (configuredCategories) {
            prepareStrangerRoute();
            defaultStrangersPending = strangerRoute != null
                    && HookConfig.isEnabled(Tweaks.KEY_CATEGORY_STRANGERS)
                    && HookConfig.getLevel(Tweaks.KEY_DEFAULT_INBOX_FILTER) == 4;
        }
        sessionSelectedCategory = configuredDefaultCategory(
                categoriesEnabled
                        ? HookConfig.getLevel(Tweaks.KEY_DEFAULT_INBOX_FILTER) : 0,
                HookConfig.isEnabled(Tweaks.KEY_CATEGORY_GROUPS),
                categoriesEnabled && HookConfig.isEnabled(Tweaks.KEY_CATEGORY_OA),
                false); // Strangers opens a separate native screen; never filter the inbox by its box row.
        if (!anyListFilter) {
            SelfCheckRegistry.markDisabled(FEATURE_FILTER, messageAdapterClass());
        }
        markInboxTogglePreflight(FEATURE_MEDIA_BOX, configuredHideMedia, mediaCompatible,
                mediaCompatibilityError, MEDIA_BOX_TARGET);
        markInboxTogglePreflight(FEATURE_BUSINESS_BOX, configuredHideBiz, mediaCompatible,
                mediaCompatibilityError, "Business Box row filter");
        markInboxTogglePreflight(FEATURE_ZSTYLE_OA, configuredHideZStyleOa, categoriesCompatible,
                categoryCompatibilityError, "zStyle OA row filter");
        markInboxTogglePreflight(FEATURE_OA_CHATS, configuredHideOaChats, categoriesCompatible,
                categoryCompatibilityError, "OA row filter");
        markInboxTogglePreflight(FEATURE_FILTER_BAR, configuredCategories, categoriesCompatible,
                categoryCompatibilityError, "RecyclerView.setAdapter");
        // Row-behavior symbols (friend follow, topOut marker, box rows, adapter field)
        // are validated up front; a drifted letter fails closed here with its reason
        // instead of misclassifying rows. The core filter keeps its own gate above.
        if (rowsCompatible) {
            SelfCheckRegistry.markStatus(FEATURE_ROWS, "ok", "row symbols",
                    "friend follow, topOut, box rows, adapter field", "");
        } else {
            SelfCheckRegistry.markStale(FEATURE_ROWS, "structural preflight",
                    rowsCompatibilityError);
        }
        boolean debugEnabled = HookConfig.isDebugEnabled();
        SelfCheckRegistry.markDisabled("inbox.e2e", "host acceptance off");
        if (!debugEnabled) {
            SelfCheckRegistry.markDisabled(FEATURE_TAP_DIAGNOSTICS, "debug diagnostics off");
        }

        if (anyListFilter) {
            String adapter = messageAdapterClass();
            boolean pinnedOk = false;
            if (!adapter.isEmpty()) {
                try {
                    Class<?> adapterClass = XpReflect.findClass(adapter, classLoader);
                    pinnedOk = installListHooks(adapterClass);
                } catch (Throwable pinnedGone) {
                    // Pinned adapter renamed on this release; fall through to runtime discovery.
                    log("Pinned adapter " + adapter + " unavailable; using runtime discovery");
                }
            }
            if (!pinnedOk) {
                runGuarded("Adapter discovery", FEATURE_FILTER, "MessagesView attach",
                        this::hookAdapterDiscovery);
                SelfCheckRegistry.markInstalled(FEATURE_FILTER, "adapter discovery", 0);
            }
        }
        if (configuredCategories) {
            // Inject the bar whenever the user wants it; the setAdapter matcher uses the
            // runtime-discovered adapter, so a renamed release still shows the UI. Category
            // filtering itself degrades gracefully without the category discriminator.
            runGuarded("Inbox filter bar", FEATURE_FILTER_BAR, "RecyclerView.setAdapter",
                    this::hookInboxFilterBar);
        }
        if (configuredHideMedia) {
            runGuarded("Media box layout", FEATURE_MEDIA_BOX,
                    MEDIA_BOX_TARGET,
                    this::hookMediaBoxLayout);
        }
        if (anyListFilter && HookConfig.isDebugEnabled()) {
            // Debug-started processes only: headless inbox verification stimulus.
            runGuarded("Inbox behave stimulus", FEATURE_FILTER, BEHAVE_ACTION,
                    this::hookBehaveStimulus);
            runGuarded("Inbox E2E observation", "inbox.e2e", InboxE2eProbe.ACTION,
                    () -> InboxE2eProbe.register(() -> lastInboxListUpdate, () -> e2eRecycler.get(), () -> e2eStrangers.get(),
                            () -> sessionSelectedCategory,
                            () -> SCHEMA.string("symbols.inbox.adapter_item_method"),
                            () -> rowAnchors().rowUidMethod));
        }
    }

    /** Test-only stimulus action for debug-only headless inbox verification. */
    static final String BEHAVE_ACTION = "com.ez.zalopatch.behave.INBOX_CATEGORY";
    private static final String BEHAVE_EXTRA_CATEGORY = "category";

    /**
     * Applies a session chip selection and re-runs the filter from the cached list — the
     * same path a chip tap drives, minus chip restyling. Session-only: no pref writes and
     * no navigation. The receiver exists only in debug-started processes and every
     * broadcast re-checks the debug gate plus a fixed category allow-list, so the
     * exported flag (required for shell-sent test broadcasts) cannot reach normal use.
     */
    private void hookBehaveStimulus() throws Throwable {
        onDebugBroadcast(BEHAVE_ACTION, intent -> {
            String category = intent.getStringExtra(BEHAVE_EXTRA_CATEGORY);
            if (!CATEGORY_NORMAL.equals(category) && !CATEGORY_GROUPS.equals(category)
                    && !CATEGORY_OA.equals(category) && !CATEGORY_FOCUSED.equals(category)) {
                return;
            }
            sessionSelectedCategory = category;
            refreshInbox();
            SelfCheckRegistry.markSuppressed(FEATURE_FILTER_BAR, "behave:" + category, "stimulus applied");
        });
    }

    // ---------------------------------------------------------------- list filtering

    /**
     * Hides the media-box row through its stable layout name instead of a mapped
     * item class: collapsing the inflated {@code item_channel_media_box} root needs
     * no symbols at all. Per-inflation cost is one integer comparison otherwise.
     */
    private void hookMediaBoxLayout() throws Throwable {
        final com.ez.zalopatch.xposed.core.UiOutcomeObserver outcome = new com.ez.zalopatch.xposed.core.UiOutcomeObserver();
        final int[] layoutId = {0};
        XpHooks.After collapse = param -> {
            if (!(param.getResult() instanceof android.view.View)
                    || param.args == null || param.args.length == 0
                    || !(param.args[0] instanceof Integer)) {
                return;
            }
            android.view.View root = (android.view.View) param.getResult();
            if (layoutId[0] == 0) {
                try {
                    layoutId[0] = root.getResources().getIdentifier(
                            MEDIA_BOX_LAYOUT, "layout", "com.zing.zalo");
                } catch (Throwable ignored) {
                    return;
                }
            }
            if (layoutId[0] == 0
                    || ((Integer) param.args[0]).intValue() != layoutId[0]) {
                return;
            }
            outcome.afterBind(FEATURE_MEDIA_BOX, "inbox_media_box", root, () -> true);
            HostViews.collapse(root);
            SelfCheckRegistry.incrementHit(FEATURE_MEDIA_BOX,
                    MEDIA_BOX_TARGET, "row collapsed");
        };
        int hooked = XpHooks.hookAllMethods(FEATURE_MEDIA_BOX,
                android.view.LayoutInflater.class, "inflate", collapse).size();
        if (hooked == 0) {
            SelfCheckRegistry.markStale(FEATURE_MEDIA_BOX,
                    MEDIA_BOX_TARGET,
                    "no inflate overloads found");
            return;
        }
        SelfCheckRegistry.markInstalled(FEATURE_MEDIA_BOX,
                MEDIA_BOX_TARGET, hooked);
    }

    /**
     * Adapter discovery without mapping: MessagesView is stable, so its
     * constructors are hooked and the first RecyclerView.Adapter-typed field
     * found names the inbox adapter. The setAdapter backup covers adapters
     * attached before field initialization. Install is idempotent per class.
     */
    private void hookAdapterDiscovery() throws Throwable {
        Class<?> messagesView = XpReflect.findClass(MESSAGE_VIEW_CLASS, classLoader);
        XpHooks.After discover = param -> tryDiscoverAdapter(param.thisObject);
        XpHooks.hookAllConstructors(FEATURE_FILTER, messagesView, null, discover);
        Class<?> recyclerViewClass = XpReflect.findClass(
                "androidx.recyclerview.widget.RecyclerView", classLoader);
        XpHooks.hookAllMethods(FEATURE_FILTER, recyclerViewClass, "setAdapter",
                (XpHooks.After) param -> {
                Object adapter = param.args.length > 0 ? param.args[0] : null;
                if (adapter == null || param.thisObject == null) {
                    return;
                }
                String adapterName = adapter.getClass().getName();
                boolean loggedNew = loggedAdapterNames.add(adapterName);
                boolean pinnedToOther = !discoveredAdapterClass.isEmpty()
                        && !discoveredAdapterClass.equals(adapterName);
                if (pinnedToOther && !loggedNew) {
                    return;
                }
                boolean underMessages = underMessagesView(param.thisObject);
                boolean inboxCandidate = isInboxAdapterCandidate(adapter.getClass());
                if (loggedNew) {
                    log("setAdapter observed: " + adapterName
                            + " underMessages=" + underMessages
                            + " inboxCandidate=" + inboxCandidate);
                }
                if (shouldAttemptAdapterHook(
                        discoveredAdapterClass, adapterName, underMessages, inboxCandidate)) {
                    Object ancestorView = findMessagesView(param.thisObject);
                    if (ancestorView != null) {
                        liveMessagesView = ancestorView;
                    } else {
                        captureMessagesView(adapter);
                    }
                    // Hook the inbox adapter, then inject the bar immediately instead of
                    // waiting for another setAdapter: the first attach is often the only one.
                    boolean installed = installListHooks(adapter.getClass());
                    if (installed && categoriesConfigured
                            && param.thisObject instanceof android.view.View) {
                        final android.view.View recyclerView =
                                (android.view.View) param.thisObject;
                        recyclerView.post(() -> injectFilterBar(recyclerView));
                    }
                }
                });
    }

    private void tryDiscoverAdapter(Object messagesView) {
        if (messagesView == null) {
            return;
        }
        if (!discoveredAdapterClass.isEmpty()) {
            installListHooksForName(discoveredAdapterClass);
            return;
        }
        XpReflect.anyInstanceField(messagesView.getClass(),
                field -> isRecyclerAdapterType(field.getType()) && installListHooks(field.getType()));
    }

    private boolean isRecyclerAdapterType(Class<?> type) {
        if (type == null) {
            return false;
        }
        try {
            Class<?> base = Class.forName(
                    "androidx.recyclerview.widget.RecyclerView$Adapter", false, classLoader);
            return base.isAssignableFrom(type);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Structural inbox-adapter test that survives renames: direct Conversation use,
     * or at least two MessagesView fields (the stable host view the adapter binds).
     */
    private boolean isInboxAdapterCandidate(Class<?> adapterClass) {
        if (holdsConversation(adapterClass)) {
            return true;
        }
        try {
            Class<?> messagesView = XpReflect.findClass(MESSAGE_VIEW_CLASS, classLoader);
            int[] fields = {0};
            return XpReflect.anyInstanceField(adapterClass,
                    field -> messagesView.isAssignableFrom(field.getType()) && ++fields[0] >= 2);
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** True when the adapter mentions Conversation in fields or method signatures. */
    private boolean holdsConversation(Class<?> adapterClass) {
        if (adapterClass == null) {
            return false;
        }
        try {
            Class<?> conversation = XpReflect.findClass(CONVERSATION_CLASS, classLoader);
            for (Class<?> current = adapterClass; current != null && current != Object.class;
                    current = current.getSuperclass()) {
                for (java.lang.reflect.Field field : current.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    if (conversation.isAssignableFrom(field.getType())) {
                        return true;
                    }
                }
                for (java.lang.reflect.Method method : current.getDeclaredMethods()) {
                    if (conversation.isAssignableFrom(method.getReturnType())) {
                        return true;
                    }
                    for (Class<?> param : method.getParameterTypes()) {
                        if (conversation.isAssignableFrom(param)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private boolean underMessagesView(Object view) {
        return findMessagesView(view) != null;
    }

    /**
     * The MessagesView ancestor of a view, or null. The adapter-field route goes stale
     * whenever Zalo attaches an adapter that carries no view reference, which made the
     * Strangers chip appear and vanish by navigation; the attached hierarchy is current
     * by construction.
     */
    private Object findMessagesView(Object view) {
        if (!(view instanceof android.view.View start)) return null;
        java.util.function.Predicate<android.view.View> isMessagesView =
                node -> node.getClass().getName().equals(MESSAGE_VIEW_CLASS);
        return isMessagesView.test(start) ? start : HostViews.ancestor(start, 23, isMessagesView);
    }

    private void installListHooksForName(String className) {
        if (className == null || className.isEmpty()) {
            return;
        }
        try {
            installListHooks(XpReflect.findClass(className, classLoader));
        } catch (Throwable throwable) {
            logSymbolFailure("class", className, throwable);
        }
    }

    private synchronized boolean installListHooks(Class<?> adapterClass) {
        if (adapterClass == null) {
            return false;
        }
        if (!hookedAdapterClasses.add(adapterClass.getName())) {
            return true;
        }
        try {
            hookMessageListFiltering(adapterClass);
            if (discoveredAdapterClass == null || discoveredAdapterClass.isEmpty()) {
                discoveredAdapterClass = adapterClass.getName();
            }
            return true;
        } catch (Throwable throwable) {
            hookedAdapterClasses.remove(adapterClass.getName());
            logSymbolFailure("class", adapterClass.getName(), throwable);
            return false;
        }
    }

    private void hookMessageListFiltering(Class<?> adapterClass) throws Throwable {
        int hooked = 0;
        for (Method method : adapterClass.getDeclaredMethods()) {
            if (!InboxListUpdate.accepts(method)) {
                continue;
            }
            XpHooks.hookMethod(FEATURE_FILTER, method, (XpHooks.Before) param -> {
                if (param.args.length < 1 || !(param.args[0] instanceof List)) {
                    return;
                }
                // Snapshot before filtering; replay must use this exact invocation.
                lastInboxListUpdate = new InboxListUpdate(method, param.thisObject, param.args);
                param.args[0] = filterInboxItems((List<?>) param.args[0]);
            });
            hooked++;
        }
        String adapterName = adapterClass.getName();
        log("Adapter list hooks installed -> " + hooked + " methods on " + adapterName);
        if (hooked == 0) {
            if (shouldReportMissingListSetters(discoveredAdapterClass)) {
                List<String> rows = new ArrayList<>(List.of(FEATURE_FILTER));
                if (hideMediaEnabled) rows.add(FEATURE_MEDIA_BOX);
                if (hideBusinessBoxEnabled) rows.add(FEATURE_BUSINESS_BOX);
                if (hideZStyleOaEnabled) rows.add(FEATURE_ZSTYLE_OA);
                if (hideOaChatsEnabled) rows.add(FEATURE_OA_CHATS);
                for (String row : rows) {
                    SelfCheckRegistry.markStale(row, adapterName, "no List setter methods");
                }
            }
            throw new NoSuchMethodException(adapterName + " has no List setter methods");
        }
        List<String> rows = new ArrayList<>(List.of(FEATURE_FILTER));
        if (hideBusinessBoxEnabled) rows.add(FEATURE_BUSINESS_BOX);
        if (hideZStyleOaEnabled) rows.add(FEATURE_ZSTYLE_OA);
        if (hideOaChatsEnabled) rows.add(FEATURE_OA_CHATS);
        for (String row : rows) {
            SelfCheckRegistry.markInstalled(row, adapterName, hooked);
        }
    }

    static boolean shouldAttemptAdapterHook(String discoveredAdapter, String candidateAdapter,
                                            boolean underMessages, boolean inboxCandidate) {
        if (candidateAdapter == null || candidateAdapter.isEmpty()) {
            return false;
        }
        if (discoveredAdapter != null && !discoveredAdapter.isEmpty()) {
            return discoveredAdapter.equals(candidateAdapter);
        }
        return underMessages || inboxCandidate;
    }

    static boolean shouldReportMissingListSetters(String discoveredAdapter) {
        return discoveredAdapter == null || discoveredAdapter.isEmpty();
    }

    private static void markInboxTogglePreflight(String feature, boolean configured,
                                                 boolean compatible, String error, String label) {
        if (!configured) {
            SelfCheckRegistry.markDisabled(feature, label);
        } else if (!compatible) {
            SelfCheckRegistry.markStale(feature, "structural preflight", error);
        }
    }

    private List<Object> filterInboxItems(List<?> original) {
        try {
            return filterInboxItemsOrThrow(original);
        } catch (Throwable throwable) {
            logSymbolFailure("filter", messageAdapterClass(), throwable);
            return new ArrayList<>(original);
        }
    }

    private List<Object> filterInboxItemsOrThrow(List<?> original) {
        boolean hideMedia = hideMediaEnabled;
        boolean hideBiz = hideBusinessBoxEnabled;
        String category = sessionSelectedCategory;
        boolean hideOa = InboxRowFilter.shouldHideOaInCategory(
                hideOaChatsEnabled, category, CATEGORY_FOCUSED);
        boolean hideZStyle = hideZStyleOaEnabled && CATEGORY_FOCUSED.equals(category);
        boolean applyCategory = !CATEGORY_FOCUSED.equals(category);

        if (!hideMedia && !hideBiz && !hideOa && !hideZStyle && !applyCategory) {
            return new ArrayList<>(original);
        }

        List<Object> filtered = new ArrayList<>(original.size());
        List<Object> mediaFiltered = new ArrayList<>(original.size());
        int classifiable = 0;
        int removedMedia = 0;
        int removedBiz = 0;
        int removedOa = 0;
        int removedZStyle = 0;
        for (Object item : original) {
            if (hideMedia && isVerifiedMediaBoxRow(item)) {
                removedMedia++;
                continue;
            }
            if (hideBiz && isVerifiedBizBoxRow(item)) {
                removedBiz++;
                continue;
            }
            mediaFiltered.add(item);
            if (hideOa && isOaItem(item)) {
                removedOa++;
                continue;
            }
            if (hideZStyle && isZStyleOaRow(item)) {
                removedZStyle++;
                continue;
            }
            if (applyCategory) {
                if (conversationOf(item) != null) {
                    classifiable++;
                }
                if (!belongsToCategory(item, category)) {
                    continue;
                }
            }
            filtered.add(item);
        }
        reportRemoved(FEATURE_MEDIA_BOX, "verified Media Box rows removed=", removedMedia);
        reportRemoved(FEATURE_BUSINESS_BOX, "verified Business Box rows removed=", removedBiz);
        reportRemoved(FEATURE_OA_CHATS, "OA rows hidden=", removedOa);
        reportRemoved(FEATURE_ZSTYLE_OA, "zStyle OA rows hidden=", removedZStyle);
        if (applyCategory && classifiable == 0 && !original.isEmpty()) {
            logSymbolFailure("filter", messageAdapterClass(),
                    new IllegalStateException("no classifiable items; showing all"));
            return mediaFiltered;
        }
        if (applyCategory) {
            log("Filter category=" + category + " in=" + original.size() + " out=" + filtered.size());
            SelfCheckRegistry.markSuppressed(FEATURE_FILTER, messageAdapterClass(),
                    "category=" + category + " in=" + original.size() + " out=" + filtered.size()
                            + " unknown=" + countUnknownItems(original));
        } else if (hideMedia || hideBiz || hideOa || hideZStyle) {
            SelfCheckRegistry.markSuppressed(FEATURE_FILTER, messageAdapterClass(),
                    "declutter in=" + original.size() + " out=" + filtered.size());
        }
        return filtered;
    }

    private static void reportRemoved(String row, String label, int removed) {
        if (removed > 0) SelfCheckRegistry.incrementHit(row, messageAdapterClass(), label + removed);
    }

    private boolean isVerifiedMediaBoxRow(Object item) {
        String mapped = SymbolSchema.string(HookConfig.resolveModuleContextForHooks(),
                "symbols.inbox.media_box_item_class", "");
        if (item == null || mapped.isEmpty() || !mapped.equals(item.getClass().getName())) return false;
        return matchesSentinelUid(item, MEDIA_BOX_ACCESSORS, "-8");
    }

    private boolean isVerifiedBizBoxRow(Object item) {
        if (item == null) return false;
        String mapped = SymbolSchema.string(HookConfig.resolveModuleContextForHooks(),
                "symbols.inbox.biz_box_item_class", "");
        return (mapped.isEmpty() ? hasBizBoxConstructor(item.getClass()) : mapped.equals(item.getClass().getName()))
                && matchesSentinelUid(item, BIZ_BOX_ACCESSORS, InboxRowFilter.BIZ_BOX_SENTINEL);
    }

    private boolean isZStyleOaRow(Object item) {
        Object conversation = conversationOf(item);
        if (conversation == null || !isOaItem(item)) return false;
        String dpnField = rowAnchors().conversationDpnField;
        String displayName = dpnField.isEmpty() ? null : stringField(conversation, dpnField);
        return InboxRowFilter.shouldHideZStyleOaInCategory(
                hideZStyleOaEnabled, sessionSelectedCategory, CATEGORY_FOCUSED, true, displayName);
    }

    private static boolean hasBizBoxConstructor(Class<?> rowClass) {
        for (java.lang.reflect.Constructor<?> ctor : rowClass.getDeclaredConstructors()) {
            Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 2 && CONVERSATION_CLASS.equals(params[0].getName())
                    && params[1] == String.class) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesSentinelUid(Object item, Map<String, String> cache, String sentinel) {
        try {
            String uidMethod = sentinelUidMethod(item, cache, sentinel);
            return !uidMethod.isEmpty() && sentinel.equals(callRowMethod(item, uidMethod));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static final java.util.Map<String, String> MEDIA_BOX_ACCESSORS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, String> BIZ_BOX_ACCESSORS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final String NO_SENTINEL_ACCESSOR = "";

    private static String sentinelUidMethod(Object item, Map<String, String> cache, String sentinel) {
        if (item == null) return NO_SENTINEL_ACCESSOR;
        Class<?> rowClass = item.getClass();
        String cached = cache.get(rowClass.getName());
        if (cached != null) return cached;
        String found = NO_SENTINEL_ACCESSOR;
        for (Method method : rowClass.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || method.getParameterTypes().length != 0
                    || method.getReturnType() != String.class) {
                continue;
            }
            try {
                method.setAccessible(true);
                if (sentinel.equals(method.invoke(item))) {
                    found = method.getName();
                    break;
                }
            } catch (Throwable ignored) {
            }
        }
        cache.put(rowClass.getName(), found);
        return found;
    }

    // ---------------------------------------------------------------- module-owned filter bar

    private static final String FILTER_BAR_TAG = "zp_filter_bar";
    private static final String CHIP_ALL = "all";
    private static final int FILTER_BAR_ELEVATION_DP = 8;
    static final int LIGHT_BAR_BG = 0xFFFFFFFF;
    static final int LIGHT_CHIP_BG = 0xFFF0F2F5;
    static final int LIGHT_CHIP_TEXT = 0xFF333333;
    static final int DARK_BAR_BG = 0xFF191919;
    static final int DARK_CHIP_BG = 0xFF2C2C2E;
    static final int DARK_CHIP_TEXT = 0xFFC8C8CC;
    static final int SELECTED_CHIP_BG = 0xFF0068FF;
    static final int SELECTED_CHIP_TEXT = 0xFFFFFFFF;
    private static final String[] DEFAULT_CHIP_LABELS = {"All", "Chats", "Groups", "OA", "Strangers"};
    private static final ChipBarPalette LIGHT_PALETTE = new ChipBarPalette(
            false, LIGHT_BAR_BG, LIGHT_CHIP_BG, LIGHT_CHIP_TEXT, SELECTED_CHIP_BG, SELECTED_CHIP_TEXT);
    private static final ChipBarPalette DARK_PALETTE = new ChipBarPalette(
            true, DARK_BAR_BG, DARK_CHIP_BG, DARK_CHIP_TEXT, SELECTED_CHIP_BG, SELECTED_CHIP_TEXT);
    private final java.util.List<android.widget.TextView> filterChips = new ArrayList<>();
    private ChipBarPalette chipBarPalette = LIGHT_PALETTE;

    record ChipBarPalette(boolean dark, int barBackground, int chipUnselectedBackground,
            int chipUnselectedText, int chipSelectedBackground, int chipSelectedText) {}

    /**
     * Module-owned UI surface: a horizontal chip bar inserted above the inbox list. Unlike the
     * popover, this is our own view hierarchy, so click handling is reliable and doesn't depend on
     * Zalo's obfuscated popover dispatch. Anchored via the stable RecyclerView.setAdapter +
     * the inbox adapter class; placed in the RecyclerView's parent.
     */
    private void hookInboxFilterBar() throws Throwable {
        Class<?> recyclerViewClass = XpReflect.findClass(
                "androidx.recyclerview.widget.RecyclerView", classLoader);
        XpHooks.hookAllMethods(FEATURE_FILTER_BAR, recyclerViewClass, "setAdapter",
                (XpHooks.After) param -> {
                if (HookConfig.isDebugEnabled() && param.thisObject instanceof android.view.View) {
                    android.view.View observed = (android.view.View) param.thisObject;
                    int contactListId = observed.getResources().getIdentifier("contactlist", "id", "com.zing.zalo");
                    if (contactListId != 0 && observed.getId() == contactListId) {
                        e2eStrangers = new java.lang.ref.WeakReference<>(observed);
                    }
                }
                // Visibility follows the user's setting, not static compatibility: the matcher below
                // already limits injection to the inbox adapter.
                if (!categoriesConfigured) return;
                Object adapter = param.args.length > 0 ? param.args[0] : null;
                if (adapter == null || !messageAdapterClass().equals(adapter.getClass().getName())) {
                    return;
                }
                captureMessagesView(adapter);
                if (param.thisObject instanceof android.view.View) {
                    final android.view.View rv = (android.view.View) param.thisObject;
                    if (HookConfig.isDebugEnabled()) e2eRecycler = new java.lang.ref.WeakReference<>(rv);
                    rv.post(() -> injectFilterBar(rv));
                }
                });
        log("Inbox filter bar hooked on RecyclerView.setAdapter");
    }

    private void injectFilterBar(android.view.View recyclerView) {
        try {
            // Walk up to the nearest vertical LinearLayout and insert the bar just above the
            // subtree containing the list, so it stacks above the list instead of hiding behind it.
            android.view.View child = recyclerView;
            android.view.ViewParent par = child.getParent();
            android.view.ViewGroup verticalParent = null;
            while (par instanceof android.view.ViewGroup) {
                android.view.ViewGroup vg = (android.view.ViewGroup) par;
                if (vg instanceof android.widget.LinearLayout
                        && ((android.widget.LinearLayout) vg).getOrientation()
                        == android.widget.LinearLayout.VERTICAL) {
                    verticalParent = vg;
                    break;
                }
                child = vg;
                par = vg.getParent();
            }
            if (verticalParent == null) {
                injectFilterBarOverlay(recyclerView);
                return;
            }
            if (verticalParent.findViewWithTag(FILTER_BAR_TAG) != null) {
                return; // already present
            }
            android.content.Context ctx = recyclerView.getContext();
            android.view.View bar = buildFilterBar(ctx, recyclerView);
            bar.setTag(FILTER_BAR_TAG);
            int idx = verticalParent.indexOfChild(child);
            verticalParent.addView(bar, idx);
            SelfCheckRegistry.markSuppressed(FEATURE_FILTER_BAR, "module chip bar",
                    "parent=" + verticalParent.getClass().getName());
            log("Filter bar injected above " + child.getClass().getSimpleName()
                    + " in " + verticalParent.getClass().getName());
        } catch (Throwable t) {
            SelfCheckRegistry.markFailed(FEATURE_FILTER_BAR, "module chip bar", t);
            log("injectFilterBar failed: " + t.getClass().getSimpleName());
        }
    }

    private void injectFilterBarOverlay(android.view.View recyclerView) {
        android.view.ViewGroup parent = nearestUsableParent(recyclerView);
        if (parent == null) {
            log("filter bar: no usable parent found");
            return;
        }
        if (parent.findViewWithTag(FILTER_BAR_TAG) != null) {
            return;
        }
        android.content.Context ctx = recyclerView.getContext();
        android.view.View bar = buildFilterBar(ctx, recyclerView);
        bar.setTag(FILTER_BAR_TAG);
        bar.setElevation(dp(ctx, FILTER_BAR_ELEVATION_DP));
        android.view.ViewGroup.LayoutParams params = overlayParams(parent);
        parent.addView(bar, params);
        SelfCheckRegistry.markSuppressed(FEATURE_FILTER_BAR, "module chip bar overlay",
                "parent=" + parent.getClass().getName());
        log("Filter bar overlay injected in " + parent.getClass().getName());
    }

    private android.view.ViewGroup nearestUsableParent(android.view.View view) {
        android.view.ViewParent parent = view.getParent();
        while (parent instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) parent;
            String name = group.getClass().getName();
            if (group instanceof android.widget.FrameLayout
                    || group instanceof android.widget.RelativeLayout
                    || name.contains("ConstraintLayout")
                    || group.getChildCount() > 0) {
                return group;
            }
            parent = group.getParent();
        }
        android.view.View root = view.getRootView();
        return root instanceof android.view.ViewGroup ? (android.view.ViewGroup) root : null;
    }

    private android.view.ViewGroup.LayoutParams overlayParams(android.view.ViewGroup parent) {
        int height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
        if (parent instanceof android.widget.FrameLayout) {
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, height);
            lp.gravity = android.view.Gravity.TOP;
            return lp;
        }
        if (parent instanceof android.widget.RelativeLayout) {
            android.widget.RelativeLayout.LayoutParams lp = new android.widget.RelativeLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, height);
            lp.addRule(android.widget.RelativeLayout.ALIGN_PARENT_TOP);
            return lp;
        }
        return new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, height);
    }

    static ChipBarPalette resolveChipBarPalette(Integer opaqueContainerBg, boolean systemNight) {
        boolean dark = opaqueContainerBg != null ? isDarkColor(opaqueContainerBg) : systemNight;
        ChipBarPalette base = dark ? DARK_PALETTE : LIGHT_PALETTE;
        int barBg = java.util.Objects.requireNonNullElse(opaqueContainerBg, base.barBackground);
        return new ChipBarPalette(dark, barBg, base.chipUnselectedBackground,
                base.chipUnselectedText, base.chipSelectedBackground, base.chipSelectedText);
    }

    static boolean isDarkColor(int argb) {
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        return (r * 299 + g * 587 + b * 114) < 128_000;
    }

    static String[] resolveChipLabels(String[] entries) {
        String[] labels = DEFAULT_CHIP_LABELS.clone();
        for (int i = 0; entries != null && i < Math.min(labels.length, entries.length); i++) {
            if (entries[i] != null && !entries[i].trim().isEmpty()) labels[i] = entries[i];
        }
        return labels;
    }

    private static Integer resolveOpaqueBackground(android.view.View anchor) {
        for (Object cur = anchor; cur instanceof android.view.View v; cur = v.getParent()) {
            if (v.getBackground() instanceof android.graphics.drawable.ColorDrawable cd
                    && (cd.getColor() >>> 24) == 0xFF) {
                return cd.getColor();
            }
        }
        return null;
    }

    private static boolean isSystemNight(android.content.Context ctx) {
        return (ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private static String[] loadChipLabels(android.content.Context ctx) {
        try {
            java.util.Locale override = HookConfig.isStandaloneEmbedded()
                    ? com.ez.zalopatch.EmbeddedConfig.localeForLanguage(
                            com.ez.zalopatch.EmbeddedConfig.language(ctx))
                    : null;
            android.content.res.Resources res = ReactionEmojiResources.load(ctx, override);
            return res == null ? DEFAULT_CHIP_LABELS
                    : resolveChipLabels(res.getStringArray(com.ez.zalopatch.R.array.zp_inbox_filter_entries));
        } catch (Throwable ignored) {
            return DEFAULT_CHIP_LABELS;
        }
    }

    private android.view.View buildFilterBar(android.content.Context ctx, android.view.View anchor) {
        chipBarPalette = resolveChipBarPalette(resolveOpaqueBackground(anchor), isSystemNight(ctx));
        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setBackgroundColor(chipBarPalette.barBackground);
        scroll.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));

        android.widget.LinearLayout row = new android.widget.LinearLayout(ctx);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setPadding(dp(ctx, 16), dp(ctx, 8), dp(ctx, 16), dp(ctx, 8));
        scroll.addView(row);

        filterChips.clear();
        String[] labels = loadChipLabels(ctx);
        addAllChip(ctx, row, labels[0]);
        addCategoryChip(ctx, row, labels[1], CATEGORY_NORMAL);
        if (HookConfig.isEnabled(Tweaks.KEY_CATEGORY_GROUPS)) {
            addCategoryChip(ctx, row, labels[2], CATEGORY_GROUPS);
        }
        if (categoriesEnabled && HookConfig.isEnabled(Tweaks.KEY_CATEGORY_OA)) {
            addCategoryChip(ctx, row, labels[3], CATEGORY_OA);
        }
        if (strangerRoute != null && liveMessagesView != null
                && HookConfig.isEnabled(Tweaks.KEY_CATEGORY_STRANGERS)) {
            addCategoryChip(ctx, row, labels[4], CATEGORY_STRANGERS);
        }
        ((android.widget.LinearLayout.LayoutParams) filterChips.get(filterChips.size() - 1)
                .getLayoutParams()).setMarginEnd(0);
        restyleChips();
        if (defaultStrangersPending) {
            scroll.post(() -> {
                if (defaultStrangersPending) openStrangers();
            });
        }
        return scroll;
    }

    static String configuredDefaultCategory(
            int value, boolean groupsEnabled, boolean oaEnabled, boolean strangersEnabled) {
        return switch (value) {
            case 1 -> CATEGORY_NORMAL;
            case 2 -> groupsEnabled ? CATEGORY_GROUPS : CATEGORY_FOCUSED;
            case 3 -> oaEnabled ? CATEGORY_OA : CATEGORY_FOCUSED;
            case 4 -> strangersEnabled ? CATEGORY_STRANGERS : CATEGORY_FOCUSED;
            default -> CATEGORY_FOCUSED;
        };
    }

    private void addAllChip(android.content.Context ctx, android.widget.LinearLayout row, String label) {
        android.widget.TextView chip = buildChip(ctx, label, CHIP_ALL);
        chip.setOnClickListener(v -> showAllInbox());
        filterChips.add(chip);
        row.addView(chip);
    }

    private void addCategoryChip(android.content.Context ctx, android.widget.LinearLayout row,
                                 String label, final String category) {
        android.widget.TextView chip = buildChip(ctx, label, category);
        chip.setOnClickListener(v -> {
            if (CATEGORY_STRANGERS.equals(category)) {
                openStrangers();
                return;
            }
            if (CATEGORY_OA.equals(category) && !categoriesEnabled) {
                showAllInbox();
                return;
            }
            sessionSelectedCategory = category;
            log("Filter bar -> " + category);
            SelfCheckRegistry.markSuppressed(FEATURE_FILTER_BAR, "chip:" + category, "selected");
            restyleChips();
            refreshInbox();
        });
        filterChips.add(chip);
        row.addView(chip);
    }

    private android.widget.TextView buildChip(android.content.Context ctx, String label, String tag) {
        android.widget.TextView chip = new android.widget.TextView(ctx);
        chip.setText(label);
        chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13);
        int hp = dp(ctx, 14);
        int vp = dp(ctx, 7);
        chip.setPadding(hp, vp, hp, vp);
        chip.setTag(tag);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(ctx, 8));
        chip.setLayoutParams(lp);
        return chip;
    }

    private void showAllInbox() {
        sessionSelectedCategory = CATEGORY_FOCUSED;
        log("Filter bar -> all (category reset)");
        SelfCheckRegistry.markSuppressed(FEATURE_FILTER_BAR, "chip:all", "selected");
        restyleChips();
        refreshInbox();
    }

    private void restyleChips() {
        ChipBarPalette palette = chipBarPalette;
        for (android.widget.TextView chip : filterChips) {
            String tag = String.valueOf(chip.getTag());
            boolean selected = isChipSelected(tag);
            chip.setSelected(selected);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(chip.getContext(), 16));
            bg.setColor(selected ? palette.chipSelectedBackground : palette.chipUnselectedBackground);
            chip.setBackground(bg);
            chip.setTextColor(selected ? palette.chipSelectedText : palette.chipUnselectedText);
        }
    }

    private boolean isChipSelected(String tag) {
        if (CHIP_ALL.equals(tag)) {
            return CATEGORY_FOCUSED.equals(sessionSelectedCategory);
        }
        return tag.equals(sessionSelectedCategory);
    }

    private int dp(android.content.Context ctx, float value) {
        return (int) (value * ctx.getResources().getDisplayMetrics().density);
    }

    // ---------------------------------------------------------------- classification

    private boolean belongsToCategory(Object item, String category) {
        return switch (category) {
            case CATEGORY_NORMAL -> isNormalChatItem(item);
            case CATEGORY_GROUPS -> isGroupItem(item);
            case CATEGORY_OA -> isOaItem(item);
            // Strangers opens Zalo's native screen from the chip and is never a list filter.
            case CATEGORY_MEDIA, CATEGORY_STRANGERS -> false;
            default -> true;
        };
    }

    private boolean isNormalChatItem(Object item) {
        return isNormalItem(item)
                && !isGroupItem(item)
                && !isOaItem(item);
    }

    private boolean isNormalItem(Object item) {
        if (item == null) {
            return false;
        }
        // Structural route only: a Conversation-typed instance field decides.
        // The pinned row-class list is retired; a stale letter rejects renamed
        // rows instead of classifying them.
        return declaresConversationField(item.getClass());
    }

    /** Structural normal-item check: a Conversation-typed instance field. */
    private static final Map<String, Boolean> conversationFieldPresence =
            new ConcurrentHashMap<>();

    private static boolean declaresConversationField(Class<?> clazz) {
        if (clazz == null) {
            return false;
        }
        Boolean cached = conversationFieldPresence.get(clazz.getName()); // Runs several times per inbox row.
        return cached != null ? cached : conversationFieldPresence.computeIfAbsent(clazz.getName(),
                name -> TypedFieldAccess.uniqueField(clazz, CONVERSATION_CLASS) != null);
    }

    /** Schema names read once; per-row reflection below reuses them without provider reads. */
    private record RowAnchors(String conversationField, String categoryIntField, String conversationUidField,
            String conversationDpnField, String topOutField, String topOutValueField, String rowUidMethod,
            String deletedGroupRepositoryClass, String deletedGroupRepositoryField,
            String deletedGroupCheckMethod) {
        static RowAnchors read() {
            return new RowAnchors(
                    SCHEMA.string("symbols.inbox.conversation_field"),
                    SCHEMA.string("symbols.inbox.category_int_field"),
                    SCHEMA.string("symbols.inbox.conversation_uid_field"),
                    schemaString("symbols.inbox.conversation_dpn_field"),
                    SCHEMA.string("symbols.inbox.top_out_field"),
                    SCHEMA.string("symbols.inbox.top_out_value_field"),
                    SCHEMA.string("symbols.inbox.row_uid_method"),
                    SCHEMA.string("symbols.inbox.deleted_group_repository_class"),
                    SCHEMA.string("symbols.inbox.deleted_group_repository_field"),
                    SCHEMA.string("symbols.inbox.deleted_group_check_method"));
        }

        String deletedGroupTarget() {
            return deletedGroupRepositoryClass + "#" + deletedGroupCheckMethod;
        }
    }

    private static RowAnchors rowAnchors() {
        RowAnchors cached = ROW_ANCHORS;
        if (cached == null) {
            synchronized (ROW_ANCHORS_LOCK) {
                cached = ROW_ANCHORS;
                if (cached == null) {
                    cached = RowAnchors.read();
                    ROW_ANCHORS = cached;
                }
            }
        }
        return cached;
    }

    private static Object readField(Object target, String name) throws Throwable {
        Field field = XpReflect.cachedField(target == null ? null : target.getClass(), name);
        if (field == null) {
            throw new NoSuchFieldException(
                    (target == null ? "<null>" : target.getClass().getName())
                            + "#" + name + " not found");
        }
        return field.get(target);
    }

    /**
     * Same match rule as {@code XpReflect.callMethod} for our call shapes: first declared
     * method with this name and arity walking up, instance side. The single-arg call sites
     * pass a {@code String}, which every non-primitive parameter accepts, so the arity
     * check carries the same outcome as the assignability check there.
     */
    private static Method rowMethod(Class<?> owner, String name, boolean staticOnly, int arity) {
        if (owner == null || name == null || name.isEmpty()) {
            return null;
        }
        return ROW_METHODS.get(owner.getName() + "#" + name + "/" + arity, () -> {
            for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
                for (Method candidate : current.getDeclaredMethods()) {
                    Class<?>[] parameters = candidate.getParameterTypes();
                    if (name.equals(candidate.getName())
                            && java.lang.reflect.Modifier.isStatic(candidate.getModifiers()) == staticOnly
                            && parameters.length == arity
                            && java.util.Arrays.stream(parameters).noneMatch(Class::isPrimitive)) {
                        return candidate;
                    }
                }
            }
            return null;
        });
    }

    private static Object callRowMethod(Object target, String name, Object... args) throws Throwable {
        Method method = rowMethod(target == null ? null : target.getClass(),
                name, false, args == null ? 0 : args.length);
        if (method == null) {
            throw new NoSuchMethodException(
                    (target == null ? "<null>" : target.getClass().getName())
                            + "#" + name + "(" + (args == null ? 0 : args.length)
                            + " args) not found");
        }
        return method.invoke(target, args);
    }

    /**
     * Mapped conversation field first, structural scan second (F5) — the same order as the
     * uncached path — resolved once per row class.
     */
    private static Field conversationFieldFor(Class<?> rowClass) {
        if (rowClass == null) {
            return null;
        }
        return ROW_CONVERSATION_FIELDS.get(rowClass.getName(), () -> TypedFieldAccess.resolve(
                rowClass, rowAnchors().conversationField, CONVERSATION_CLASS));
    }

    private static Class<?> deletedGroupClass(RowAnchors anchors, ClassLoader loader) {
        Class<?> cached = DELETED_GROUP_CLASS;
        if (cached != null || DELETED_GROUP_CLASS_MISS) {
            return cached;
        }
        // Single Zalo loader per process in practice; a miss stays missed, matching the
        // fail-soft unavailable flag at the call site.
        Class<?> loaded = XpReflect.findClassIfExists(anchors.deletedGroupRepositoryClass, loader);
        if (loaded == null) {
            DELETED_GROUP_CLASS_MISS = true;
            return null;
        }
        DELETED_GROUP_CLASS = loaded;
        return loaded;
    }

    private String readUid(Object item) {
        if (preferConversationUid) {
            // Only the resolved conversation UID is trustworthy here. The mapped row-uid
            // method belongs to a neighbouring profile on an unmapped artifact, where the
            // obfuscated letter now points at an unrelated predicate.
            return conversationUid(conversationOf(item));
        }
        try {
            return String.valueOf(callRowMethod(item, rowAnchors().rowUidMethod));
        } catch (Throwable t) {
            return "?";
        }
    }

    /** Native category int from the stable Conversation object; field names come from schema. */
    private int categoryOf(Object item) {
        if (!isNormalItem(item)) {
            return -1;
        }
        try {
            // Same validated accessor the rest of the route uses, so a renamed row class
            // reaches the structural Conversation field instead of failing on the
            // stale mapped one (F5).
            Object conversation = conversationOf(item);
            if (conversation == null) {
                return -1;
            }
            String categoryField = rowAnchors().categoryIntField;
            if (categoryField == null || categoryField.isEmpty()) {
                return -1;
            }
            Object value = readField(conversation, categoryField);
            return value instanceof Integer ? (Integer) value : -1;
        } catch (Throwable throwable) {
            logSymbolFailure("field-chain", classNameOf(item) + "#" + rowAnchors().conversationField
                    + " -> " + rowAnchors().categoryIntField, throwable);
            return -1;
        }
    }

    private int countUnknownItems(List<?> items) {
        int unknown = 0;
        boolean debug = HookConfig.isDebugEnabled();
        int logged = 0;
        for (Object item : items) {
            if (item == null) {
                unknown++;
                continue;
            }
            if (isNormalItem(item)) {
                continue;
            }
            // Class names only, never row content: lets the unknown-row count in
            // the filter detail be traced to a concrete row type (T3).
            if (debug && logged < 5) {
                log("Unknown inbox row class -> " + item.getClass().getName());
                logged++;
            }
            unknown++;
        }
        return unknown;
    }

    /**
     * Group detection: Zalo group conversation uids carry a literal "group_" prefix (stable across
     * versions). A deleted group keeps that prefix and is still a group row, so the
     * deleted-group store is consulted only as evidence (its own self-check row) and never
     * decides the category; treating it as an exclusion moved deleted groups into Chats. The
     * retired schema group-flag letter mis-decided on neighbouring releases
     * (it classified OA rows as groups on 26.09.01), so the prefix is the only decider.
     */
    private boolean isGroupItem(Object item) {
        if (!isNormalItem(item)) {
            return false;
        }
        String uid = readUid(item);
        if (uid == null) {
            return false;
        }
        if (isDeletedGroupUid(uid)) {
            SelfCheckRegistry.markSuppressed(FEATURE_DELETED_GROUP, rowAnchors().deletedGroupTarget(),
                    "deleted group classified as group");
        }
        return uid.startsWith("group_");
    }

    private boolean isDeletedGroupUid(String uid) {
        if (uid == null || !uid.startsWith("group_") || deletedGroupCheckUnavailable) {
            return false;
        }
        RowAnchors anchors = rowAnchors();
        try {
            Object repository = deletedGroupRepository;
            if (repository == null) {
                Class<?> repositoryClass = deletedGroupClass(anchors, classLoader);
                if (repositoryClass == null) {
                    throw new ClassNotFoundException(anchors.deletedGroupRepositoryClass);
                }
                Field repositoryField = XpReflect.cachedField(
                        repositoryClass, anchors.deletedGroupRepositoryField);
                if (repositoryField == null) {
                    throw new NoSuchFieldException(repositoryClass.getName()
                            + "#" + anchors.deletedGroupRepositoryField + " not found");
                }
                repository = repositoryField.get(null);
                deletedGroupRepository = repository;
            }
            Method check = rowMethod(repository.getClass(),
                    anchors.deletedGroupCheckMethod, false, 1);
            if (check == null) {
                throw new NoSuchMethodException(repository.getClass().getName()
                        + "#" + anchors.deletedGroupCheckMethod + "(1 arg) not found");
            }
            boolean deleted = Boolean.TRUE.equals(check.invoke(repository, uid));
            if (!deletedGroupCheckInstalled) {
                deletedGroupCheckInstalled = true;
                SelfCheckRegistry.markInstalled(FEATURE_DELETED_GROUP,
                        anchors.deletedGroupTarget(), 1);
            }
            if (deleted) {
                SelfCheckRegistry.markSuppressed(FEATURE_DELETED_GROUP, anchors.deletedGroupTarget(), uid);
            }
            return deleted;
        } catch (Throwable throwable) {
            deletedGroupCheckUnavailable = true;
            if (throwable instanceof NoSuchFieldError || throwable instanceof ClassNotFoundException) {
                SelfCheckRegistry.markStale(FEATURE_DELETED_GROUP, anchors.deletedGroupTarget(),
                        throwable.getClass().getSimpleName() + " " + throwable.getMessage());
            } else {
                    SelfCheckRegistry.markFailed(FEATURE_DELETED_GROUP, anchors.deletedGroupTarget(), throwable);
            }
            if (HookConfig.isDebugEnabled()) {
                log("Deleted group check failed-soft: "
                        + throwable.getClass().getSimpleName() + " " + throwable.getMessage());
            }
            return false;
        }
    }

    /**
     * OA detection: Zalo's row-local topOut marker plus the native Conversation
     * category. Live taps on orange-marked rows showed topOut 1 and 2, while the
     * native category can remain 1 after Zalo resolves final position. The
     * friend-manager follow fallback is retired (T2c): its letter is missing on
     * current releases and topOut/category already discriminate on device.
     */
    private boolean isOaItem(Object item) {
        Object conversation = conversationOf(item);
        if (conversation == null) {
            return false;
        }
        String uid = conversationUid(conversation);
        if (uid == null || uid.length() == 0 || uid.startsWith("group_")) {
            return false;
        }
        int topOut = topOutOf(conversation);
        return topOut == 1 || topOut == 2 || categoryOf(item) == CAT_OA;
    }

    private Object conversationOf(Object item) {
        if (!isNormalItem(item)) {
            return null;
        }
        // The cached resolver applies the declared-type and unique-field gates before reading.
        try {
            Field structural = conversationFieldFor(item.getClass());
            if (structural == null) {
                return null;
            }
            return TypedFieldAccess.read(structural, item, CONVERSATION_CLASS);
        } catch (Throwable throwable) {
            logSymbolFailure("field", classNameOf(item) + "#conversation(runtime)", throwable);
            return null;
        }
    }

    private String conversationUid(Object conversation) {
        return stringField(conversation, rowAnchors().conversationUidField);
    }

    private void prepareStrangerRoute() {
        try {
            Class<?> view = XpReflect.findClass(MESSAGE_VIEW_CLASS, classLoader);
            strangerDestination = XpReflect.findClass(
                    "com.zing.zalo.ui.zviews.StrangerMessagesView", classLoader);
            strangerRoute = InboxNativeRoute.find(view, android.os.Bundle.class,
                    "com.zing.zalo.zview.");
        } catch (Throwable ignored) {
            strangerRoute = null;
        }
    }

    private void captureMessagesView(Object adapter) {
        // Never clears a previously resolved view: a later attach without a view
        // reference must not hide the chip, and the ancestry route above stays primary.
        Object found = null;
        try {
            for (Class<?> type = adapter.getClass(); type != null && type != Object.class;
                    type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                            || !MESSAGE_VIEW_CLASS.equals(field.getType().getName())) continue;
                    field.setAccessible(true);
                    Object value = field.get(adapter);
                    if (value == null) continue;
                    if (found != null && found != value) return;
                    found = value;
                }
            }
            if (found != null) liveMessagesView = found;
        } catch (Throwable ignored) {
        }
    }

    private void openStrangers() {
        try {
            if (strangerRoute == null) {
                log("Strangers tap ignored: no native route resolved");
                return;
            }
            if (liveMessagesView == null) {
                log("Strangers tap ignored: no Messages view retained");
                return;
            }
            if (strangerRoute.open(liveMessagesView, strangerDestination)) {
                defaultStrangersPending = false;
                SelfCheckRegistry.markSuppressed(FEATURE_FILTER_BAR, "native Strangers screen", "opened");
            } else {
                log("Strangers open returned false: host or manager null at tap time");
            }
        } catch (Throwable error) {
            logSymbolFailure("navigation", "StrangerMessagesView", error);
        }
    }

    private int topOutOf(Object conversation) {
        RowAnchors anchors = rowAnchors();
        try {
            Object topOutInfo = readField(conversation, anchors.topOutField);
            if (topOutInfo == null) {
                return -1;
            }
            Object value = readField(topOutInfo, anchors.topOutValueField);
            return value instanceof Integer ? (Integer) value : -1;
        } catch (Throwable throwable) {
            logSymbolFailure("field-chain", classNameOf(conversation) + "#" + anchors.topOutField
                    + " -> " + anchors.topOutValueField, throwable);
            return -1;
        }
    }

    private String stringField(Object target, String fieldName) {
        try {
            Object value = readField(target, fieldName);
            return value instanceof String ? (String) value : null;
        } catch (Throwable throwable) {
            logSymbolFailure("field", classNameOf(target) + "#" + fieldName, throwable);
            return null;
        }
    }

    /** Re-run the adapter list-setter from the cached unfiltered list so the new category applies. */
    private void refreshInbox() {
        InboxListUpdate update = lastInboxListUpdate;
        if (update == null) {
            log("refreshInbox skipped (adapter/setter/source missing)");
            return;
        }
        try {
            update.method.setAccessible(true);
            // Origin invoker: the filtered list goes straight to the original setter
            // without re-firing this feature's own hook, so no reentrancy guard is needed.
            XpHooks.invokeOriginal(update.method, update.adapter,
                    update.withItems(filterInboxItems(new ArrayList<>(update.source))));
        } catch (Throwable throwable) {
            log("refreshInbox failed: " + throwable.getClass().getSimpleName());
        }
    }

    private static String messageAdapterClass() {
        // Prefer the runtime-discovered adapter: on a renamed release the pinned
        // schema name is stale, and the setAdapter matcher must use the live class.
        String discovered = discoveredAdapterClass == null ? "" : discoveredAdapterClass;
        if (!discovered.isEmpty()) {
            return discovered;
        }
        String schema = SCHEMA.string("symbols.inbox.message_adapter_class");
        return schema != null ? schema : "";
    }
}
