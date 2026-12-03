package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** JVM tests for structural template-bind discovery on ZaloZinstantCommonLayout. */
public final class MeCleanupTemplateBindTest {
    static final class DataModel { }
    static final class CallbackModel { }
    static final class ErrorPayload { }
    static final class HostException extends Exception { }

    @SuppressWarnings("unused")
    static final class Layout2611 {
        public final void F(DataModel data, CallbackModel callback) { }
        public final void v(ErrorPayload payload, HostException error) { }
        public final void setActions(DataModel a, CallbackModel b) { }
        public static void I(DataModel a, CallbackModel b) { }
    }

    @SuppressWarnings("unused")
    static final class Layout2612 {
        public final void H(DataModel data, CallbackModel callback) { }
        public final void J(Exception error) { }
        public final void K() { }
        public final void L(String a, String b, DataModel c, CallbackModel d) { }
        public final void v(ErrorPayload payload, HostException error) { }
    }

    @SuppressWarnings("unused")
    static final class AmbiguousLayout {
        public final void F(DataModel data, CallbackModel callback) { }
        public final void H(DataModel data, CallbackModel callback) { }
    }

    @SuppressWarnings("unused")
    static final class MissingBindLayout {
        public final void v(ErrorPayload payload, HostException error) { }
        public final void setPair(DataModel data, CallbackModel callback) { }
        public final void p(String text, int count) { }
    }

    @Test
    public void resolvesRotatedBindMethodAcrossReleases() throws Exception {
        assertEquals("F", MeCleanupFeature.findTemplateBindMethod(Layout2611.class).getName());
        assertEquals("H", MeCleanupFeature.findTemplateBindMethod(Layout2612.class).getName());
    }

    @Test
    public void failsClosedWhenAmbiguousOrMissing() {
        for (Class<?> bad : new Class<?>[]{AmbiguousLayout.class, MissingBindLayout.class, null}) {
            try {
                MeCleanupFeature.findTemplateBindMethod(bad);
                fail("expected NoSuchMethodException for " + bad);
            } catch (NoSuchMethodException expected) {
            }
        }
    }

    private static SymbolProfile profileWithMe(String meJson) throws Exception {
        JSONObject symbols = new JSONObject().put("me", new JSONObject(meJson));
        return SymbolSchema.dexkitOverlayForHooks(DexKitOverlay.buildProfile(99,
                "a".repeat(64), "b".repeat(64), symbols, "static-verified"), 99);
    }

    @Test
    public void exclusiveZStyleViewRequiresExplicitViewClassAndNonFalseFlag() throws Exception {
        SymbolProfile exclusiveLegacy = profileWithMe(
                "{\"zstyle_view_class\":\"com.zing.zalo.uicontrol.zinstant.ZinstantTabMeItem\"}");
        SymbolProfile sharedExplicit = profileWithMe(
                "{\"zstyle_view_class\":\"com.zing.zalo.uicontrol.zinstant.ZinstantTabMeItem\","
                        + "\"zstyle_view_exclusive\":false}");
        SymbolProfile december = profileWithMe(
                "{\"zstyle_view_exclusive\":false,\"full_zinstant_predicate_method\":\"k7\"}");
        SymbolProfile overlayOnly = profileWithMe(
                "{\"current_builder_method\":\"Q6\"}");
        assertTrue(MeCleanupFeature.zStyleViewExclusive(exclusiveLegacy));
        assertFalse(MeCleanupFeature.zStyleViewExclusive(sharedExplicit));
        assertFalse(MeCleanupFeature.zStyleViewExclusive(december));
        assertFalse(MeCleanupFeature.zStyleViewExclusive(overlayOnly));
        assertFalse(MeCleanupFeature.zStyleViewExclusive(null));
    }
}
