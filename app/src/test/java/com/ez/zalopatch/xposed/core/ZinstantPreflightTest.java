package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitOverlay;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ZinstantPreflightTest {
    @SuppressWarnings("unused")
    static final class FakeCommunicator {
        void sendHttpRequest(String url) {}
    }

    @SuppressWarnings("unused")
    static final class FakeScriptHelper {
        void downloadScripts(String url) {}
        void get(String url) {}
        void post(String url) {}
        String getScriptContent(String key) { return ""; }
        String getEncryptedScriptContent(String key) { return ""; }
    }

    private static SymbolProfile profileForZinstant(JSONObject zinstant) throws Exception {
        JSONObject symbols = new JSONObject().put("zinstant", zinstant);
        return SymbolSchema.dexkitOverlayForHooks(DexKitOverlay.buildProfile(99,
                "a".repeat(64), "b".repeat(64), symbols, "static-verified"), 99);
    }

    private static JSONObject validZinstant() throws Exception {
        return new JSONObject()
                .put("communicator_class", FakeCommunicator.class.getName())
                .put("script_helper_class", FakeScriptHelper.class.getName())
                .put("network_methods", new JSONArray().put("sendHttpRequest"))
                .put("script_void_methods", new JSONArray().put("downloadScripts").put("get").put("post"))
                .put("script_object_methods", new JSONArray()
                        .put("getScriptContent").put("getEncryptedScriptContent"));
    }

    @Test
    public void validSchemaListsPassBothNetworkAndScriptPreflight() throws Exception {
        SymbolPreflight.Result res = SymbolPreflight.inspect(
                profileForZinstant(validZinstant()), getClass().getClassLoader());
        assertTrue(res.errors(PreflightFamily.ZINSTANT_NETWORK).toString(), res.ok(PreflightFamily.ZINSTANT_NETWORK));
        assertTrue(res.errors(PreflightFamily.ZINSTANT_SCRIPT).toString(), res.ok(PreflightFamily.ZINSTANT_SCRIPT));
        assertTrue(res.reason(PreflightFamily.ZINSTANT_NETWORK, PreflightFamily.ZINSTANT_SCRIPT), zinstantSymbols(res));
    }

    @Test
    public void missingNetworkMethodListMarksNetworkAndSymbolsStale() throws Exception {
        JSONObject zinstant = validZinstant();
        zinstant.remove("network_methods");
        SymbolPreflight.Result res = SymbolPreflight.inspect(
                profileForZinstant(zinstant), getClass().getClassLoader());
        assertFalse("missing network_methods must fail preflight", res.ok(PreflightFamily.ZINSTANT_NETWORK));
        assertTrue(res.ok(PreflightFamily.ZINSTANT_SCRIPT));
        assertFalse(zinstantSymbols(res));
    }

    @Test
    public void missingScriptMethodListOrDriftedMemberMarksScriptStale() throws Exception {
        JSONObject missingVoid = validZinstant();
        missingVoid.remove("script_void_methods");
        SymbolPreflight.Result r1 = SymbolPreflight.inspect(
                profileForZinstant(missingVoid), getClass().getClassLoader());
        assertTrue(r1.ok(PreflightFamily.ZINSTANT_NETWORK));
        assertFalse(r1.ok(PreflightFamily.ZINSTANT_SCRIPT));
        assertFalse(zinstantSymbols(r1));

        JSONObject driftedObject = validZinstant();
        driftedObject.put("script_object_methods", new JSONArray().put("getScriptContent").put("drifted"));
        SymbolPreflight.Result r2 = SymbolPreflight.inspect(
                profileForZinstant(driftedObject), getClass().getClassLoader());
        assertFalse(r2.ok(PreflightFamily.ZINSTANT_SCRIPT));
        assertFalse(zinstantSymbols(r2));

        JSONObject wrongReturn = validZinstant();
        wrongReturn.put("script_void_methods", new JSONArray().put("getScriptContent"));
        SymbolPreflight.Result r3 = SymbolPreflight.inspect(
                profileForZinstant(wrongReturn), getClass().getClassLoader());
        assertFalse("non-void method listed under script_void_methods must fail", r3.ok(PreflightFamily.ZINSTANT_SCRIPT));
    }

    private static boolean zinstantSymbols(SymbolPreflight.Result result) {
        return result.ok(PreflightFamily.ZINSTANT_NETWORK) && result.ok(PreflightFamily.ZINSTANT_SCRIPT);
    }
}
