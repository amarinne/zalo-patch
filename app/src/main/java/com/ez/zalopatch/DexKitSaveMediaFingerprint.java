package com.ez.zalopatch;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Semantic DexKit fingerprint and live preflight for native save-media surfaces:
 * avatar/cover viewer restrictions, feed/avatar/cover bottom-sheet menus, and story saving.
 */
public final class DexKitSaveMediaFingerprint {
    public static final String PREFIX = "symbols.save_media.";
    public static final String BASE_IMAGE_VIEWER = "com.zing.zalo.ui.imageviewer.BaseImageViewer";
    public static final String FEED_IMAGE_VIEWER =
            "com.zing.zalo.social.presentation.view_full.photo.FeedImageViewer";
    public static final String FEED_MINIMIZABLE_VIDEO_PLAYER_VIEW =
            "com.zing.zalo.social.presentation.view_full.video.FeedMinimizableVideoPlayerView";
    public static final String BOTTOM_SHEET_MENU_VIEW =
            "com.zing.zalo.social.features.menu_feed.BottomSheetMenuView";
    public static final String BOTTOM_SHEET_BUNDLE_DATA =
            "com.zing.zalo.social.features.menu_feed.model.BottomSheetMenuBundleData";
    public static final String PHOTO_VIEWFULL_DATA =
            "com.zing.zalo.social.features.menu_feed.model.BottomSheetMenuBundleDataPhotoViewfull";
    public static final String ITEM_ALBUM_MOBILE = "com.zing.zalo.control.ItemAlbumMobile";
    public static final String STORY_DETAILS_VIEW =
            "com.zing.zalo.social.features.story.main.ui.StoryDetailsView";
    public static final String BASE_STORY_ITEM_VIEW =
            "com.zing.zalo.social.features.story.main.ui.component.BaseStoryItemView";

    public static final String ANCHOR_BASE_VIEWER_ARGS = PREFIX + "base_viewer_args_method";
    public static final String ANCHOR_FEED_VIEWER_RESTORE = PREFIX + "feed_viewer_restore_method";
    public static final String ANCHOR_BOTTOM_SHEET_CREATE = PREFIX + "bottom_sheet_create_method";
    public static final String ANCHOR_MENU_ITEM_FACTORY_CLASS = PREFIX + "menu_item_factory_class";
    public static final String ANCHOR_MENU_ITEM_FACTORY_METHOD = PREFIX + "menu_item_factory_method";
    public static final String ANCHOR_STORY_SAVE = PREFIX + "story_save_method";
    public static final String ANCHOR_STORY_DIALOG = PREFIX + "story_dialog_method";
    public static final String ANCHOR_STORY_DIALOG_DISMISS = PREFIX + "story_dialog_dismiss_method";
    public static final String ANCHOR_STORY_CURRENT_VIEW = PREFIX + "story_current_view_method";
    public static final String ANCHOR_PHOTO_MODE_FIELD = PREFIX + "photo_mode_field";
    public static final String ANCHOR_PHOTO_ALLOW_VIDEO_DOWNLOAD_FIELD =
            PREFIX + "photo_allow_video_download_field";
    public static final String ANCHOR_ITEM_MEDIA_TYPE_FIELD = PREFIX + "item_media_type_field";

    public static final String LITERAL_ENABLE_DOWNLOAD = "EXTRA_BOL_ENABLE_DOWNLOAD_PHOTO";
    public static final String LITERAL_PREVENT_SCREENSHOT = "EXTRA_SHOULD_PREVENT_SCREENSHOT";
    public static final String LITERAL_PUSH_FEED_AVATAR = "BOL_EXTRA_PUSH_FEED_AVATAR";
    public static final String LITERAL_BUNDLE_DATA = "EXTRA_BUNDLE_DATA";
    public static final String LITERAL_BOTTOM_SHEET_TYPE = "EXTRA_BOTTOM_SHEET_TYPE";
    public static final String LITERAL_ARCHIVE_STORY_DOWNLOAD = "archive_story_download";

