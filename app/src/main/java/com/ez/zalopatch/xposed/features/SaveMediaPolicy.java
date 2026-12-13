package com.ez.zalopatch.xposed.features;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Pure decision logic for Save Media bundle overrides, menu injection, and story savability. */
@NullMarked
public final class SaveMediaPolicy {
    public static final int MENU_TYPE_PHOTO_VIEWFULL = 6;
    public static final int MENU_TYPE_VIDEO_VIEWFULL = 7;
    public static final int PHOTO_VIEWFULL_MODE_STANDARD = 0;
    public static final int MENU_ID_PHOTO_OR_VIDEO_DOWNLOAD = 23;
    public static final int MENU_ID_REPORT_PHOTO = 22;
    public static final int MENU_ID_VIDEO_PLAYER_DOWNLOAD = 28;
    public static final int MEDIA_TYPE_VIDEO = 2;
    public static final int STORY_DIALOG_OTHER_USER = 1002;
    public static final int STORY_TYPE_TEXT = 3;
    public static final int FACTORY_DEFAULT_MASK = 496;

    private SaveMediaPolicy() {
    }

    public record MenuInjection(int itemId, boolean isVideo, int insertIndex) {
    }

    /** True when the bundle prevents screenshots and should be cleared while save-media is enabled. */
    public static boolean shouldClearPreventScreenshot(boolean enabled, boolean currentValue) {
        return enabled && currentValue;
    }

    /** True when the bundle explicitly disables photo download and should be flipped to true. */
    public static boolean shouldEnableDownloadPhoto(boolean enabled, boolean hasKey, boolean currentValue) {
        return enabled && hasKey && !currentValue;
    }

    /**
     * Decides whether a native download menu item should be injected into {@code BottomSheetMenuView}.
     *
     * @return injection descriptor, or {@code null} when no menu item needs to be added
     */
    public static @Nullable MenuInjection menuInjection(boolean enabled,
                                                        int menuType,
                                                        int photoMode,
                                                        boolean hasItem,
                                                        int itemMediaType,
                                                        boolean allowVideoDownloadFlag,
                                                        List<Integer> existingItemIds) {
        if (!enabled) {
            return null;
        }
        if (menuType == MENU_TYPE_PHOTO_VIEWFULL) {
            if (photoMode != PHOTO_VIEWFULL_MODE_STANDARD || !hasItem) {
                return null;
            }
            if (existingItemIds.contains(MENU_ID_PHOTO_OR_VIDEO_DOWNLOAD)) {
                return null;
            }
            boolean isVideo = itemMediaType == MEDIA_TYPE_VIDEO;
            int reportIndex = existingItemIds.indexOf(MENU_ID_REPORT_PHOTO);
            int insertIndex = reportIndex >= 0 ? reportIndex : existingItemIds.size();
            return new MenuInjection(MENU_ID_PHOTO_OR_VIDEO_DOWNLOAD, isVideo, insertIndex);
        }
        if (menuType == MENU_TYPE_VIDEO_VIEWFULL) {
            if (!hasItem || !allowVideoDownloadFlag) {
                return null;
            }
            if (existingItemIds.contains(MENU_ID_VIDEO_PLAYER_DOWNLOAD)) {
                return null;
            }
            return new MenuInjection(MENU_ID_VIDEO_PLAYER_DOWNLOAD, true, 0);
        }
        return null;
    }

    /** True when a story dialog ID is the other-user context menu and the story holds savable media. */
    public static boolean shouldAddStorySaveAction(boolean enabled, int dialogId, int storyType,
                                                   int existingAdapterCount) {
        return enabled
                && dialogId == STORY_DIALOG_OTHER_USER
                && storyType != STORY_TYPE_TEXT
                && existingAdapterCount == 1;
    }
}
