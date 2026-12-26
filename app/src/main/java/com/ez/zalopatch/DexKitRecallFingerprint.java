package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.Map;

/**
 * Semantic local recall route. Resolution is observation evidence, not preservation proof.
 *
 * <p>The route is the local tombstone transition: an undo handler receives a recall event,
 * a coordinator calls a writer that forces an empty row through {@code updateChatMsgAPI},
 * and separately updates the cached conversation preview. The coordinator is shared with
 * local delete controls, so the undo handler is a separate required node: the gate only
 * applies while that handler is on the call stack. The writer runs after the coordinator
 * has already mutated the live message object, so a writer-only veto cannot preserve text;
 * the coordinator boundary is the only local point that runs before those mutations.
 */
public final class DexKitRecallFingerprint {
    public static final String WRITER_LITERAL = "updateMessageUndo->updateChatMsgAPI";
    public static final String PREVIEW_LITERAL = "UndoMessage -> updateTabMsg success msgId: ";
    public static final String MESSAGE_ID = "com.zing.zalo.data.entity.chat.message.MessageId";
    public static final String ZADB = "com.zing.zalo.db.zadb.Zadb";
    public static final String API_CODE = "com.zing.zalo.db.zadb.wrapper.ZdbApiCode";
    public static final String PREFIX = "symbols.recall.";
    public static final String CHAT_ROW = "com.zing.zalo.ui.chat.chatrow.ChatRow";
    public static final String TIME_CONFIG = PREFIX + "time_config_class";
    public static final String TIME_VISIBILITY = PREFIX + "time_visibility_method";
    public static final String TIME_REFRESH = PREFIX + "time_refresh_method";
    public static final String CAPTION_ROW = "com.zing.zalo.ui.chat.chatrow.ChatRowHasCaption";
    public static final String TEXT_DRAW = PREFIX + "text_draw_method";
    public static final String TEXT_RECALLED = PREFIX + "text_recalled_field";
    public static final String PENDING_REPO_CLASS = PREFIX + "pending_undo_repo_class";
    public static final String PENDING_METHOD = PREFIX + "pending_undo_method";
    public static final String PENDING_ENTRY_CLASS = PREFIX + "pending_undo_entry_class";

