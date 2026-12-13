package com.ez.zalopatch.xposed.features;

import android.content.Context;

import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpReflect;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Controls outbound seen, delivery, and typing signals plus the client-side online-status
 * reciprocity gate and optional on-demand "Mark as read" chat toolbar action.
 */
public final class StatusPrivacyFeature extends Feature {
    private static final String FEATURE_SEEN = Tweaks.KEY_BLOCK_SEEN_STATUS;
    private static final String FEATURE_DELIVERY = Tweaks.KEY_BLOCK_DELIVERY_STATUS;
    private static final String FEATURE_MANUAL_READ = Tweaks.KEY_MANUAL_MARK_READ_BUTTON;
    private static final String FEATURE_TYPING = Tweaks.KEY_BLOCK_TYPING_STATUS;
    private static final String FEATURE_ONLINE = Tweaks.KEY_VIEW_ONLINE_PRIVATELY;
    private static final int SEEN_ACK_TYPE = StatusPrivacyAckFilter.SEEN_ACK_TYPE;
    private static final int DELIVERY_ACK_TYPE = StatusPrivacyAckFilter.DELIVERY_ACK_TYPE;

    /** Test-only probe action for headless verification (`zalo-verify behave seen`). */
    static final String BEHAVE_ACTION = "com.ez.zalopatch.behave.SEEN_PROBE";

    /**
     * Cached ack fields per runtime class. Same match rule as
     * {@code XpReflect.getIntField}: first declared field with this name walking up the
     * hierarchy. Batch elements may be subclasses, so the key includes the runtime class.
     */
    private static final Map<String, Field> ACK_TYPE_FIELDS = new ConcurrentHashMap<>();
    private static final java.util.Set<String> ACK_TYPE_FIELD_MISSES =
            java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final Map<String, Method> TRANSPORT_COMPLETIONS = new ConcurrentHashMap<>();
    private static final java.util.Set<String> TRANSPORT_COMPLETION_MISSES =
            java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    /** Last single-route ack, for the debug probe to re-read through the cached handle. */
    private static volatile WeakReference<Object> LAST_ACK = new WeakReference<>(null);
    /** Scoped bypass token for explicit user-triggered "Mark as read" taps. */
    static final StatusPrivacyAckFilter.ManualReadBypass MANUAL_READ_BYPASS =
            new StatusPrivacyAckFilter.ManualReadBypass();
    /** Latest suppressed seen AckMsgStatus per conversation, for on-demand mark-as-read replay. */
    private static final Map<String, Object> PENDING_SEEN_ACKS = new ConcurrentHashMap<>();
    /** Thread-local allowlist depth for the client-side online-status reciprocity gate. */
    private static final ThreadLocal<Integer> ONLINE_BYPASS_DEPTH = new ThreadLocal<>();

    private final boolean seenReady;
    private final String seenError;
    private final boolean typingReady;
    private final String typingError;
    private final boolean onlineReady;
    private final String onlineError;

    public StatusPrivacyFeature(ClassLoader classLoader) {
        this(classLoader, true, "", true, "", false, "");
    }

    public StatusPrivacyFeature(ClassLoader classLoader, boolean seenReady, String seenError,
                                boolean typingReady, String typingError) {
        this(classLoader, seenReady, seenError, typingReady, typingError, false, "");
    }

    public StatusPrivacyFeature(ClassLoader classLoader, boolean seenReady, String seenError,
                                boolean typingReady, String typingError,
                                boolean onlineReady, String onlineError) {
        super(classLoader);
        this.seenReady = seenReady;
        this.seenError = seenError == null ? "" : seenError;
        this.typingReady = typingReady;
        this.typingError = typingError == null ? "" : typingError;
        this.onlineReady = onlineReady;
        this.onlineError = onlineError == null ? "" : onlineError;
    }

    @Override
    public String getFeatureName() {
        return "StatusPrivacy";
    }

    @Override
    public void doHook() {
        installAckPrivacy();
        installManualMarkRead();
        installTypingBlock();
        installViewOnlinePrivately();
        if (seenReady && HookConfig.isEnabled(Tweaks.KEY_BLOCK_SEEN_STATUS)
                && HookConfig.isDebugEnabled()) {
            // Debug-started processes only: headless probe for `zalo-verify behave`.
            runGuarded("seen behave probe", FEATURE_SEEN, BEHAVE_ACTION,
                    this::hookBehaveProbe);
        }
    }

