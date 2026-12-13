package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class RecallGuardDecisionTest {
    private static final String ACCOUNT = "1000";
    private static final String PEER = "2000";
    private static final String DIRECT = "2000";
    private static final String GROUP = "group_123";

    @Test
    public void ordinaryIncomingTextQualifies() {
        assertTrue(RecallGuardDecision.qualifies(PEER, ACCOUNT, DIRECT,
                RecallGuardDecision.TEXT_TYPE, "hello"));
    }

    @Test
    public void observedNativeTextTypeZeroQualifies() {
        assertTrue("live incoming recall carries type 0", RecallGuardDecision.qualifies(
                PEER, ACCOUNT, DIRECT, 0, "synthetic received text"));
        assertFalse("type 1 is not ordinary text", RecallGuardDecision.qualifies(
                PEER, ACCOUNT, DIRECT, 1, "synthetic other content"));
    }

    @Test
    public void ownMessagesStayNative() {
        assertFalse(RecallGuardDecision.qualifies(ACCOUNT, ACCOUNT, ACCOUNT,
                RecallGuardDecision.TEXT_TYPE, "hello"));
    }

    @Test
    public void groupsStayNative() {
        assertFalse(RecallGuardDecision.qualifies(PEER, ACCOUNT, GROUP,
                RecallGuardDecision.TEXT_TYPE, "hello"));
        assertFalse(RecallGuardDecision.directConversation(GROUP));
        assertTrue(RecallGuardDecision.directConversation(DIRECT));
    }

    @Test
    public void nonTextAndEmptyContentStayNative() {
        assertFalse(RecallGuardDecision.qualifies(PEER, ACCOUNT, DIRECT, 2, "photo"));
        assertFalse(RecallGuardDecision.qualifies(PEER, ACCOUNT, DIRECT,
                RecallGuardDecision.TEXT_TYPE, ""));
        assertFalse(RecallGuardDecision.qualifies(PEER, ACCOUNT, DIRECT,
                RecallGuardDecision.TEXT_TYPE, null));
    }

    @Test
    public void missingIdentityStaysNative() {
        assertFalse(RecallGuardDecision.qualifies("", ACCOUNT, DIRECT,
                RecallGuardDecision.TEXT_TYPE, "hello"));
        assertFalse(RecallGuardDecision.qualifies(null, ACCOUNT, DIRECT,
                RecallGuardDecision.TEXT_TYPE, "hello"));
        assertFalse(RecallGuardDecision.qualifies(PEER, "", DIRECT,
                RecallGuardDecision.TEXT_TYPE, "hello"));
        assertFalse(RecallGuardDecision.qualifies(PEER, null, DIRECT,
                RecallGuardDecision.TEXT_TYPE, "hello"));
        assertFalse(RecallGuardDecision.qualifies(PEER, ACCOUNT, "",
                RecallGuardDecision.TEXT_TYPE, "hello"));
        assertFalse(RecallGuardDecision.qualifies(PEER, ACCOUNT, null,
                RecallGuardDecision.TEXT_TYPE, "hello"));
        assertFalse(RecallGuardDecision.directConversation(""));
        assertFalse(RecallGuardDecision.directConversation(null));
    }

    @Test
    public void groupOptInPreservesPeerMessagesOnly() {
        assertTrue(RecallGuardDecision.qualifies(PEER, ACCOUNT, GROUP,
                RecallGuardDecision.TEXT_TYPE, "hello", true, false));
        assertFalse("own group message stays native", RecallGuardDecision.qualifies(
                ACCOUNT, ACCOUNT, GROUP, RecallGuardDecision.TEXT_TYPE, "hello", true, true));
        assertFalse("group media needs media toggle", RecallGuardDecision.qualifies(
                PEER, ACCOUNT, GROUP, RecallGuardDecision.PHOTO_TYPE, "", true, false));
        assertTrue(RecallGuardDecision.qualifies(
                PEER, ACCOUNT, GROUP, RecallGuardDecision.PHOTO_TYPE, "", true, true));
    }

    @Test
    public void mediaOptInCoversVerifiedMediaAndExcludesUnsafeTypes() {
        int[] supported = {
                RecallGuardDecision.DOODLE_TYPE,
                RecallGuardDecision.PHOTO_TYPE,
                RecallGuardDecision.PHOTO_ALBUM_TYPE,
                RecallGuardDecision.VOICE_TYPE,
                RecallGuardDecision.STICKER_TYPE,
                RecallGuardDecision.VIDEO_TYPE,
                RecallGuardDecision.FILE_TYPE,
                RecallGuardDecision.GIF_TYPE,
                RecallGuardDecision.VIDEO_MEMO_TYPE,
                RecallGuardDecision.PHOTO_MULTI_TYPE
        };
        for (int type : supported) {
            assertTrue("type " + type, RecallGuardDecision.isSupportedMediaType(type));
            assertTrue("empty text allowed for media " + type,
                    RecallGuardDecision.qualifies(PEER, ACCOUNT, DIRECT, type, "", false, true));
            assertTrue("null text allowed for media " + type,
                    RecallGuardDecision.qualifies(PEER, ACCOUNT, DIRECT, type, null, false, true));
            assertFalse("disabled when media opt-in off " + type,
                    RecallGuardDecision.qualifies(PEER, ACCOUNT, DIRECT, type, "caption", false, false));
            assertFalse("self-recall stays native for media " + type,
                    RecallGuardDecision.qualifies(ACCOUNT, ACCOUNT, DIRECT, type, "", true, true));
        }
        for (int excluded : new int[]{1, 33, 36, 51, 52, -1, 999}) {
            assertFalse("excluded type " + excluded, RecallGuardDecision.isSupportedMediaType(excluded));
            assertFalse("excluded stays native " + excluded,
                    RecallGuardDecision.qualifies(PEER, ACCOUNT, DIRECT, excluded, "x", true, true));
        }
    }

    @Test
    public void deferredUndoChecksScopeIdentityAndTombstoneShape() {
        assertTrue(RecallGuardDecision.qualifiesDeferredUndo(
                PEER, ACCOUNT, DIRECT, true, false, true, false));
        assertFalse("group requires opt-in", RecallGuardDecision.qualifiesDeferredUndo(
                PEER, ACCOUNT, GROUP, true, false, true, false));
        assertTrue(RecallGuardDecision.qualifiesDeferredUndo(
                PEER, ACCOUNT, GROUP, true, false, true, true));
        assertFalse("self-recall stays native", RecallGuardDecision.qualifiesDeferredUndo(
                ACCOUNT, ACCOUNT, DIRECT, true, false, true, true));
        assertFalse("delete-for-everyone stays native", RecallGuardDecision.qualifiesDeferredUndo(
                PEER, ACCOUNT, DIRECT, true, true, true, true));
        assertFalse("non-undo stays native", RecallGuardDecision.qualifiesDeferredUndo(
                PEER, ACCOUNT, DIRECT, false, false, true, true));
        assertFalse("hard delete stays native", RecallGuardDecision.qualifiesDeferredUndo(
                PEER, ACCOUNT, DIRECT, true, false, false, true));
        assertFalse("missing sender stays native", RecallGuardDecision.qualifiesDeferredUndo(
                "", ACCOUNT, DIRECT, true, false, true, true));
    }
}
