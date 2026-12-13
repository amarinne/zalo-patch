package com.ez.zalopatch.xposed.features;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.R;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Compact in-chat action-bar button that explicitly sends the seen receipt for the active
 * conversation while {@code messages.block_seen_status} keeps other chats private.
 */
final class ManualMarkReadButton {
    static final String CHAT_VIEW_CLASS = "com.zing.zalo.ui.chat.ChatView";
    static final String ZDS_ACTION_BAR = "com.zing.zalo.zdesign.component.header.ZdsActionBar";
    static final String EXTRA_CHAT_UID = "extra_chat_profile_uid";
    private static final String BUTTON_TAG = "zp_manual_mark_read_btn";

    private static final Map<Class<?>, Field> BUNDLE_FIELDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Method> TRAILING_CONTAINERS = new ConcurrentHashMap<>();

    interface ActionHandler {
        boolean markAsRead(String threadId);
    }

    private ManualMarkReadButton() {
    }

    static XpHooks.Handle install(ClassLoader classLoader, String feature, ActionHandler handler)
            throws Exception {
        Class<?> chatView = Class.forName(CHAT_VIEW_CLASS, false, classLoader);
        Method createView = findCreateViewMethod(chatView);
        if (createView == null) {
            throw new NoSuchMethodException(CHAT_VIEW_CLASS + "#onCreateView");
        }
        return XpHooks.hookMethod(feature, createView, null, param -> {
            if (param.hasThrowable() || !(param.getResult() instanceof View root)) {
                return;
            }
            Object owner = param.thisObject;
            String initialUid = readChatUid(owner);
            WeakReference<Object> ownerRef = new WeakReference<>(owner);
            root.post(() -> attachToRoot(root, ownerRef, initialUid, feature, handler));
        });
    }

    /** Stable structural match for {@code ChatView}'s view creation method across Zalo builds. */
    static Method findCreateViewMethod(Class<?> chatView) {
        Method found = null;
        for (Method candidate : chatView.getDeclaredMethods()) {
            if (Modifier.isStatic(candidate.getModifiers())
                    || candidate.getReturnType() != View.class) {
                continue;
            }
            Class<?>[] params = candidate.getParameterTypes();
            if (params.length == 3
                    && params[0] == LayoutInflater.class
                    && params[1] == ViewGroup.class
                    && params[2] == Bundle.class) {
                if (found != null) {
                    return null;
                }
                found = candidate;
            }
        }
        if (found != null) {
            found.setAccessible(true);
        }
        return found;
    }