    private void installAckPrivacy() {
        boolean blockSeen = HookConfig.isEnabled(Tweaks.KEY_BLOCK_SEEN_STATUS);
        boolean blockDelivery = HookConfig.isEnabled(Tweaks.KEY_BLOCK_DELIVERY_STATUS);
        if (!blockSeen) {
            SelfCheckRegistry.markDisabled(FEATURE_SEEN, "seen acknowledgement send");
        }
        if (!blockDelivery) {
            SelfCheckRegistry.markDisabled(FEATURE_DELIVERY, "delivery acknowledgement send");
        }
        if (!blockSeen && !blockDelivery) {
            return;
        }
        if (!seenReady) {
            String reason = seenError.isEmpty() ? "ack symbols unavailable" : seenError;
            if (blockSeen) {
                SelfCheckRegistry.markStale(FEATURE_SEEN, "structural preflight", reason);
            }
            if (blockDelivery) {
                SelfCheckRegistry.markStale(FEATURE_DELIVERY, "structural preflight", reason);
            }
            return;
        }
        Context context = HookConfig.resolveModuleContextForHooks();
        SymbolProfile schema = SymbolSchema.activeForHooks(context);
        String managerClass = schema.string("symbols.chat.send_seen_manager_class", "");
        String ackClass = schema.string("symbols.chat.seen_ack_class", "");
        String typeField = schema.string("symbols.chat.seen_ack_type_field", "");
        String ownerField = schema.string(DexKitChatFingerprint.ANCHOR_ACK_OWNER, "");
        String singleMethod = schema.string("symbols.chat.send_seen_single_method", "");
        String batchMethod = schema.string("symbols.chat.send_seen_batch_method", "");
        String repositoryClass = schema.string("symbols.chat.message_repository_class", "");
        String directMethod = schema.string("symbols.chat.send_ack_method", "");
        String transportClass = schema.string("symbols.chat.seen_transport_class", "");
        String transportSeen = schema.string("symbols.chat.seen_transport_seen_method", "");
        String transportMarker = schema.string("symbols.chat.seen_transport_marker_method", "");
        String target = "source=" + schema.source + " "
                + managerClass + "#" + singleMethod + "/" + batchMethod
                + " + " + repositoryClass + "#" + directMethod;

        String primaryFeature = blockSeen ? FEATURE_SEEN : FEATURE_DELIVERY;
        runGuarded("ack-status block", primaryFeature, target, () -> {
            boolean transportHooked = false;
            boolean hookedAny = false;
            int hookCount = 0;
            // Shared ACK transport: handles both read receipts (107/203) and delivery ACKs (102/202/10113/10213).
            if (!transportClass.isEmpty() && !transportSeen.isEmpty()) {
                try {
                    int installed = hookSeenTransport(transportClass, transportSeen,
                            transportMarker, ownerField, blockSeen, blockDelivery);
                    transportHooked = true;
                    hookedAny = true;
                    hookCount += installed;
                    String transportTarget = transportClass + "#" + transportSeen
                            + (transportMarker.isEmpty() ? "" : "/" + transportMarker);
                    if (blockSeen) {
                        SelfCheckRegistry.markInstalled(FEATURE_SEEN + ".queued",
                                transportTarget, installed);
                        SelfCheckRegistry.markDisabled(FEATURE_SEEN + ".direct",
                                "shared ACK transport route in use");
                    }
                } catch (Throwable throwable) {
                    if (blockSeen) {
                        SelfCheckRegistry.markStale(FEATURE_SEEN + ".queued",
                                transportClass + "#" + transportSeen,
                                throwable.getClass().getSimpleName());
                    }
                    log("seen transport route unavailable: "
                            + throwable.getClass().getSimpleName());
                }
            }
            // Fallback queued + direct routes when shared transport is unmapped or unavailable.
            if (!transportHooked && !managerClass.isEmpty() && !ackClass.isEmpty()
                    && !typeField.isEmpty()) {
                try {
                    hookQueuedAck(managerClass, ackClass, typeField, ownerField,
                            singleMethod, batchMethod, blockSeen, blockDelivery);
                    hookedAny = true;
                    hookCount += 2;
                    if (blockSeen) {
                        SelfCheckRegistry.markInstalled(FEATURE_SEEN + ".queued",
                                managerClass + "#" + singleMethod + "/" + batchMethod, 2);
                    }
                } catch (Throwable throwable) {
                    if (blockSeen) {
                        SelfCheckRegistry.markStale(FEATURE_SEEN + ".queued", target,
                                throwable.getClass().getSimpleName());
                    }
                    log("queued ack route unavailable: " + throwable.getClass().getSimpleName());
                }
            } else if (!transportHooked && blockSeen) {
                SelfCheckRegistry.markStale(FEATURE_SEEN + ".queued", target,
                        "queued seen symbols unavailable");
            }
            if (!transportHooked && !repositoryClass.isEmpty() && !directMethod.isEmpty()) {
                try {
                    hookDirectAck(repositoryClass, directMethod, ownerField,
                            blockSeen, blockDelivery);
                    hookedAny = true;
                    hookCount += 1;
                    if (blockSeen) {
                        SelfCheckRegistry.markInstalled(FEATURE_SEEN + ".direct",
                                repositoryClass + "#" + directMethod, 1);
                    }
                } catch (Throwable throwable) {
                    if (blockSeen) {
                        SelfCheckRegistry.markStale(FEATURE_SEEN + ".direct", target,
                                throwable.getClass().getSimpleName());
                    }
                    log("direct ack route unavailable: " + throwable.getClass().getSimpleName());
                }
            } else if (!transportHooked && blockSeen) {
                SelfCheckRegistry.markStale(FEATURE_SEEN + ".direct", target,
                        "direct ack symbols unavailable");
            }
            if (!hookedAny) {
                throw new IllegalStateException("no ack route resolvable");
            }
            String reportTarget = transportHooked
                    ? transportClass + "#" + transportSeen : target;
            if (blockSeen && !FEATURE_SEEN.equals(primaryFeature)) {
                SelfCheckRegistry.markInstalled(FEATURE_SEEN, reportTarget, hookCount);
            }
            if (blockDelivery && !FEATURE_DELIVERY.equals(primaryFeature)) {
                SelfCheckRegistry.markInstalled(FEATURE_DELIVERY, reportTarget, hookCount);
            }
        });
    }

