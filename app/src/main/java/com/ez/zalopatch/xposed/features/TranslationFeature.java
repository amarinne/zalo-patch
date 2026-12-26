package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.WrapperListAdapter;

import com.ez.zalopatch.*;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;

import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** In-chat message translation and outgoing draft translation via Zalo's native slot and drawer. */
public final class TranslationFeature extends Feature implements TranslationComposeStrip.Host {
    private static final String FEATURE = Tweaks.KEY_AUTO_TRANSLATE;

    public record TranslationPolicy(
            int targetLangChoice, int triggerMode, int displayMode, int engineMode, int outgoingMode,
            int outgoingLangChoice, boolean hideAttribution, String readLangsCsv, Set<String> readLangs,
            TranslationApiConfig apiConfig, long configRevision) {
        static TranslationPolicy loadLive() {
            String csv = Tweaks.normalizeString(Tweaks.KEY_TRANSLATE_READ_LANGS, HookConfig.liveTranslationValue(Tweaks.KEY_TRANSLATE_READ_LANGS, ""));
            return new TranslationPolicy(
                    parseInt(Tweaks.KEY_TRANSLATE_TARGET_LANG), parseInt(Tweaks.KEY_TRANSLATE_TRIGGER_MODE),
                    parseInt(Tweaks.KEY_TRANSLATE_DISPLAY_MODE), parseInt(Tweaks.KEY_TRANSLATE_ENGINE_MODE),
                    parseInt(Tweaks.KEY_TRANSLATE_OUTGOING_MODE), parseInt(Tweaks.KEY_TRANSLATE_OUTGOING_LANG),
                    "true".equalsIgnoreCase(HookConfig.liveTranslationValue(Tweaks.KEY_TRANSLATE_HIDE_ATTRIBUTION, "false")),
                    csv, TranslationModes.parseReadLangs(csv),
                    TranslationApiConfig.decode(HookConfig.liveTranslationValue(ModulePreferences.KEY_TRANSLATION_API_MIRROR, null)),
                    HookConfig.translationConfigRevision());
        }
        private static int parseInt(String key) {
            try { return Tweaks.coerceInt(key, Integer.parseInt(HookConfig.liveTranslationValue(key, String.valueOf(Tweaks.defaultInt(key))))); }
            catch (NumberFormatException ignored) { return Tweaks.defaultInt(key); }
        }
    }

    private record SlotOwnership(WeakReference<Object> slotRef, String msgKey, String sourceFp, String targetLang, TranslationEngine.Route actualRoute, long requestId) {}
    private record MessageMeta(String threadId, String senderId, String key) {}

