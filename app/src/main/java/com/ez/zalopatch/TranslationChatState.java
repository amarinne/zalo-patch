package com.ez.zalopatch;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Pure, JVM-testable per-chat language verdict window, single-bubble overrides, and chat prefs. */
public final class TranslationChatState {
    public static final int MAX_PARTNER_WINDOW = 8, MAX_CONTEXT_MESSAGES = 5;
    public enum Kind { UNKNOWN, READABLE, FOREIGN, MIXED }

    public static final class ChatVerdict {
        public static final ChatVerdict EMPTY = new ChatVerdict(Kind.UNKNOWN, "", "", false);
        public final Kind kind;
        public final String foreignCode, offerCode;
        public final boolean canOfferIncoming;
        public ChatVerdict(Kind kind, String foreignCode, String offerCode, boolean canOfferIncoming) {
            this.kind = kind; this.foreignCode = Objects.requireNonNullElse(foreignCode, "");
            this.offerCode = Objects.requireNonNullElse(offerCode, ""); this.canOfferIncoming = canOfferIncoming;
        }
    }

    public record BubbleOverride(String threadId, String msgKey, String sourceFingerprint, String targetLang) {}
    private record Vote(TranslationLanguageDetector.Verdict verdict, String sourceFingerprint) {}

    private final Optional<TranslationCacheStore> store;
    private final Map<String, LinkedHashMap<String, Vote>> windows = new ConcurrentHashMap<>();
    private final Map<String, LinkedHashMap<String, String>> contexts = new ConcurrentHashMap<>();
    private final Map<String, BubbleOverride> bubbleOverrides = new ConcurrentHashMap<>();
    private final Map<String, String> memOutgoing = new ConcurrentHashMap<>();
    private final Map<String, Integer> memDisplay = new ConcurrentHashMap<>();
    private final Map<String, Boolean> memHidden = new ConcurrentHashMap<>();

    public TranslationChatState() { this(null); }
    public TranslationChatState(TranslationCacheStore store) { this.store = Optional.ofNullable(store); }
    public static String sourceFingerprint(String text) { return HashUtils.sha256(Objects.requireNonNullElse(text, "")); }

    public static String resolveOutgoingCode(String perChatChoice, int globalChoice, Kind chatState, String foreignCode) {
        String perChat = s(perChatChoice).trim();
        if ("off".equalsIgnoreCase(perChat)) return "";
        if (!perChat.isEmpty()) return TranslationModes.canonicalCode(perChat);
        if (globalChoice != TranslationModes.LANG_AUTO && chatState != Kind.READABLE) return TranslationModes.explicitCodeForChoice(globalChoice);
        String fc = s(foreignCode);
        return chatState == Kind.FOREIGN && !fc.isEmpty() ? TranslationModes.canonicalCode(fc) : "";
    }

    public TranslationLanguageDetector.Verdict observeMessage(String tid, String key, String senderId, String selfUid, String text) {
        TranslationLanguageDetector.Verdict v = TranslationLanguageDetector.detect(text);
        observeVerdict(tid, key, senderId, selfUid, sourceFingerprint(text), v);
        return v;
    }

    public void observeVerdict(String threadId, String msgKey, String senderId, String selfUid, String sourceFp, TranslationLanguageDetector.Verdict verdict) {
        String tid = s(threadId), key = s(msgKey), sid = s(senderId), self = s(selfUid);
        if (tid.isEmpty() || key.isEmpty() || sid.isEmpty() || (!self.isEmpty() && self.equals(sid))) return;
        LinkedHashMap<String, Vote> win = windows.computeIfAbsent(tid, k -> boundedMap(MAX_PARTNER_WINDOW));
        synchronized (win) { win.put(key, new Vote(Objects.requireNonNullElse(verdict, TranslationLanguageDetector.Verdict.NO_PROSE), s(sourceFp))); }
    }

    public void refineWithProvider(String threadId, String msgKey, String providerRawCode) {
        Optional.ofNullable(windows.get(s(threadId))).ifPresent(win -> {
            synchronized (win) { win.computeIfPresent(s(msgKey), (k, p) -> new Vote(TranslationLanguageDetector.resolveProviderEvidence(p.verdict, providerRawCode), p.sourceFingerprint)); }
        });
    }

