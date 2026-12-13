package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitSaveMediaFingerprint;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolves save-media viewer, bottom-sheet menu, and story-save anchors via bounded DexKit queries. */
final class DexKitSaveMediaResolver {
    private static final String BUNDLE = "android.os.Bundle";
    private static final String BASE_BUNDLE_GET_BOOLEAN =
            "Landroid/os/BaseBundle;->getBoolean(Ljava/lang/String;Z)Z";
    private static final String LOOPER_MY_LOOPER = "Landroid/os/Looper;->myLooper()Landroid/os/Looper;";
    private static final String HANDLER_POST = "Landroid/os/Handler;->post(Ljava/lang/Runnable;)Z";

    private DexKitSaveMediaResolver() {
    }

    static Map<String, String> resolve(DexKitScanTransport.HostIdentity host,
                                       Map<String, String> diagnostics) throws Exception {
        Map<String, String> resolved = new LinkedHashMap<>();
        DexKitBridgeRunner.RawHit baseViewerArgs = only(query(host, new DexKitBridgeRunner.MethodSpec(
                "save_media.base_viewer_args", DexKitSaveMediaFingerprint.BASE_IMAGE_VIEWER, "void", 1)
                .params(Collections.singletonList(BUNDLE))
                .details(false)
                .string(DexKitSaveMediaFingerprint.LITERAL_ENABLE_DOWNLOAD)), "base_viewer_args");

        DexKitBridgeRunner.RawHit feedViewerRestore = only(query(host, new DexKitBridgeRunner.MethodSpec(
                "save_media.feed_viewer_restore", DexKitSaveMediaFingerprint.FEED_IMAGE_VIEWER, "void", 1)
                .params(Collections.singletonList(BUNDLE))
                .details(false)
                .strings(Arrays.asList(
                        DexKitSaveMediaFingerprint.LITERAL_PREVENT_SCREENSHOT,
                        DexKitSaveMediaFingerprint.LITERAL_PUSH_FEED_AVATAR))
                .invoke(BASE_BUNDLE_GET_BOOLEAN)), "feed_viewer_restore");

        DexKitBridgeRunner.RawHit bottomSheetCreate = only(query(host, new DexKitBridgeRunner.MethodSpec(
                "save_media.bottom_sheet_create", DexKitSaveMediaFingerprint.BOTTOM_SHEET_MENU_VIEW, "void", 1)
                .params(Collections.singletonList(BUNDLE))
                .details(true)
                .string(DexKitSaveMediaFingerprint.LITERAL_BUNDLE_DATA)), "bottom_sheet_create");

        Map<String, DexKitBridgeRunner.RawHit> factoryCandidates = new LinkedHashMap<>();
        for (DexKitBridgeRunner.RawHit hit : bottomSheetCreate.invoked) {
            if (hit.isStatic
                    && DexKitSaveMediaFingerprint.isMenuItemFactoryParamNames(hit.paramTypeNames)
                    && hit.className.equals(hit.paramTypeNames.get(0))) {
                factoryCandidates.put(hit.className + "#" + hit.methodName, hit);
            }
        }
        DexKitBridgeRunner.RawHit menuItemFactory = only(
                new ArrayList<>(factoryCandidates.values()), "menu_item_factory");

        DexKitBridgeRunner.RawHit storySave = only(query(host, new DexKitBridgeRunner.MethodSpec(
                "save_media.story_save", DexKitSaveMediaFingerprint.STORY_DETAILS_VIEW, "void", 1)
                .details(false)
                .string(DexKitSaveMediaFingerprint.LITERAL_ARCHIVE_STORY_DOWNLOAD)), "story_save");

        ClassLoader loader = host.loader;
        Class<?> photoViewfullClass = Class.forName(
                DexKitSaveMediaFingerprint.PHOTO_VIEWFULL_DATA, false, loader);
        Class<?> itemAlbumClass = Class.forName(
                DexKitSaveMediaFingerprint.ITEM_ALBUM_MOBILE, false, loader);
        String photoModeField = uniqueUsedField(
                query(host, new DexKitBridgeRunner.MethodSpec(
                        "save_media.photo_mode_field",
                        DexKitSaveMediaFingerprint.FEED_IMAGE_VIEWER, "void", 0)
                        .details(false)),
                photoViewfullClass, int.class, "photo_mode_field");
        DexKitBridgeRunner.RawHit videoMenuMethod = only(query(host, new DexKitBridgeRunner.MethodSpec(
                "save_media.photo_allow_video_download_field",
                DexKitSaveMediaFingerprint.FEED_MINIMIZABLE_VIDEO_PLAYER_VIEW, "void", 0)
                .strings(Arrays.asList(
                        DexKitSaveMediaFingerprint.LITERAL_BOTTOM_SHEET_TYPE,
                        DexKitSaveMediaFingerprint.LITERAL_BUNDLE_DATA))
                .details(false)), "video_menu_method");
        String photoAllowVideoDownloadField = uniqueUsedField(
                Collections.singletonList(videoMenuMethod),
                photoViewfullClass, boolean.class, "photo_allow_video_download_field");
        DexKitBridgeRunner.RawHit itemIsValid = only(query(host, new DexKitBridgeRunner.MethodSpec(
                "save_media.item_media_type_field",
                DexKitSaveMediaFingerprint.ITEM_ALBUM_MOBILE, "boolean", 0)
                .name("isValid")
                .details(false)), "item_is_valid");
        String itemMediaTypeField = uniqueUsedField(
                Collections.singletonList(itemIsValid),
                itemAlbumClass, int.class, "item_media_type_field");

        Class<?> storyViewClass = Class.forName(DexKitSaveMediaFingerprint.STORY_DETAILS_VIEW, false, loader);
        Class<?> baseStoryItemViewClass = Class.forName(DexKitSaveMediaFingerprint.BASE_STORY_ITEM_VIEW, false, loader);
        Class<?> keyEventCallbackClass = Class.forName("android.view.KeyEvent$Callback", false, loader);

        Method storyDialogMethod = only(findStoryDialogMethods(storyViewClass, keyEventCallbackClass), "story_dialog");
        Method storyCurrentViewMethod = only(findStoryCurrentViewMethods(storyViewClass, baseStoryItemViewClass),
                "story_current_view");

        DexKitBridgeRunner.RawHit storyDialogDismiss = only(query(host, new DexKitBridgeRunner.MethodSpec(
                "save_media.story_dialog_dismiss", storyDialogMethod.getReturnType().getName(), "void", 0)
                .details(false)
                .invoke(LOOPER_MY_LOOPER, HANDLER_POST)), "story_dialog_dismiss");

        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_BASE_VIEWER_ARGS, baseViewerArgs.methodName);
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_FEED_VIEWER_RESTORE, feedViewerRestore.methodName);
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_BOTTOM_SHEET_CREATE, bottomSheetCreate.methodName);
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_MENU_ITEM_FACTORY_CLASS, menuItemFactory.className);
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_MENU_ITEM_FACTORY_METHOD, menuItemFactory.methodName);
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_STORY_SAVE, storySave.methodName);
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_STORY_DIALOG, storyDialogMethod.getName());
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_STORY_DIALOG_DISMISS, storyDialogDismiss.methodName);
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_STORY_CURRENT_VIEW, storyCurrentViewMethod.getName());
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_PHOTO_MODE_FIELD, photoModeField);
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_PHOTO_ALLOW_VIDEO_DOWNLOAD_FIELD,
                photoAllowVideoDownloadField);
        resolved.put(DexKitSaveMediaFingerprint.ANCHOR_ITEM_MEDIA_TYPE_FIELD, itemMediaTypeField);

        DexKitSaveMediaFingerprint.bind(resolved, loader);
        diagnostics.put(DexKitSaveMediaFingerprint.PREFIX + "state", "resolved");
        return resolved;
    }

    private static List<Method> findStoryDialogMethods(Class<?> storyViewClass, Class<?> keyEventCallbackClass) {
        List<Method> matches = new ArrayList<>();
        for (Method m : storyViewClass.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || Modifier.isAbstract(m.getModifiers())) {
                continue;
            }
            Class<?>[] params = m.getParameterTypes();
            if (params.length == 1 && params[0] == int.class
                    && keyEventCallbackClass.isAssignableFrom(m.getReturnType())) {
                matches.add(m);
            }
        }
        return matches;
    }

    private static List<Method> findStoryCurrentViewMethods(Class<?> storyViewClass,
                                                            Class<?> baseStoryItemViewClass) {
        List<Method> matches = new ArrayList<>();
        for (Method m : storyViewClass.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || Modifier.isAbstract(m.getModifiers())) {
                continue;
            }
            if (m.getParameterTypes().length == 0 && m.getReturnType() == baseStoryItemViewClass) {
                matches.add(m);
            }
        }
        return matches;
    }

    private static String uniqueUsedField(List<DexKitBridgeRunner.RawHit> hits,
                                          Class<?> owner, Class<?> expectedType, String label) {
        java.util.LinkedHashSet<String> matched = new java.util.LinkedHashSet<>();
        String ownerPrefix = owner.getName() + "#";
        for (DexKitBridgeRunner.RawHit hit : hits) {
            if (hit == null || hit.usedFields == null) {
                continue;
            }
            for (String ref : hit.usedFields) {
                if (ref == null || !ref.startsWith(ownerPrefix)) {
                    continue;
                }
                String fieldName = ref.substring(ownerPrefix.length());
                try {
                    java.lang.reflect.Field f = owner.getDeclaredField(fieldName);
                    if (!Modifier.isStatic(f.getModifiers()) && f.getType() == expectedType) {
                        matched.add(fieldName);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return only(new ArrayList<>(matched), label);
    }

    private static List<DexKitBridgeRunner.RawHit> query(DexKitScanTransport.HostIdentity host,
                                                         DexKitBridgeRunner.MethodSpec spec) {
        DexKitBridgeRunner.QueryResult result = DexKitBridgeRunner.scanMethods(
                host.sourceDir, Arrays.asList(spec)).get(spec.id);
        if (result == null || !result.error.isEmpty() || result.matchCount != result.hits.size()) {
            throw new IllegalStateException("save_media_query_error");
        }
        if (result.matchCount > 64) {
            throw new IllegalArgumentException("ambiguous_" + spec.id);
        }
        return result.hits;
    }

    private static <T> T only(List<T> items, String label) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("no_" + label);
        }
        if (items.size() > 1) {
            throw new IllegalArgumentException("ambiguous_" + label);
        }
        return items.get(0);
    }
}