    private int hookSeenTransport(String transportClass, String seenMethod, String markerMethod,
                                  String ownerField, boolean blockSeen, boolean blockDelivery)
            throws Throwable {
        Class<?> transport = XpReflect.findClass(transportClass, classLoader);
        Method seen = transportMethod(transport, seenMethod,
                List.class, Boolean.TYPE, Integer.TYPE, Integer.TYPE);
        Method marker = markerMethod.isEmpty() ? null
                : transportMethod(transport, markerMethod,
                List.class, Boolean.TYPE, Boolean.TYPE, Boolean.TYPE);
        StatusPrivacyAckFilter.OwnerReader ownerReader = entry -> ackOwnerOf(entry, ownerField);
        String hookTag = blockSeen ? FEATURE_SEEN : FEATURE_DELIVERY;
        int installed = 1;
        XpHooks.hookMethod(hookTag, seen, (XpHooks.Before) param -> {
            try {
                if (param.args == null || param.args.length < 5
                        || !(param.args[0] instanceof List<?> rawList)
                        || !(param.args[1] instanceof Boolean seenFlag)
                        || !(param.args[2] instanceof Number cmdNumber)) {
                    return;
                }
                int cmd = cmdNumber.intValue();
                StatusPrivacyAckFilter.TransportAction action =
                        StatusPrivacyAckFilter.classifyTransport(
                                seenFlag, cmd, blockSeen, blockDelivery);
                switch (action) {
                    case DROP_SEEN: {
                        StatusPrivacyAckFilter.Result filtered =
                                StatusPrivacyAckFilter.filterTransportSeenBatch(
                                        rawList, ownerReader, MANUAL_READ_BYPASS);
                        if (filtered.droppedSeen == 0) {
                            return;
                        }
                        rememberBlockedSeen(filtered.droppedSeenEntries, ownerField);
                        if (filtered.kept.isEmpty()) {
                            completeTransport(param.args[4]);
                            param.setResult(null);
                        } else {
                            param.args[0] = filtered.kept;
                        }
                        SelfCheckRegistry.incrementHit(FEATURE_SEEN,
                                transportClass + "#" + seenMethod,
                                "blocked shared-transport seen acknowledgement");
                        SelfCheckRegistry.incrementHit(FEATURE_SEEN + ".queued",
                                transportClass + "#" + seenMethod, "blocked seen ACK");
                        break;
                    }
                    case DROP_DELIVERY: {
                        if (blockSeen && seenFlag) {
                            rememberBlockedSeen(rawList, ownerField);
                        }
                        completeTransport(param.args[4]);
                        param.setResult(null);
                        SelfCheckRegistry.incrementHit(FEATURE_DELIVERY,
                                transportClass + "#" + seenMethod,
                                "blocked shared-transport delivery acknowledgement");
                        if (blockSeen && seenFlag) {
                            SelfCheckRegistry.incrementHit(FEATURE_SEEN,
                                    transportClass + "#" + seenMethod,
                                    "blocked shared-transport seen acknowledgement");
                        }
                        break;
                    }
                    case STRIP_SEEN_FLAG: {
                        StatusPrivacyAckFilter.Result filtered =
                                StatusPrivacyAckFilter.filterTransportSeenBatch(
                                        rawList, ownerReader, MANUAL_READ_BYPASS);
                        if (filtered.droppedSeen == 0) {
                            return;
                        }
                        rememberBlockedSeen(filtered.droppedSeenEntries, ownerField);
                        param.args[1] = Boolean.FALSE;
                        SelfCheckRegistry.incrementHit(FEATURE_SEEN,
                                transportClass + "#" + seenMethod,
                                "cleared seen flag on delivery acknowledgement");
                        SelfCheckRegistry.incrementHit(FEATURE_SEEN + ".queued",
                                transportClass + "#" + seenMethod, "cleared seen flag");
                        break;
                    }
                    case PASS:
                    default:
                        break;
                }
            } catch (Throwable error) {
                SelfCheckRegistry.markFailed(hookTag + ".queued",
                        "seen transport hook", error);
            }
        });
        if (marker != null && blockSeen) {
            installed++;
            XpHooks.hookMethod(FEATURE_SEEN, marker, (XpHooks.Before) param -> {
                try {
                    if (param.args == null || param.args.length < 2
                            || !Boolean.TRUE.equals(param.args[1])) {
                        return;
                    }
                    if (param.args[0] instanceof List<?> list
                            && allBypassed(list, ownerReader)) {
                        return;
                    }
                    param.args[1] = Boolean.FALSE;
                    SelfCheckRegistry.incrementHit(FEATURE_SEEN,
                            transportClass + "#" + markerMethod,
                            "cleared read-marker seen flag");
                    SelfCheckRegistry.incrementHit(FEATURE_SEEN + ".queued",
                            transportClass + "#" + markerMethod, "cleared seen flag");
                } catch (Throwable error) {
                    SelfCheckRegistry.markFailed(FEATURE_SEEN + ".queued",
                            "read-marker hook", error);
                }
            });
        }
        return installed;
    }