    public static final List<String> CLASSES = Collections.unmodifiableList(Arrays.asList(
            "menu_item_factory_class"));
    public static final List<String> METHODS = Collections.unmodifiableList(Arrays.asList(
            "base_viewer_args_method",
            "feed_viewer_restore_method",
            "bottom_sheet_create_method",
            "menu_item_factory_method",
            "story_save_method",
            "story_dialog_method",
            "story_dialog_dismiss_method",
            "story_current_view_method"));
    public static final List<String> FIELDS = Collections.unmodifiableList(Arrays.asList(
            "photo_mode_field",
            "photo_allow_video_download_field",
            "item_media_type_field"));

    private DexKitSaveMediaFingerprint() {
    }

    public static List<String> paths() {
        ArrayList<String> result = new ArrayList<>(CLASSES.size() + METHODS.size() + FIELDS.size());
        for (String name : CLASSES) {
            result.add(PREFIX + name);
        }
        for (String name : METHODS) {
            result.add(PREFIX + name);
        }
        for (String name : FIELDS) {
            result.add(PREFIX + name);
        }
        return Collections.unmodifiableList(result);
    }

    public static boolean isMenuItemFactoryShape(Class<?> owner, Method method) {
        if (owner == null || method == null || !Modifier.isStatic(method.getModifiers())) {
            return false;
        }
        Class<?>[] p = method.getParameterTypes();
        return p.length == 10
                && p[0] == owner
                && p[1] == int.class
                && p[2] == int.class
                && p[3] == String.class
                && p[4] == String.class
                && p[5] == boolean.class
                && "android.graphics.drawable.Drawable".equals(p[6].getName())
                && p[7] == String.class
                && p[9] == int.class
                && !method.getReturnType().isPrimitive()
                && method.getReturnType() != Object.class;
    }

    public static boolean isMenuItemFactoryParamNames(List<String> paramTypes) {
        return paramTypes != null
                && paramTypes.size() == 10
                && "int".equals(paramTypes.get(1))
                && "int".equals(paramTypes.get(2))
                && "java.lang.String".equals(paramTypes.get(3))
                && "java.lang.String".equals(paramTypes.get(4))
                && "boolean".equals(paramTypes.get(5))
                && "android.graphics.drawable.Drawable".equals(paramTypes.get(6))
                && "java.lang.String".equals(paramTypes.get(7))
                && "int".equals(paramTypes.get(9));
    }

