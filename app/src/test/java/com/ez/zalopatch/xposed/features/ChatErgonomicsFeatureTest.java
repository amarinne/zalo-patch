package com.ez.zalopatch.xposed.features;

import android.view.WindowManager;

import com.ez.zalopatch.DexKitChatLimitsFingerprint;
import com.ez.zalopatch.DexKitConversationProtectionFingerprint;
import com.ez.zalopatch.R;
import com.zing.zalo.control.ContactProfile;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class ChatErgonomicsFeatureTest {
    enum FakeCallType {
        CALL,
        CALL_OA,
        VIDEO_CALL,
        VIDEO_CALL_OA
    }

    @Test
    public void callConfirmClassifiesVoiceAndVideoCallTypes() {
        assertEquals(CallConfirmFeature.CallKind.VOICE,
                CallConfirmFeature.classifyMakeCall(FakeCallType.CALL));
        assertEquals(CallConfirmFeature.CallKind.VOICE,
                CallConfirmFeature.classifyMakeCall(FakeCallType.CALL_OA));
        assertEquals(CallConfirmFeature.CallKind.VIDEO,
                CallConfirmFeature.classifyMakeCall(FakeCallType.VIDEO_CALL));
        assertEquals(CallConfirmFeature.CallKind.VIDEO,
                CallConfirmFeature.classifyMakeCall(FakeCallType.VIDEO_CALL_OA));
        assertEquals(CallConfirmFeature.CallKind.VOICE,
                CallConfirmFeature.classifyMakeCall(null));
        assertEquals(CallConfirmFeature.CallKind.VOICE,
                CallConfirmFeature.classifyMakeCall("VIDEO_CALL"));
    }

    @Test
    public void callConfirmExtractsContactDisplayNameSafely() {
        assertEquals("Alice Nguyen", CallConfirmFeature.extractContactDisplayName(
                new ContactProfile("1001", "Alice Nguyen")));
        assertEquals("O'Brien", CallConfirmFeature.extractContactDisplayName(
                new ContactProfile("1002", "O'Brien")));
        assertEquals("", CallConfirmFeature.extractContactDisplayName(
                new ContactProfile("1003", "")));
        assertEquals("", CallConfirmFeature.extractContactDisplayName(
                new ContactProfile("1004", null)));
        assertEquals("", CallConfirmFeature.extractContactDisplayName(null));
        assertEquals("", CallConfirmFeature.extractContactDisplayName("unrelated"));
    }

    @Test
    public void callConfirmBypassAndFallbackMessages() {
        assertFalse(CallConfirmFeature.shouldBypassConfirmation(false, true));
        assertTrue(CallConfirmFeature.shouldBypassConfirmation(true, true));
        assertTrue(CallConfirmFeature.shouldBypassConfirmation(false, false));
        assertFalse(CallConfirmFeature.canPrompt(null));

        assertEquals("Call Alice?", CallConfirmFeature.fallbackPromptMessage(
                CallConfirmFeature.CallKind.VOICE, "Alice"));
        assertEquals("Start a voice call?", CallConfirmFeature.fallbackPromptMessage(
                CallConfirmFeature.CallKind.VOICE, ""));
        assertEquals("Video call Bob?", CallConfirmFeature.fallbackPromptMessage(
                CallConfirmFeature.CallKind.VIDEO, "Bob"));
        assertEquals("Start a video call?", CallConfirmFeature.fallbackPromptMessage(
                CallConfirmFeature.CallKind.VIDEO, ""));
        assertEquals("Start a group call?", CallConfirmFeature.fallbackPromptMessage(
                CallConfirmFeature.CallKind.GROUP_START, ""));
        assertEquals("Join this group call?", CallConfirmFeature.fallbackPromptMessage(
                CallConfirmFeature.CallKind.GROUP_JOIN, ""));

        assertFalse(CallConfirmDialog.resolveDarkMode(0xFFE5E9F0, 0xFF121212, 0xFF000000, 0xFF000000));
        assertTrue(CallConfirmDialog.resolveDarkMode(0xFF14181F, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF));
        assertFalse(CallConfirmDialog.resolveDarkMode(0x00000000, 0xFFF5F7FB, 0xFF000000, 0xFF000000));
        assertTrue(CallConfirmDialog.resolveDarkMode(null, null, 0xFF1E222A, 0xFFFFFFFF));
        assertTrue(CallConfirmDialog.resolveDarkMode(null, null, null, 0xFF121212));
        assertFalse(CallConfirmDialog.resolveDarkMode(null, null, null, null));

        assertEquals(CallConfirmDialog.LIGHT, CallConfirmDialog.palette(false));
        assertEquals(CallConfirmDialog.DARK, CallConfirmDialog.palette(true));

        assertEquals(900, CallConfirmDialog.cardWidthPx(1068, 3.0f));
        assertEquals(936, CallConfirmDialog.cardWidthPx(1812, 3.0f));
        assertEquals(660, CallConfirmDialog.cardWidthPx(660, 3.0f));

        assertEquals(R.drawable.ic_zp_phone,
                CallConfirmDialog.iconResFor(CallConfirmDialog.Kind.VOICE));
        assertEquals(R.drawable.ic_zp_video,
                CallConfirmDialog.iconResFor(CallConfirmDialog.Kind.VIDEO));
        assertEquals(R.drawable.ic_zp_users,
                CallConfirmDialog.iconResFor(CallConfirmDialog.Kind.GROUP_START));
        assertEquals(R.drawable.ic_zp_users,
                CallConfirmDialog.iconResFor(CallConfirmDialog.Kind.GROUP_JOIN));

        assertEquals(R.string.zp_call_confirm_action,
                CallConfirmDialog.confirmActionResFor(CallConfirmDialog.Kind.VOICE));
        assertEquals(R.string.zp_call_confirm_action,
                CallConfirmDialog.confirmActionResFor(CallConfirmDialog.Kind.VIDEO));
        assertEquals(R.string.zp_call_confirm_action,
                CallConfirmDialog.confirmActionResFor(CallConfirmDialog.Kind.GROUP_START));
        assertEquals(R.string.zp_call_confirm_join_action,
                CallConfirmDialog.confirmActionResFor(CallConfirmDialog.Kind.GROUP_JOIN));
        assertEquals("Call", CallConfirmDialog.fallbackConfirmAction(CallConfirmDialog.Kind.VOICE));
        assertEquals("Join", CallConfirmDialog.fallbackConfirmAction(CallConfirmDialog.Kind.GROUP_JOIN));
    }

    @Test
    public void conversationProtectionStripsOnlyFlagSecureAndMatchesConfigKey() {
        int keepScreen = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        int fullscreen = WindowManager.LayoutParams.FLAG_FULLSCREEN;
        int secure = WindowManager.LayoutParams.FLAG_SECURE;

        assertFalse(ConversationProtectionFeature.hasSecureFlag(keepScreen | fullscreen));
        assertTrue(ConversationProtectionFeature.hasSecureFlag(keepScreen | secure));
        assertEquals(keepScreen | fullscreen,
                ConversationProtectionFeature.stripSecureFlag(keepScreen | fullscreen | secure));
        assertEquals(keepScreen,
                ConversationProtectionFeature.stripSecureFlag(keepScreen));

        assertTrue(ConversationProtectionFeature.shouldRewriteScreenshotGuard(Boolean.TRUE));
        assertFalse(ConversationProtectionFeature.shouldRewriteScreenshotGuard(Boolean.FALSE));
        assertFalse(ConversationProtectionFeature.shouldRewriteScreenshotGuard(null));
        assertFalse(ConversationProtectionFeature.shouldRewriteScreenshotGuard(1));

        assertTrue(ConversationProtectionFeature.isBlockSharingConfigKey(
                DexKitConversationProtectionFingerprint.BLOCK_SHARING_ENABLE_KEY));
        assertFalse(ConversationProtectionFeature.isBlockSharingConfigKey("chat.chat_privacy.enable"));
        assertFalse(ConversationProtectionFeature.isBlockSharingConfigKey(null));
    }

    @Test
    public void chatLimitsOverridesQuickMessageAndMultiSelectCaps() {
        assertFalse(ChatLimitsFeature.overrideQuickMessageCapReached(true));
        assertFalse(ChatLimitsFeature.overrideQuickMessageCapReached(false));

        assertEquals(DexKitChatLimitsFingerprint.UNLIMITED_QUICK_MESSAGES_CAP,
                ChatLimitsFeature.overrideQuickMessageLimit(50));
        assertEquals(DexKitChatLimitsFingerprint.UNLIMITED_QUICK_MESSAGES_CAP,
                ChatLimitsFeature.overrideQuickMessageLimit(0));
        assertEquals(15000, ChatLimitsFeature.overrideQuickMessageLimit(15000));

        assertEquals(Integer.valueOf(200), ChatLimitsFeature.overrideSelectLimit(
                DexKitChatLimitsFingerprint.MULTI_SELECT_MESSAGES_KEY));
        assertEquals(Integer.valueOf(100), ChatLimitsFeature.overrideSelectLimit(
                DexKitChatLimitsFingerprint.MAX_PHOTO_CHAT_SEND_KEY));
        assertNull(ChatLimitsFeature.overrideSelectLimit("features@other.key"));
        assertNull(ChatLimitsFeature.overrideSelectLimit(null));
    }
}
