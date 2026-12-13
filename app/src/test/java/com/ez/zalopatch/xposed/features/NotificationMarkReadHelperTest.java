package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.DexKitNotificationFingerprint;

import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class NotificationMarkReadHelperTest {
    static final class ValidSeenManager {
        void a(String uid) {
        }

        void b(long id, String uid) {
        }

        static void helper(String uid) {
        }
    }

    static final class AmbiguousSeenManager {
        void a(String uid) {
        }

        void b(String uid) {
        }
    }

    static final class MissingSeenManager {
        boolean a(String uid) {
            return true;
        }
    }

    interface InterfaceSeenManager {
        void a(String uid);
    }

    @Test
    public void promotionHonorsHideSeenFailClosedGuard() {
        assertTrue(NotificationMarkReadHelper.shouldAllowPromotion(
                false, NotificationMarkReadHelper.GuardStatus.NOT_NEEDED));
        assertTrue(NotificationMarkReadHelper.shouldAllowPromotion(
                false, NotificationMarkReadHelper.GuardStatus.UNAVAILABLE));
        assertTrue(NotificationMarkReadHelper.shouldAllowPromotion(
                true, NotificationMarkReadHelper.GuardStatus.ACTIVE_TRANSPORT));
        assertTrue(NotificationMarkReadHelper.shouldAllowPromotion(
                true, NotificationMarkReadHelper.GuardStatus.ACTIVE_MANAGER));
        // Hide Seen enabled without an active seen guard must fail closed.
        assertFalse(NotificationMarkReadHelper.shouldAllowPromotion(
                true, NotificationMarkReadHelper.GuardStatus.UNAVAILABLE));
    }

    @Test
    public void resolvesUniqueConversationSeenMethodAndRejectsAmbiguousShapes() {
        Method found = DexKitNotificationFingerprint.findSendSeenConversationMethod(
                ValidSeenManager.class);
        assertNotNull(found);
        assertEquals("a", found.getName());

        assertNull(DexKitNotificationFingerprint.findSendSeenConversationMethod(
                AmbiguousSeenManager.class));
        assertNull(DexKitNotificationFingerprint.findSendSeenConversationMethod(
                MissingSeenManager.class));
        assertNull(DexKitNotificationFingerprint.findSendSeenConversationMethod(
                InterfaceSeenManager.class));
        assertNull(DexKitNotificationFingerprint.findSendSeenConversationMethod(null));
    }
}
