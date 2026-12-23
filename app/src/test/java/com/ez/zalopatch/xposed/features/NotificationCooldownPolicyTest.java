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
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "missed_call", 0, false, null, null));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_062_silent_inapp_channel_abc", "msg", 0, false, null, "miss_call_zalo"));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "msg", 0, false, null, "miss_call_stranger_zalo"));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "msg", 0, false, null, "incoming_call"));
        assertTrue(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "msg", 0, false, null, "incall"));

        // Regular chat notification is NOT exempt.
        assertFalse(NotificationCooldownPolicy.isCallOrProtected(
                "zalo_010_chat_channel_abc", "msg", 0, false,
                "android.app.Notification$MessagingStyle", "chat_1_1"));
    }

    @Test
    public void nestedNotifyCallsDoNotSelfSilenceFirstNotification() {
        NotificationCooldownPolicy policy = new NotificationCooldownPolicy();
        NotificationCooldownPolicy.NotifyReentrancyGuard guard =
                new NotificationCooldownPolicy.NotifyReentrancyGuard();
        int[] evaluated = {0};
        boolean[] silenced = {false};

        // Simulate NotificationManager.notify(id, n) -> notify(tag, id, n) -> notifyAsUser(...)
        if (guard.enter()) {
            evaluated[0]++;
            silenced[0] |= policy.shouldSilence("id:#42", 1_000L, 15_000L);
        }
        assertEquals(1, guard.currentDepth());
        if (guard.enter()) {
            evaluated[0]++;
            silenced[0] |= policy.shouldSilence("id:#42", 1_000L, 15_000L);
        }
        assertEquals(2, guard.currentDepth());
        if (guard.enter()) {
            evaluated[0]++;
            silenced[0] |= policy.shouldSilence("id:#42", 1_000L, 15_000L);
        }
        assertEquals(3, guard.currentDepth());
        guard.exit();
        guard.exit();
        guard.exit();

        assertEquals(0, guard.currentDepth());
        assertEquals(1, evaluated[0]);
        assertFalse(silenced[0]);

        // A genuinely separate notification within the window is still silenced once.
        if (guard.enter()) {
            evaluated[0]++;
            silenced[0] = policy.shouldSilence("id:#42", 2_000L, 15_000L);
        }
        guard.exit();
        assertEquals(0, guard.currentDepth());
        assertEquals(2, evaluated[0]);
        assertTrue(silenced[0]);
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
