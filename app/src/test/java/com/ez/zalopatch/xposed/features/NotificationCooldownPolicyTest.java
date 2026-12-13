package com.ez.zalopatch.xposed.features;

import android.app.Notification;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class NotificationCooldownPolicyTest {
    @Test
    public void silencesRepeatAlertsWithinWindowAndRealertsAfterExpiry() {
        NotificationCooldownPolicy policy = new NotificationCooldownPolicy();
        long window = 15_000L;

        assertFalse(policy.shouldSilence("shortcut:chat_1", 1_000L, window));
        assertTrue(policy.shouldSilence("shortcut:chat_1", 5_000L, window));
        assertTrue(policy.shouldSilence("shortcut:chat_1", 15_999L, window));
        // Fixed window expires at t = 16_000: alerts once and starts a new cooldown window.
        assertFalse(policy.shouldSilence("shortcut:chat_1", 16_000L, window));
        assertTrue(policy.shouldSilence("shortcut:chat_1", 20_000L, window));
    }

    @Test
    public void tracksConversationsIndependently() {
        NotificationCooldownPolicy policy = new NotificationCooldownPolicy();
        long window = 30_000L;

        assertFalse(policy.shouldSilence("shortcut:chat_a", 1_000L, window));
        assertFalse(policy.shouldSilence("shortcut:chat_b", 2_000L, window));
        assertTrue(policy.shouldSilence("shortcut:chat_a", 3_000L, window));
        assertTrue(policy.shouldSilence("shortcut:chat_b", 4_000L, window));
    }

    @Test
    public void disabledOrInvalidWindowNeverSilences() {
        NotificationCooldownPolicy policy = new NotificationCooldownPolicy();

        assertFalse(policy.shouldSilence("shortcut:chat_a", 1_000L, 0L));
        assertFalse(policy.shouldSilence("shortcut:chat_a", 1_001L, 0L));
        assertFalse(policy.shouldSilence("shortcut:chat_a", 1_000L, -5_000L));
        assertFalse(policy.shouldSilence("", 1_000L, 15_000L));
        assertFalse(policy.shouldSilence(null, 1_000L, 15_000L));
    }

    @Test
    public void callsAndOperationalNotificationsAreAlwaysExempt() {
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_03_call_channel_abc", "msg", 0, false, null));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_09_call_channel_abc", "msg", 0, false, null));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", Notification.CATEGORY_CALL, 0, false, null));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "msg", 0, true, null));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "msg", 0, false, "android.app.Notification$CallStyle"));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "msg", Notification.FLAG_ONGOING_EVENT, false, null));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "msg", Notification.FLAG_GROUP_SUMMARY, false, null));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_10_db_action_channel_abc", "msg", 0, false, null));

        // Regular chat notification is NOT exempt.
        assertFalse(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "msg", 0, false,
                "android.app.Notification$MessagingStyle"));
    }

    @Test
    public void conversationKeyPrefersShortcutThenTagIdThenTitle() {
        assertEquals("shortcut:uid_42",
                NotificationCooldownPolicy.conversationKey("uid_42", "t", 99, "Alice"));
        assertEquals("id:t#99",
                NotificationCooldownPolicy.conversationKey("", "t", 99, "Alice"));
        assertEquals("id:#99",
                NotificationCooldownPolicy.conversationKey(null, null, 99, "Alice"));
        assertEquals("title:Alice",
                NotificationCooldownPolicy.conversationKey(null, null, 0, "Alice"));
        assertEquals("",
                NotificationCooldownPolicy.conversationKey(null, null, 0, " "));
    }

    @Test
    public void prunesOldEntriesBeyondCapacity() {
        NotificationCooldownPolicy policy = new NotificationCooldownPolicy();
        for (int i = 0; i < NotificationCooldownPolicy.MAX_TRACKED_CONVERSATIONS + 40; i++) {
            assertFalse(policy.shouldSilence("id:#" + (i + 1), i * 1_000L, 15_000L));
        }
        assertTrue(policy.trackedCount() <= NotificationCooldownPolicy.MAX_TRACKED_CONVERSATIONS);
    }
}
