package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.text.style.URLSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpReflect;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Opens tapped chat/feed http(s) links through the system browser instead of Zalo's in-app
 * webview, and voids the redirect/tracking wrapper applied on the way in.
 *
 * <p>Two anchors, two owners: the open dispatch lives on the extracted Kotlin companion of
 * {@code ZaloWebView}, the redirect transform on {@code ZaloWebView} itself (static). Both names
 * come from the schema and are structurally preflighted; an unresolved profile never arms this
 * feature.
 *
 * <p>Zalo-internal pages (settings, login, mini-apps, OA H5) stay in-app because only content
 * links carry the {@code EXTRA_SOURCE_LINK} bundle key, and mini-app/OA H5 opens are excluded
 * even when they do.
 */
public final class WebLinkExternalizeFeature extends Feature {
    private static final String FEATURE_KEY = Tweaks.KEY_OPEN_LINKS_EXTERNALLY;
    private static final String DIALOG_VIEW_CLASS = "com.zing.zalo.zview.DialogView";
    private static final String LINK_PHONE_DIALOG_CLASS =
            "com.zing.zalo.ui.chat.dialog.LinkPhoneContextMenuDialog";
    private static final String CHAT_DIALOG_CLASS =
            "com.zing.zalo.ui.chat.dialog.ChatDialogView";
    private static final String EXTRA_FORCE_OPEN_LINK_IN_APP = "EXTRA_FORCE_OPEN_LINK_IN_APP";
    private static final ThreadLocal<Boolean> IN_APP_OVERRIDE = new ThreadLocal<>();

    public WebLinkExternalizeFeature(ClassLoader classLoader) {
        super(classLoader);
    }

