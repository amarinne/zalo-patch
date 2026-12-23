package com.ez.zalopatch.xposed.features;

import android.app.Notification;
import android.os.Bundle;

import com.ez.zalopatch.NotificationPromoClassifier;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Per-conversation alert cooldown to prevent sound/vibration bursts while keeping notifications
 * visible. Incoming/ongoing calls and operational channels are always exempt.
 */
final class NotificationCooldownPolicy {
    static final int MAX_TRACKED_CONVERSATIONS = 256;

    private final Map<String, Long> lastAlertByConversation = new LinkedHashMap<>();

    synchronized boolean shouldSilence(String conversationKey, long nowMs, long windowMs) {
        if (conversationKey == null || conversationKey.isEmpty() || windowMs <= 0L) {
            return false;
        }
        Long previous = lastAlertByConversation.get(conversationKey);
        if (previous != null && nowMs >= previous && (nowMs - previous) < windowMs) {
            return true;
        }
        lastAlertByConversation.remove(conversationKey);
        lastAlertByConversation.put(conversationKey, nowMs);
        pruneIfNeeded(nowMs, windowMs);
        return false;
    }

    synchronized void clear() {
        lastAlertByConversation.clear();
    }

    synchronized int trackedCount() {
        return lastAlertByConversation.size();
    }

    private void pruneIfNeeded(long nowMs, long windowMs) {
        if (lastAlertByConversation.size() <= MAX_TRACKED_CONVERSATIONS) {
            return;
        }
        Iterator<Map.Entry<String, Long>> it = lastAlertByConversation.entrySet().iterator();
        while (it.hasNext() && lastAlertByConversation.size() > MAX_TRACKED_CONVERSATIONS) {
            Map.Entry<String, Long> entry = it.next();
            long age = nowMs - entry.getValue();
            if (age < 0L || age >= windowMs || lastAlertByConversation.size() > MAX_TRACKED_CONVERSATIONS) {
                it.remove();
            }
        }
    }

    static boolean isExempt(Notification notification) {
        if (notification == null) {
            return true;
        }
        String channelId = notification.getChannelId();
        String template = null;
        String extraKeyType = null;
        Bundle extras = notification.extras;
        if (extras != null) {
            template = extras.getString(Notification.EXTRA_TEMPLATE);
            extraKeyType = extras.getString("EXTRA_KEY_TYPE");
        }
        return isCallOrProtected(
                channelId,
                notification.category,
                notification.flags,
                notification.fullScreenIntent != null,
                template,
                extraKeyType);
    }

    static boolean isCallOrProtected(String channelId,
                                     String category,
                                     int flags,
                                     boolean hasFullScreenIntent,
                                     String template) {
        return isCallOrProtected(channelId, category, flags, hasFullScreenIntent, template, null);
    }

    static boolean isCallOrProtected(String channelId,
                                     String category,
                                     int flags,
                                     boolean hasFullScreenIntent,
                                     String template,
                                     String extraKeyType) {
        if (NotificationPromoClassifier.isProtectedNotification(
                channelId, category, flags, hasFullScreenIntent, template, extraKeyType)) {
            return true;
        }
        if ((flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return true;
        }
        if (channelId != null) {
            String lower = channelId.toLowerCase(Locale.US);
            if (lower.startsWith("zalo_13_activity_updates_channel_")
                    || lower.startsWith("zalo_14_user_interactions_channel_")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tracks nested {@code NotificationManager.notify*()} frames on the calling thread so
     * delegating overloads ({@code notify(id, n) -> notify(tag, id, n) -> notifyAsUser(...)})
     * run hook logic once per logical notification post.
     */
    static final class NotifyReentrancyGuard {
        private final ThreadLocal<Integer> depth = new ThreadLocal<>();

        boolean enter() {
            Integer current = depth.get();
            int next = current == null ? 1 : current + 1;
            depth.set(next);
            return next == 1;
        }

        void exit() {
            Integer current = depth.get();
            if (current == null || current <= 1) {
                depth.remove();
            } else {
                depth.set(current - 1);
            }
        }

        int currentDepth() {
            Integer current = depth.get();
            return current == null ? 0 : current;
        }
    }

    static String conversationKey(Notification notification, String tag, int id) {
        if (notification == null) {
            return "";
        }
        String shortcutId = notification.getShortcutId();
        String title = "";
        Bundle extras = notification.extras;
        if (extras != null) {
            CharSequence rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE);
            if (rawTitle != null) {
                title = rawTitle.toString();
            }
        }
        return conversationKey(shortcutId, tag, id, title);
    }

    static String conversationKey(String shortcutId, String tag, int id, String title) {
        if (shortcutId != null && !shortcutId.trim().isEmpty()) {
            return "shortcut:" + shortcutId.trim();
        }
        if (id != 0) {
            String safeTag = tag == null ? "" : tag.trim();
            return "id:" + safeTag + "#" + id;
        }
        if (title != null && !title.trim().isEmpty()) {
            return "title:" + title.trim();
        }
        return "";
    }

    /**
     * Silences repeat alerts in place without rebuilding the notification, preserving OEM styles,
     * custom RemoteViews, MessagingStyle, BubbleMetadata, and actions.
     */
    @SuppressWarnings("deprecation")
    static void applySilence(Notification notification) {
        if (notification == null) {
            return;
        }
        notification.flags |= Notification.FLAG_ONLY_ALERT_ONCE;
        notification.defaults = 0;
        notification.sound = null;
        notification.vibrate = null;
    }
}
