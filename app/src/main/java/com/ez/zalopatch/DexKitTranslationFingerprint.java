package com.ez.zalopatch;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Durable DexKit fingerprint and structural preflight for native message and input translation.
 *
 * <p>Dependency-free (no Android, no DexKit) so every shape invariant is JVM-testable. Reuses
 * Zalo's native translation slot ({@code detectedLanguage}/{@code translations} + {@code
 * TranslationEntry}) and {@code ChatRowHasCaption}'s native translation drawer.
 */
public final class DexKitTranslationFingerprint {
    public static final String PREFIX = "symbols.translation.";

    public static final String CHAT_ROW = "com.zing.zalo.ui.chat.chatrow.ChatRow";
    public static final String CHAT_ROW_CAPTION = "com.zing.zalo.ui.chat.chatrow.ChatRowHasCaption";
    public static final String CHAT_ROW_TEXT = "com.zing.zalo.ui.chat.chatrow.ChatRowText";
    public static final String CHAT_FRAME_LAYOUT = "com.zing.zalo.ui.chat.ChatFrameLayout";
    public static final String CHAT_INPUT_BAR = "com.zing.zalo.ui.chat.widget.inputbar.ChatInputBar";
    public static final String ZDS_ACTION_BAR =
            "com.zing.zalo.zdesign.component.header.ZdsActionBar";
    public static final String ACTION_EDIT_TEXT = "com.zing.zalo.uicontrol.ActionEditText";
    public static final String MESSAGE_ID = "com.zing.zalo.data.entity.chat.message.MessageId";
    public static final String CORE_UTILITY = "com.zing.zalocore.CoreUtility";
    public static final String RECYCLER_VIEW = "androidx.recyclerview.widget.RecyclerView";

    public static final String DRAWER_METHOD = "getTrimmedOriginalForDrawer";
    public static final String COMPACT_LITERAL = "ChatContent{msgID=";
    public static final String HIDE_LITERAL = "translate_hide";
    public static final String LANG_KEY_LITERAL = "LANG_KEY";
    public static final List<String> SLOT_STRINGS = Collections.unmodifiableList(
            Arrays.asList("detectedLanguage", "lastTranslatedLanguage", "translations"));
    public static final List<String> ENTRY_STRINGS = Collections.unmodifiableList(
            Arrays.asList("TranslationEntry(text=", ", immutableItems="));
    public static final List<String> IDENTITY_STRINGS = Collections.unmodifiableList(
            Arrays.asList("clientMsgId", "globalMsgId", "ownerId", "senderId"));
    public static final List<String> CHANGE_LANG_STRINGS = Collections.unmodifiableList(
            Arrays.asList("EXTRA_MESSAGE_CURRENT_LANGUAGE", "EXTRA_MESSAGE_SRC_LANGUAGE"));

    public static final List<String> CLASSES = Collections.unmodifiableList(Arrays.asList(
            "model_class", "slot_class", "entry_class",
            "controller_class", "presenter_class", "row_delegate_class"));
    public static final List<String> METHODS = Collections.unmodifiableList(Arrays.asList(
            "slot_getter_method", "model_text_getter_method", "identity_json_method",
            "caption_prepare_method",
            "controller_translate_method", "presenter_hide_method", "row_change_lang_method"));
    public static final List<String> FIELDS = Collections.unmodifiableList(Arrays.asList(
            "slot_source_field", "slot_target_field", "slot_visible_field", "slot_map_field",
            "model_slot_field", "model_identity_field", "model_text_field",
            "caption_primary_text_field", "caption_drawer_text_field",
            "caption_drawer_spans_field", "caption_drawer_cache_a_field",
            "caption_drawer_cache_b_field", "caption_has_translation_field"));

    private DexKitTranslationFingerprint() {
    }

    public static List<String> paths() {
        ArrayList<String> all = new ArrayList<>();
        for (String name : CLASSES) all.add(PREFIX + name);
        for (String name : METHODS) all.add(PREFIX + name);
        for (String name : FIELDS) all.add(PREFIX + name);
        return Collections.unmodifiableList(all);
    }

    public static boolean complete(Map<String, String> symbols) {
        if (symbols == null) return false;
        for (String path : paths()) {
            String value = symbols.get(path);
            if (value == null || value.isEmpty()) return false;
        }
        return true;
    }