    /** Loader-specific structural preflight shared by exact profiles and DexKit overlays. */
    public static Binding bind(Map<String, String> symbols, ClassLoader loader) throws Exception {
        for (String path : paths()) {
            String value = symbols == null ? null : symbols.get(path);
            if (value == null || value.isEmpty()) {
                throw new IllegalArgumentException("missing save_media binding: " + path);
            }
        }
        Class<?> bundleClass = Class.forName("android.os.Bundle", false, loader);
        Class<?> keyEventCallback = Class.forName("android.view.KeyEvent$Callback", false, loader);
        Class<?> baseViewer = Class.forName(BASE_IMAGE_VIEWER, false, loader);
        Class<?> feedViewer = Class.forName(FEED_IMAGE_VIEWER, false, loader);
        Class<?> menuView = Class.forName(BOTTOM_SHEET_MENU_VIEW, false, loader);
        Class<?> bundleDataClass = Class.forName(BOTTOM_SHEET_BUNDLE_DATA, false, loader);
        Class<?> photoViewfullClass = Class.forName(PHOTO_VIEWFULL_DATA, false, loader);
        Class<?> itemAlbumClass = Class.forName(ITEM_ALBUM_MOBILE, false, loader);
        Class<?> storyView = Class.forName(STORY_DETAILS_VIEW, false, loader);
        Class<?> baseStoryItemView = Class.forName(BASE_STORY_ITEM_VIEW, false, loader);

        Method baseViewerArgs = instanceMethod(baseViewer,
                symbols.get(ANCHOR_BASE_VIEWER_ARGS), void.class, bundleClass);
        Method feedViewerArgs = instanceMethod(feedViewer,
                symbols.get(ANCHOR_BASE_VIEWER_ARGS), void.class, bundleClass);
        Method feedViewerRestore = instanceMethod(feedViewer,
                symbols.get(ANCHOR_FEED_VIEWER_RESTORE), void.class, bundleClass);

        Method bottomSheetCreate = instanceMethod(menuView,
                symbols.get(ANCHOR_BOTTOM_SHEET_CREATE), void.class, bundleClass);
        Method presenterGetter = uniqueDefaultPackageZeroArg(menuView);
        Class<?> presenterClass = presenterGetter.getReturnType();
        Field presenterBundleData = uniqueFieldOfType(presenterClass, bundleDataClass);
        Field presenterMenuItems = uniqueFieldAssignableTo(presenterClass, List.class);
        Field bundleTypeField = uniquePrimitiveField(bundleDataClass, int.class);
        Field bundlePhotoDataField = uniqueFieldOfType(bundleDataClass, photoViewfullClass);
        Field photoItemField = uniqueFieldOfType(photoViewfullClass, itemAlbumClass);
        Field photoModeField = namedFieldOfType(photoViewfullClass,
                symbols.get(ANCHOR_PHOTO_MODE_FIELD), int.class);
        Field photoAllowVideoDownloadField = namedFieldOfType(photoViewfullClass,
                symbols.get(ANCHOR_PHOTO_ALLOW_VIDEO_DOWNLOAD_FIELD), boolean.class);
        Field itemMediaTypeField = namedFieldOfType(itemAlbumClass,
                symbols.get(ANCHOR_ITEM_MEDIA_TYPE_FIELD), int.class);

        Class<?> factoryClass = Class.forName(symbols.get(ANCHOR_MENU_ITEM_FACTORY_CLASS), false, loader);
        Method factoryMethod = findFactoryMethod(factoryClass, symbols.get(ANCHOR_MENU_ITEM_FACTORY_METHOD));
        Class<?> menuItemClass = factoryMethod.getReturnType();
        Field companionField = factoryCompanionField(menuItemClass, factoryClass);
        Field menuItemIdField = uniqueMutableIntFieldInHierarchy(menuItemClass);

        Method lastStoryItemGetter = baseStoryItemView.getDeclaredMethod("getLastBindStoryItem");
        if (Modifier.isStatic(lastStoryItemGetter.getModifiers())
                || lastStoryItemGetter.getReturnType().isPrimitive()) {
            throw new IllegalArgumentException("BaseStoryItemView#getLastBindStoryItem shape changed");
        }
        lastStoryItemGetter.setAccessible(true);
        Class<?> storyItemClass = lastStoryItemGetter.getReturnType();

        Method storySave = instanceMethod(storyView,
                symbols.get(ANCHOR_STORY_SAVE), void.class, storyItemClass);
        Method storyDialog = instanceMethod(storyView,
                symbols.get(ANCHOR_STORY_DIALOG), null, int.class);
        if (!keyEventCallback.isAssignableFrom(storyDialog.getReturnType())) {
            throw new IllegalArgumentException("story dialog return type changed");
        }
        Method storyDialogDismiss = instanceMethod(storyDialog.getReturnType(),
                symbols.get(ANCHOR_STORY_DIALOG_DISMISS), void.class);
        Method storyCurrentView = instanceMethod(storyView,
                symbols.get(ANCHOR_STORY_CURRENT_VIEW), baseStoryItemView);

        return new Binding(
                baseViewerArgs, feedViewerArgs, feedViewerRestore,
                bottomSheetCreate, presenterGetter, presenterBundleData, presenterMenuItems,
                bundleTypeField, bundlePhotoDataField, photoItemField, photoModeField,
                photoAllowVideoDownloadField, itemMediaTypeField,
                factoryMethod, companionField, menuItemIdField,
                storySave, storyDialog, storyDialogDismiss, storyCurrentView, lastStoryItemGetter);
    }

