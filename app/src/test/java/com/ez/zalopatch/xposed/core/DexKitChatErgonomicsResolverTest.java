package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitCallConfirmFingerprint;
import com.ez.zalopatch.DexKitChatLimitsFingerprint;
import com.ez.zalopatch.DexKitConversationProtectionFingerprint;
import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.zing.zalo.control.ContactProfile;

import org.json.JSONObject;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class DexKitChatErgonomicsResolverTest {
    enum TestCallType {
        CALL, VIDEO_CALL
    }

    static final class TestPresenter {
        void e4(TestCallType type, int source, ContactProfile profile, JSONObject extra) { }
        void p4() { }
        void R0(String a, String b, int c, int d, int e) { }
    }

    static final class TestGuard {
        void a(boolean enable) { }
    }

    static final class TestQmStore {
        boolean c() { return false; }
    }

    static final class TestQmLimit {
        static int a() { return 50; }
    }

    @Test
    public void resolvesCallConfirmProtectionAndLimitsFromUnifiedStringHits() throws Exception {
        DexKitScanTransport.HostIdentity host = new DexKitScanTransport.HostIdentity(
                261201901L, 0L, "", 0L, "b".repeat(64), getClass().getClassLoader());

        Map<String, DexKitBridgeRunner.QueryResult> strings = new LinkedHashMap<>();
        strings.put(DexKitCallConfirmFingerprint.QUERY_MAKE_CALL, result(
                new DexKitBridgeRunner.RawHit(TestPresenter.class.getName(), "e4", "void", 4,
                        Arrays.asList(TestCallType.class.getName(), "int",
                                DexKitCallConfirmFingerprint.CONTACT_PROFILE,
                                DexKitCallConfirmFingerprint.JSON_OBJECT),
                        false)));
        strings.put(DexKitCallConfirmFingerprint.QUERY_GROUP_CALL, result(
                new DexKitBridgeRunner.RawHit(TestPresenter.class.getName(), "p4", "void", 0,
                        Collections.emptyList(), false)));
        strings.put(DexKitCallConfirmFingerprint.QUERY_JOIN_GROUP_CALL, result(
                new DexKitBridgeRunner.RawHit(TestPresenter.class.getName(), "R0", "void", 5,
                        Arrays.asList("java.lang.String", "java.lang.String", "int", "int", "int"),
                        false)));
        strings.put(DexKitConversationProtectionFingerprint.QUERY_SCREENSHOT_GUARD, result(
                new DexKitBridgeRunner.RawHit(TestGuard.class.getName(), "a", "void", 1,
                        Collections.singletonList("boolean"), false)));
        strings.put(DexKitChatLimitsFingerprint.QUERY_QM_CAP, result(
                new DexKitBridgeRunner.RawHit(TestQmStore.class.getName(), "c", "boolean", 0,
                        Collections.emptyList(), false)));
        strings.put(DexKitChatLimitsFingerprint.QUERY_QM_LIMIT, result(
                new DexKitBridgeRunner.RawHit(TestQmLimit.class.getName(), "a", "int", 0,
                        Collections.emptyList(), true)));

        Map<String, String> diag = new LinkedHashMap<>();
        Map<String, String> callRes = DexKitChatErgonomicsResolvers.resolveCallConfirm(host, strings, diag);
        assertEquals(TestPresenter.class.getName(),
                callRes.get(DexKitCallConfirmFingerprint.PREFIX + "presenter_class"));
        assertEquals("resolved", diag.get(DexKitCallConfirmFingerprint.PREFIX + "state"));

        Map<String, String> guardRes = DexKitChatErgonomicsResolvers.resolveConversationProtection(
                host, strings, diag);
        assertEquals(TestGuard.class.getName(),
                guardRes.get(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_CLASS));
        assertEquals("resolved", diag.get(DexKitConversationProtectionFingerprint.PREFIX + "state"));

        Map<String, String> limitsRes = DexKitChatErgonomicsResolvers.resolveChatLimits(host, strings, diag);
        assertEquals(TestQmStore.class.getName(),
                limitsRes.get(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_CLASS));
        assertEquals(TestQmLimit.class.getName(),
                limitsRes.get(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_CLASS));
        assertEquals("resolved", diag.get(DexKitChatLimitsFingerprint.PREFIX + "state"));

        // Ambiguous candidates fail closed.
        strings.put(DexKitConversationProtectionFingerprint.QUERY_SCREENSHOT_GUARD, result(
                new DexKitBridgeRunner.RawHit(TestGuard.class.getName(), "a", "void", 1,
                        Collections.singletonList("boolean"), false),
                new DexKitBridgeRunner.RawHit(TestGuard.class.getName(), "b", "void", 1,
                        Collections.singletonList("boolean"), false)));
        assertThrows(IllegalArgumentException.class,
                () -> DexKitChatErgonomicsResolvers.resolveConversationProtection(host, strings, diag));
    }

    @Test
    public void completeExactCoverageRequiresAllThreeNewFamilies() throws Exception {
        SymbolPreflight.Result checked = new SymbolPreflight.Result();
        for (Field field : SymbolPreflight.Result.class.getDeclaredFields()) {
            if (field.getType() == boolean.class) field.setBoolean(checked, true);
        }
        for (com.ez.zalopatch.DexKitVideoAdsFingerprint.Route route
                : com.ez.zalopatch.DexKitVideoAdsFingerprint.Route.values()) {
            checked.videoAds.put(route, true);
        }
        Method select = SymbolSchema.class.getDeclaredMethod("select", String.class, String.class, long.class);
        select.setAccessible(true);
        SymbolProfile exact = (SymbolProfile) select.invoke(null,
                DexKitOverlay.buildProfile(1L, "a".repeat(64), "b".repeat(64),
                        new JSONObject(), "static-verified").toString(), "fixture", 1L);
        assertTrue(DexKitFamilyResolver.completeExactCoverage(exact, checked));

        checked.callConfirm = false;
        assertFalse(DexKitFamilyResolver.completeExactCoverage(exact, checked));
        checked.callConfirm = true;

        checked.conversationProtection = false;
        assertFalse(DexKitFamilyResolver.completeExactCoverage(exact, checked));
        checked.conversationProtection = true;

        checked.chatLimits = false;
        assertFalse(DexKitFamilyResolver.completeExactCoverage(exact, checked));
        checked.chatLimits = true;

        assertTrue(DexKitFamilyResolver.completeExactCoverage(exact, checked));
    }

    private static DexKitBridgeRunner.QueryResult result(DexKitBridgeRunner.RawHit... hits) {
        DexKitBridgeRunner.QueryResult qr = new DexKitBridgeRunner.QueryResult(hits.length, "");
        Collections.addAll(qr.hits, hits);
        return qr;
    }
}
