package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ZaloPatchModuleHotReloadPolicyTest {
    @Test
    public void releaseBuildsAlwaysRejectHotReload() {
        assertFalse(ZaloPatchModule.allowsHotReload(false, false));
        assertFalse(ZaloPatchModule.allowsHotReload(false, true));
    }

    @Test
    public void debugBuildsAllowHotReloadOnlyWhenNotRecording() {
        assertTrue(ZaloPatchModule.allowsHotReload(true, false));
        assertFalse(ZaloPatchModule.allowsHotReload(true, true));
    }
}