    private static Method instanceMethod(Class<?> owner, String name, Class<?> returnType,
                                         Class<?>... params) throws Exception {
        Method method = owner.getDeclaredMethod(name, params);
        if (Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers())) {
            throw new IllegalArgumentException(owner.getName() + "#" + name + " modifiers changed");
        }
        if (returnType != null && method.getReturnType() != returnType) {
            throw new IllegalArgumentException(owner.getName() + "#" + name + " return type changed");
        }
        method.setAccessible(true);
        return method;
    }

    private static Method uniqueDefaultPackageZeroArg(Class<?> owner) {
        Method found = null;
        for (Method m : owner.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || m.getParameterTypes().length != 0) {
                continue;
            }
            Class<?> ret = m.getReturnType();
            if (ret.isPrimitive() || ret.isArray()) {
                continue;
            }
            if (ret.getName().indexOf('.') >= 0) {
                continue;
            }
            if (found != null) {
                throw new IllegalArgumentException(owner.getName() + " zero-arg presenter getter ambiguous");
            }
            found = m;
        }
        if (found == null) {
            throw new IllegalArgumentException(owner.getName() + " zero-arg presenter getter missing");
        }
        found.setAccessible(true);
        return found;
    }

    private static Field uniqueFieldOfType(Class<?> owner, Class<?> type) {
        Field found = null;
        for (Field f : owner.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != type) {
                continue;
            }
            if (found != null) {
                throw new IllegalArgumentException(owner.getName() + " field of type " + type.getName() + " ambiguous");
            }
            found = f;
        }
        if (found == null) {
            throw new IllegalArgumentException(owner.getName() + " field of type " + type.getName() + " missing");
        }
        found.setAccessible(true);
        return found;
    }

    private static Field uniqueFieldAssignableTo(Class<?> owner, Class<?> superType) {
        Field found = null;
        for (Field f : owner.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || !superType.isAssignableFrom(f.getType())) {
                continue;
            }
            if (found != null) {
                throw new IllegalArgumentException(owner.getName() + " field assignable to "
                        + superType.getName() + " ambiguous");
            }
            found = f;
        }
        if (found == null) {
            throw new IllegalArgumentException(owner.getName() + " field assignable to "
                    + superType.getName() + " missing");
        }
        found.setAccessible(true);
        return found;
    }

    private static Field uniquePrimitiveField(Class<?> owner, Class<?> primitiveType) {
        Field found = null;
        for (Field f : owner.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != primitiveType) {
                continue;
            }
            if (found != null) {
                throw new IllegalArgumentException(owner.getName() + " primitive field "
                        + primitiveType.getName() + " ambiguous");
            }
            found = f;
        }
        if (found == null) {
            throw new IllegalArgumentException(owner.getName() + " primitive field "
                    + primitiveType.getName() + " missing");
        }
        found.setAccessible(true);
        return found;
    }

    private static Field namedFieldOfType(Class<?> owner, String name, Class<?> type) throws Exception {
        Field field = owner.getDeclaredField(name);
        if (Modifier.isStatic(field.getModifiers()) || field.getType() != type) {
            throw new IllegalArgumentException(owner.getName() + "#" + name + " shape changed");
        }
        field.setAccessible(true);
        return field;
    }

    private static Method findFactoryMethod(Class<?> factoryClass, String methodName) {
        Method found = null;
        for (Method m : factoryClass.getDeclaredMethods()) {
            if (methodName.equals(m.getName()) && isMenuItemFactoryShape(factoryClass, m)) {
                if (found != null) {
                    throw new IllegalArgumentException("menu item factory method ambiguous");
                }
                found = m;
            }
        }
        if (found == null) {
            throw new IllegalArgumentException("menu item factory method missing: "
                    + factoryClass.getName() + "#" + methodName);
        }
        found.setAccessible(true);
        return found;
    }

    private static Field factoryCompanionField(Class<?> itemClass, Class<?> factoryClass) {
        Field found = null;
        for (Field f : itemClass.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != factoryClass) {
                continue;
            }
            if (found != null) {
                throw new IllegalArgumentException("menu item companion field ambiguous");
            }
            found = f;
        }
        if (found == null) {
            throw new IllegalArgumentException("menu item companion field missing on " + itemClass.getName());
        }
        found.setAccessible(true);
        return found;
    }

    private static Field uniqueMutableIntFieldInHierarchy(Class<?> itemClass) {
        Class<?> base = itemClass.getSuperclass();
        if (base == null || base == Object.class) {
            throw new IllegalArgumentException("menu item superclass missing");
        }
        Field found = null;
        for (Field f : base.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || Modifier.isFinal(f.getModifiers())
                    || f.getType() != int.class) {
                continue;
            }
            if (found != null) {
                throw new IllegalArgumentException("menu item id field ambiguous on " + base.getName());
            }
            found = f;
        }
        if (found == null) {
            throw new IllegalArgumentException("menu item id field missing on " + base.getName());
        }
        found.setAccessible(true);
        return found;
    }

    public static final class Binding {
        public final Method baseViewerArgs;
        public final Method feedViewerArgs;
        public final Method feedViewerRestore;
        public final Method bottomSheetCreate;
        public final Method presenterGetter;
        public final Field presenterBundleData;
        public final Field presenterMenuItems;
        public final Field bundleTypeField;
        public final Field bundlePhotoDataField;
        public final Field photoItemField;
        public final Field photoModeField;
        public final Field photoAllowVideoDownloadField;
        public final Field itemMediaTypeField;
        public final Method factoryMethod;
        public final Field companionField;
        public final Field menuItemIdField;
        public final Method storySave;
        public final Method storyDialog;
        public final Method storyDialogDismiss;
        public final Method storyCurrentView;
        public final Method lastStoryItemGetter;

        Binding(Method baseViewerArgs, Method feedViewerArgs, Method feedViewerRestore,
                Method bottomSheetCreate, Method presenterGetter, Field presenterBundleData,
                Field presenterMenuItems, Field bundleTypeField, Field bundlePhotoDataField,
                Field photoItemField, Field photoModeField, Field photoAllowVideoDownloadField,
                Field itemMediaTypeField, Method factoryMethod, Field companionField,
                Field menuItemIdField, Method storySave, Method storyDialog,
                Method storyDialogDismiss, Method storyCurrentView, Method lastStoryItemGetter) {
            this.baseViewerArgs = baseViewerArgs;
            this.feedViewerArgs = feedViewerArgs;
            this.feedViewerRestore = feedViewerRestore;
            this.bottomSheetCreate = bottomSheetCreate;
            this.presenterGetter = presenterGetter;
            this.presenterBundleData = presenterBundleData;
            this.presenterMenuItems = presenterMenuItems;
            this.bundleTypeField = bundleTypeField;
            this.bundlePhotoDataField = bundlePhotoDataField;
            this.photoItemField = photoItemField;
            this.photoModeField = photoModeField;
            this.photoAllowVideoDownloadField = photoAllowVideoDownloadField;
            this.itemMediaTypeField = itemMediaTypeField;
            this.factoryMethod = factoryMethod;
            this.companionField = companionField;
            this.menuItemIdField = menuItemIdField;
            this.storySave = storySave;
            this.storyDialog = storyDialog;
            this.storyDialogDismiss = storyDialogDismiss;
            this.storyCurrentView = storyCurrentView;
            this.lastStoryItemGetter = lastStoryItemGetter;
        }
    }
}