    private final boolean compatible;
    private final String compatibilityError;
    private DexKitTranslationFingerprint.Binding binding;
    private TranslationCacheStore cache;
    private TranslationChatState chatState;
    private TranslationRequests requests;
    private final AtomicReference<TranslationPolicy> policyRef = new AtomicReference<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService policyIo = Executors.newSingleThreadExecutor();
    private final AtomicLong lastRefreshMs = new AtomicLong();
    private final Set<String> manualMessages = Collections.synchronizedSet(new HashSet<>()), hiddenMessages = Collections.synchronizedSet(new HashSet<>());
    private final Map<Object, SlotOwnership> slotOwners = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Object, String> lastSeenSource = Collections.synchronizedMap(new WeakHashMap<>());
    private final ThreadLocal<String> activeBranding = new ThreadLocal<>();
    private final Map<View, String> rowThreads = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<ViewGroup, String> frameThreads = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<ViewGroup, Long> frameGenerations = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<ViewGroup, String> frameOutgoing = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<String, WeakReference<ViewGroup>> threadFrames = new ConcurrentHashMap<>();
    private final AtomicBoolean activeReported = new AtomicBoolean();
    private volatile TranslationEngine.Outcome lastStatus;
    public TranslationFeature(ClassLoader classLoader, boolean compatible, String compatibilityError) {
        super(classLoader); this.compatible = compatible; this.compatibilityError = Objects.requireNonNullElse(compatibilityError, "");
    }
    @Override public String getFeatureName() { return "Chat message translation"; }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(FEATURE)) { SelfCheckRegistry.markDisabled(FEATURE, "native translation slot"); return; }
        if (!compatible) {
            SelfCheckRegistry.markStale(FEATURE, "native translation slot", nonEmpty(compatibilityError, "requires exact bindings or current-host discovery; restart after discovery"));
            return;
        }
        List<XpHooks.Handle> hooks = new ArrayList<>();
        try {
            SymbolProfile schema = SymbolSchema.activeForHooks(HookConfig.resolveModuleContextForHooks());
            Map<String, String> symbols = new LinkedHashMap<>();
            DexKitTranslationFingerprint.paths().forEach(path -> symbols.put(path, schema.string(path, "")));
            binding = DexKitTranslationFingerprint.bind(symbols, classLoader);
            Context ctx = Objects.requireNonNull(HookConfig.resolveFallbackContextForHooks(), "host context unavailable");
            cache = new TranslationCacheStore(ctx); chatState = new TranslationChatState(cache);
            requests = new TranslationRequests(cache, mainHandler); policyRef.set(TranslationPolicy.loadLive());
            InAppSettingsHost.onEmbeddedClosed = this::refreshPolicyAsync;

            hooks.add(XpHooks.hookMethod(FEATURE, binding.setMessage(), p -> runQuiet(() -> onBeforeSetMessage(p.thisObject, arg(p.args, 0))), p -> activeBranding.remove()));
            hooks.add(XpHooks.hookMethod(FEATURE + ".layout", binding.captionPrepare(), null, p -> runQuiet(() -> onAfterCaptionPrepare(p.thisObject))));
            int brandingResId = ctx.getResources().getIdentifier("str_translation_branding", "string", ctx.getPackageName());
            if (brandingResId != 0) {
                hooks.add(XpHooks.hookMethod(FEATURE + ".branding", ctx.getResources().getClass().getMethod("getString", int.class), p -> {
                    String label = Integer.valueOf(brandingResId).equals(arg(p.args, 0)) ? activeBranding.get() : null;
                    if (label != null && !label.isEmpty()) { if (!policyRef.get().hideAttribution()) activeBranding.remove(); p.setResult(label); }
                }, null));
            }
            Optional.ofNullable(findDrawerBindMethod(binding.chatRowCaption())).ifPresent(m ->
                    hooks.add(XpHooks.hookMethod(FEATURE + ".drawer", m, null, p -> {
                        if (activeBranding.get() != null) {
                            activeBranding.remove();
                            if (policyRef.get().hideAttribution() && arg(p.args, 0) != null && Boolean.FALSE.equals(arg(p.args, 1))
                                    && Boolean.FALSE.equals(arg(p.args, 2)) && Boolean.FALSE.equals(arg(p.args, 3)) && Boolean.FALSE.equals(arg(p.args, 4))) {
                                hideDrawerHeader(p.thisObject, ctx.getResources().getDisplayMetrics().density);
                            }
                        }
                    })));
            hooks.add(XpHooks.hookMethod(FEATURE + ".menu_translate", binding.controllerTranslate(), p -> {
                p.setResult(null); runQuiet(() -> onNativeTranslate(arg(p.args, 0), arg(p.args, 1) instanceof String s ? s : null));
            }, null));
            hooks.add(XpHooks.hookMethod(FEATURE + ".menu_hide", binding.presenterHide(), p -> { p.setResult(null); runQuiet(() -> onNativeHide(arg(p.args, 0))); }, null));
            hooks.add(XpHooks.hookMethod(FEATURE + ".bubble_lang", binding.rowChangeLang(), p -> { p.setResult(null); runQuiet(() -> openBubbleLanguagePicker(arg(p.args, 0))); }, null));
            hooks.add(XpHooks.hookMethod(FEATURE + ".input", View.class.getDeclaredMethod("onAttachedToWindow"), null, p -> {
                if (!p.hasThrowable() && binding.chatInputBar().isInstance(p.thisObject)) {
                    View bar = (View) p.thisObject;
                    bar.post(() -> Optional.ofNullable(findChatFrameAncestor(bar)).ifPresent(f -> TranslationComposeStrip.attach(f, this, binding.chatInputBar())));
                }
            }));
            hooks.add(XpHooks.hookMethod(FEATURE + ".resume", Activity.class.getDeclaredMethod("onResume"), null, p -> {
                long prev = lastRefreshMs.get(), now = SystemClock.elapsedRealtime();
                if (now - prev >= 500L && lastRefreshMs.compareAndSet(prev, now)) refreshPolicyAsync();
            }));
            refreshPolicyAsync();
            SelfCheckRegistry.markInstalled(FEATURE, "ChatRow#setMessage + " + binding.slot().getName() + " + ChatRowHasCaption#" + binding.captionPrepare().getName(), hooks.size());
        } catch (Throwable error) {
            hooks.forEach(XpHooks.Handle::unhook); SelfCheckRegistry.markFailed(FEATURE, "native translation slot", error);
        }
    }

    @Override public int outgoingMode() { return policyRef.get().outgoingMode(); }

    public void refreshPolicyAsync() {
        policyIo.execute(() -> runQuiet(() -> {
            HookConfig.refreshTranslationLiveSnapshot();
            TranslationPolicy prev = policyRef.get(), next = TranslationPolicy.loadLive();
            if (prev != null && !Objects.equals(prev.readLangsCsv(), next.readLangsCsv())) cache.clearExcludedLanguages();
            policyRef.set(next);
            if (prev != null && !prev.equals(next)) {
                boolean invalidate = prev.engineMode() != next.engineMode() || prev.targetLangChoice() != next.targetLangChoice() || !prev.apiConfig().equals(next.apiConfig());
                mainHandler.post(() -> new ArrayList<>(threadFrames.keySet()).forEach(tid -> { if (invalidate) clearThreadSlots(tid); updateBarAndRefreshThread(tid); }));
            }
        }));
    }

    private void onBeforeSetMessage(Object rowObj, Object message) throws Exception {
        if (!(rowObj instanceof View row) || message == null || !binding.chatRowText().isInstance(rowObj)) return;
        MessageMeta meta = metaOf(message);
        if (meta == null) return;
        rowThreads.put(row, meta.threadId);
        ViewGroup chatFrame = resolveChatFrame(row, meta.threadId);
        Optional.ofNullable(chatFrame).ifPresent(f -> registerChatFrame(f, meta.threadId));

        String text = (String) binding.modelText().get(message), sourceFp = TranslationChatState.sourceFingerprint(text);
        String prevFp = lastSeenSource.put(message, sourceFp);
        if (prevFp != null && !prevFp.equals(sourceFp)) {
            if (slotOwners.remove(message) != null) binding.modelSlot().set(message, null);
            if (chatState.bubbleOverride(meta.threadId, meta.key, text).isEmpty()) chatState.clearBubbleOverride(meta.threadId, meta.key);
        }
        String selfUid = readSelfUid();
        boolean isSelf = !selfUid.isEmpty() && selfUid.equals(meta.senderId);
        TranslationLanguageDetector.Verdict verdict = chatState.observeMessage(meta.threadId, meta.key, meta.senderId, selfUid, text);
        if (verdict.isNoProse()) { setInjectedVisibility(message, false); return; }
        chatState.recordContext(meta.threadId, meta.key, text);

        boolean manual = manualMessages.contains(meta.key);
        if (hiddenMessages.contains(meta.key)) { setInjectedVisibility(message, false); return; }
        if (isSelf && !manual) return;

        TranslationPolicy policy = policyRef.get();
        String targetLang = nonEmpty(chatState.bubbleOverride(meta.threadId, meta.key, text), resolveTargetLang(meta.threadId));
        Set<String> readLangs = cache.effectiveReadLanguages(policy.readLangs());
        if (!manual && verdict.isKnown() && TranslationModes.isReadableLanguage(verdict.code(), targetLang, readLangs)) { setInjectedVisibility(message, false); return; }

        boolean longPressOnly = policy.triggerMode() == TranslationModes.TRIGGER_LONG_PRESS_ONLY;
        boolean translating = !longPressOnly && cache.isChatTranslating(meta.threadId, policy.triggerMode());
        List<String> ctx = contextFor(policy, meta.threadId, meta.key);
        TranslationCacheStore.Cached cached = peekMemoryFor(policy, targetLang, text, ctx);
        Optional.ofNullable(cached).map(c -> c.detectedLang).filter(s -> !s.isEmpty()).ifPresent(d -> chatState.refineWithProvider(meta.threadId, meta.key, d));

        TranslationChatState.ChatVerdict cv = chatState.evaluate(meta.threadId, targetLang, policy.readLangs());
        String barDet = nonEmpty(cv.foreignCode(), cv.offerCode());
        if (!barDet.isEmpty()) cache.setChatDetectedLang(meta.threadId, barDet);
        if (chatFrame != null) updateBarForThread(meta.threadId);
        else row.post(() -> Optional.ofNullable(resolveChatFrame(row, meta.threadId)).ifPresent(f -> { registerChatFrame(f, meta.threadId); updateBarForThread(meta.threadId); }));
        if (!translating && !manual) { setInjectedVisibility(message, false); return; }
        if (cached != null) {
            if (sameText(text, cached.translated) || (!manual && TranslationModes.isReadableLanguage(cached.detectedLang, targetLang, readLangs))) { setInjectedVisibility(message, false); return; }
            injectSlot(message, meta.key, sourceFp, cached.translated, cached.detectedLang, targetLang, TranslationEngine.Route.fromWire(cached.route), 0L, true);
            markActiveOnce(); return;
        }
        if (hasMatchingSlot(message, meta.key, sourceFp, targetLang)) { setInjectedVisibility(message, true); return; }
        enqueueIncoming(row, chatFrame, message, meta, text, sourceFp, targetLang, ctx, manual);
    }

    private void onNativeTranslate(Object message, String overrideLang) throws Exception {
        MessageMeta meta = metaOf(message);
        if (meta == null) return;
        String text = (String) binding.modelText().get(message);
        if (TranslationModes.shouldSkipText(text)) return;
        boolean explicit = overrideLang != null && !overrideLang.isEmpty();
        String target = nonEmpty(overrideLang, nonEmpty(chatState.bubbleOverride(meta.threadId, meta.key, text), resolveTargetLang(meta.threadId)));
        if (!explicit && TranslationModes.clearlyMatchesTarget(text, target)) { openBubbleLanguagePicker(message); return; }
        hiddenMessages.remove(meta.key); manualMessages.add(meta.key);
        TranslationPolicy policy = policyRef.get();
        requests.clearCooldowns(policy.configRevision()); lastStatus = null;
        String sourceFp = TranslationChatState.sourceFingerprint(text);
        List<String> ctx = contextFor(policy, meta.threadId, meta.key);
        TranslationCacheStore.Cached cached = peekMemoryFor(policy, target, text, ctx);
        if (cached != null && !sameText(text, cached.translated)) {
            injectSlot(message, meta.key, sourceFp, cached.translated, cached.detectedLang, target, TranslationEngine.Route.fromWire(cached.route), 0L, true);
            markActiveOnce(); refreshMessageRow(meta.threadId, message, null); return;
        }
        enqueueIncoming(null, resolveChatFrame(null, meta.threadId), message, meta, text, sourceFp, target, ctx, true);
    }

    public void onNativeHide(Object message) throws Exception {
        MessageMeta meta = metaOf(message);
        if (meta == null) return;
        manualMessages.remove(meta.key); hiddenMessages.add(meta.key); slotOwners.remove(message);
        Optional.ofNullable(binding.modelSlot().get(message)).ifPresent(s -> runQuiet(() -> binding.slotVisible().setBoolean(s, false)));
        refreshMessageRow(meta.threadId, message, null);
    }

    private void openBubbleLanguagePicker(Object message) throws Exception {
        MessageMeta meta = metaOf(message);
        Context ctx = Optional.ofNullable(meta).map(m -> resolveThreadContext(m.threadId)).orElse(null);
        if (ctx == null) return;
        String text = (String) binding.modelText().get(message);
        TranslationChatBar.showLanguagePickerDialog(ctx, nonEmpty(chatState.bubbleOverride(meta.threadId, meta.key, text), resolveTargetLang(meta.threadId)), newLang -> {
            chatState.setBubbleOverride(meta.threadId, meta.key, text, newLang);
            hiddenMessages.remove(meta.key);
            runQuiet(() -> onNativeTranslate(message, newLang));
        });
    }

    private void enqueueIncoming(View row, ViewGroup chatFrame, Object message, MessageMeta meta,
                                 String text, String sourceFp, String targetLang, List<String> ctx, boolean manual) {
        TranslationPolicy p = policyRef.get();
        long frameGen = frameGeneration(chatFrame);
        TranslationRequests.Request req = new TranslationRequests.Request(
                manual ? TranslationRequests.Priority.MANUAL : TranslationRequests.Priority.VISIBLE_AUTO,
                meta.threadId, meta.key, frameGen, p.engineMode(), p.apiConfig(), p.configRevision(), text, "auto", targetLang, ctx);
        WeakReference<View> rowRef = Optional.ofNullable(row).map(WeakReference::new).orElse(null);
        WeakReference<ViewGroup> frameRef = Optional.ofNullable(chatFrame).map(WeakReference::new).orElse(null);
        requests.submit(req, Objects.requireNonNullElse(row, message), new TranslationRequests.Subscriber() {
            @Override public boolean isAlive() {
                View r = deref(rowRef); ViewGroup f = deref(frameRef);
                return (rowRef == null || (r != null && r.isAttachedToWindow())) && (f == null || frameGeneration(f) == frameGen);
            }
            @Override public void onResult(TranslationRequests.Result res) {
                runQuiet(() -> handleIncomingResult(res, message, meta, text, sourceFp, targetLang, deref(rowRef), manual));
            }
        });
    }

    private void handleIncomingResult(TranslationRequests.Result res, Object message, MessageMeta meta,
                                      String text, String sourceFp, String targetLang, View hintRow, boolean forced) throws Exception {
        TranslationEngine.Outcome out = res.outcome();
        lastStatus = out.ok() && !out.degraded() ? null : out;
        if (!out.ok()) { updateBarForThread(meta.threadId); return; }
        if (!out.detectedSourceLang.isEmpty()) {
            chatState.refineWithProvider(meta.threadId, meta.key, out.detectedSourceLang);
            if (!TranslationModes.sameLanguage(out.detectedSourceLang, targetLang)) cache.setChatDetectedLang(meta.threadId, out.detectedSourceLang);
        }
        if (sameText(text, out.translatedText)) { if (forced) openBubbleLanguagePicker(message); return; }
        TranslationPolicy policy = policyRef.get();
        if (!forced && TranslationModes.isReadableLanguage(out.detectedSourceLang, targetLang, cache.effectiveReadLanguages(policy.readLangs()))) return;
        if (hiddenMessages.contains(meta.key) || (!forced && !cache.isChatTranslating(meta.threadId, policy.triggerMode()))) return;
        if (!sourceFp.equals(TranslationChatState.sourceFingerprint((String) binding.modelText().get(message)))) return;
        injectSlot(message, meta.key, sourceFp, out.translatedText, out.detectedSourceLang, targetLang, out.actualRoute, res.requestId(), true);
        markActiveOnce(); refreshMessageRow(meta.threadId, message, hintRow);
        updateBarForThread(meta.threadId);
    }

    private void onAfterCaptionPrepare(Object captionRow) throws Exception {
        Object msg = binding.captionHasTranslation().getBoolean(captionRow) ? binding.getMessage().invoke(captionRow) : null;
        SlotOwnership owner = Optional.ofNullable(msg).map(slotOwners::get).orElse(null);
        TranslationPolicy policy = policyRef.get();
        if (owner == null) { activeBranding.remove(); return; }
        activeBranding.set(TranslationModes.attributionLabel(owner.actualRoute.wire, policy.engineMode(), policy.apiConfig().model, Locale.getDefault()));
        int sep = owner.msgKey.indexOf('|'), ov = sep > 0 ? chatState.displayOverride(owner.msgKey.substring(0, sep)) : -1;
        int mode = ov >= 0 ? ov : policy.displayMode();
        if (mode == TranslationModes.DISPLAY_TRANSLATED_FIRST) return;
        String primary = (String) binding.captionPrimary().get(captionRow), drawer = (String) binding.captionDrawer().get(captionRow);
        if (primary == null) return;
        if (mode == TranslationModes.DISPLAY_BILINGUAL) { if (drawer == null) return; binding.captionPrimary().set(captionRow, drawer); binding.captionDrawer().set(captionRow, primary); }
        else if (mode == TranslationModes.DISPLAY_TRANSLATED_ONLY) binding.captionDrawer().set(captionRow, null);
        else return;
        binding.captionDrawerSpans().set(captionRow, null); binding.captionDrawerCacheA().set(captionRow, null); binding.captionDrawerCacheB().set(captionRow, null);
    }

    private final TranslationChatBar.Callbacks barCallbacks = new TranslationChatBar.Callbacks() {
        @Override public void onToggleTranslate(String tid, boolean enable) {
            if (enable) { requests.clearCooldowns(policyRef.get().configRevision()); lastStatus = null; hiddenMessages.removeIf(k -> k.startsWith(tid + "|")); }
            else manualMessages.removeIf(k -> k.startsWith(tid + "|"));
            cache.setChatTranslating(tid, policyRef.get().triggerMode(), enable); updateBarAndRefreshThread(tid);
        }
        @Override public void onChangeTargetLanguage(String tid, String newLangCode) {
            hiddenMessages.removeIf(k -> k.startsWith(tid + "|")); cache.setChatTargetOverride(tid, newLangCode);
            cache.setChatTranslating(tid, policyRef.get().triggerMode(), true); clearThreadSlots(tid); updateBarAndRefreshThread(tid);
        }
        @Override public void onExcludeLanguage(String tid, String code, boolean exclude) {
            cache.setLanguageExcluded(code, exclude); onToggleTranslate(tid, !exclude);
        }
        @Override public void onBilingual(String tid, boolean on) {
            boolean globalBilingual = policyRef.get().displayMode() == TranslationModes.DISPLAY_BILINGUAL;
            chatState.setDisplayOverride(tid, on ? TranslationModes.DISPLAY_BILINGUAL : globalBilingual ? TranslationModes.DISPLAY_TRANSLATED_FIRST : -1);
            updateBarAndRefreshThread(tid);
        }
        @Override public void onReadLanguages(Context themed) {
            String csv = String.join(",", cache.effectiveReadLanguages(policyRef.get().readLangs()));
            TranslationReadLangsDialog.show(themed, themed.getString(R.string.zp_translate_read_langs_title), csv, TranslationFeature.this::saveReadLanguages);
        }
        @Override public void onHide(String tid) { chatState.setBarHidden(tid, true); updateBarForThread(tid); }
        @Override public void refresh(String tid) { updateBarForThread(tid); }
    };

    /** Embedded mode writes the setting; companion mode keeps the picks as local exclusions. */
    private void saveReadLanguages(String csv) {
        Set<String> picked = TranslationModes.parseReadLangs(csv), configured = policyRef.get().readLangs();
        boolean saved = RuntimeMode.current().isHostOwned() && EmbeddedConfig.putString(HookConfig.resolveFallbackContextForHooks(), Tweaks.KEY_TRANSLATE_READ_LANGS, csv);
        cache.clearExcludedLanguages();
        picked.stream().filter(c -> !saved && !configured.contains(c)).forEach(c -> cache.setLanguageExcluded(c, true));
        refreshPolicyAsync();
        new ArrayList<>(threadFrames.keySet()).forEach(this::updateBarAndRefreshThread);
    }

    /** Returns the scheduler job id, or -1 when nothing was sent (no reply language picked, empty draft, queue full). */
    @Override public long requestOutgoingTranslation(ViewGroup chatFrame, String draft, boolean manual, Object anchor, TranslationRequests.Subscriber subscriber) {
        String tid = frameThread(chatFrame), target = resolveOutgoingTarget(chatFrame);
        if (Objects.requireNonNullElse(draft, "").trim().isEmpty() || target.isEmpty() || subscriber == null) return -1L;
        TranslationPolicy p = policyRef.get();
        return requests.submit(new TranslationRequests.Request(
                manual ? TranslationRequests.Priority.MANUAL : TranslationRequests.Priority.ACTIVE_DRAFT,
                tid, "", frameGeneration(chatFrame), p.engineMode(), p.apiConfig(), p.configRevision(), draft, "auto", target, contextFor(p, tid, "")), anchor, subscriber);
    }

    public String resolveTargetLang(String threadId) {
        return nonEmpty(cache.chatTargetOverride(threadId), TranslationModes.codeForChoice(policyRef.get().targetLangChoice(), Locale.getDefault()));
    }

    @Override public String resolveOutgoingTarget(ViewGroup chatFrame) {
        String tid = frameThread(chatFrame);
        TranslationPolicy p = policyRef.get();
        TranslationChatState.ChatVerdict v = chatState.evaluate(tid, resolveTargetLang(tid), cache.effectiveReadLanguages(p.readLangs()));
        return TranslationChatState.resolveOutgoingCode(outgoingChoice(chatFrame), p.outgoingLangChoice(), v.kind(), v.foreignCode());
    }

    @Override public String incomingTarget(ViewGroup f) { return resolveTargetLang(frameThread(f)); }
    @Override public TranslationChatState.Kind chatKind(ViewGroup f) {
        String tid = frameThread(f);
        return chatState.evaluate(tid, resolveTargetLang(tid), cache.effectiveReadLanguages(policyRef.get().readLangs())).kind();
    }
    /** Per-chat reply pick; a chat without bound messages yet keeps it on the frame until its thread id is known. */
    @Override public String outgoingChoice(ViewGroup f) { String tid = frameThread(f); return tid.isEmpty() ? frameOutgoing.getOrDefault(f, "") : chatState.outgoingChoice(tid); }
    @Override public void setOutgoingChoice(ViewGroup f, String choice) {
        String tid = frameThread(f);
        if (tid.isEmpty()) frameOutgoing.put(f, choice); else chatState.setOutgoingChoice(tid, choice);
    }
    @Override public long frameGeneration(ViewGroup f) { return Optional.ofNullable(f).map(frameGenerations::get).orElse(0L); }
    private String frameThread(ViewGroup f) { return Optional.ofNullable(f).map(frameThreads::get).orElse(""); }

    private void registerChatFrame(ViewGroup chatFrame, String threadId) {
        String prevThread = frameThreads.put(chatFrame, threadId);
        Optional.ofNullable(prevThread).filter(p -> !p.equals(threadId)).ifPresent(p -> {
            WeakReference<ViewGroup> prevRef = threadFrames.get(p);
            if (deref(prevRef) == chatFrame) threadFrames.remove(p, prevRef);
        });
        threadFrames.put(threadId, new WeakReference<>(chatFrame));
        if (!Objects.equals(prevThread, threadId)) {
            frameGenerations.merge(chatFrame, 1L, Long::sum); lastStatus = null;
            Optional.ofNullable(frameOutgoing.remove(chatFrame)).filter(c -> prevThread == null).ifPresent(c -> chatState.setOutgoingChoice(threadId, c));
            Optional.ofNullable(TranslationChatBar.attachOrGet(chatFrame, barCallbacks)).ifPresent(b -> b.reset(threadId));
            TranslationComposeStrip.attach(chatFrame, this, binding.chatInputBar()); TranslationComposeStrip.reset(chatFrame); refreshPolicyAsync();
        }
    }

    private void updateBarForThread(String tid) {
        Optional.ofNullable(deref(threadFrames.get(tid))).ifPresent(frame -> {
            TranslationPolicy p = policyRef.get();
            boolean translating = cache.isChatTranslating(tid, p.triggerMode());
            String target = resolveTargetLang(tid);
            TranslationChatState.ChatVerdict v = chatState.evaluate(tid, target, cache.effectiveReadLanguages(p.readLangs())), raw = chatState.evaluate(tid, target, p.readLangs());
            String src = nonEmpty(nonEmpty(raw.foreignCode(), raw.offerCode()), cache.chatDetectedLang(tid));
            boolean skipping = !translating && !src.isEmpty() && cache.isLanguageExcluded(src);
            boolean visible = p.triggerMode() != TranslationModes.TRIGGER_LONG_PRESS_ONLY && !chatState.isBarHidden(tid) && (translating || v.canOfferIncoming() || skipping);
            int display = Optional.of(chatState.displayOverride(tid)).filter(d -> d >= 0).orElse(p.displayMode());
            Optional.ofNullable(TranslationChatBar.attachOrGet(frame, barCallbacks)).ifPresent(b -> b.update(new TranslationChatBar.Model(
                    tid, src, target, translating, requests.hasPending(tid), visible, skipping, display == TranslationModes.DISPLAY_BILINGUAL, lastStatus)));
            TranslationComposeStrip.refresh(frame);
        });
    }

    private void updateBarAndRefreshThread(String tid) {
        updateBarForThread(tid);
        boolean translating = cache.isChatTranslating(tid, policyRef.get().triggerMode());
        Set<Object> notified = Collections.newSetFromMap(new IdentityHashMap<>());
        snapshotRows(tid).stream().filter(View::isAttachedToWindow).forEach(row -> runQuiet(() -> {
            Object msg = binding.getMessage().invoke(row);
            if (msg != null) { if (!translating) setInjectedVisibility(msg, false); binding.setMessage().invoke(row, msg); }
            notifyRowAdapter(row, notified);
        }));
    }

    private void clearThreadSlots(String tid) {
        snapshotRows(tid).forEach(row -> runQuiet(() -> {
            Object msg = binding.getMessage().invoke(row);
            if (msg != null && slotOwners.remove(msg) != null) binding.modelSlot().set(msg, null);
        }));
    }

    private void refreshMessageRow(String tid, Object message, View hint) throws Exception {
        View target = (hint != null && hint.isAttachedToWindow() && sameMessage(hint, message))
                ? hint : snapshotRows(tid).stream().filter(r -> r.isAttachedToWindow() && sameMessage(r, message)).findFirst().orElse(null);
        if (target == null) return;
        binding.setMessage().invoke(target, message); target.requestLayout(); target.invalidate();
        requests.scheduleCoalescedRefresh(tid, () -> runQuiet(() -> notifyRowAdapter(target, Collections.newSetFromMap(new IdentityHashMap<>()))));
    }

    private List<View> snapshotRows(String tid) {
        synchronized (rowThreads) { return rowThreads.entrySet().stream().filter(e -> e.getKey() != null && tid.equals(e.getValue())).map(Map.Entry::getKey).collect(java.util.stream.Collectors.toList()); }
    }

    private boolean sameMessage(View row, Object message) { try { return binding.getMessage().invoke(row) == message; } catch (Throwable ignored) { return false; } }
    private Context resolveThreadContext(String tid) {
        return Optional.ofNullable(deref(threadFrames.get(tid))).map(View::getContext)
                .orElseGet(() -> snapshotRows(tid).stream().map(View::getContext).findFirst().orElse(null));
    }

    private void notifyRowAdapter(View row, Set<Object> notified) throws Exception {
        for (ViewParent parent = row.getParent(); parent != null; parent = parent.getParent()) {
            Object adapter = null;
            if (parent instanceof AdapterView<?> av) {
                adapter = av.getAdapter();
                for (int d = 0; d < 4 && adapter instanceof WrapperListAdapter wla; d++) adapter = wla.getWrappedAdapter();
            } else if (binding.recycler().isInstance(parent)) adapter = binding.getAdapter().invoke(parent);
            if (adapter != null && notified.add(adapter)) {
                if (adapter instanceof BaseAdapter ba) ba.notifyDataSetChanged();
                else if (binding.adapterNotify() != null) binding.adapterNotify().invoke(adapter);
                return;
            }
        }
    }

    private void injectSlot(Object message, String msgKey, String sourceFp, String translated, String detected,
                            String targetLang, TranslationEngine.Route actualRoute, long reqId, boolean visible) throws Exception {
        HashMap<String, Object> entries = new HashMap<>(Map.of(targetLang, binding.entryCtor().newInstance(translated, null)));
        Object slot = binding.slotCtor().newInstance(nonEmpty(detected, "auto"), targetLang, visible, entries);
        binding.modelSlot().set(message, slot);
        slotOwners.put(message, new SlotOwnership(new WeakReference<>(slot), msgKey, sourceFp, targetLang, actualRoute, reqId));
    }

    private void setInjectedVisibility(Object message, boolean visible) {
        if (slotOwners.containsKey(message)) runQuiet(() -> { Object s = binding.modelSlot().get(message); if (s != null) binding.slotVisible().setBoolean(s, visible); });
    }

    private boolean hasMatchingSlot(Object message, String msgKey, String sourceFp, String targetLang) {
        SlotOwnership o = slotOwners.get(message);
        if (o == null || !o.msgKey.equals(msgKey) || !o.sourceFp.equals(sourceFp) || !TranslationModes.sameLanguage(o.targetLang, targetLang)) return false;
        try { Object s = binding.modelSlot().get(message); return s != null && deref(o.slotRef) == s && binding.slotMap().get(s) instanceof Map<?, ?> m && !m.isEmpty(); }
        catch (Throwable ignored) { return false; }
    }

    private List<String> contextFor(TranslationPolicy p, String tid, String excludeKey) {
        return p.engineMode() == TranslationModes.ENGINE_GOOGLE_FREE ? Collections.emptyList() : chatState.recentContext(tid, excludeKey);
    }

    private TranslationCacheStore.Cached peekMemoryFor(TranslationPolicy p, String target, String text, List<String> ctx) {
        String route = p.engineMode() == TranslationModes.ENGINE_GOOGLE_FREE ? "google" : "ai";
        return cache.peekMemory(TranslationCacheStore.cacheKey(route, p.apiConfig().cacheFingerprint(), "auto", target, text, TranslationCacheStore.contextDigest(ctx)));
    }

    private String readSelfUid() { try { return binding.selfUid().get(null) instanceof String s ? s : ""; } catch (Throwable ignored) { return ""; } }

    private MessageMeta metaOf(Object message) throws Exception {
        Object msgId = Optional.ofNullable(message).map(m -> { try { return binding.modelIdentity().get(m); } catch (Throwable e) { return null; } }).orElse(null);
        if (msgId == null) return null;
        try {
            if (!(binding.identityJson().invoke(msgId) instanceof String s) || s.isEmpty()) return null;
            JSONObject json = new JSONObject(s);
            String owner = json.optString("ownerId", ""), id = nonEmpty(json.optString("globalMsgId", ""), json.optString("clientMsgId", ""));
            return owner.isEmpty() || id.isEmpty() ? null : new MessageMeta(owner, json.optString("senderId", ""), owner + "|" + id);
        } catch (Throwable ignored) { return null; }
    }

    private ViewGroup resolveChatFrame(View row, String tid) {
        return Optional.ofNullable(row).map(this::findChatFrameAncestor).orElseGet(() -> deref(threadFrames.get(tid)));
    }

    private ViewGroup findChatFrameAncestor(View view) {
        for (ViewParent p = view.getParent(); p != null; p = p.getParent()) if (binding.chatFrameLayout().isInstance(p) && p instanceof ViewGroup vg) return vg;
        return null;
    }

    private void markActiveOnce() {
        if (activeReported.compareAndSet(false, true)) SelfCheckRegistry.markSuppressed(FEATURE, "native translation slot", "translated message rendered through native slot");
    }

    private static boolean sameText(String a, String b) { return a != null && b != null && a.trim().equalsIgnoreCase(b.trim()); }
    private static String nonEmpty(String s, String fb) { return Optional.ofNullable(s).filter(v -> !v.isEmpty()).orElse(fb); }
    private static <T> T deref(WeakReference<T> ref) { return Optional.ofNullable(ref).map(WeakReference::get).orElse(null); }

    private static Method findDrawerBindMethod(Class<?> chatRowCaption) {
        Class<?>[] sig = {CharSequence.class, Boolean.TYPE, Boolean.TYPE, Boolean.TYPE, Boolean.TYPE, Integer.TYPE, Integer.TYPE};
        return Arrays.stream(chatRowCaption.getDeclaredFields()).map(Field::getType)
                .filter(t -> !t.isPrimitive() && !t.getName().startsWith("java.") && !t.getName().startsWith("android."))
                .flatMap(t -> Arrays.stream(t.getDeclaredMethods()))
                .filter(m -> m.getReturnType() == Void.TYPE && Arrays.equals(m.getParameterTypes(), sig))
                .peek(m -> m.setAccessible(true)).findFirst().orElse(null);
    }

    static boolean hideDrawerHeader(Object drawer, float density) {
        try {
            Field[] fields = drawer.getClass().getDeclaredFields();
            Arrays.stream(fields).forEach(f -> f.setAccessible(true));
            Field pField = Arrays.stream(fields).filter(f -> f.getType() == SpannableStringBuilder.class).findFirst().orElseThrow();
            String headerText = pField.get(drawer).toString();
            Field headerField = null; int headerH = 0, origH = 0;
            for (Field f : fields) {
                Object val = f.get(drawer);
                if (val instanceof Rect r) { r.setEmpty(); continue; }
                Layout layout = extractLayout(val);
                if (layout == null) continue;
                if (headerText.equals(String.valueOf(layout.getText()))) { headerField = f; headerH = layout.getHeight(); } else origH = layout.getHeight();
            }
            headerField.set(drawer, null); pField.set(drawer, null);
            int minPad = Math.round(6f * density), maxPad = Math.round(10f * density), hh = headerH, oh = origH;
            Field kField = Arrays.stream(fields).filter(f -> f.getType() == Float.TYPE && readFloat(f, drawer) > hh + 2 * minPad).findFirst().orElseThrow();
            float kVal = kField.getFloat(drawer);
            Field iField = Arrays.stream(fields).filter(f -> {
                int v = f.getType() == Integer.TYPE ? readInt(f, drawer) : -1, pad = (int) kVal - v;
                return oh > 0 && v > hh && pad >= minPad && pad <= maxPad && Math.abs((v - hh) - 2 * pad) <= 2;
            }).findFirst().orElseThrow();
            int iVal = iField.getInt(drawer), expectedD = oh + (int) kVal + ((int) kVal - iVal);
            Field dField = Arrays.stream(fields).filter(f -> f.getType() == Integer.TYPE && Math.abs(readInt(f, drawer) - expectedD) <= 2).findFirst().orElseThrow();
            iField.setInt(drawer, 0); kField.setFloat(drawer, kVal - iVal); dField.setInt(drawer, dField.getInt(drawer) - iVal);
            return true;
        } catch (Throwable ignored) { return false; }
    }

    private static float readFloat(Field f, Object o) { try { return f.getFloat(o); } catch (Throwable e) { return -1f; } }
    private static int readInt(Field f, Object o) { try { return f.getInt(o); } catch (Throwable e) { return -1; } }

    static Layout extractLayout(Object wrapper) {
        if (wrapper == null || wrapper.getClass().getName().startsWith("java.") || wrapper.getClass().getName().startsWith("android.")) return null;
        return Arrays.stream(wrapper.getClass().getDeclaredFields()).filter(f -> !f.getType().isPrimitive()).peek(f -> f.setAccessible(true))
                .map(f -> { try { return f.get(wrapper) instanceof Layout l ? l : null; } catch (Throwable e) { return null; } })
                .filter(Objects::nonNull).findFirst().orElse(null);
    }

    private interface ThrowingTask { void run() throws Throwable; }
    private static void runQuiet(ThrowingTask task) { try { task.run(); } catch (Throwable ignored) {} }
    private static Object arg(Object[] args, int index) { return (args != null && index < args.length) ? args[index] : null; }
}