    @Override
    public String getFeatureName() {
        return "WebLinkExternalize";
    }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(FEATURE_KEY)) {
            SelfCheckRegistry.markDisabled(FEATURE_KEY, "external link open");
            return;
        }
        Context context = HookConfig.resolveModuleContextForHooks();
        SymbolProfile schema = SymbolSchema.activeForHooks(context);
        String webViewClass = schema.string("symbols.webview.zalo_web_view_class", "");
        String companionClass = schema.string("symbols.webview.companion_class", "");
        String dispatchMethod = schema.string("symbols.webview.open_dispatch_method", "");
        String transformMethod = schema.string("symbols.webview.redirect_transform_method", "");
        boolean askEveryTime = HookConfig.isEnabled(Tweaks.KEY_ASK_LINK_HANDLER);
        String target = "source=" + schema.source + " "
                + companionClass + "#" + dispatchMethod + "(...) + "
                + webViewClass + "#" + transformMethod + "(Uri)";
        runGuarded("open-links externally", FEATURE_KEY, target, () -> {
            Method redirect = findRedirect(webViewClass, transformMethod);
            Class<?> companion = XpReflect.findClass(companionClass, classLoader);
            Method dispatch = findDispatch(companion, dispatchMethod);
            if (dispatch == null) {
                throw new NoSuchMethodError(
                        companionClass + "#" + dispatchMethod
                                + "(interface, String, Bundle, boolean, int, interface) not found");
            }
            XpHooks.Handle dispatchHook = installExternalOpen(
                    dispatch, companionClass, dispatchMethod, askEveryTime);
            try {
                installRedirectVoid(redirect, webViewClass, transformMethod);
            } catch (Throwable installFailure) {
                try {
                    dispatchHook.unhook();
                } catch (Throwable rollbackFailure) {
                    installFailure.addSuppressed(rollbackFailure);
                }
                throw installFailure;
            }
            if (askEveryTime) {
                installJumpLinkModeOverride(schema);
            }
            installLinkContextMenu();
        });
    }

    /** Returns the original Uri so no tapped link gains a redirect/tracking hop. */
    private void installRedirectVoid(Method redirect, String webViewClass, String transformMethod) {
        XpHooks.hookMethod(FEATURE_KEY, redirect, new XpHooks.Before() {
            @Override
            public void before(XpHooks.HookParam param) {
                param.setResult(param.args[0]);
                SelfCheckRegistry.incrementHit(FEATURE_KEY,
                        webViewClass + "#" + transformMethod,
                        "returned original Uri");
            }
        });
    }

    private XpHooks.Handle installExternalOpen(Method dispatch, String companionClass,
                                                String dispatchMethod, boolean askEveryTime) {
        return XpHooks.hookMethod(FEATURE_KEY, dispatch, new XpHooks.Before() {
            @Override
            public void before(XpHooks.HookParam param) {
                if (Boolean.TRUE.equals(IN_APP_OVERRIDE.get())) {
                    log("explicit in-app open from link menu");
                    return;
                }
                Object bundleArg = param.args.length > 2 ? param.args[2] : null;
                if (!(bundleArg instanceof Bundle)) {
                    log("dispatch without a Bundle argument, keeping in-app open");
                    return;
                }
                Bundle bundle = (Bundle) bundleArg;
                String url = param.args[1] instanceof String ? (String) param.args[1] : null;
                boolean hasSourceLink = bundle.containsKey(WebLinkExternalizeGate.KEY_SOURCE_LINK);
                boolean fromMiniApp = bundle.getBoolean(
                        WebLinkExternalizeGate.KEY_FROM_MINI_APP, false);
                boolean oaH5 = bundle.containsKey(WebLinkExternalizeGate.KEY_OA_H5);
                // One bounded line per dispatch: a report can then separate "dispatch never
                // reached" from "dispatch reached and the gate declined" without the URL.
                log("dispatch " + WebLinkExternalizeGate.explain(
                        hasSourceLink, fromMiniApp, oaH5, url));
                if (WebLinkExternalizeGate.classify(
                        hasSourceLink, fromMiniApp, oaH5, url)
                        != WebLinkExternalizeGate.Decision.EXTERNAL) {
                    return;
                }
                Context hostContext = resolveHostContext(param.args.length > 0
                        ? param.args[0] : null);
                if (hostContext == null) {
                    log("no host context, keeping in-app open");
                    return;
                }
                try {
                    Intent viewIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()));
                    Intent launchIntent = askEveryTime
                            ? chooseHandler(hostContext, viewIntent) : viewIntent;
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    hostContext.startActivity(launchIntent);
                } catch (ActivityNotFoundException missingHandler) {
                    // No external handler for this URL: let the original in-app open proceed.
                    log("no external handler, keeping in-app open");
                    return;
                } catch (Throwable startFailure) {
                    log("external open failed, keeping in-app open: "
                            + startFailure.getClass().getSimpleName());
                    return;
                }
                param.setResult(null);
                SelfCheckRegistry.incrementHit(FEATURE_KEY,
                        companionClass + "#" + dispatchMethod,
                        askEveryTime ? "opened app picker" : "opened externally");
            }
        });
    }

    private static Intent chooseHandler(Context context, Intent viewIntent) {
        // The resolver normally filters a web intent to the default browser.
        List<ResolveInfo> matches = context.getPackageManager().queryIntentActivities(
                viewIntent, PackageManager.MATCH_DEFAULT_ONLY | PackageManager.MATCH_ALL);
        List<Intent> alternatives = new ArrayList<>();
        Set<String> packages = new HashSet<>();
        for (ResolveInfo match : matches) {
            ActivityInfo activity = match.activityInfo;
            if (activity != null && activity.exported
                    && !context.getPackageName().equals(activity.packageName)
                    && packages.add(activity.packageName)) {
                alternatives.add(new Intent(viewIntent).setPackage(activity.packageName));
            }
        }
        Intent chooser = Intent.createChooser(viewIntent, null)
                .putExtra(Intent.EXTRA_ALTERNATE_INTENTS, alternatives.toArray(new Intent[0]));
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            chooser.putExtra(Intent.EXTRA_AUTO_LAUNCH_SINGLE_CHOICE, false);
        }
        return chooser;
    }

    private Method findRedirect(String webViewClass, String transformMethod)
            throws NoSuchMethodException, ClassNotFoundException {
        Class<?> webView = XpReflect.findClass(webViewClass, classLoader);
        Method redirect = webView.getDeclaredMethod(transformMethod, Uri.class);
        if (redirect.getReturnType() != Uri.class
                || !Modifier.isStatic(redirect.getModifiers())) {
            throw new NoSuchMethodException(
                    webViewClass + "#" + transformMethod + "(Uri) static Uri shape changed");
        }
        return redirect;
    }

    /**
     * The dispatch method's first parameter is a presenter interface whose obfuscated name rotates
     * every release and whose last parameter is likewise unstable, so pin the middle four types
     * and the return type — exactly what structural preflight matched.
     */
    private static Method findDispatch(Class<?> companion, String name) {
        for (Method candidate : companion.getDeclaredMethods()) {
            Class<?>[] parameters = candidate.getParameterTypes();
            if (name.equals(candidate.getName())
                    && candidate.getReturnType() == Void.TYPE
                    && Modifier.isStatic(candidate.getModifiers())
                    && parameters.length == 6
                    && parameters[0].isInterface()
                    && parameters[1] == String.class
                    && parameters[2] == Bundle.class
                    && parameters[3] == Boolean.TYPE
                    && parameters[4] == Integer.TYPE
                    && parameters[5].isInterface()) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Primary path: the dispatch host exposes the activity/view Context through a no-arg getter.
     * The getter's own name drifts, so candidates are found by shape and the first live Activity
     * wins; any other Context is kept only as a weaker fallback. The running application is the
     * last resort; with {@link Intent#FLAG_ACTIVITY_NEW_TASK} either is a valid launch identity.
     * No context means no safe external open: leave Zalo's own path alone.
     */
    private Context resolveHostContext(Object host) {
        if (host instanceof Activity) {
            return (Activity) host;
        }
        Context fallback = host instanceof Context ? (Context) host : null;
        if (host != null) {
            Class<?> current = host.getClass();
            while (current != null && current != Object.class) {
                for (Method method : current.getDeclaredMethods()) {
                    if (method.getParameterTypes().length != 0
                            || !Context.class.isAssignableFrom(method.getReturnType())) {
                        continue;
                    }
                    try {
                        method.setAccessible(true);
                        Object result = method.invoke(host);
                        if (result instanceof Activity) {
                            return (Activity) result;
                        }
                        if (result instanceof Context && fallback == null) {
                            fallback = (Context) result;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                current = current.getSuperclass();
            }
        }
        if (fallback != null) {
            return fallback;
        }
        return HookConfig.resolveFallbackContextForHooks();
    }

    private void installJumpLinkModeOverride(SymbolProfile schema) {
        String readerClass = schema.string("symbols.passcode.prefs_int_reader_class", "");
        String readerMethod = schema.string("symbols.passcode.prefs_int_reader_method", "");
        if (readerClass.isEmpty() || readerMethod.isEmpty()) {
            log("jump-link mode override skipped: int pref reader unmapped");
            return;
        }
        try {
            Class<?> reader = XpReflect.findClass(readerClass, classLoader);
            Method read = reader.getDeclaredMethod(
                    readerMethod, int.class, String.class, boolean.class);
            XpHooks.hookMethod(FEATURE_KEY, read, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (param.args == null || param.args.length < 2
                            || !(param.args[1] instanceof String)) {
                        return;
                    }
                    String prefKey = (String) param.args[1];
                    if (!prefKey.startsWith(WebLinkExternalizeGate.PREF_JUMP_LINK_MODE_PREFIX)) {
                        return;
                    }
                    if (param.hasThrowable() || !(param.getResult() instanceof Number)) {
                        return;
                    }
                    int returned = ((Number) param.getResult()).intValue();
                    if (returned == WebLinkExternalizeGate.JUMP_LINK_MODE_ZALO) {
                        return;
                    }
                    if (!WebLinkExternalizeGate.shouldOverrideJumpLinkMode(
                            prefKey, returned, callerClassNames())) {
                        return;
                    }
                    param.setResult(WebLinkExternalizeGate.JUMP_LINK_MODE_ZALO);
                }
            });
        } catch (Throwable failure) {
            log("jump-link mode override unavailable: " + failure.getClass().getSimpleName());
        }
    }

    private static String[] callerClassNames() {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        String[] names = new String[stack.length];
        for (int i = 0; i < stack.length; i++) {
            names[i] = stack[i].getClassName();
        }
        return names;
    }

    private void installLinkContextMenu() {
        try {
            Class<?> dialogViewClass = XpReflect.findClass(DIALOG_VIEW_CLASS, classLoader);
            Class<?> linkPhoneClass = XpReflect.findClass(LINK_PHONE_DIALOG_CLASS, classLoader);
            Method linkPhoneCreate = findDialogCreateMethod(linkPhoneClass, dialogViewClass);
            if (linkPhoneCreate == null) {
                log("link context menu hook skipped: dialog create method not unique");
                return;
            }
            XpHooks.hookMethod(FEATURE_KEY, linkPhoneCreate, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (!param.hasThrowable()) {
                        augmentLinkContextMenu(param.thisObject, param.getResult(),
                                "LinkPhoneContextMenuDialog");
                    }
                }
            });
            try {
                Class<?> chatDialogClass = XpReflect.findClass(CHAT_DIALOG_CLASS, classLoader);
                Method chatCreate = chatDialogClass.getDeclaredMethod(
                        linkPhoneCreate.getName(), Bundle.class);
                XpHooks.hookMethod(FEATURE_KEY, chatCreate, new XpHooks.After() {
                    @Override
                    public void after(XpHooks.HookParam param) {
                        if (!param.hasThrowable()) {
                            augmentLinkContextMenu(param.thisObject, param.getResult(),
                                    "ChatDialogView");
                        }
                    }
                });
            } catch (Throwable chatFailure) {
                log("chat link context menu unavailable: "
                        + chatFailure.getClass().getSimpleName());
            }
        } catch (Throwable failure) {
            log("link context menu hook unavailable: " + failure.getClass().getSimpleName());
        }
    }

    private static Method findDialogCreateMethod(Class<?> dialogSubClass,
                                                 Class<?> dialogViewClass) {
        Method match = null;
        for (Method candidate : dialogSubClass.getDeclaredMethods()) {
            if (Modifier.isStatic(candidate.getModifiers())
                    || candidate.isSynthetic()
                    || candidate.isBridge()
                    || candidate.getReturnType() == Void.TYPE) {
                continue;
            }
            Class<?>[] params = candidate.getParameterTypes();
            if (params.length != 1 || params[0] != Bundle.class) {
                continue;
            }
            try {
                Method base = dialogViewClass.getDeclaredMethod(
                        candidate.getName(), Bundle.class);
                if (base.getReturnType() != candidate.getReturnType()) {
                    continue;
                }
            } catch (NoSuchMethodException ignored) {
                continue;
            }
            if (match != null) {
                return null;
            }
            match = candidate;
        }
        return match;
    }

    @SuppressWarnings("deprecation")
    private void augmentLinkContextMenu(Object dialogView, Object dialog, String ownerName) {
        if (dialogView == null || dialog == null) {
            return;
        }
        Bundle linkBundle = findLinkContextBundle(dialogView);
        if (linkBundle == null) {
            return;
        }
        boolean isLink = linkBundle.getBoolean("is_link", false);
        boolean isEmail = linkBundle.getBoolean("is_email", false);
        boolean forceInApp = linkBundle.getBoolean(EXTRA_FORCE_OPEN_LINK_IN_APP, false);
        URLSpan span = linkBundle.getParcelable("span");
        String rawUrl = span != null && span.getURL() != null && !span.getURL().trim().isEmpty()
                ? span.getURL()
                : linkBundle.getString("text");
        if (!WebLinkExternalizeGate.shouldAugmentLinkContextMenu(
                isLink, isEmail, forceInApp, rawUrl)) {
            return;
        }
        String normalizedUrl = WebLinkExternalizeGate.normalizeExternalMenuUrl(rawUrl);
        if (normalizedUrl == null) {
            return;
        }
        DialogListParts parts = findDialogListParts(dialog);
        if (parts == null) {
            return;
        }
        Context listContext = parts.listView.getContext();
        if (!isStandardLinkMenuAdapter(listContext, parts.adapter)) {
            return;
        }
        CharSequence browserLabel = parts.adapter.getItem(2) instanceof CharSequence
                ? (CharSequence) parts.adapter.getItem(2) : null;
        String extraLabel = WebLinkExternalizeGate.openWithOtherAppLabel(
                resolveLanguage(listContext), browserLabel);
        LinkContextMenuAdapter wrappedAdapter = new LinkContextMenuAdapter(
                parts.adapter, extraLabel, listContext.getPackageName());
        try {
            parts.adapterField.setAccessible(true);
            parts.adapterField.set(parts.controller, wrappedAdapter);
            if (parts.listView.getAdapter() != null) {
                parts.listView.setAdapter(wrappedAdapter);
            }
        } catch (Throwable failure) {
            log("link context menu adapter replace failed: "
                    + failure.getClass().getSimpleName());
            return;
        }
        AdapterView.OnItemClickListener originalListener =
                parts.listView.getOnItemClickListener();
        parts.listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position == 3) {
                dismissZaloDialog(dialog);
                openLinkInChooser(listContext, normalizedUrl, ownerName);
                return;
            }
            if (position == 1) {
                IN_APP_OVERRIDE.set(Boolean.TRUE);
                try {
                    if (originalListener != null) {
                        originalListener.onItemClick(parent, view, position, id);
                    }
                } finally {
                    IN_APP_OVERRIDE.remove();
                }
                return;
            }
            if (originalListener != null) {
                originalListener.onItemClick(parent, view, position, id);
            }
        });
    }

    private void openLinkInChooser(Context context, String url, String ownerName) {
        try {
            Intent viewIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            Intent launchIntent = chooseHandler(context, viewIntent);
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(launchIntent);
            SelfCheckRegistry.incrementHit(FEATURE_KEY,
                    ownerName + "#link_menu",
                    "opened app picker from link menu");
        } catch (Throwable failure) {
            log("link menu chooser open failed: " + failure.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("deprecation")
    private static Bundle findLinkContextBundle(Object dialogView) {
        Class<?> current = dialogView.getClass();
        while (current != null && current != Object.class) {
            String name = current.getName();
            if (name.startsWith("android.") || name.startsWith("java.")) {
                break;
            }
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(dialogView);
                    if (value instanceof Bundle) {
                        Bundle bundle = (Bundle) value;
                        if (bundle.getBoolean("is_link", false)
                                && bundle.getParcelable("span") instanceof URLSpan) {
                            return bundle;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static DialogListParts findDialogListParts(Object dialog) {
        Class<?> current = dialog.getClass();
        while (current != null && current != Object.class) {
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                    continue;
                }
                Object controller;
                try {
                    field.setAccessible(true);
                    controller = field.get(dialog);
                } catch (Throwable ignored) {
                    continue;
                }
                if (controller == null
                        || controller instanceof String
                        || controller instanceof Context
                        || controller instanceof View) {
                    continue;
                }
                DialogListParts parts = inspectControllerFields(controller);
                if (parts != null) {
                    return parts;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static DialogListParts inspectControllerFields(Object controller) {
        Field adapterField = null;
        ListAdapter adapter = null;
        ListView listView = null;
        int adapterFields = 0;
        int listViewFields = 0;
        for (Field field : controller.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                continue;
            }
            Object value;
            try {
                field.setAccessible(true);
                value = field.get(controller);
            } catch (Throwable ignored) {
                continue;
            }
            if (ListAdapter.class.isAssignableFrom(field.getType())) {
                adapterFields++;
                if (value instanceof ArrayAdapter) {
                    adapterField = field;
                    adapter = (ListAdapter) value;
                }
            } else if (ListView.class.isAssignableFrom(field.getType())
                    || value instanceof ListView) {
                listViewFields++;
                if (value instanceof ListView) {
                    listView = (ListView) value;
                }
            }
        }
        if (adapterFields == 1 && listViewFields == 1
                && adapterField != null && adapter != null && listView != null) {
            return new DialogListParts(controller, adapterField, adapter, listView);
        }
        return null;
    }

    private static boolean isStandardLinkMenuAdapter(Context context, ListAdapter adapter) {
        if (adapter == null || adapter.getCount() != 3) {
            return false;
        }
        String item1 = String.valueOf(adapter.getItem(1));
        String item2 = String.valueOf(adapter.getItem(2));
        if (item1.isEmpty() || item2.isEmpty()) {
            return false;
        }
        Resources res = context.getResources();
        String pkg = context.getPackageName();
        int zaloId = res.getIdentifier("str_open_link_with_zalo", "string", pkg);
        int browserId = res.getIdentifier("str_open_link_with_browser", "string", pkg);
        if (zaloId != 0 && browserId != 0
                && res.getString(zaloId).equals(item1)
                && res.getString(browserId).equals(item2)) {
            return true;
        }
        return item1.contains("Zalo");
    }

    private static String resolveLanguage(Context context) {
        if (context == null || context.getResources() == null) {
            return Locale.getDefault().getLanguage();
        }
        Configuration config = context.getResources().getConfiguration();
        if (config != null && !config.getLocales().isEmpty()) {
            Locale primary = config.getLocales().get(0);
            if (primary != null && primary.getLanguage() != null) {
                return primary.getLanguage();
            }
        }
        return Locale.getDefault().getLanguage();
    }

    private static void dismissZaloDialog(Object dialog) {
        Runnable dismissAction = null;
        int runnableCount = 0;
        Class<?> current = dialog.getClass();
        while (current != null && current != Object.class) {
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(dialog);
                    if (value instanceof Runnable) {
                        runnableCount++;
                        dismissAction = (Runnable) value;
                    }
                } catch (Throwable ignored) {
                }
            }
            current = current.getSuperclass();
        }
        if (runnableCount == 1 && dismissAction != null) {
            try {
                dismissAction.run();
                return;
            } catch (Throwable ignored) {
            }
        }
        if (dialog instanceof KeyEvent.Callback) {
            try {
                KeyEvent.Callback callback = (KeyEvent.Callback) dialog;
                KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK);
                callback.onKeyDown(KeyEvent.KEYCODE_BACK, down);
                KeyEvent up = KeyEvent.changeFlags(
                        new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK),
                        KeyEvent.FLAG_TRACKING);
                callback.onKeyUp(KeyEvent.KEYCODE_BACK, up);
            } catch (Throwable ignored) {
            }
        }
    }

    private static final class DialogListParts {
        final Object controller;
        final Field adapterField;
        final ListAdapter adapter;
        final ListView listView;

        DialogListParts(Object controller, Field adapterField,
                        ListAdapter adapter, ListView listView) {
            this.controller = controller;
            this.adapterField = adapterField;
            this.adapter = adapter;
            this.listView = listView;
        }
    }

    private static final class LinkContextMenuAdapter extends BaseAdapter {
        private final ListAdapter delegate;
        private final String extraLabel;
        private final String hostPackage;

        LinkContextMenuAdapter(ListAdapter delegate, String extraLabel, String hostPackage) {
            this.delegate = delegate;
            this.extraLabel = extraLabel;
            this.hostPackage = hostPackage;
        }

        @Override
        public int getCount() {
            return delegate.getCount() + 1;
        }

        @Override
        public Object getItem(int position) {
            return position == delegate.getCount() ? extraLabel : delegate.getItem(position);
        }

        @Override
        public long getItemId(int position) {
            return position == delegate.getCount() ? position : delegate.getItemId(position);
        }

        @Override
        public int getItemViewType(int position) {
            int last = delegate.getCount() - 1;
            return delegate.getItemViewType(position > last ? last : position);
        }

        @Override
        public int getViewTypeCount() {
            return delegate.getViewTypeCount();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (position < delegate.getCount()) {
                return delegate.getView(position, convertView, parent);
            }
            View row = delegate.getView(delegate.getCount() - 1, convertView, parent);
            TextView labelView = findLabelView(row);
            if (labelView != null) {
                labelView.setText(extraLabel);
            }
            return row;
        }

        private TextView findLabelView(View root) {
            if (root instanceof TextView) {
                return (TextView) root;
            }
            if (root != null && root.getResources() != null) {
                int id = root.getResources().getIdentifier(
                        "context_item_name", "id", hostPackage);
                if (id != 0) {
                    View found = root.findViewById(id);
                    if (found instanceof TextView) {
                        return (TextView) found;
                    }
                }
            }
            return findFirstTextView(root);
        }

        private static TextView findFirstTextView(View view) {
            if (view instanceof TextView) {
                return (TextView) view;
            }
            if (!(view instanceof ViewGroup)) {
                return null;
            }
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findFirstTextView(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
            return null;
        }
    }
}
