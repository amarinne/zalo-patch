package com.ez.zalopatch;

import com.zing.zalo.control.ContactProfile;

import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class DexKitChatErgonomicsFingerprintTest {
    enum ValidCallType {
        CALL, CALL_OA, VIDEO_CALL, VIDEO_CALL_OA
    }

    enum IncompleteCallType {
        CALL
    }

    static final class ValidPresenter {
        void e4(ValidCallType type, int source, ContactProfile profile, JSONObject extra) { }
        void p4() { }
        void R0(String members, String extra, int callId, int hostId, int source) { }
        static void staticGroupCall() { }
    }

    static final class ValidGuard {
        void a(boolean enable) { }
        static void staticGuard(boolean enable) { }
        boolean nonVoidGuard(boolean enable) { return enable; }
    }

    static final class ValidQuickMessageStore {
        boolean c() { return true; }
        static boolean staticCap() { return true; }
        int wrongReturn() { return 0; }
    }

    static final class ValidQuickMessageLimit {
        static int a() { return 50; }
        int instanceLimit() { return 50; }
        static long wrongReturn() { return 50L; }
    }

    @Test
    public void callConfirmBindValidatesShapesAndRejectsDrift() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        Map<String, String> valid = validCallConfirmMap();
        DexKitCallConfirmFingerprint.Binding binding = DexKitCallConfirmFingerprint.bind(valid, loader);
        assertEquals("e4", binding.makeCall().getName());
        assertEquals("p4", binding.groupCall().getName());
        assertEquals("R0", binding.joinGroupCall().getName());

        Map<String, String> nonEnum = validCallConfirmMap();
        nonEnum.put(DexKitCallConfirmFingerprint.PREFIX + "call_type_enum_class", String.class.getName());
        assertThrows(IllegalArgumentException.class,
                () -> DexKitCallConfirmFingerprint.bind(nonEnum, loader));

        Map<String, String> incompleteEnum = validCallConfirmMap();
        incompleteEnum.put(DexKitCallConfirmFingerprint.PREFIX + "call_type_enum_class",
                IncompleteCallType.class.getName());
        assertThrows(IllegalArgumentException.class,
                () -> DexKitCallConfirmFingerprint.bind(incompleteEnum, loader));

        Map<String, String> staticMethod = validCallConfirmMap();
        staticMethod.put(DexKitCallConfirmFingerprint.PREFIX + "group_call_method", "staticGroupCall");
        assertThrows(IllegalArgumentException.class,
                () -> DexKitCallConfirmFingerprint.bind(staticMethod, loader));

        Map<String, String> missing = validCallConfirmMap();
        missing.remove(DexKitCallConfirmFingerprint.PREFIX + "join_group_call_method");
        assertThrows(IllegalArgumentException.class,
                () -> DexKitCallConfirmFingerprint.bind(missing, loader));
    }

    @Test
    public void conversationProtectionBindValidatesGuardShape() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        Map<String, String> valid = new LinkedHashMap<>();
        valid.put(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_CLASS, ValidGuard.class.getName());
        valid.put(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_METHOD, "a");
        DexKitConversationProtectionFingerprint.Binding binding =
                DexKitConversationProtectionFingerprint.bind(valid, loader);
        assertEquals("a", binding.guardMethod().getName());

        valid.put(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_METHOD, "staticGuard");
        assertThrows(IllegalArgumentException.class,
                () -> DexKitConversationProtectionFingerprint.bind(valid, loader));

        valid.put(DexKitConversationProtectionFingerprint.ANCHOR_GUARD_METHOD, "nonVoidGuard");
        assertThrows(IllegalArgumentException.class,
                () -> DexKitConversationProtectionFingerprint.bind(valid, loader));
    }

    @Test
    public void chatLimitsBindValidatesCapAndLimitShapes() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        Map<String, String> valid = validChatLimitsMap();
        DexKitChatLimitsFingerprint.Binding binding = DexKitChatLimitsFingerprint.bind(valid, loader);
        assertEquals("c", binding.capMethod().getName());
        assertEquals("a", binding.limitMethod().getName());

        Map<String, String> staticCap = validChatLimitsMap();
        staticCap.put(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_METHOD, "staticCap");
        assertThrows(IllegalArgumentException.class,
                () -> DexKitChatLimitsFingerprint.bind(staticCap, loader));

        Map<String, String> instanceLimit = validChatLimitsMap();
        instanceLimit.put(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_METHOD, "instanceLimit");
        assertThrows(IllegalArgumentException.class,
                () -> DexKitChatLimitsFingerprint.bind(instanceLimit, loader));

        Map<String, String> wrongReturn = validChatLimitsMap();
        wrongReturn.put(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_METHOD, "wrongReturn");
        assertThrows(IllegalArgumentException.class,
                () -> DexKitChatLimitsFingerprint.bind(wrongReturn, loader));
    }

    @Test
    public void familiesAnchorsSettingsAndBundledSchemaAreRegistered() throws Exception {
        assertTrue(DexKitFamilyState.FAMILIES.contains("call_confirm"));
        assertTrue(DexKitFamilyState.FAMILIES.contains("conversation_protection"));
        assertTrue(DexKitFamilyState.FAMILIES.contains("chat_limits"));
        assertTrue(DexKitFamilyRetry.pending(null).contains("call_confirm"));
        assertTrue(DexKitFamilyRetry.pending(null).contains("conversation_protection"));
        assertTrue(DexKitFamilyRetry.pending(null).contains("chat_limits"));

        for (String path : DexKitCallConfirmFingerprint.paths()) {
            assertTrue("Missing anchor " + path, DexKitAnchors.paths().contains(path));
        }
        for (String path : DexKitConversationProtectionFingerprint.paths()) {
            assertTrue("Missing anchor " + path, DexKitAnchors.paths().contains(path));
        }
        for (String path : DexKitChatLimitsFingerprint.paths()) {
            assertTrue("Missing anchor " + path, DexKitAnchors.paths().contains(path));
        }

        String json = Files.readString(
                Path.of("src/main/assets/symbol-schema.json"), StandardCharsets.UTF_8);
        SymbolProfile dec = SymbolSchema.select(json, "Test", 261201901L);
        assertTrue(dec.valid());
        assertEquals("rd4", dec.string("symbols.call_confirm.presenter_class", ""));
        assertEquals("wq4", dec.string("symbols.call_confirm.call_type_enum_class", ""));
        assertEquals("e4", dec.string("symbols.call_confirm.make_call_method", ""));
        assertEquals("p4", dec.string("symbols.call_confirm.group_call_method", ""));
        assertEquals("R0", dec.string("symbols.call_confirm.join_group_call_method", ""));
        assertEquals("plt", dec.string("symbols.conversation_protection.screenshot_guard_class", ""));
        assertEquals("a", dec.string("symbols.conversation_protection.screenshot_guard_method", ""));
        assertEquals("tvk", dec.string("symbols.chat_limits.quick_message_cap_class", ""));
        assertEquals("c", dec.string("symbols.chat_limits.quick_message_cap_method", ""));
        assertEquals("zj20", dec.string("symbols.chat_limits.quick_message_limit_class", ""));
        assertEquals("a", dec.string("symbols.chat_limits.quick_message_limit_method", ""));

        for (String key : new String[]{
                Tweaks.KEY_CONFIRM_BEFORE_CALL,
                Tweaks.KEY_BYPASS_CONVERSATION_PROTECTION,
                Tweaks.KEY_UNLIMITED_QUICK_MESSAGES,
                Tweaks.KEY_HIGHER_SELECT_LIMITS}) {
            Tweaks.SettingDef def = Tweaks.find(key);
            assertNotNull("Missing setting " + key, def);
            assertEquals(Boolean.FALSE, def.defaultValue());
            Tweaks.HookPath path = ((Tweaks.Toggle) def).hookPath(dec);
            assertFalse("Empty hook path for " + key, path.path().isEmpty());
            assertFalse("Unresolved placeholder on 26.12.01 for " + key + ": " + path.path(),
                    path.path().contains("<"));
        }
    }

    private static Map<String, String> validCallConfirmMap() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put(DexKitCallConfirmFingerprint.PREFIX + "presenter_class", ValidPresenter.class.getName());
        map.put(DexKitCallConfirmFingerprint.PREFIX + "call_type_enum_class", ValidCallType.class.getName());
        map.put(DexKitCallConfirmFingerprint.PREFIX + "make_call_method", "e4");
        map.put(DexKitCallConfirmFingerprint.PREFIX + "group_call_method", "p4");
        map.put(DexKitCallConfirmFingerprint.PREFIX + "join_group_call_method", "R0");
        return map;
    }

    private static Map<String, String> validChatLimitsMap() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_CLASS, ValidQuickMessageStore.class.getName());
        map.put(DexKitChatLimitsFingerprint.ANCHOR_QM_CAP_METHOD, "c");
        map.put(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_CLASS, ValidQuickMessageLimit.class.getName());
        map.put(DexKitChatLimitsFingerprint.ANCHOR_QM_LIMIT_METHOD, "a");
        return map;
    }
}