    /**
     * Resolves the deferred/offline pending-undo queue method on the message repository held by
     * the undo handler: unique `(String, PendingEntry) -> void` where {@code PendingEntry}
     * declares the 7-arg constructor {@code (MessageId, String, int, boolean, boolean, boolean, String)}.
     */
    public static Map<String, String> pendingUndoShape(Class<?> undoHandler, Class<?> messageId) {
        Map<String, String> result = new LinkedHashMap<>();
        if (undoHandler == null || messageId == null) {
            return result;
        }
        String repoName = "";
        String methodName = "";
        String entryName = "";
        for (java.lang.reflect.Field field : undoHandler.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            Class<?> repo = field.getType();
            if (repo.isPrimitive() || repo.isArray() || repo.getName().startsWith("java.")) continue;
            for (java.lang.reflect.Method method : repo.getDeclaredMethods()) {
                if (java.lang.reflect.Modifier.isStatic(method.getModifiers())
                        || method.getReturnType() != Void.TYPE) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params.length != 2 || params[0] != String.class) continue;
                if (!isPendingUndoEntry(params[1], messageId)) continue;
                if (!repoName.isEmpty()
                        && (!repoName.equals(repo.getName()) || !methodName.equals(method.getName()))) {
                    return new LinkedHashMap<>();
                }
                repoName = repo.getName();
                methodName = method.getName();
                entryName = params[1].getName();
            }
        }
        if (!repoName.isEmpty()) {
            result.put(PENDING_REPO_CLASS, repoName);
            result.put(PENDING_METHOD, methodName);
            result.put(PENDING_ENTRY_CLASS, entryName);
        }
        return result;
    }

    /** Exact structural shape of Zalo's pending-undo record ({@code u9h} on 26.12.01). */
    public static boolean isPendingUndoEntry(Class<?> entry, Class<?> messageId) {
        if (entry == null || messageId == null || entry.isPrimitive() || entry.isInterface()
                || entry.isArray()) {
            return false;
        }
        try {
            if (entry.getDeclaredConstructor(messageId, String.class, Integer.TYPE,
                    Boolean.TYPE, Boolean.TYPE, Boolean.TYPE, String.class) == null) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
        int idFields = 0;
        int boolFields = 0;
        for (java.lang.reflect.Field f : entry.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            if (f.getType() == messageId) idFields++;
            else if (f.getType() == Boolean.TYPE) boolFields++;
        }
        return idFields == 1 && boolFields == 3;
    }

    /** RecyclerView#getAdapter fixes the owner; its sole public final void() notifies observers. */
    public static java.lang.reflect.Method adapterRefresh(Class<?> adapter) {
        java.lang.reflect.Method selected = null;
        for (java.lang.reflect.Method method : adapter.getDeclaredMethods()) {
            int flags = method.getModifiers();
            if (!java.lang.reflect.Modifier.isPublic(flags)
                    || !java.lang.reflect.Modifier.isFinal(flags)
                    || java.lang.reflect.Modifier.isStatic(flags)
                    || method.getReturnType() != Void.TYPE || method.getParameterCount() != 0) continue;
            if (selected != null) return null;
            selected = method;
        }
        return selected;
    }
    public static final List<String> CLASSES = Collections.unmodifiableList(Arrays.asList(
            "writer_class", "model_class", "undo_class", "record_class", "coordinator_class",
            "undo_handler_class"));
    public static final List<String> METHODS = Collections.unmodifiableList(Arrays.asList(
            "writer_method", "update_method", "coordinator_method", "preview_method",
            "undo_handler_method", "identity_json_method"));
    public static final String ID_FIELD = PREFIX + "identity_field";

    public static final List<String> FIELDS = Collections.unmodifiableList(Arrays.asList(
            "identity_field", "text_field", "type_field", "owner_field", "sender_field"));

    private DexKitRecallFingerprint() {
    }

    /** Every descriptor path this family owns, in schema order. */
    public static List<String> paths() {
        ArrayList<String> paths = new ArrayList<>();
        for (String name : CLASSES) {
            paths.add(PREFIX + name);
        }
        for (String name : METHODS) {
            paths.add(PREFIX + name);
        }
        for (String name : FIELDS) {
            paths.add(PREFIX + name);
        }
        return Collections.unmodifiableList(paths);
    }

    /**
     * The writer is a non-static void method over a host model, a boolean selector, and an
     * undo payload. The selector picks the tombstone type, so it cannot be dropped.
     */
    public static boolean writerShape(DexMethod writer) {
        return !writer.isStatic() && "void".equals(writer.returnType())
                && writer.paramCount() == 3 && "boolean".equals(writer.paramTypes().get(1))
                && !writer.paramTypes().get(0).startsWith("java.")
                && !writer.paramTypes().get(2).startsWith("java.");
    }

    /** Each relationship is established by a narrowed production DexKit predicate query. */
    public record Route(DexMethod writer, DexMethod update, DexMethod coordinator, DexMethod preview,
                        DexMethod undoHandler, String identityField, boolean writerCallsUpdate,
                        boolean coordinatorCallsPreview) {
        boolean qualified() {
            return writerShape(writer) && !identityField.isEmpty()
                    && update.owner().equals(writer.owner()) && update.paramCount() == 3
                    && update.hasShape(false, API_CODE, update.paramTypes().get(0), MESSAGE_ID, "boolean")
                    && coordinator.hasShape(false, "void", "java.lang.Object")
                    && preview.owner().equals(coordinator.owner())
                    && preview.hasShape(false, "void", MESSAGE_ID, "boolean",
                            writer.paramTypes().get(2), "boolean")
                    && undoHandler.hasShape(false, "void", writer.paramTypes().get(0))
                    && writerCallsUpdate && coordinatorCallsPreview;
        }

        /** The descriptor map one route publishes, used to tell a repeat from a rival. */
        private Map<String, String> descriptors() {
            Map<String, String> output = new LinkedHashMap<>();
            output.put(PREFIX + "writer_class", writer.owner());
            output.put(PREFIX + "writer_method", writer.name());
            output.put(PREFIX + "model_class", writer.paramTypes().get(0));
            output.put(PREFIX + "undo_class", writer.paramTypes().get(2));
            output.put(PREFIX + "record_class", update.paramTypes().get(0));
            output.put(PREFIX + "update_method", update.name());
            output.put(PREFIX + "coordinator_class", coordinator.owner());
            output.put(PREFIX + "coordinator_method", coordinator.name());
            output.put(PREFIX + "preview_method", preview.name());
            output.put(PREFIX + "undo_handler_class", undoHandler.owner());
            output.put(PREFIX + "undo_handler_method", undoHandler.name());
            output.put(ID_FIELD, identityField);
            return output;
        }
    }

    /** Selects exactly one coherent route; distinct routes fail closed and resolve nothing. */
    public static DexMatch<Map<String, String>> evaluate(List<Route> candidates) {
        Set<Map<String, String>> outputs = new LinkedHashSet<>();
        for (Route route : candidates) if (route.qualified()) outputs.add(route.descriptors());
        DexMatch<Map<String, String>> route =
                DexMatch.unique(outputs, "no_coherent_route", "ambiguous_route");
        if (route.resolved()) {
            for (Map.Entry<String, String> item : route.get().entrySet()) {
                boolean valid = CLASSES.contains(item.getKey().substring(PREFIX.length()))
                        ? DexKitDescriptorValidator.isValidClass(item.getValue())
                        : DexKitDescriptorValidator.isValidMember(item.getValue());
                if (!valid) return DexMatch.none("invalid_descriptor");
            }
        }
        return route;
    }
}
