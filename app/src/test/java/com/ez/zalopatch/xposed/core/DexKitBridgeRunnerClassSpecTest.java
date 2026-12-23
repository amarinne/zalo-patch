package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitBottomTabsFingerprint;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class DexKitBridgeRunnerClassSpecTest {
    @Test
    public void classSpecCarriesDefensiveFieldTypesFromCaller() {
        List<String> input = new ArrayList<>(Arrays.asList("java.util.ArrayList", "", null, "int[]"));
        DexKitBridgeRunner.ClassSpec spec = new DexKitBridgeRunner.ClassSpec("custom", input);
        input.add("boolean[]");
        assertEquals("custom", spec.id);
        assertEquals(Arrays.asList("java.util.ArrayList", "int[]"), spec.requiredFieldTypes);
        assertThrows(UnsupportedOperationException.class, () -> spec.requiredFieldTypes.add("long"));
    }

    @Test
    public void bottomTabsFingerprintOwnsStateCandidateFieldTypes() {
        assertEquals(
                Arrays.asList("java.util.ArrayList", "int[]", "boolean[]"),
                DexKitBottomTabsFingerprint.STATE_REQUIRED_FIELD_TYPES);
    }
}
