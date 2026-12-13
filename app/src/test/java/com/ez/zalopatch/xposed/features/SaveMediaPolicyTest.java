package com.ez.zalopatch.xposed.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ez.zalopatch.DexKitAnchors;
import com.ez.zalopatch.DexKitFamilyState;
import com.ez.zalopatch.DexKitSaveMediaFingerprint;
import com.ez.zalopatch.Tweaks;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class SaveMediaPolicyTest {
    @Test
    public void clearsPreventScreenshotFlagOnlyWhenEnabledAndSet() {
        assertTrue(SaveMediaPolicy.shouldClearPreventScreenshot(true, true));
        assertFalse(SaveMediaPolicy.shouldClearPreventScreenshot(true, false));
        assertFalse(SaveMediaPolicy.shouldClearPreventScreenshot(false, true));
    }

    @Test
    public void enablesDownloadPhotoFlagOnlyWhenExplicitlyDisabled() {
        assertTrue(SaveMediaPolicy.shouldEnableDownloadPhoto(true, true, false));
        assertFalse(SaveMediaPolicy.shouldEnableDownloadPhoto(true, true, true));
        assertFalse(SaveMediaPolicy.shouldEnableDownloadPhoto(true, false, false));
        assertFalse(SaveMediaPolicy.shouldEnableDownloadPhoto(false, true, false));
    }

    @Test
    public void injectsPhotoDownloadBeforeReportItemInCase6() {
        SaveMediaPolicy.MenuInjection injection = SaveMediaPolicy.menuInjection(
                true, SaveMediaPolicy.MENU_TYPE_PHOTO_VIEWFULL,
                SaveMediaPolicy.PHOTO_VIEWFULL_MODE_STANDARD,
                true, 1, false,
                Arrays.asList(24, 25, SaveMediaPolicy.MENU_ID_REPORT_PHOTO));
        assertNotNull(injection);
        assertEquals(SaveMediaPolicy.MENU_ID_PHOTO_OR_VIDEO_DOWNLOAD, injection.itemId());
        assertFalse(injection.isVideo());
        assertEquals(2, injection.insertIndex());
    }

    @Test
    public void injectsVideoDownloadForOtherUsersFeedVideoInCase6() {
        SaveMediaPolicy.MenuInjection injection = SaveMediaPolicy.menuInjection(
                true, SaveMediaPolicy.MENU_TYPE_PHOTO_VIEWFULL,
                SaveMediaPolicy.PHOTO_VIEWFULL_MODE_STANDARD,
                true, SaveMediaPolicy.MEDIA_TYPE_VIDEO, false,
                Collections.singletonList(SaveMediaPolicy.MENU_ID_REPORT_PHOTO));
        assertNotNull(injection);
        assertEquals(SaveMediaPolicy.MENU_ID_PHOTO_OR_VIDEO_DOWNLOAD, injection.itemId());
        assertTrue(injection.isVideo());
        assertEquals(0, injection.insertIndex());
    }

    @Test
    public void skipsCase6WhenDownloadAlreadyPresentOrDisabledOrNonStandard() {
        assertNull(SaveMediaPolicy.menuInjection(
                true, SaveMediaPolicy.MENU_TYPE_PHOTO_VIEWFULL,
                SaveMediaPolicy.PHOTO_VIEWFULL_MODE_STANDARD,
                true, 1, false,
                Arrays.asList(SaveMediaPolicy.MENU_ID_PHOTO_OR_VIDEO_DOWNLOAD, 22)));
        assertNull(SaveMediaPolicy.menuInjection(
                false, SaveMediaPolicy.MENU_TYPE_PHOTO_VIEWFULL,
                SaveMediaPolicy.PHOTO_VIEWFULL_MODE_STANDARD,
                true, 1, false,
                Collections.singletonList(22)));
        assertNull(SaveMediaPolicy.menuInjection(
                true, SaveMediaPolicy.MENU_TYPE_PHOTO_VIEWFULL,
                2, true, 1, false,
                Collections.singletonList(22)));
        assertNull(SaveMediaPolicy.menuInjection(
                true, SaveMediaPolicy.MENU_TYPE_PHOTO_VIEWFULL,
                SaveMediaPolicy.PHOTO_VIEWFULL_MODE_STANDARD,
                false, 1, false,
                Collections.singletonList(22)));
    }

    @Test
    public void injectsVideoPlayerDownloadInCase7WhenUrlAvailable() {
        SaveMediaPolicy.MenuInjection injection = SaveMediaPolicy.menuInjection(
                true, SaveMediaPolicy.MENU_TYPE_VIDEO_VIEWFULL,
                0, true, SaveMediaPolicy.MEDIA_TYPE_VIDEO, true,
                Collections.singletonList(29));
        assertNotNull(injection);
        assertEquals(SaveMediaPolicy.MENU_ID_VIDEO_PLAYER_DOWNLOAD, injection.itemId());
        assertTrue(injection.isVideo());
        assertEquals(0, injection.insertIndex());

        assertNull(SaveMediaPolicy.menuInjection(
                true, SaveMediaPolicy.MENU_TYPE_VIDEO_VIEWFULL,
                0, true, SaveMediaPolicy.MEDIA_TYPE_VIDEO, false,
                Collections.singletonList(29)));
        assertNull(SaveMediaPolicy.menuInjection(
                true, SaveMediaPolicy.MENU_TYPE_VIDEO_VIEWFULL,
                0, true, SaveMediaPolicy.MEDIA_TYPE_VIDEO, true,
                Arrays.asList(SaveMediaPolicy.MENU_ID_VIDEO_PLAYER_DOWNLOAD, 29)));
    }

    @Test
    public void storySaveActionGatesOnDialogTypeAndNonTextMedia() {
        assertTrue(SaveMediaPolicy.shouldAddStorySaveAction(true, 1002, 1, 1));
        assertTrue(SaveMediaPolicy.shouldAddStorySaveAction(true, 1002, 2, 1));
        assertFalse(SaveMediaPolicy.shouldAddStorySaveAction(true, 1002, 3, 1));
        assertFalse(SaveMediaPolicy.shouldAddStorySaveAction(true, 1004, 1, 1));
        assertFalse(SaveMediaPolicy.shouldAddStorySaveAction(true, 1002, 1, 2));
        assertFalse(SaveMediaPolicy.shouldAddStorySaveAction(false, 1002, 1, 1));
    }

    @Test
    public void fingerprintSchemaAndAnchorsAreRegisteredAndValidated() {
        assertTrue(DexKitFamilyState.FAMILIES.contains("save_media"));
        List<String> declared = DexKitAnchors.paths();
        for (String path : DexKitSaveMediaFingerprint.paths()) {
            assertTrue("Missing anchor in DexKitAnchors: " + path, declared.contains(path));
        }
        assertTrue(DexKitSaveMediaFingerprint.isMenuItemFactoryParamNames(Arrays.asList(
                "uf2", "int", "int", "java.lang.String", "java.lang.String",
                "boolean", "android.graphics.drawable.Drawable", "java.lang.String", "x69", "int")));
        assertFalse(DexKitSaveMediaFingerprint.isMenuItemFactoryParamNames(Arrays.asList(
                "uf2", "int", "int", "java.lang.String")));

        Tweaks.SettingDef setting = Tweaks.find(Tweaks.KEY_ENABLE_SAVE_MEDIA);
        assertNotNull(setting);
        assertEquals(Boolean.FALSE, setting.defaultValue());
    }
}
