package com.ez.zalopatch.xposed.features;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class InboxFeatureThemeTest {
    @Test
    public void resolvesLightPaletteFallbackInLightSystem() {
        InboxFeature.ChipBarPalette palette = InboxFeature.resolveChipBarPalette(null, false);
        assertFalse(palette.dark());
        assertEquals(InboxFeature.LIGHT_BAR_BG, palette.barBackground());
        assertEquals(InboxFeature.LIGHT_CHIP_BG, palette.chipUnselectedBackground());
        assertEquals(InboxFeature.LIGHT_CHIP_TEXT, palette.chipUnselectedText());
        assertEquals(InboxFeature.SELECTED_CHIP_BG, palette.chipSelectedBackground());
        assertEquals(InboxFeature.SELECTED_CHIP_TEXT, palette.chipSelectedText());
    }

    @Test
    public void resolvesDarkPaletteFallbackInDarkSystem() {
        InboxFeature.ChipBarPalette palette = InboxFeature.resolveChipBarPalette(null, true);
        assertTrue(palette.dark());
        assertEquals(InboxFeature.DARK_BAR_BG, palette.barBackground());
        assertEquals(InboxFeature.DARK_CHIP_BG, palette.chipUnselectedBackground());
        assertEquals(InboxFeature.DARK_CHIP_TEXT, palette.chipUnselectedText());
        assertEquals(InboxFeature.SELECTED_CHIP_BG, palette.chipSelectedBackground());
        assertEquals(InboxFeature.SELECTED_CHIP_TEXT, palette.chipSelectedText());
    }

    @Test
    public void lightZaloContainerOverridesSystemDarkMode() {
        int zaloLightSurface = 0xFFF7F8FA;
        InboxFeature.ChipBarPalette palette =
                InboxFeature.resolveChipBarPalette(zaloLightSurface, true);
        assertFalse(palette.dark());
        assertEquals(zaloLightSurface, palette.barBackground());
        assertEquals(InboxFeature.LIGHT_CHIP_BG, palette.chipUnselectedBackground());
        assertEquals(InboxFeature.LIGHT_CHIP_TEXT, palette.chipUnselectedText());
    }

    @Test
    public void darkZaloContainerOverridesSystemLightMode() {
        int zaloDarkSurface = 0xFF121212;
        InboxFeature.ChipBarPalette palette =
                InboxFeature.resolveChipBarPalette(zaloDarkSurface, false);
        assertTrue(palette.dark());
        assertEquals(zaloDarkSurface, palette.barBackground());
        assertEquals(InboxFeature.DARK_CHIP_BG, palette.chipUnselectedBackground());
        assertEquals(InboxFeature.DARK_CHIP_TEXT, palette.chipUnselectedText());
    }

    @Test
    public void resolvesLocalizedChipLabelsWithEnglishFallback() {
        assertArrayEquals(
                new String[]{"All", "Chats", "Groups", "OA", "Strangers"},
                InboxFeature.resolveChipLabels(null));
        assertArrayEquals(
                new String[]{"Tất cả", "Trò chuyện", "Nhóm", "OA", "Người lạ"},
                InboxFeature.resolveChipLabels(
                        new String[]{"Tất cả", "Trò chuyện", "Nhóm", "OA", "Người lạ"}));
        assertArrayEquals(
                new String[]{"全部", "聊天", "Groups", "OA", "Strangers"},
                InboxFeature.resolveChipLabels(new String[]{"全部", "聊天", " "}));
    }
}