    /** Every cache hit and exact binding runs this loader-specific structural preflight. */
    public static Binding bind(Map<String, String> symbols, ClassLoader loader) throws Exception {
        if (symbols == null || loader == null || !complete(symbols)) {
            throw new IllegalArgumentException("missing translation binding");
        }
        Class<?> chatRow = Class.forName(CHAT_ROW, false, loader);
        Class<?> chatRowCaption = Class.forName(CHAT_ROW_CAPTION, false, loader);
        Class<?> chatRowText = Class.forName(CHAT_ROW_TEXT, false, loader);
        Class<?> chatFrameLayout = Class.forName(CHAT_FRAME_LAYOUT, false, loader);
        Class<?> chatInputBar = Class.forName(CHAT_INPUT_BAR, false, loader);
        Class<?> messageId = Class.forName(MESSAGE_ID, false, loader);
        Class<?> coreUtility = Class.forName(CORE_UTILITY, false, loader);

        if (!chatRow.isAssignableFrom(chatRowCaption)
                || !chatRowCaption.isAssignableFrom(chatRowText)) {
            throw new IllegalArgumentException("translation row hierarchy changed");
        }

        Class<?> model = load(symbols, "model_class", loader);
        Class<?> slot = load(symbols, "slot_class", loader);
        Class<?> entry = load(symbols, "entry_class", loader);

        Method getMessage = nonStaticMethod(chatRow, "getMessage", model);
        Method setMessage = nonStaticMethod(chatRow, "setMessage", Void.TYPE, model);
        if (getMessage == null || setMessage == null) {
            throw new IllegalArgumentException("translation ChatRow message methods changed");
        }

        Constructor<?> slotCtor = slot.getDeclaredConstructor(
                String.class, String.class, Boolean.TYPE, HashMap.class);
        slotCtor.setAccessible(true);
        Constructor<?> entryCtor = entry.getDeclaredConstructor(String.class, String.class);
        entryCtor.setAccessible(true);

        Method slotGetter = requireMethod(slot, symbols.get(PREFIX + "slot_getter_method"),
                String.class);
        Field slotSource = requireField(slot, symbols.get(PREFIX + "slot_source_field"),
                String.class, false);
        Field slotTarget = requireField(slot, symbols.get(PREFIX + "slot_target_field"),
                String.class, false);
        if (slotSource.getName().equals(slotTarget.getName())) {
            throw new IllegalArgumentException("translation slot language fields collide");
        }
        Field slotVisible = requireField(slot, symbols.get(PREFIX + "slot_visible_field"),
                Boolean.TYPE, false);
        Field slotMap = requireField(slot, symbols.get(PREFIX + "slot_map_field"),
                HashMap.class, false);

        Field modelSlot = requireField(model, symbols.get(PREFIX + "model_slot_field"),
                slot, false);
        Field modelIdentity = requireField(model, symbols.get(PREFIX + "model_identity_field"),
                messageId, false);
        Field modelText = requireField(model, symbols.get(PREFIX + "model_text_field"),
                String.class, false);
        Method modelTextGetter = requireMethod(model,
                symbols.get(PREFIX + "model_text_getter_method"), String.class);
        Method identityJson = requireMethod(messageId,
                symbols.get(PREFIX + "identity_json_method"), String.class);

        Method captionPrepare = requireMethod(chatRowCaption,
                symbols.get(PREFIX + "caption_prepare_method"), Void.TYPE);
        Field captionPrimary = requireField(chatRowCaption,
                symbols.get(PREFIX + "caption_primary_text_field"), String.class, false);
        Field captionDrawer = requireField(chatRowCaption,
                symbols.get(PREFIX + "caption_drawer_text_field"), String.class, false);
        if (captionPrimary.getName().equals(captionDrawer.getName())) {
            throw new IllegalArgumentException("translation caption text fields collide");
        }
        Field captionDrawerSpans = requireField(chatRowCaption,
                symbols.get(PREFIX + "caption_drawer_spans_field"), List.class, false);
        Field captionDrawerCacheA = requireField(chatRowCaption,
                symbols.get(PREFIX + "caption_drawer_cache_a_field"), CharSequence.class, false);
        Field captionDrawerCacheB = requireField(chatRowCaption,
                symbols.get(PREFIX + "caption_drawer_cache_b_field"), CharSequence.class, false);
        if (captionDrawerCacheA.getName().equals(captionDrawerCacheB.getName())) {
            throw new IllegalArgumentException("translation caption drawer cache fields collide");
        }
        Field captionHasTranslation = requireField(chatRowCaption,
                symbols.get(PREFIX + "caption_has_translation_field"), Boolean.TYPE, false);

        Class<?> controller = load(symbols, "controller_class", loader);
        Class<?> presenter = load(symbols, "presenter_class", loader);
        Class<?> rowDelegate = load(symbols, "row_delegate_class", loader);
        Method controllerTranslate = requireMethod(controller,
                symbols.get(PREFIX + "controller_translate_method"),
                Void.TYPE, model, String.class, String.class, Boolean.TYPE);
        Method presenterHide = requireMethod(presenter,
                symbols.get(PREFIX + "presenter_hide_method"), Void.TYPE, model);
        Method rowChangeLang = requireMethod(rowDelegate,
                symbols.get(PREFIX + "row_change_lang_method"), Void.TYPE, model);

        Field selfUid = requireField(coreUtility, "i", String.class, true);
        Class<?> recycler = Class.forName(RECYCLER_VIEW, false, loader);
        Method getAdapter = recycler.getMethod("getAdapter");
        Method adapterNotify = DexKitRecallFingerprint.adapterRefresh(getAdapter.getReturnType());
        if (adapterNotify != null) adapterNotify.setAccessible(true);

        return new Binding(chatRow, chatRowCaption, chatRowText, chatFrameLayout, chatInputBar,
                model, slot, entry, getMessage, setMessage, slotCtor, entryCtor, slotGetter, slotSource,
                slotTarget, slotVisible, slotMap, modelSlot, modelIdentity, modelText, modelTextGetter,
                identityJson, captionPrepare, captionPrimary, captionDrawer, captionDrawerSpans,
                captionDrawerCacheA, captionDrawerCacheB, captionHasTranslation, selfUid, recycler,
                getAdapter, adapterNotify, controllerTranslate, presenterHide, rowChangeLang);
    }