    /** Unique declared void method with the leading parameter shape; ambiguity fails closed. */
    private static Method transportMethod(Class<?> owner, String name, Class<?>... leading)
            throws NoSuchMethodException {
        Method found = null;
        for (Method candidate : owner.getDeclaredMethods()) {
            if (!name.equals(candidate.getName())
                    || candidate.getReturnType() != Void.TYPE
                    || candidate.getParameterTypes().length < leading.length) {
                continue;
            }
            Class<?>[] parameters = candidate.getParameterTypes();
            boolean matches = true;
            for (int index = 0; index < leading.length; index++) {
                if (parameters[index] != leading[index]) {
                    matches = false;
                    break;
                }
            }
            if (!matches) continue;
            if (found != null) {
                throw new NoSuchMethodException("ambiguous " + owner.getName() + "#" + name);
            }
            found = candidate;
        }
        if (found == null) {
            throw new NoSuchMethodException("missing " + owner.getName() + "#" + name);
        }
        found.setAccessible(true);
        return found;
    }

    /**
     * Completes a dropped receipt through the callback's interface method, so callers
     * waiting on the transport do not stall. Unknown callback shapes are left alone.
     */
    private static void completeTransport(Object callback) throws Exception {
        if (callback == null) return;
        Class<?> type = callback.getClass();
        String key = type.getName();
        if (TRANSPORT_COMPLETION_MISSES.contains(key)) return;
        Method completion = TRANSPORT_COMPLETIONS.get(key);
        if (completion == null) {
            completion = completionMethod(type);
            if (completion == null) return;
            TRANSPORT_COMPLETIONS.put(key, completion);
        }
        completion.invoke(callback, new org.json.JSONObject());
    }

    private static Method completionMethod(Class<?> type) {
        Method found = null;
        for (Class<?> contract : type.getInterfaces()) {
            for (Method candidate : contract.getMethods()) {
                if (candidate.getParameterCount() != 1
                        || candidate.getParameterTypes()[0] != Object.class
                        || candidate.getReturnType() != Void.TYPE) continue;
                if (found != null && !found.equals(candidate)) {
                    TRANSPORT_COMPLETION_MISSES.add(type.getName());
                    return null;
                }
                found = candidate;
            }
        }
        if (found == null) TRANSPORT_COMPLETION_MISSES.add(type.getName());
        return found;
    }

