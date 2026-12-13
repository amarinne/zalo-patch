package com.ez.zalopatch.xposed.features;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListAdapter;
import android.widget.ListView;

import com.ez.zalopatch.DexKitSaveMediaFingerprint;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.SymbolProfile;
import com.ez.zalopatch.SymbolSchema;
import com.ez.zalopatch.Tweaks;
import com.ez.zalopatch.xposed.core.Feature;
import com.ez.zalopatch.xposed.core.SelfCheckRegistry;
import com.ez.zalopatch.xposed.core.XpHooks;
import com.ez.zalopatch.xposed.core.XpLog;

import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Restores native "Save photo/video" options on restricted profile avatars, covers,
 * feed photos/videos, and other users' stories, and removes FLAG_SECURE on avatar/cover viewers.
 */
public final class SaveMediaFeature extends Feature {
    public static final String FEATURE_VIEWER = Tweaks.KEY_ENABLE_SAVE_MEDIA + ".viewer";
    public static final String FEATURE_MENU = Tweaks.KEY_ENABLE_SAVE_MEDIA + ".menu";
    public static final String FEATURE_STORY = Tweaks.KEY_ENABLE_SAVE_MEDIA + ".story";

    private final boolean ready;
    private final String preflightError;

    public SaveMediaFeature(ClassLoader classLoader, boolean ready, String preflightError) {
        super(classLoader);
        this.ready = ready;
        this.preflightError = preflightError == null ? "" : preflightError;
    }

    @Override
    public String getFeatureName() {
        return "SaveMedia";
    }

    @Override
    public void doHook() {
        if (!HookConfig.isEnabled(Tweaks.KEY_ENABLE_SAVE_MEDIA)) {
            SelfCheckRegistry.markDisabled(FEATURE_VIEWER, "viewer screenshot and download flags");
            SelfCheckRegistry.markDisabled(FEATURE_MENU, "profile and feed media save menu");
            SelfCheckRegistry.markDisabled(FEATURE_STORY, "story viewer save action");
            return;
        }
        if (!ready) {
            String reason = preflightError.isEmpty()
                    ? "save_media bindings require exact profile or current-host DexKit discovery"
                    : preflightError;
            SelfCheckRegistry.markStale(FEATURE_VIEWER, "structural preflight", reason);
            SelfCheckRegistry.markStale(FEATURE_MENU, "structural preflight", reason);
            SelfCheckRegistry.markStale(FEATURE_STORY, "structural preflight", reason);
            return;
        }
        SymbolProfile schema = SymbolSchema.activeForHooks(HookConfig.resolveModuleContextForHooks());
        Map<String, String> descriptors = new LinkedHashMap<>();
        for (String path : DexKitSaveMediaFingerprint.paths()) {
            descriptors.put(path, schema.string(path, ""));
        }
        DexKitSaveMediaFingerprint.Binding binding;
        try {
            binding = DexKitSaveMediaFingerprint.bind(descriptors, classLoader);
        } catch (Throwable throwable) {
            String reason = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
            SelfCheckRegistry.markStale(FEATURE_VIEWER, "save_media preflight", reason);
            SelfCheckRegistry.markStale(FEATURE_MENU, "save_media preflight", reason);
            SelfCheckRegistry.markStale(FEATURE_STORY, "save_media preflight", reason);
            return;
        }

        hookViewer(binding, schema.source);
        hookBottomSheetMenu(binding, schema.source);
        hookStoryViewer(binding, schema.source);
    }