    private static void attachToRoot(View root, WeakReference<Object> ownerRef, String initialUid,
                                     String feature, ActionHandler handler) {
        View actionBar = findActionBar(root);
        if (actionBar == null) {
            return;
        }
        ViewGroup trailing = resolveTrailingContainer(actionBar);
        if (trailing == null) {
            return;
        }
        attachButton(trailing, ownerRef, initialUid, feature, handler);
        // Zalo rebuilds trailing action-bar buttons when chat capabilities load; re-insert once removed.
        trailing.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(View parent, View child) {
            }

            @Override
            public void onChildViewRemoved(View parent, View child) {
                if (BUTTON_TAG.equals(child.getTag()) && trailing.isAttachedToWindow()) {
                    trailing.post(() -> attachButton(trailing, ownerRef, initialUid,
                            feature, handler));
                }
            }
        });
    }

    private static void attachButton(ViewGroup trailing,
                                     WeakReference<Object> ownerRef, String initialUid,
                                     String feature, ActionHandler handler) {
        if (trailing.findViewWithTag(BUTTON_TAG) != null) {
            return;
        }
        Context ctx = trailing.getContext();
        Resources res = resolveModuleResources(ctx);
        if (res == null) {
            return;
        }
        Drawable icon = res.getDrawable(R.drawable.ic_zp_check_check, null);
        if (icon == null) {
            return;
        }
        String label = res.getString(R.string.zp_manual_mark_read_action);
        String sentToast = res.getString(R.string.zp_manual_mark_read_sent);

        ImageView button = new ImageView(ctx);
        button.setTag(BUTTON_TAG);
        button.setImageDrawable(icon.mutate());
        button.setContentDescription(label);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int size = dp(ctx, 36);
        int pad = dp(ctx, 7);
        button.setPadding(pad, pad, pad, pad);
        TypedValue ripple = new TypedValue();
        if (ctx.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, ripple, true)) {
            button.setBackgroundResource(ripple.resourceId);
        }
        // Zalo's chat action bar uses white foreground icons on both light (blue) and dark headers.
        button.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        button.setOnClickListener(v -> {
            String uid = readChatUid(ownerRef.get());
            if (uid == null || uid.isEmpty()) {
                uid = initialUid;
            }
            if (uid == null || uid.isEmpty()) {
                return;
            }
            if (handler.markAsRead(uid)) {
                v.setAlpha(0.55f);
                v.postDelayed(() -> v.setAlpha(1.0f), 1200L);
                Toast.makeText(ctx, sentToast, Toast.LENGTH_SHORT).show();
                SelfCheckRegistry.incrementHit(feature, "ChatView action bar",
                        "sent manual read receipt");
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.gravity = Gravity.CENTER_VERTICAL;
        trailing.addView(button, 0, lp);
    }

    private static Resources resolveModuleResources(Context host) {
        Context module = HookConfig.resolveModuleContextForHooks();
        if (module != null && ReactionEmojiResources.valid(module.getResources())) {
            return module.getResources();
        }
        try {
            return ReactionEmojiResources.load(host);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static View findActionBar(View root) {
        Context ctx = root.getContext();
        int id = ctx.getResources().getIdentifier("zds_action_bar", "id", ctx.getPackageName());
        View found = id != 0 ? root.findViewById(id) : null;
        if (found != null) {
            return found;
        }
        return findByClass(root, ZDS_ACTION_BAR, 4);
    }

    private static View findByClass(View view, String className, int depth) {
        if (view == null || className.equals(view.getClass().getName())) {
            return view;
        }
        if (depth <= 0 || !(view instanceof ViewGroup vg)) {
            return null;
        }
        for (int i = 0; i < vg.getChildCount(); i++) {
            View match = findByClass(vg.getChildAt(i), className, depth - 1);
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    private static ViewGroup resolveTrailingContainer(View actionBar) {
        try {
            Class<?> type = actionBar.getClass();
            Method getter = TRAILING_CONTAINERS.computeIfAbsent(type, cls -> {
                try {
                    Method m = cls.getDeclaredMethod("getTrailingContainer");
                    if (!Modifier.isStatic(m.getModifiers())
                            && ViewGroup.class.isAssignableFrom(m.getReturnType())) {
                        m.setAccessible(true);
                        return m;
                    }
                } catch (Throwable ignored) {
                }
                return null;
            });
            if (getter != null) {
                Object result = getter.invoke(actionBar);
                if (result instanceof ViewGroup vg) {
                    return vg;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Reads {@code extra_chat_profile_uid} from the host {@code ChatView}'s arguments Bundle. */
    static String readChatUid(Object chatView) {
        if (chatView == null) {
            return "";
        }
        try {
            Class<?> type = chatView.getClass();
            Field cached = BUNDLE_FIELDS.get(type);
            if (cached != null) {
                Object value = cached.get(chatView);
                if (value instanceof Bundle bundle) {
                    String uid = bundle.getString(EXTRA_CHAT_UID);
                    return uid == null ? "" : uid;
                }
                return "";
            }
            for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                for (Field field : cur.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())
                            || field.getType() != Bundle.class) {
                        continue;
                    }
                    field.setAccessible(true);
                    Object value = field.get(chatView);
                    if (value instanceof Bundle bundle) {
                        String uid = bundle.getString(EXTRA_CHAT_UID);
                        if (uid != null && !uid.isEmpty()) {
                            BUNDLE_FIELDS.put(type, field);
                            return uid;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