    public ChatVerdict evaluate(String threadId, String incomingTarget, Set<String> readLangs) {
        LinkedHashMap<String, Vote> win = windows.get(s(threadId));
        if (win == null) return ChatVerdict.EMPTY;
        LinkedHashMap<String, Integer> counts = new LinkedHashMap<>();
        boolean hasAscii3 = false;
        synchronized (win) {
            for (Vote v : win.values()) {
                hasAscii3 |= v.verdict.isUnknown() && v.verdict.asciiWordCount >= 3;
                for (String code : v.verdict.codes) {
                    counts.merge(counts.keySet().stream().filter(k -> TranslationModes.sameLanguage(k, code)).findFirst().orElse(code), 1, Integer::sum);
                }
            }
        }
        if (counts.size() >= 2) {
            String unread = counts.keySet().stream().filter(c -> !TranslationModes.isReadableLanguage(c, incomingTarget, readLangs)).findFirst().orElse("");
            return new ChatVerdict(Kind.MIXED, "", unread, !unread.isEmpty());
        }
        if (counts.size() == 1) {
            Map.Entry<String, Integer> only = counts.entrySet().iterator().next();
            if (TranslationModes.isReadableLanguage(only.getKey(), incomingTarget, readLangs)) return new ChatVerdict(Kind.READABLE, "", "", false);
            boolean est = only.getValue() >= 2;
            return new ChatVerdict(est ? Kind.FOREIGN : Kind.UNKNOWN, est ? only.getKey() : "", only.getKey(), true);
        }
        return new ChatVerdict(Kind.UNKNOWN, "", "", hasAscii3 && TranslationModes.isNonLatinTarget(incomingTarget));
    }

    public void recordContext(String threadId, String msgKey, String text) {
        String tid = s(threadId), key = s(msgKey), t = s(text);
        if (tid.isEmpty() || key.isEmpty() || t.isEmpty()) return;
        LinkedHashMap<String, String> ring = contexts.computeIfAbsent(tid, k -> boundedMap(MAX_CONTEXT_MESSAGES + 1));
        synchronized (ring) { ring.put(key, t); }
    }

    public List<String> recentContext(String threadId, String excludeMsgKey) {
        return Optional.ofNullable(contexts.get(s(threadId))).map(ring -> {
            List<String> out;
            synchronized (ring) { out = ring.entrySet().stream().filter(e -> !e.getKey().equals(excludeMsgKey)).map(Map.Entry::getValue).collect(java.util.stream.Collectors.toList()); }
            return out.subList(Math.max(0, out.size() - MAX_CONTEXT_MESSAGES), out.size());
        }).orElse(Collections.emptyList());
    }

    public void setBubbleOverride(String threadId, String msgKey, String sourceText, String targetLang) {
        String tid = s(threadId), key = s(msgKey), tgt = s(targetLang);
        if (!tid.isEmpty() && !key.isEmpty() && !tgt.isEmpty()) {
            bubbleOverrides.put(tid + "\0" + key, new BubbleOverride(tid, key, sourceFingerprint(sourceText), TranslationModes.canonicalCode(tgt)));
        }
    }

    public String bubbleOverride(String threadId, String msgKey, String sourceText) {
        return Optional.ofNullable(bubbleOverrides.get(s(threadId) + "\0" + s(msgKey)))
                .filter(o -> o.sourceFingerprint.equals(sourceFingerprint(sourceText))).map(BubbleOverride::targetLang).orElse("");
    }

    public void clearBubbleOverride(String tid, String key) { bubbleOverrides.remove(s(tid) + "\0" + s(key)); }
    public String outgoingChoice(String tid) { return store.map(st -> st.chatOutgoingOverride(tid)).orElseGet(() -> memOutgoing.getOrDefault(s(tid), "")); }
    public void setOutgoingChoice(String tid, String choice) {
        Optional.of(s(tid)).filter(t -> !t.isEmpty()).ifPresent(t -> {
            String raw = s(choice).trim();
            String clean = "off".equalsIgnoreCase(raw) ? "off" : Optional.of(raw).filter(v -> !v.isEmpty()).map(TranslationModes::canonicalCode).orElse("");
            store.ifPresentOrElse(st -> st.setChatOutgoingOverride(t, clean), () -> { if (clean.isEmpty()) memOutgoing.remove(t); else memOutgoing.put(t, clean); });
        });
    }
    public int displayOverride(String tid) { return store.map(st -> st.chatDisplayOverride(tid)).orElseGet(() -> memDisplay.getOrDefault(s(tid), -1)); }
    public void setDisplayOverride(String tid, int mode) {
        Optional.of(s(tid)).filter(t -> !t.isEmpty()).ifPresent(t ->
                store.ifPresentOrElse(st -> st.setChatDisplayOverride(t, mode), () -> { if (mode < 0) memDisplay.remove(t); else memDisplay.put(t, mode); }));
    }
    public boolean isBarHidden(String tid) { return store.map(st -> st.isBarHidden(tid)).orElseGet(() -> Boolean.TRUE.equals(memHidden.get(s(tid)))); }
    public void setBarHidden(String tid, boolean hidden) {
        Optional.of(s(tid)).filter(t -> !t.isEmpty()).ifPresent(t -> store.ifPresentOrElse(st -> st.setBarHidden(t, hidden), () -> memHidden.put(t, hidden)));
    }

    private static String s(String v) { return Objects.requireNonNullElse(v, ""); }
    private static <V> LinkedHashMap<String, V> boundedMap(int max) {
        return new LinkedHashMap<>(16, 0.75f, false) { @Override protected boolean removeEldestEntry(Map.Entry<String, V> e) { return size() > max; } };
    }
}
