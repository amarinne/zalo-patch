package com.ez.zalopatch;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class DexKitTranslationFingerprintTest {
    @Test
    public void anchorsAreRegisteredAndCompleteCheckIsStrict() {
        assertEquals(26, DexKitTranslationFingerprint.paths().size());
        Map<String, String> all = new LinkedHashMap<>();
        for (String path : DexKitTranslationFingerprint.paths()) {
            assertNotNull("Missing DexKitAnchors entry: " + path, DexKitAnchors.find(path));
            all.put(path, "x");
        }
        assertTrue(DexKitTranslationFingerprint.complete(all));
        all.remove(DexKitTranslationFingerprint.PREFIX + "slot_class");
        assertFalse(DexKitTranslationFingerprint.complete(all));
    }
}
