package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexMethod;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitChatFingerprint;
import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.DexKitZinstantFingerprint;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** JVM tests for decoupled chat seen/typing discovery and split-owner preflight. */
public final class StatusPrivacyPreflightTest {
    @SuppressWarnings("unused")
    static final class FakeRepository {
        void E(List<?> messages, boolean seen, boolean b, boolean c) { }
    }

    @SuppressWarnings("unused")
    static final class FakeTypingParams {
        FakeTypingParams(String uid, int type, boolean e2ee, boolean vip) { }
    }

    @SuppressWarnings("unused")
    static final class FakeSplitTyping {
        FakeRepository repo;
        void a(FakeTypingParams params, boolean stop) { }
    }

    @SuppressWarnings("unused")
    static final class FakeWrongSeparateTyping {
        FakeRepository repo;
        void a(String uid, int type, boolean e2ee, boolean vip) { }
    }

    private static SymbolProfile profileForChat(JSONObject chat) throws Exception {
        JSONObject symbols = new JSONObject().put("chat", chat);
        return SymbolSchema.dexkitOverlayForHooks(DexKitOverlay.buildProfile(99,
                "a".repeat(64), "b".repeat(64), symbols, "static-verified"), 99);
    }

    @Test
    public void seenRouteResolvesAndPreflightsWhenTypingIsMissingOrInvalid() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        JSONObject seenOnly = new JSONObject()
                .put("message_repository_class", FakeRepository.class.getName())
                .put("send_ack_method", "E");
        SymbolPreflight.Result checked = SymbolPreflight.inspect(profileForChat(seenOnly), loader);
        assertTrue(checked.errors(PreflightFamily.STATUS_PRIVACY_SEEN).toString(), checked.ok(PreflightFamily.STATUS_PRIVACY_SEEN));
        assertFalse(checked.ok(PreflightFamily.STATUS_PRIVACY_TYPING));

        JSONObject wrongSeparateTyping = new JSONObject(seenOnly.toString())
                .put("send_typing_class", FakeWrongSeparateTyping.class.getName())
                .put("send_typing_method", "a");
        SymbolPreflight.Result rejectedTyping =
                SymbolPreflight.inspect(profileForChat(wrongSeparateTyping), loader);
        assertTrue(rejectedTyping.errors(PreflightFamily.STATUS_PRIVACY_SEEN).toString(), rejectedTyping.ok(PreflightFamily.STATUS_PRIVACY_SEEN));
        assertFalse(rejectedTyping.ok(PreflightFamily.STATUS_PRIVACY_TYPING));

