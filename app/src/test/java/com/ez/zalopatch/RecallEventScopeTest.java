package com.ez.zalopatch;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class RecallEventScopeTest {
    @Test
    public void scopeIsNestedAndClearedOnExit() {
        assertFalse(RecallEventScope.inUndo());
        assertEquals("", RecallEventScope.undoSender());
        RecallEventScope.enterUndo("peer_outer");
        assertTrue(RecallEventScope.inUndo());
        assertEquals("peer_outer", RecallEventScope.undoSender());
        RecallEventScope.enterUndo("peer_inner");
        assertTrue(RecallEventScope.inUndo());
        assertEquals("peer_inner", RecallEventScope.undoSender());
        RecallEventScope.enterUndo(null);
        assertEquals("", RecallEventScope.undoSender());
        RecallEventScope.leaveUndo();
        assertEquals("peer_inner", RecallEventScope.undoSender());
        RecallEventScope.leaveUndo();
        assertTrue(RecallEventScope.inUndo());
        assertEquals("peer_outer", RecallEventScope.undoSender());
        RecallEventScope.leaveUndo();
        assertFalse(RecallEventScope.inUndo());
        assertEquals("", RecallEventScope.undoSender());
        RecallEventScope.leaveUndo();
        assertFalse(RecallEventScope.inUndo());
    }

    @Test
    public void scopeDoesNotLeakAcrossThreads() throws Exception {
        RecallEventScope.enterUndo();
        AtomicBoolean other = new AtomicBoolean(true);
        Thread thread = new Thread(() -> other.set(RecallEventScope.inUndo()));
        thread.start();
        thread.join();
        try {
            assertFalse(other.get());
            assertTrue(RecallEventScope.inUndo());
        } finally {
            RecallEventScope.leaveUndo();
        }
        assertFalse(RecallEventScope.inUndo());
    }
}