    private void hookViewer(DexKitSaveMediaFingerprint.Binding binding, String source) {
        String target = "source=" + source + " BaseImageViewer/FeedImageViewer#"
                + binding.baseViewerArgs.getName() + "/" + binding.feedViewerRestore.getName();
        runGuarded("save media viewer", FEATURE_VIEWER, target, () -> {
            XpHooks.Before bundleFixer = new XpHooks.Before() {
                @Override
                public void before(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(Tweaks.KEY_ENABLE_SAVE_MEDIA)
                            || param.args == null || param.args.length < 1
                            || !(param.args[0] instanceof Bundle bundle)) {
                        return;
                    }
                    boolean changed = false;
                    if (SaveMediaPolicy.shouldClearPreventScreenshot(
                            true, bundle.getBoolean(DexKitSaveMediaFingerprint.LITERAL_PREVENT_SCREENSHOT, false))) {
                        bundle.putBoolean(DexKitSaveMediaFingerprint.LITERAL_PREVENT_SCREENSHOT, false);
                        changed = true;
                    }
                    if (SaveMediaPolicy.shouldEnableDownloadPhoto(
                            true,
                            bundle.containsKey(DexKitSaveMediaFingerprint.LITERAL_ENABLE_DOWNLOAD),
                            bundle.getBoolean(DexKitSaveMediaFingerprint.LITERAL_ENABLE_DOWNLOAD, true))) {
                        bundle.putBoolean(DexKitSaveMediaFingerprint.LITERAL_ENABLE_DOWNLOAD, true);
                        changed = true;
                    }
                    if (changed) {
                        SelfCheckRegistry.incrementHit(FEATURE_VIEWER,
                                param.thisObject != null ? param.thisObject.getClass().getSimpleName() : "ImageViewer",
                                "viewer download and screenshot enabled");
                    }
                }
            };
            XpHooks.hookMethod(FEATURE_VIEWER, binding.baseViewerArgs, bundleFixer);
            XpHooks.hookMethod(FEATURE_VIEWER, binding.feedViewerArgs, bundleFixer);
            XpHooks.hookMethod(FEATURE_VIEWER, binding.feedViewerRestore, bundleFixer);
            SelfCheckRegistry.markInstalled(FEATURE_VIEWER, target, 3);
        });
    }

    private void hookBottomSheetMenu(DexKitSaveMediaFingerprint.Binding binding, String source) {
        String target = "source=" + source + " BottomSheetMenuView#"
                + binding.bottomSheetCreate.getName();
        runGuarded("save media menu", FEATURE_MENU, target, () -> {
            XpHooks.hookMethod(FEATURE_MENU, binding.bottomSheetCreate, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(Tweaks.KEY_ENABLE_SAVE_MEDIA)
                            || param.hasThrowable() || param.thisObject == null) {
                        return;
                    }
                    try {
                        maybeInjectDownloadMenuItem(param.thisObject, binding);
                    } catch (Throwable throwable) {
                        XpLog.e("ZaloPatch: save-media menu injection failed", throwable);
                    }
                }
            });
            SelfCheckRegistry.markInstalled(FEATURE_MENU, target, 1);
        });
    }

    @SuppressWarnings("unchecked")
    private static void maybeInjectDownloadMenuItem(Object menuView,
                                                    DexKitSaveMediaFingerprint.Binding binding) throws Throwable {
        Object presenter = binding.presenterGetter.invoke(menuView);
        if (presenter == null) {
            return;
        }
        Object bundleData = binding.presenterBundleData.get(presenter);
        Object rawItems = binding.presenterMenuItems.get(presenter);
        if (bundleData == null || !(rawItems instanceof List<?> rawList)) {
            return;
        }
        Object photoData = binding.bundlePhotoDataField.get(bundleData);
        if (photoData == null) {
            return;
        }
        int menuType = binding.bundleTypeField.getInt(bundleData);
        int photoMode = binding.photoModeField.getInt(photoData);
        Object itemAlbum = binding.photoItemField.get(photoData);
        int itemMediaType = itemAlbum != null ? binding.itemMediaTypeField.getInt(itemAlbum) : 0;
        boolean allowVideoFlag = binding.photoAllowVideoDownloadField.getBoolean(photoData);

        List<Integer> existingIds = new ArrayList<>(rawList.size());
        for (Object entry : rawList) {
            if (entry != null && binding.menuItemIdField.getDeclaringClass().isInstance(entry)) {
                existingIds.add(binding.menuItemIdField.getInt(entry));
            }
        }
        SaveMediaPolicy.MenuInjection injection = SaveMediaPolicy.menuInjection(
                true, menuType, photoMode, itemAlbum != null, itemMediaType, allowVideoFlag, existingIds);
        if (injection == null) {
            return;
        }
        Context context = resolveHostContext(menuView);
        if (context == null) {
            return;
        }
        String pkg = context.getPackageName();
        int iconRes = context.getResources().getIdentifier("ic_bottom_sheet_menu_download", "drawable", pkg);
        String labelName = injection.isVideo()
                ? "str_bottom_sheet_menu_video_download"
                : "str_bottom_sheet_menu_photo_download";
        int labelRes = context.getResources().getIdentifier(labelName, "string", pkg);
        if (iconRes == 0 || labelRes == 0) {
            return;
        }
        String label = context.getString(labelRes);
        Object companion = binding.companionField.get(null);
        if (companion == null) {
            return;
        }
        Object item = binding.factoryMethod.invoke(null,
                companion, injection.itemId(), iconRes, label,
                null, Boolean.FALSE, null, null, null, SaveMediaPolicy.FACTORY_DEFAULT_MASK);
        if (item == null) {
            return;
        }
        List<Object> items = (List<Object>) rawList;
        int index = Math.max(0, Math.min(injection.insertIndex(), items.size()));
        items.add(index, item);
        SelfCheckRegistry.incrementHit(FEATURE_MENU,
                "BottomSheetMenuView#" + binding.bottomSheetCreate.getName(),
                "injected save item id=" + injection.itemId());
    }

    private void hookStoryViewer(DexKitSaveMediaFingerprint.Binding binding, String source) {
        String target = "source=" + source + " StoryDetailsView#"
                + binding.storyDialog.getName() + " -> #" + binding.storySave.getName();
        runGuarded("save media story", FEATURE_STORY, target, () -> {
            XpHooks.hookMethod(FEATURE_STORY, binding.storyDialog, new XpHooks.After() {
                @Override
                public void after(XpHooks.HookParam param) {
                    if (!HookConfig.isEnabled(Tweaks.KEY_ENABLE_SAVE_MEDIA)
                            || param.hasThrowable()
                            || param.thisObject == null
                            || param.args == null || param.args.length < 1
                            || !(param.args[0] instanceof Integer dialogId)
                            || param.getResult() == null) {
                        return;
                    }
                    if (dialogId != SaveMediaPolicy.STORY_DIALOG_OTHER_USER) {
                        return;
                    }
                    try {
                        maybeAugmentStoryDialog(param.thisObject, param.getResult(), dialogId, binding);
                    } catch (Throwable throwable) {
                        XpLog.e("ZaloPatch: story save menu augmentation failed", throwable);
                    }
                }
            });
            SelfCheckRegistry.markInstalled(FEATURE_STORY, target, 1);
        });
    }

    private static void maybeAugmentStoryDialog(Object storyDetailsView, Object dialog,
                                                int dialogId,
                                                DexKitSaveMediaFingerprint.Binding binding) throws Throwable {
        Object itemView = binding.storyCurrentView.invoke(storyDetailsView);
        if (itemView == null) {
            return;
        }
        Object storyItem = binding.lastStoryItemGetter.invoke(itemView);
        if (storyItem == null) {
            return;
        }
        int storyType = readStoryType(storyItem);
        DialogListParts parts = findDialogListParts(dialog);
        if (parts == null || parts.listView == null || parts.adapter == null) {
            return;
        }
        if (!SaveMediaPolicy.shouldAddStorySaveAction(true, dialogId, storyType, parts.adapter.getCount())) {
            return;
        }
        Context context = parts.listView.getContext();
        if (context == null) {
            return;
        }
        String pkg = context.getPackageName();
        int saveLabelRes = context.getResources().getIdentifier("str_story_save_this_story", "string", pkg);
        int itemLayoutRes = context.getResources().getIdentifier("chat_context_menu_item", "layout", pkg);
        int itemTextRes = context.getResources().getIdentifier("context_item_name", "id", pkg);
        if (saveLabelRes == 0 || itemLayoutRes == 0 || itemTextRes == 0) {
            return;
        }
        Object existingItem = parts.adapter.getItem(0);
        if (existingItem == null) {
            return;
        }
        String reportLabel = String.valueOf(existingItem);
        String saveLabel = context.getString(saveLabelRes);
        ArrayAdapter<String> updatedAdapter = new ArrayAdapter<>(
                context, itemLayoutRes, itemTextRes, new String[]{reportLabel, saveLabel});
        parts.adapterField.set(parts.controller, updatedAdapter);
        if (parts.listView.getAdapter() != null) {
            parts.listView.setAdapter(updatedAdapter);
        }
        final AdapterView.OnItemClickListener originalListener = parts.listView.getOnItemClickListener();
        parts.listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position == 1) {
                    try {
                        binding.storyDialogDismiss.invoke(dialog);
                    } catch (Throwable ignored) {
                    }
                    try {
                        binding.storySave.invoke(storyDetailsView, storyItem);
                        SelfCheckRegistry.incrementHit(FEATURE_STORY,
                                "StoryDetailsView#" + binding.storySave.getName(),
                                "triggered native story save");
                    } catch (Throwable throwable) {
                        XpLog.e("ZaloPatch: native story save invocation failed", throwable);
                    }
                    return;
                }
                if (originalListener != null) {
                    originalListener.onItemClick(parent, view, position, id);
                }
            }
        });
        SelfCheckRegistry.incrementHit(FEATURE_STORY,
                "StoryDetailsView#" + binding.storyDialog.getName(),
                "added save action to story menu");
    }

    private static int readStoryType(Object storyItem) {
        try {
            Method jsonMethod = null;
            for (Method m : storyItem.getClass().getDeclaredMethods()) {
                if (!Modifier.isStatic(m.getModifiers())
                        && m.getParameterTypes().length == 0
                        && m.getReturnType() == JSONObject.class) {
                    if (jsonMethod != null) {
                        return -1;
                    }
                    jsonMethod = m;
                }
            }
            if (jsonMethod == null) {
                return -1;
            }
            jsonMethod.setAccessible(true);
            Object json = jsonMethod.invoke(storyItem);
            return json instanceof JSONObject obj ? obj.optInt("type", -1) : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static Context resolveHostContext(Object zaloView) {
        try {
            Method getContext = zaloView.getClass().getMethod("getContext");
            Object result = getContext.invoke(zaloView);
            if (result instanceof Context ctx) {
                return ctx;
            }
        } catch (Throwable ignored) {
        }
        return HookConfig.resolveFallbackContextForHooks();
    }

    private static final class DialogListParts {
        final Object controller;
        final Field adapterField;
        final ListView listView;
        final ListAdapter adapter;

        DialogListParts(Object controller, Field adapterField, ListView listView, ListAdapter adapter) {
            this.controller = controller;
            this.adapterField = adapterField;
            this.listView = listView;
            this.adapter = adapter;
        }
    }

    private static DialogListParts findDialogListParts(Object dialog) {
        for (Class<?> current = dialog.getClass(); current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object candidate = field.get(dialog);
                    if (candidate == null) {
                        continue;
                    }
                    Field listViewField = null;
                    Field adapterField = null;
                    for (Field cf : candidate.getClass().getDeclaredFields()) {
                        if (Modifier.isStatic(cf.getModifiers())) {
                            continue;
                        }
                        if (ListView.class.isAssignableFrom(cf.getType())) {
                            listViewField = cf;
                        } else if (ListAdapter.class.isAssignableFrom(cf.getType())) {
                            adapterField = cf;
                        }
                    }
                    if (listViewField != null && adapterField != null) {
                        listViewField.setAccessible(true);
                        adapterField.setAccessible(true);
                        Object lv = listViewField.get(candidate);
                        Object la = adapterField.get(candidate);
                        if (lv instanceof ListView listView && la instanceof ListAdapter listAdapter) {
                            return new DialogListParts(candidate, adapterField, listView, listAdapter);
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }
}
