package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class RuntimeEnvironmentTest {
    @Test
    public void frameworkMappingMatchesRuntimeModeLoader() {
        assertEquals(RuntimeEnvironment.Framework.LSPOSED,
                RuntimeEnvironment.Framework.fromLoader(RuntimeMode.Loader.LSPOSED));
        assertEquals(RuntimeEnvironment.Framework.LSPATCH,
                RuntimeEnvironment.Framework.fromLoader(RuntimeMode.Loader.LSPATCH_MANAGER));
        assertEquals(RuntimeEnvironment.Framework.LSPATCH,
                RuntimeEnvironment.Framework.fromLoader(RuntimeMode.Loader.LSPATCH_INTEGRATED));
        assertEquals(RuntimeEnvironment.Framework.UNKNOWN,
                RuntimeEnvironment.Framework.fromLoader(RuntimeMode.Loader.UNKNOWN));
        assertEquals(RuntimeEnvironment.Framework.UNKNOWN,
                RuntimeEnvironment.Framework.fromLoader(null));
    }

    @Test
    public void recordPersistsLoaderOwnerAndEvidenceWithinSameEpoch() {
        FrameworkConfigPublicationTest.TestContext context =
                new FrameworkConfigPublicationTest.TestContext();
        assertTrue(RuntimeEnvironment.record(context, "lsposed",
                RuntimeMode.Loader.LSPOSED.wireValue,
                RuntimeMode.ConfigOwner.COMPANION.wireValue,
                "module_in_data_app",
                BuildConfig.VERSION_CODE, 261201901L));

        RuntimeEnvironment.Snapshot snap = RuntimeEnvironment.current(context, 261201901L);
        assertTrue(snap.reported());
        assertEquals(RuntimeEnvironment.Framework.LSPOSED, snap.framework());
        assertEquals(RuntimeMode.Loader.LSPOSED, snap.loader());
        assertEquals(RuntimeMode.ConfigOwner.COMPANION, snap.owner());
        assertEquals("module_in_data_app", snap.evidence());

        assertFalse(RuntimeEnvironment.current(context, 261201902L).reported());
    }

    @Test
    public void recordPersistsReportedFrameworkNameForVectorAndOtherFrameworks() {
        FrameworkConfigPublicationTest.TestContext context =
                new FrameworkConfigPublicationTest.TestContext();
        assertTrue(RuntimeEnvironment.record(context, "lsposed", "Vector",
                RuntimeMode.Loader.LSPOSED.wireValue,
                RuntimeMode.ConfigOwner.COMPANION.wireValue,
                "lsposed_runtime_evidence",
                BuildConfig.VERSION_CODE, 261201901L));

        RuntimeEnvironment.Snapshot snap = RuntimeEnvironment.current(context, 261201901L);
        assertTrue(snap.reported());
        assertEquals("Vector", snap.frameworkName());

        assertTrue(RuntimeEnvironment.record(context, "npatch", "NPatch",
                RuntimeMode.Loader.UNKNOWN.wireValue,
                RuntimeMode.ConfigOwner.COMPANION.wireValue,
                "npatch_fallback",
                BuildConfig.VERSION_CODE, 261201903L));
        RuntimeEnvironment.Snapshot npatchSnap = RuntimeEnvironment.current(context, 261201903L);
        assertTrue(npatchSnap.reported());
        assertEquals(RuntimeEnvironment.Framework.LSPATCH, npatchSnap.framework());
        assertEquals("NPatch", npatchSnap.frameworkName());
    }
}
