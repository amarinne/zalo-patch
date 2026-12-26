package com.ez.zalopatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

public final class DexKitSaveMediaFingerprintTest {
    @Test
    public void bundledProfilesCarryVerifiedSaveMediaAnchorsForRecentVersions() throws Exception {
        String bundle = BundledSymbolSchemaJson.json();
        for (long vc : new long[]{261101901L, 261102901L, 261201901L}) {
            SymbolProfile profile = SymbolSchema.select(bundle, "Test", vc);
            assertTrue("Profile invalid for " + vc, profile.valid());
            for (String path : DexKitSaveMediaFingerprint.paths()) {
                assertFalse("Empty " + path + " in " + vc, profile.string(path, "").isEmpty());
            }
            Tweaks.Toggle toggle = (Tweaks.Toggle) Tweaks.find(Tweaks.KEY_ENABLE_SAVE_MEDIA);
            assertNotNull(toggle);
            Tweaks.HookPath hookPath = toggle.hookPath(profile);
            assertFalse("Unexpected placeholder in " + vc + ": " + hookPath.path(),
                    hookPath.path().contains("<"));
        }
    }

    @Test
    public void anchorSerializationRoundTripsEverySaveMediaAnchor() {
        Map<String, String> descriptors = new LinkedHashMap<>();
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_MENU_ITEM_FACTORY_CLASS, "uf2");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_BASE_VIEWER_ARGS, "r7");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_FEED_VIEWER_RESTORE, "N7");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_BOTTOM_SHEET_CREATE, "k5");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_MENU_ITEM_FACTORY_METHOD, "a");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_STORY_SAVE, "f7");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_STORY_DIALOG, "l5");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_STORY_DIALOG_DISMISS, "c");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_STORY_CURRENT_VIEW, "h7");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_PHOTO_MODE_FIELD, "a");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_PHOTO_ALLOW_VIDEO_DOWNLOAD_FIELD, "p");
        descriptors.put(DexKitSaveMediaFingerprint.ANCHOR_ITEM_MEDIA_TYPE_FIELD, "a");

        String serialized = DexKitAnchors.serialize(descriptors);
        Map<String, String> parsed = DexKitAnchors.parse(serialized);
        assertEquals(descriptors, parsed);
    }

    @Test
    public void bindRejectsIncompleteBindings() {
        Map<String, String> incomplete = new LinkedHashMap<>();
        incomplete.put(DexKitSaveMediaFingerprint.ANCHOR_MENU_ITEM_FACTORY_CLASS, "uf2");
        try {
            DexKitSaveMediaFingerprint.bind(incomplete, getClass().getClassLoader());
            throw new AssertionError("Expected bind() to reject incomplete descriptors");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("missing save_media binding"));
        } catch (Exception unexpected) {
            throw new AssertionError("Unexpected exception", unexpected);
        }
    }
}
