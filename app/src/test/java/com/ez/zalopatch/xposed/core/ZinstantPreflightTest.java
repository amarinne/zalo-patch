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
        assertTrue(res.zinstantNetworkErrors.toString(), res.zinstantNetwork);
        assertTrue(res.zinstantScriptErrors.toString(), res.zinstantScript);
        assertTrue(res.zinstantSymbolsErrors.toString(), res.zinstantSymbols());
    }

    @Test
    public void missingNetworkMethodListMarksNetworkAndSymbolsStale() throws Exception {
        JSONObject zinstant = validZinstant();
        zinstant.remove("network_methods");
        SymbolPreflight.Result res = SymbolPreflight.inspect(
                profileForZinstant(zinstant), getClass().getClassLoader());
        assertFalse("missing network_methods must fail preflight", res.zinstantNetwork);
        assertTrue(res.zinstantScript);
        assertFalse(res.zinstantSymbols());
    }

    @Test
    public void missingScriptMethodListOrDriftedMemberMarksScriptStale() throws Exception {
        JSONObject missingVoid = validZinstant();
        missingVoid.remove("script_void_methods");
        SymbolPreflight.Result r1 = SymbolPreflight.inspect(
                profileForZinstant(missingVoid), getClass().getClassLoader());
        assertTrue(r1.zinstantNetwork);
        assertFalse(r1.zinstantScript);
        assertFalse(r1.zinstantSymbols());

        JSONObject driftedObject = validZinstant();
        driftedObject.put("script_object_methods", new JSONArray().put("getScriptContent").put("drifted"));
        SymbolPreflight.Result r2 = SymbolPreflight.inspect(
                profileForZinstant(driftedObject), getClass().getClassLoader());
        assertFalse(r2.zinstantScript);
        assertFalse(r2.zinstantSymbols());

        JSONObject wrongReturn = validZinstant();
        wrongReturn.put("script_void_methods", new JSONArray().put("getScriptContent"));
        SymbolPreflight.Result r3 = SymbolPreflight.inspect(
                profileForZinstant(wrongReturn), getClass().getClassLoader());
        assertFalse("non-void method listed under script_void_methods must fail", r3.zinstantScript);
    }
}
