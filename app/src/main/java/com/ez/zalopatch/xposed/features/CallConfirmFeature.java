package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.content.Context;
import android.view.View;

import com.ez.zalopatch.DexKitCallConfirmFingerprint;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.R;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpLog;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Prompts for confirmation before placing a voice, video, or group call from a chat header
 * or call-back bubble to prevent accidental dials.
 */
@NullMarked
public final class CallConfirmFeature extends Feature {
    private static final String FEATURE = Tweaks.KEY_CONFIRM_BEFORE_CALL;
    private static final String COMMON_ZALO_VIEW = "com.zing.zalo.ui.zviews.CommonZaloview";
    private static final String DPN_PREFIX = "dpn='";

    enum CallKind {
        VOICE,
        VIDEO,
        GROUP_START,
        GROUP_JOIN
    }

    private final boolean compatible;
    private final String compatibilityError;
    private final ThreadLocal<Boolean> confirmedBypass = new ThreadLocal<>();
    private final AtomicReference<WeakReference<Activity>> lastResumedActivity =
            new AtomicReference<>(new WeakReference<>(null));
    private final AtomicBoolean dialogShowing = new AtomicBoolean(false);

    public CallConfirmFeature(ClassLoader classLoader, boolean compatible,
                              @Nullable String compatibilityError) {
        super(classLoader);
        this.compatible = compatible;
        this.compatibilityError = compatibilityError == null ? "" : compatibilityError;
    }

