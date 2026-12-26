package com.ez.zalopatch;

import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public final class TranslationChatStateTest {
    @Test
    public void tracksBoundedPartnerWindowAndExcludesSelfAndUnknownSender() {
        TranslationChatState state = new TranslationChatState();
        state.observeMessage("t1", "m_self", "u_me", "u_me", "please send this now");
        state.observeMessage("t1", "m_anon", "", "u_me", "please send this now");
        assertEquals(TranslationChatState.Kind.UNKNOWN, state.evaluate("t1", "vi", Collections.emptySet()).kind());
        assertFalse(state.evaluate("t1", "vi", Collections.emptySet()).canOfferIncoming());

        // 1 strongly identified unread message can offer incoming, but does not yet establish FOREIGN.
        state.observeMessage("t1", "m1", "u_other", "u_me", "please send the address");
        TranslationChatState.ChatVerdict one = state.evaluate("t1", "vi", Collections.emptySet());
        assertEquals(TranslationChatState.Kind.UNKNOWN, one.kind());
        assertTrue(one.canOfferIncoming());
        assertEquals("en", one.offerCode());
        assertEquals("", one.foreignCode());

        // Rebinding the same msgKey replaces vote instead of double-counting!
        state.observeMessage("t1", "m1", "u_other", "u_me", "thank you so much");
        assertEquals(TranslationChatState.Kind.UNKNOWN, state.evaluate("t1", "vi", Collections.emptySet()).kind());

        // 2 distinct unread messages of the same language establish FOREIGN(en).
        state.observeMessage("t1", "m2", "u_other", "u_me", "can you confirm today");
        TranslationChatState.ChatVerdict two = state.evaluate("t1", "vi", Collections.emptySet());
        assertEquals(TranslationChatState.Kind.FOREIGN, two.kind());
        assertEquals("en", two.foreignCode());
        assertTrue(two.canOfferIncoming());

        // Editing m2 to emoji replaces its vote and drops back below FOREIGN.
        state.observeMessage("t1", "m2", "u_other", "u_me", "😂😂😂");
        assertEquals(TranslationChatState.Kind.UNKNOWN, state.evaluate("t1", "vi", Collections.emptySet()).kind());

        // Pushing 8 new readable messages evicts the older English message from the 8-message window.
        for (int i = 0; i < 8; i++) {
            state.observeMessage("t1", "v" + i, "u_other", "u_me", "xin chao giao hang nha");
        }
        TranslationChatState.ChatVerdict evicted = state.evaluate("t1", "vi", Collections.emptySet());
        assertEquals(TranslationChatState.Kind.READABLE, evicted.kind());
        assertFalse(evicted.canOfferIncoming());
    }

    @Test
    public void mixedPartnerLanguagesAndReadableLanguagesWork() {
        TranslationChatState state = new TranslationChatState();
        state.observeMessage("t2", "m1", "p1", "me", "xin chao ban nha");
        state.observeMessage("t2", "m2", "p1", "me", "please send the invoice");
        TranslationChatState.ChatVerdict mixed = state.evaluate("t2", "vi", Collections.emptySet());
        assertEquals(TranslationChatState.Kind.MIXED, mixed.kind());
        assertEquals("", mixed.foreignCode());
        assertTrue(mixed.canOfferIncoming());
        assertEquals("en", mixed.offerCode());

        // When user reads English too, mixed chat with only vi+en has no unread offer.
        TranslationChatState.ChatVerdict bothRead = state.evaluate("t2", "vi", Set.of("en"));
        assertEquals(TranslationChatState.Kind.MIXED, bothRead.kind());
        assertFalse(bothRead.canOfferIncoming());
    }

    @Test
    public void singleBubbleOverrideAndRecentContextStayIsolatedAndBounded() {
        TranslationChatState state = new TranslationChatState();
        state.setBubbleOverride("t1", "m1", "hello", "ja");
        assertEquals("ja", state.bubbleOverride("t1", "m1", "hello"));
        assertEquals("", state.bubbleOverride("t1", "m1", "hello edited"));
        assertEquals("", state.bubbleOverride("t1", "m2", "hello"));

        for (int i = 1; i <= 7; i++) state.recordContext("t1", "m" + i, "msg " + i);
        assertEquals(List.of("msg 3", "msg 4", "msg 5", "msg 6", "msg 7"), state.recentContext("t1", ""));
        assertEquals(List.of("msg 2", "msg 3", "msg 4", "msg 5", "msg 6"), state.recentContext("t1", "m7"));

        state.setOutgoingChoice("t1", "off");
        assertEquals("off", state.outgoingChoice("t1"));
        state.setDisplayOverride("t1", TranslationModes.DISPLAY_BILINGUAL);
        assertEquals(TranslationModes.DISPLAY_BILINGUAL, state.displayOverride("t1"));
        state.setBarHidden("t1", true);
        assertTrue(state.isBarHidden("t1"));
    }
}