    private void hookQueuedAck(String managerClass, String ackClass, String typeField,
                               String ownerField, String singleMethod, String batchMethod,
                               boolean blockSeen, boolean blockDelivery) throws Throwable {
        Class<?> ackType = XpReflect.findClass(ackClass, classLoader);
        StatusPrivacyAckFilter.OwnerReader ownerReader = entry -> ackOwnerOf(entry, ownerField);
        String hookTag = blockSeen ? FEATURE_SEEN : FEATURE_DELIVERY;
        XpHooks.findAndHookMethod(hookTag, managerClass, classLoader, singleMethod,
                new Class<?>[]{ackType},
                new XpHooks.Before() {
                    @Override
                    public void before(XpHooks.HookParam param) {
                        try {
                            Object ack = param.args[0];
                            LAST_ACK = new WeakReference<>(ack);
                            int type = ackTypeOf(ack, typeField);
                            if (blockSeen && type == SEEN_ACK_TYPE
                                    && !StatusPrivacyAckFilter.isBypassed(
                                    ack, ownerReader, MANUAL_READ_BYPASS)) {
                                rememberBlockedSeenEntry(ack, ownerField);
                                param.setResult(null);
                                SelfCheckRegistry.incrementHit(FEATURE_SEEN,
                                        managerClass + "#" + singleMethod,
                                        "blocked queued seen acknowledgement");
                                SelfCheckRegistry.incrementHit(FEATURE_SEEN + ".queued",
                                        managerClass + "#" + singleMethod, "blocked seen type 3");
                                return;
                            }
                            if (blockDelivery && type == DELIVERY_ACK_TYPE) {
                                param.setResult(null);
                                SelfCheckRegistry.incrementHit(FEATURE_DELIVERY,
                                        managerClass + "#" + singleMethod,
                                        "blocked queued delivery acknowledgement");
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }, null);
        XpHooks.findAndHookMethod(hookTag, managerClass, classLoader, batchMethod,
                new Class<?>[]{ArrayList.class},
                new XpHooks.Before() {
                    @Override
                    public void before(XpHooks.HookParam param) {
                        @SuppressWarnings("unchecked")
                        List<Object> batch = (List<Object>) param.args[0];
                        StatusPrivacyAckFilter.Result filtered =
                                StatusPrivacyAckFilter.filterAckTypes(batch, blockSeen,
                                        blockDelivery, entry -> ackTypeOf(entry, typeField),
                                        ownerReader, MANUAL_READ_BYPASS);
                        if (filtered.dropped == 0) {
                            return;
                        }
                        if (filtered.droppedSeen > 0) {
                            rememberBlockedSeen(filtered.droppedSeenEntries, ownerField);
                            SelfCheckRegistry.incrementHit(FEATURE_SEEN,
                                    managerClass + "#" + batchMethod,
                                    "blocked " + filtered.droppedSeen
                                            + " queued seen acknowledgement(s)");
                            SelfCheckRegistry.incrementHit(FEATURE_SEEN + ".queued",
                                    managerClass + "#" + batchMethod, "blocked seen type 3");
                        }
                        if (filtered.droppedDelivery > 0) {
                            SelfCheckRegistry.incrementHit(FEATURE_DELIVERY,
                                    managerClass + "#" + batchMethod,
                                    "blocked " + filtered.droppedDelivery
                                            + " queued delivery acknowledgement(s)");
                        }
                        if (filtered.kept.isEmpty()) {
                            param.setResult(null);
                        } else {
                            param.args[0] = filtered.kept;
                        }
                    }
                }, null);
    }

    private void hookDirectAck(String repositoryClass, String directMethod, String ownerField,
                               boolean blockSeen, boolean blockDelivery) throws Throwable {
        StatusPrivacyAckFilter.OwnerReader ownerReader = entry -> ackOwnerOf(entry, ownerField);
        String hookTag = blockSeen ? FEATURE_SEEN : FEATURE_DELIVERY;
        XpHooks.findAndHookMethod(hookTag, repositoryClass, classLoader, directMethod,
                new Class<?>[]{List.class, boolean.class, boolean.class, boolean.class},
                new XpHooks.Before() {
                    @Override
                    public void before(XpHooks.HookParam param) {
                        boolean seenFlag = Boolean.TRUE.equals(param.args[3]);
                        if (!StatusPrivacyAckFilter.shouldBlockDirectAck(
                                seenFlag, blockSeen, blockDelivery)) {
                            return;
                        }
                        if (seenFlag && param.args[0] instanceof List<?> list) {
                            if (allBypassed(list, ownerReader)) {
                                return;
                            }
                            rememberBlockedSeen(list, ownerField);
                        }
                        param.setResult(null);
                        if (seenFlag) {
                            SelfCheckRegistry.incrementHit(FEATURE_SEEN,
                                    repositoryClass + "#" + directMethod,
                                    "blocked direct seen acknowledgement");
                            SelfCheckRegistry.incrementHit(FEATURE_SEEN + ".direct",
                                    repositoryClass + "#" + directMethod, "blocked seen=true");
                        } else {
                            SelfCheckRegistry.incrementHit(FEATURE_DELIVERY,
                                    repositoryClass + "#" + directMethod,
                                    "blocked direct delivery acknowledgement");
                        }
                    }
                }, null);
    }

    private void installManualMarkRead() {
        boolean seenOn = HookConfig.isEnabled(Tweaks.KEY_BLOCK_SEEN_STATUS);
        boolean enabled = seenOn && HookConfig.isEnabled(Tweaks.KEY_MANUAL_MARK_READ_BUTTON);
        if (!enabled) {
            SelfCheckRegistry.markDisabled(FEATURE_MANUAL_READ,
                    seenOn ? "manual mark-as-read button" : "requires Block seen status");
            return;
        }
        if (!seenReady) {
            SelfCheckRegistry.markStale(FEATURE_MANUAL_READ, "structural preflight",
                    seenError.isEmpty() ? "seen symbols unavailable" : seenError);
            return;
        }
        SymbolProfile schema = SymbolSchema.activeForHooks(
                HookConfig.resolveModuleContextForHooks());
        String managerClass = schema.string(DexKitChatFingerprint.ANCHOR_MANAGER, "");
        String singleMethod = schema.string(DexKitChatFingerprint.ANCHOR_SINGLE, "");
        String singletonMethod = schema.string(DexKitChatFingerprint.ANCHOR_SINGLETON, "");
        String byUidMethod = schema.string(DexKitChatFingerprint.ANCHOR_BY_UID, "");
        String ackClass = schema.string(DexKitChatFingerprint.ANCHOR_ACK_CLASS, "");
        if (managerClass.isEmpty() || singleMethod.isEmpty() || ackClass.isEmpty()) {
            SelfCheckRegistry.markStale(FEATURE_MANUAL_READ, "SendSeenManager",
                    "seen manager symbols unavailable");
            return;
        }
        runGuarded("manual mark-as-read button", FEATURE_MANUAL_READ,
                ManualMarkReadButton.CHAT_VIEW_CLASS + " -> " + managerClass, () -> {
                    Class<?> manager = XpReflect.findClass(managerClass, classLoader);
                    Class<?> ack = XpReflect.findClass(ackClass, classLoader);
                    String resolvedSingleton = singletonMethod.isEmpty()
                            ? DexKitChatFingerprint.seenManagerSingleton(manager) : singletonMethod;
                    if (resolvedSingleton.isEmpty()) {
                        throw new NoSuchMethodException(managerClass + "#singleton");
                    }
                    Method getInstance = manager.getDeclaredMethod(resolvedSingleton);
                    getInstance.setAccessible(true);
                    Method enqueueSingle = manager.getDeclaredMethod(singleMethod, ack);
                    enqueueSingle.setAccessible(true);
                    Method triggerByUid = null;
                    if (!byUidMethod.isEmpty()) {
                        try {
                            triggerByUid = manager.getDeclaredMethod(byUidMethod, String.class);
                            triggerByUid.setAccessible(true);
                        } catch (Throwable ignored) {
                        }
                    }
                    final Method byUid = triggerByUid;
                    ManualMarkReadButton.install(classLoader, FEATURE_MANUAL_READ, threadId -> {
                        if (threadId == null || threadId.isEmpty()) {
                            return false;
                        }
                        MANUAL_READ_BYPASS.allow(
                                threadId, StatusPrivacyAckFilter.ManualReadBypass.DEFAULT_TTL_MS);
                        try {
                            Object instance = getInstance.invoke(null);
                            if (instance == null) {
                                return false;
                            }
                            Object pending = PENDING_SEEN_ACKS.remove(threadId);
                            if (pending != null && ack.isInstance(pending)) {
                                enqueueSingle.invoke(instance, pending);
                                return true;
                            }
                            if (byUid != null) {
                                byUid.invoke(instance, threadId);
                                return true;
                            }
                            return false;
                        } catch (Throwable failure) {
                            log("manual mark-as-read dispatch failed: "
                                    + failure.getClass().getSimpleName());
                            return false;
                        }
                    });
                    SelfCheckRegistry.markInstalled(FEATURE_MANUAL_READ,
                            ManualMarkReadButton.CHAT_VIEW_CLASS + " -> " + managerClass, 1);
                });
    }

    private void installViewOnlinePrivately() {
        if (!HookConfig.isEnabled(Tweaks.KEY_VIEW_ONLINE_PRIVATELY)) {
            SelfCheckRegistry.markDisabled(FEATURE_ONLINE, "client-side online status gate");
            return;
        }
        if (!onlineReady) {
            SelfCheckRegistry.markStale(FEATURE_ONLINE, "structural preflight",
                    onlineError.isEmpty() ? "online privacy symbols unavailable" : onlineError);
            return;
        }
        SymbolProfile schema = SymbolSchema.activeForHooks(
                HookConfig.resolveModuleContextForHooks());
        String prefClassName = schema.string(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_CLASS, "");
        String prefMethodName = schema.string(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_METHOD, "");
        String managerClassName = schema.string(
                DexKitChatFingerprint.ANCHOR_ONLINE_FRIEND_MANAGER_CLASS, "");
        String lastActiveName = schema.string(
                DexKitChatFingerprint.ANCHOR_ONLINE_LAST_ACTIVE_METHOD, "");
        String friendsName = schema.string(DexKitChatFingerprint.ANCHOR_ONLINE_FRIENDS_METHOD, "");
        String target = prefClassName + "#" + prefMethodName + "()Z <- "
                + managerClassName + "#" + lastActiveName + "/" + friendsName;
        runGuarded("view online status privately", FEATURE_ONLINE, target, () -> {
            Class<?> prefClass = XpReflect.findClass(prefClassName, classLoader);
            Class<?> managerClass = XpReflect.findClass(managerClassName, classLoader);
            Method prefMethod = DexKitChatFingerprint.onlinePrefMethod(prefClass, prefMethodName);
            Method lastActive = DexKitChatFingerprint.onlineLastActiveMethod(
                    managerClass, lastActiveName);
            Method friends = DexKitChatFingerprint.onlineFriendsMethod(managerClass, friendsName);
            if (prefMethod == null || lastActive == null || friends == null) {
                throw new NoSuchMethodException("online privacy bindings incomplete");
            }
            List<XpHooks.Handle> handles = new ArrayList<>();
            try {
                XpHooks.Before enter = param -> enterOnlineBypass();
                XpHooks.After leave = param -> leaveOnlineBypass();
                handles.add(XpHooks.hookMethod(FEATURE_ONLINE + ".last_active",
                        lastActive, enter, leave));
                handles.add(XpHooks.hookMethod(FEATURE_ONLINE + ".friends",
                        friends, enter, leave));
                handles.add(XpHooks.hookMethod(FEATURE_ONLINE, prefMethod, param -> {
                    if (inOnlineBypass()) {
                        param.setResult(Boolean.TRUE);
                        SelfCheckRegistry.incrementHit(FEATURE_ONLINE, target,
                                "bypassed client-side online reciprocity gate");
                    }
                }, null));
                SelfCheckRegistry.markInstalled(FEATURE_ONLINE, target, handles.size());
            } catch (Throwable failure) {
                for (XpHooks.Handle h : handles) h.unhook();
                throw failure;
            }
        });
    }

    private static void enterOnlineBypass() {
        Integer depth = ONLINE_BYPASS_DEPTH.get();
        ONLINE_BYPASS_DEPTH.set(depth == null ? 1 : depth + 1);
    }

    private static void leaveOnlineBypass() {
        Integer depth = ONLINE_BYPASS_DEPTH.get();
        if (depth == null || depth <= 1) {
            ONLINE_BYPASS_DEPTH.remove();
        } else {
            ONLINE_BYPASS_DEPTH.set(depth - 1);
        }
    }

    private static boolean inOnlineBypass() {
        Integer depth = ONLINE_BYPASS_DEPTH.get();
        return depth != null && depth > 0;
    }

    private static boolean allBypassed(List<?> list,
                                       StatusPrivacyAckFilter.OwnerReader ownerReader) {
        if (list == null || list.isEmpty()) {
            return false;
        }
        for (Object item : list) {
            if (!StatusPrivacyAckFilter.isBypassed(item, ownerReader, MANUAL_READ_BYPASS)) {
                return false;
            }
        }
        return true;
    }

    private static void rememberBlockedSeen(List<?> entries, String ownerField) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        for (Object entry : entries) {
            rememberBlockedSeenEntry(entry, ownerField);
        }
    }

    private static void rememberBlockedSeenEntry(Object entry, String ownerField) {
        if (entry == null) {
            return;
        }
        try {
            String owner = ackOwnerOf(entry, ownerField);
            if (owner != null && !owner.isEmpty()) {
                if (PENDING_SEEN_ACKS.size() > 64) {
                    PENDING_SEEN_ACKS.clear();
                }
                PENDING_SEEN_ACKS.put(owner, entry);
            }
        } catch (Throwable ignored) {
        }
    }

    private static String ackOwnerOf(Object ack, String ownerField) throws Throwable {
        if (ack == null) {
            return "";
        }
        String resolvedField = ownerField;
        if (resolvedField == null || resolvedField.isEmpty()) {
            resolvedField = DexKitChatFingerprint.ackOwnerField(ack.getClass());
        }
        Field field = ackTypeFieldFor(ack.getClass(), resolvedField);
        if (field == null) {
            return "";
        }
        Object value = field.get(ack);
        return value instanceof String s ? s : "";
    }

    /**
     * Cached equivalent of {@code XpReflect.getIntField}: first declared field with this
     * name walking up the runtime class hierarchy, resolved once per class. A miss throws
     * the same {@code NoSuchFieldException} shape the uncached path produced, so the
     * surrounding fail-soft behavior (pass the ack through) is unchanged.
     */
    private static int ackTypeOf(Object ack, String typeField) throws Throwable {
        Field field = ackTypeFieldFor(ack == null ? null : ack.getClass(), typeField);
        if (field == null) {
            throw new NoSuchFieldException(
                    (ack == null ? "<null>" : ack.getClass().getName())
                            + "#" + typeField + " not found");
        }
        return field.getInt(ack);
    }

    private static Field ackTypeFieldFor(Class<?> owner, String typeField) {
        if (owner == null || typeField == null || typeField.isEmpty()) {
            return null;
        }
        String key = owner.getName() + "#" + typeField;
        Field hit = ACK_TYPE_FIELDS.get(key);
        if (hit != null) {
            return hit;
        }
        if (ACK_TYPE_FIELD_MISSES.contains(key)) {
            return null;
        }
        Field found = null;
        for (Class<?> current = owner; current != null; current = current.getSuperclass()) {
            for (Field candidate : current.getDeclaredFields()) {
                if (typeField.equals(candidate.getName())) {
                    found = candidate;
                    break;
                }
            }
            if (found != null) {
                break;
            }
        }
        if (found == null) {
            ACK_TYPE_FIELD_MISSES.add(key);
            return null;
        }
        found.setAccessible(true);
        ACK_TYPE_FIELDS.put(key, found);
        return found;
    }

    /**
     * Debug-only probe: resolves the ack type field against the live obfuscated class
     * and, when hook traffic has cached an ack instance, re-reads it through the same
     * cached handle the hot path uses. Reports on the existing queued row (no new ID).
     */
    private void hookBehaveProbe() throws Throwable {
        Context context = HookConfig.resolveFallbackContextForHooks();
        if (context == null) {
            throw new IllegalStateException("application context unavailable");
        }
        SymbolProfile schema = SymbolSchema.activeForHooks(
                HookConfig.resolveModuleContextForHooks());
        String ackClass = schema.string("symbols.chat.seen_ack_class", "");
        String typeField = schema.string("symbols.chat.seen_ack_type_field", "");
        android.content.BroadcastReceiver receiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context ignored, android.content.Intent intent) {
                if (!HookConfig.isDebugCurrentlyEnabled() || intent == null
                        || !BEHAVE_ACTION.equals(intent.getAction())) {
                    return;
                }
                Class<?> type = XpReflect.findClassIfExists(ackClass, classLoader);
                Field handle = ackTypeFieldFor(type, typeField);
                Object last = LAST_ACK.get();
                String detail;
                if (handle == null) {
                    detail = "shape=missing";
                } else if (last == null) {
                    detail = "shape=found traffic=none";
                } else {
                    try {
                        detail = "shape=found traffic=value=" + handle.getInt(last);
                    } catch (Throwable throwable) {
                        detail = "shape=found traffic=unreadable";
                    }
                }
                SelfCheckRegistry.markSuppressed(FEATURE_SEEN + ".queued", "behave:seen", detail);
            }
        };
        androidx.core.content.ContextCompat.registerReceiver(context, receiver,
                new android.content.IntentFilter(BEHAVE_ACTION),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED);
    }