    @Override
    public String getFeatureName() {
        return "CallConfirm";
    }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(FEATURE)) {
            SelfCheckRegistry.markDisabled(FEATURE, "chat call confirmation");
            return;
        }
        if (!compatible) {
            SelfCheckRegistry.markStale(FEATURE, "structural preflight",
                    compatibilityError.isEmpty()
                            ? "call confirmation route requires exact-profile or current-host discovery"
                            : compatibilityError);
            return;
        }

        List<XpHooks.Handle> installed = new ArrayList<>();
        String target = "call confirmation";
        try {
            SymbolProfile schema = SymbolSchema.activeForHooks(
                    HookConfig.resolveModuleContextForHooks());
            Map<String, String> symbols = new LinkedHashMap<>();
            for (String path : DexKitCallConfirmFingerprint.paths()) {
                symbols.put(path, schema.string(path, ""));
            }
            DexKitCallConfirmFingerprint.Binding binding =
                    DexKitCallConfirmFingerprint.bind(symbols, classLoader);
            target = "source=" + schema.source + " " + binding.presenter.getName() + "#"
                    + binding.makeCall.getName() + "/" + binding.groupCall.getName()
                    + "/" + binding.joinGroupCall.getName();

            installed.add(XpHooks.hookMethod(FEATURE + ".activity",
                    Activity.class.getDeclaredMethod("onResume"),
                    null,
                    param -> {
                        if (param.thisObject instanceof Activity activity) {
                            lastResumedActivity.set(new WeakReference<>(activity));
                        }
                    }));

            installed.add(XpHooks.hookMethod(FEATURE, binding.makeCall, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    handleCallInvocation(param, binding.makeCall,
                            classifyMakeCall(arg(param.args, 0)),
                            extractContactDisplayName(arg(param.args, 2)));
                }
            }));

            installed.add(XpHooks.hookMethod(FEATURE, binding.groupCall, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    handleCallInvocation(param, binding.groupCall, CallKind.GROUP_START, "");
                }
            }));

            installed.add(XpHooks.hookMethod(FEATURE, binding.joinGroupCall, new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    handleCallInvocation(param, binding.joinGroupCall, CallKind.GROUP_JOIN, "");
                }
            }));

            SelfCheckRegistry.markInstalled(FEATURE, target, installed.size());
        } catch (Throwable throwable) {
            for (XpHooks.Handle handle : installed) {
                if (handle != null) {
                    handle.unhook();
                }
            }
            SelfCheckRegistry.markFailed(FEATURE, target, throwable);
            XpLog.e("ZaloPatch: call confirmation install failed", throwable);
        }
    }

    private record HostTarget(Activity activity, @Nullable View anchorView) {}

    private void handleCallInvocation(XpHooks.HookParam param, Method method,
                                      CallKind kind, String peerName) {
        try {
            if (shouldBypassConfirmation(Boolean.TRUE.equals(confirmedBypass.get()),
                    HookConfig.isEnabled(FEATURE))) {
                return;
            }
            HostTarget target = resolveHostTarget(param.thisObject);
            if (target == null || !canPrompt(target.activity())) {
                return;
            }
            final Activity hostActivity = target.activity();
            final View anchorView = target.anchorView();
            final Object receiver = param.thisObject;
            final Object[] argsCopy = param.args == null ? new Object[0] : param.args.clone();
            param.setResult(null);

            if (!dialogShowing.compareAndSet(false, true)) {
                return;
            }
            SelfCheckRegistry.incrementHit(FEATURE,
                    method.getDeclaringClass().getName() + "#" + method.getName(),
                    "prompted before " + kind.name().toLowerCase(java.util.Locale.ROOT));

            hostActivity.runOnUiThread(() -> showConfirmDialog(
                    hostActivity, anchorView, method, receiver, argsCopy, kind, peerName));
        } catch (Throwable throwable) {
            dialogShowing.set(false);
            XpLog.e("ZaloPatch: call confirmation guard failed", throwable);
        }
    }

    private void showConfirmDialog(Activity activity, @Nullable View anchorView,
                                   Method method, @Nullable Object receiver,
                                   Object[] argsCopy, CallKind kind, String peerName) {
        if (!canPrompt(activity)) {
            dialogShowing.set(false);
            return;
        }
        Runnable proceed = () -> invokeConfirmed(method, receiver, argsCopy);
        try {
            Context themed = ReactionEmojiDialog.themedContext(activity);
            String message = themed != null
                    ? formatPromptMessage(themed, kind, peerName)
                    : fallbackPromptMessage(kind, peerName);
            CallConfirmDialog.show(
                    activity,
                    anchorView,
                    themed,
                    dialogKind(kind),
                    message,
                    proceed,
                    () -> dialogShowing.set(false));
        } catch (Throwable throwable) {
            dialogShowing.set(false);
            XpLog.e("ZaloPatch: call confirmation dialog failed", throwable);
            proceed.run();
        }
    }

    private void invokeConfirmed(Method method, @Nullable Object receiver, Object[] argsCopy) {
        confirmedBypass.set(Boolean.TRUE);
        try {
            method.invoke(receiver, argsCopy);
        } catch (Throwable throwable) {
            XpLog.e("ZaloPatch: confirmed call invocation failed", throwable);
        } finally {
            confirmedBypass.remove();
        }
    }

    private @Nullable HostTarget resolveHostTarget(@Nullable Object presenter) {
        HostTarget fromPresenter = extractHostTargetFromPresenter(presenter);
        if (fromPresenter != null && canPrompt(fromPresenter.activity())) {
            return fromPresenter;
        }
        WeakReference<Activity> ref = lastResumedActivity.get();
        Activity resumed = ref == null ? null : ref.get();
        return resumed != null && canPrompt(resumed) ? new HostTarget(resumed, null) : null;
    }

    private @Nullable HostTarget extractHostTargetFromPresenter(@Nullable Object presenter) {
        if (presenter == null) {
            return null;
        }
        try {
            Class<?> commonViewClass = Class.forName(COMMON_ZALO_VIEW, false, classLoader);
            for (Class<?> current = presenter.getClass();
                 current != null && current != Object.class;
                 current = current.getSuperclass()) {
                for (Field field : current.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    field.setAccessible(true);
                    Object value = field.get(presenter);
                    if (value != null && commonViewClass.isInstance(value)) {
                        Method getContext = value.getClass().getMethod("getContext");
                        Object ctx = getContext.invoke(value);
                        if (ctx instanceof Context context) {
                            Activity activity = ReactionEmojiDialog.activityOf(context);
                            if (activity != null) {
                                View anchorView = extractAnchorView(value);
                                return new HostTarget(activity, anchorView);
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // Fall back to tracked resumed activity.
        }
        return null;
    }

    private static @Nullable View extractAnchorView(Object zaloView) {
        try {
            Method getView = zaloView.getClass().getMethod("getView");
            Object view = getView.invoke(zaloView);
            return view instanceof View v ? v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String formatPromptMessage(Context themed, CallKind kind, String peerName) {
        if (kind == CallKind.GROUP_START) {
            return themed.getString(R.string.zp_call_confirm_group);
        }
        if (kind == CallKind.GROUP_JOIN) {
            return themed.getString(R.string.zp_call_confirm_join_group);
        }
        if (!peerName.isEmpty()) {
            return kind == CallKind.VIDEO
                    ? themed.getString(R.string.zp_call_confirm_video_named, peerName)
                    : themed.getString(R.string.zp_call_confirm_voice_named, peerName);
        }
        return kind == CallKind.VIDEO
                ? themed.getString(R.string.zp_call_confirm_video)
                : themed.getString(R.string.zp_call_confirm_voice);
    }

    static String fallbackPromptMessage(CallKind kind, String peerName) {
        return switch (kind) {
            case GROUP_START -> "Start a group call?";
            case GROUP_JOIN -> "Join this group call?";
            case VIDEO -> peerName.isEmpty() ? "Start a video call?" : "Video call " + peerName + "?";
            case VOICE -> peerName.isEmpty() ? "Start a voice call?" : "Call " + peerName + "?";
        };
    }

    private static CallConfirmDialog.Kind dialogKind(CallKind kind) {
        return switch (kind) {
            case VOICE -> CallConfirmDialog.Kind.VOICE;
            case VIDEO -> CallConfirmDialog.Kind.VIDEO;
            case GROUP_START -> CallConfirmDialog.Kind.GROUP_START;
            case GROUP_JOIN -> CallConfirmDialog.Kind.GROUP_JOIN;
        };
    }

    static CallKind classifyMakeCall(@Nullable Object callType) {
        return DexKitCallConfirmFingerprint.isVideoCallType(callType)
                ? CallKind.VIDEO
                : CallKind.VOICE;
    }

    static boolean shouldBypassConfirmation(boolean bypassActive, boolean featureEnabled) {
        return bypassActive || !featureEnabled;
    }

    static boolean canPrompt(@Nullable Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    /** Parses the display name from Zalo's {@code ContactProfile#toString()} without obfuscated fields. */
    static String extractContactDisplayName(@Nullable Object contactProfile) {
        if (contactProfile == null) {
            return "";
        }
        String text = contactProfile.toString();
        if (text == null || text.isEmpty()) {
            return "";
        }
        int start = text.indexOf(DPN_PREFIX);
        if (start < 0) {
            return "";
        }
        start += DPN_PREFIX.length();
        int end = text.lastIndexOf("'}");
        if (end <= start) {
            end = text.indexOf('\'', start);
        }
        if (end <= start) {
            return "";
        }
        String name = text.substring(start, end).trim();
        return "null".equals(name) ? "" : name;
    }

    private static @Nullable Object arg(Object @Nullable [] args, int index) {
        return args != null && index >= 0 && index < args.length ? args[index] : null;
    }
}