        JSONObject validSplit = new JSONObject(seenOnly.toString())
                .put("send_typing_class", FakeSplitTyping.class.getName())
                .put("send_typing_method", "a");
        SymbolPreflight.Result both = SymbolPreflight.inspect(profileForChat(validSplit), loader);
        assertTrue(both.errors(PreflightFamily.STATUS_PRIVACY_SEEN).toString(), both.ok(PreflightFamily.STATUS_PRIVACY_SEEN));
        assertTrue(both.errors(PreflightFamily.STATUS_PRIVACY_TYPING).toString(), both.ok(PreflightFamily.STATUS_PRIVACY_TYPING));
    }

    @Test
    public void splitAckPublishesSeenAnchorsEvenWhenLegacyErrorsAndTypingFails() {
        ClassLoader loader = getClass().getClassLoader();
        Map<String, DexKitBridgeRunner.QueryResult> methods = new LinkedHashMap<>();
        methods.put(DexKitChatFingerprint.QUERY_SEND_SHAPES,
                new DexKitBridgeRunner.QueryResult(0, "legacy query failed"));
        DexKitBridgeRunner.QueryResult ackQuery = new DexKitBridgeRunner.QueryResult(1, "");
        ackQuery.hits.add(new DexMethod(FakeRepository.class.getName(), "E", "void", Arrays.asList("java.util.List", "boolean", "boolean", "boolean"), false));
        methods.put(DexKitChatFingerprint.QUERY_ACK_METHODS, ackQuery);
        methods.put(DexKitChatFingerprint.QUERY_TYPING_USE_CASE,
                new DexKitBridgeRunner.QueryResult(0, "typing query failed"));

        Map<String, String> diagnostics = new LinkedHashMap<>();
        DexKitScanTransport.HostIdentity host =
                new DexKitScanTransport.HostIdentity(99L, 1L, "", 0L, "b".repeat(64), loader);
        Map<String, String> found = DexKitMessagingResolvers.resolveChat(
                host, methods, diagnostics);
        assertEquals(FakeRepository.class.getName(),
                found.get(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS));
        assertEquals("E", found.get(DexKitChatFingerprint.ANCHOR_ACK_METHOD));
        assertFalse(found.containsKey(DexKitChatFingerprint.ANCHOR_TYPING_CLASS));
        assertFalse(found.containsKey(DexKitChatFingerprint.ANCHOR_TYPING_METHOD));
        assertEquals("typing query failed", diagnostics.get("symbols.chat.typing"));
        assertEquals("query_error",
                com.ez.zalopatch.DexKitFamilyRetry.status("chat", found, diagnostics));
    }

    @Test
    public void overlayPreflightDropsInvalidTypingWithoutDroppingHealthySeenRoute() {
        ClassLoader loader = getClass().getClassLoader();
        Map<String, String> discovered = new LinkedHashMap<>();
        discovered.put(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS, FakeRepository.class.getName());
        discovered.put(DexKitChatFingerprint.ANCHOR_ACK_METHOD, "E");
        discovered.put(DexKitChatFingerprint.ANCHOR_TYPING_CLASS, FakeWrongSeparateTyping.class.getName());
        discovered.put(DexKitChatFingerprint.ANCHOR_TYPING_METHOD, "a");

        DexKitScanTransport.HostIdentity host =
                new DexKitScanTransport.HostIdentity(99L, 1L, "", 0L, "b".repeat(64), loader);
        DexKitCache.Entry entry = new DexKitCache.Entry(99L, "a".repeat(64), "b".repeat(64), 1L, 1,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, 1,
                "", "", false, "no_match", 0, 0, 0, 1, 0, discovered, Collections.emptyMap());
        Map<String, String> kept = DexKitOverlayPreflight.preflightFilter(
                null, host, loader, entry, null, null);
        assertEquals(FakeRepository.class.getName(),
                kept.get(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS));
        assertEquals("E", kept.get(DexKitChatFingerprint.ANCHOR_ACK_METHOD));
        assertFalse(kept.containsKey(DexKitChatFingerprint.ANCHOR_TYPING_CLASS));
        assertFalse(kept.containsKey(DexKitChatFingerprint.ANCHOR_TYPING_METHOD));
    }

    @SuppressWarnings("unused")
    static final class FakeOnlinePref {
        static boolean showOnline() { return true; }
        boolean nonStatic() { return true; }
    }

    @SuppressWarnings("unused")
    static final class FakeOnlineFriendManager {
        long lastActive(String uid) { return 0L; }
        int onlineFriends(java.util.ArrayList<?> list, boolean flag, java.util.HashSet<?> set) { return 0; }
    }

    @Test
    public void onlineRoutePreflightsIndependentlyAndOverlayDropsInvalidOnline() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        JSONObject validOnline = new JSONObject()
                .put("message_repository_class", FakeRepository.class.getName())
                .put("send_ack_method", "E")
                .put("online_pref_class", FakeOnlinePref.class.getName())
                .put("online_pref_method", "showOnline")
                .put("online_friend_manager_class", FakeOnlineFriendManager.class.getName())
                .put("online_last_active_method", "lastActive")
                .put("online_friends_method", "onlineFriends");
        SymbolPreflight.Result ok = SymbolPreflight.inspect(profileForChat(validOnline), loader);
        assertTrue(ok.errors(PreflightFamily.STATUS_PRIVACY_SEEN).toString(), ok.ok(PreflightFamily.STATUS_PRIVACY_SEEN));
        assertTrue(ok.errors(PreflightFamily.STATUS_PRIVACY_ONLINE).toString(), ok.ok(PreflightFamily.STATUS_PRIVACY_ONLINE));

        Map<String, String> discovered = new LinkedHashMap<>();
        discovered.put(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS, FakeRepository.class.getName());
        discovered.put(DexKitChatFingerprint.ANCHOR_ACK_METHOD, "E");
        discovered.put(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_CLASS, FakeOnlinePref.class.getName());
        discovered.put(DexKitChatFingerprint.ANCHOR_ONLINE_PREF_METHOD, "nonStatic");
        discovered.put(DexKitChatFingerprint.ANCHOR_ONLINE_FRIEND_MANAGER_CLASS, FakeOnlineFriendManager.class.getName());
        discovered.put(DexKitChatFingerprint.ANCHOR_ONLINE_LAST_ACTIVE_METHOD, "lastActive");
        discovered.put(DexKitChatFingerprint.ANCHOR_ONLINE_FRIENDS_METHOD, "onlineFriends");

        DexKitScanTransport.HostIdentity host =
                new DexKitScanTransport.HostIdentity(99L, 1L, "", 0L, "b".repeat(64), loader);
        DexKitCache.Entry entry = new DexKitCache.Entry(99L, "a".repeat(64), "b".repeat(64), 1L, 1,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT, 1,
                "", "", false, "no_match", 0, 0, 0, 1, 0, discovered, Collections.emptyMap());
        Map<String, String> kept = DexKitOverlayPreflight.preflightFilter(
                null, host, loader, entry, null, null);
        assertEquals(FakeRepository.class.getName(),
                kept.get(DexKitChatFingerprint.ANCHOR_REPOSITORY_CLASS));
        for (String onlineAnchor : DexKitChatFingerprint.ONLINE_ANCHORS) {
            assertFalse(onlineAnchor, kept.containsKey(onlineAnchor));
        }
    }
}