    private void installTypingBlock() {
        if (!HookConfig.isEnabled(Tweaks.KEY_BLOCK_TYPING_STATUS)) {
            SelfCheckRegistry.markDisabled(FEATURE_TYPING,
                    "typing indicator send");
            return;
        }
        if (!typingReady) {
            SelfCheckRegistry.markStale(FEATURE_TYPING, "structural preflight",
                    typingError.isEmpty() ? "typing symbols unavailable" : typingError);
            return;
        }
        SymbolProfile schema = SymbolSchema.activeForHooks(
                HookConfig.resolveModuleContextForHooks());
        String repositoryClass = schema.string("symbols.chat.message_repository_class", "");
        String typingClass = schema.string("symbols.chat.send_typing_class", "");
        final boolean splitOwner = !typingClass.isEmpty() && !typingClass.equals(repositoryClass);
        if (typingClass.isEmpty()) {
            typingClass = repositoryClass;
        }
        String method = schema.string("symbols.chat.send_typing_method", "");
        final String ownerName = typingClass;
        runGuarded("typing-status block", FEATURE_TYPING,
                "source=" + schema.source + " " + ownerName + "#" + method, () -> {
                    Class<?> owner = XpReflect.findClass(ownerName, classLoader);
                    Method targetMethod =
                            DexKitChatFingerprint.typingMethod(owner, method, splitOwner);
                    if (targetMethod == null) {
                        throw new NoSuchMethodException(ownerName + "#" + method);
                    }
                    XpHooks.hookMethod(FEATURE_TYPING, targetMethod, new XpHooks.Before() {
                        @Override
                        public void before(XpHooks.HookParam param) {
                            param.setResult(null);
                            SelfCheckRegistry.incrementHit(
                                    FEATURE_TYPING,
                                    ownerName + "#" + method,
                                    "blocked typing indicator send");
                        }
                    });
                });
    }
}
