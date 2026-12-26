package com.ez.zalopatch;

import android.content.Context;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class CallReliabilityStoreTest {
    @Test
    public void persistsWithinSameEpochAndInvalidatesOnVersionChange() {
        FrameworkConfigPublicationTest.TestContext context =
                new FrameworkConfigPublicationTest.TestContext();
        assertFalse(CallReliabilityStore.current(context, 261202903L).reported());

        assertTrue(CallReliabilityStore.record(context,
                CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L,
                1, 4, 3, 1, 0, CallReliability.DATA_WHITELISTED));

        CallReliability.HostSnapshot current = CallReliabilityStore.current(context, 261202903L);
        assertTrue(current.reported());
        assertEquals(1, current.notificationsEnabled());
        assertEquals(4, current.callChannelImportance());
        assertEquals(3, current.chatChannelImportance());
        assertEquals(1, current.fullScreenIntent());
        assertEquals(0, current.backgroundRestricted());
        assertEquals(CallReliability.DATA_WHITELISTED, current.dataRestricted());
        assertTrue(current.updatedAtMs() > 0L);

        // Newer installed Zalo version reads as not checked instead of showing stale state.
        assertFalse(CallReliabilityStore.current(context, 261202904L).reported());
    }

    @Test
    public void rejectsMismatchedSchemaOrModuleVersionAndNormalizesOutOfRangeValues() {
        FrameworkConfigPublicationTest.TestContext context =
                new FrameworkConfigPublicationTest.TestContext();
        assertFalse(CallReliabilityStore.record(context,
                CallReliability.SCHEMA_VERSION + 1, BuildConfig.VERSION_CODE, 261202903L,
                1, 4, 3, 1, 0, 1));
        assertFalse(CallReliabilityStore.record(context,
                CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE - 1, 261202903L,
                1, 4, 3, 1, 0, 1));
        assertFalse(CallReliabilityStore.record(context,
                CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 0L,
                1, 4, 3, 1, 0, 1));

        assertTrue(CallReliabilityStore.record(context,
                CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L,
                99, 99, -5, 2, -2, 7));
        CallReliability.HostSnapshot snap = CallReliabilityStore.current(context, 261202903L);
        assertTrue(snap.reported());
        assertEquals(-1, snap.notificationsEnabled());
        assertEquals(-1, snap.callChannelImportance());
        assertEquals(-1, snap.chatChannelImportance());
        assertEquals(-1, snap.fullScreenIntent());
        assertEquals(-1, snap.backgroundRestricted());
        assertEquals(-1, snap.dataRestricted());
    }

    @Test
    public void cloneStorageIsIsolatedFromOriginal() {
        FrameworkConfigPublicationTest.TestContext base =
                new FrameworkConfigPublicationTest.TestContext();
        Context original = HostPackages.scoped(base, HostPackages.ZALO);
        Context clone = HostPackages.scoped(base, "com.zing.zalo.work");

        assertTrue(CallReliabilityStore.record(original,
                CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L,
                1, 4, 3, 1, 0, CallReliability.DATA_DISABLED));
        assertTrue(CallReliabilityStore.record(clone,
                CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L,
                0, 0, 0, 0, 1, CallReliability.DATA_ENABLED));

        CallReliability.HostSnapshot origSnap = CallReliabilityStore.current(original, 261202903L);
        CallReliability.HostSnapshot cloneSnap = CallReliabilityStore.current(clone, 261202903L);
        assertEquals(1, origSnap.notificationsEnabled());
        assertEquals(4, origSnap.callChannelImportance());
        assertEquals(0, cloneSnap.notificationsEnabled());
        assertEquals(0, cloneSnap.callChannelImportance());
    }

    @Test
    public void sameAndroidUserRejectsDualAppAndCrossUserSenders() {
        // User 0 app UIDs
        assertTrue(CallReliabilityStore.sameAndroidUser(10266, 10311));
        // User 999 (Xiaomi Dual Apps / XSpace) vs User 0 module
        assertFalse(CallReliabilityStore.sameAndroidUser(99910266, 10311));
        // User 10 (work profile) vs User 0 module
        assertFalse(CallReliabilityStore.sameAndroidUser(1010266, 10311));
        // Same non-zero user
        assertTrue(CallReliabilityStore.sameAndroidUser(1010266, 1010311));
        // Invalid negative UIDs
        assertFalse(CallReliabilityStore.sameAndroidUser(-1, 10311));
        assertFalse(CallReliabilityStore.sameAndroidUser(10266, -1));
    }
}
