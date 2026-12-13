package com.ez.zalopatch;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Marks the synchronous local undo handler while it runs.
 *
 * <p>The host shares one tombstone coordinator between recall and delete controls. The
 * coordinator hook can only keep recalled messages when the resolved undo handler is the
 * event source; a delete control reaches the same coordinator through a different caller
 * and must stay native. Depth tracking keeps nested calls safe, sender tracking preserves
 * the incoming recaller identity for deferred-recall hooks, and thread isolation keeps
 * unrelated chats native.
 */
public final class RecallEventScope {
    private static final ThreadLocal<Deque<String>> UNDO_SENDERS = new ThreadLocal<>();

    private RecallEventScope() {
    }

    public static void enterUndo() {
        enterUndo("");
    }

    public static void enterUndo(String sender) {
        Deque<String> stack = UNDO_SENDERS.get();
        if (stack == null) {
            stack = new ArrayDeque<>();
            UNDO_SENDERS.set(stack);
        }
        stack.push(sender == null ? "" : sender);
    }

    public static void leaveUndo() {
        Deque<String> stack = UNDO_SENDERS.get();
        if (stack == null || stack.isEmpty()) {
            UNDO_SENDERS.remove();
            return;
        }
        stack.pop();
        if (stack.isEmpty()) {
            UNDO_SENDERS.remove();
        }
    }

    public static boolean inUndo() {
        Deque<String> stack = UNDO_SENDERS.get();
        return stack != null && !stack.isEmpty();
    }

    public static String undoSender() {
        Deque<String> stack = UNDO_SENDERS.get();
        return stack == null || stack.isEmpty() ? "" : stack.peek();
    }
}