    private static Class<?> load(Map<String, String> symbols, String key, ClassLoader loader)
            throws ClassNotFoundException {
        return Class.forName(symbols.get(PREFIX + key), false, loader);
    }

    private static Method nonStaticMethod(Class<?> owner, String name, Class<?> returnType,
                                          Class<?>... params) {
        try {
            Method method = owner.getDeclaredMethod(name, params);
            if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() != returnType) {
                return null;
            }
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException missing) {
            return null;
        }
    }

    private static Method requireMethod(Class<?> owner, String name, Class<?> returnType,
                                        Class<?>... params) throws Exception {
        Method method = owner.getDeclaredMethod(name, params);
        if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() != returnType) {
            throw new IllegalArgumentException("translation method shape changed: " + name);
        }
        method.setAccessible(true);
        return method;
    }

    private static Field requireField(Class<?> owner, String name, Class<?> type, boolean isStatic)
            throws Exception {
        Field field = owner.getDeclaredField(name);
        if (Modifier.isStatic(field.getModifiers()) != isStatic || field.getType() != type) {
            throw new IllegalArgumentException("translation field shape changed: " + name);
        }
        field.setAccessible(true);
        return field;
    }

    /** Loader-checked reflection handles for one host build. */
    public record Binding(Class<?> chatRow, Class<?> chatRowCaption, Class<?> chatRowText,
            Class<?> chatFrameLayout, Class<?> chatInputBar, Class<?> model, Class<?> slot, Class<?> entry,
            Method getMessage, Method setMessage, Constructor<?> slotCtor, Constructor<?> entryCtor,
            Method slotGetter, Field slotSource, Field slotTarget, Field slotVisible, Field slotMap,
            Field modelSlot, Field modelIdentity, Field modelText, Method modelTextGetter,
            Method identityJson, Method captionPrepare, Field captionPrimary, Field captionDrawer,
            Field captionDrawerSpans, Field captionDrawerCacheA, Field captionDrawerCacheB,
            Field captionHasTranslation, Field selfUid, Class<?> recycler, Method getAdapter,
            Method adapterNotify, Method controllerTranslate, Method presenterHide, Method rowChangeLang) {
    }
}
