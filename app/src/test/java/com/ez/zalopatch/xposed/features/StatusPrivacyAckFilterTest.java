package com.ez.zalopatch.xposed.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

public final class StatusPrivacyAckFilterTest {
    @Test
    public void filterSeenDropsOnlySeenEntries() {
        Entry delivered = new Entry(2, "100");
        Entry seen = new Entry(3, "100");
        Entry other = new Entry(1, "100");

        StatusPrivacyAckFilter.Result result = StatusPrivacyAckFilter.filterSeen(
                Arrays.asList(delivered, seen, other), 3, entry -> ((Entry) entry).type);

        assertEquals(1, result.dropped());
        assertEquals(2, result.kept().size());
        assertSame(delivered, result.kept().get(0));
        assertSame(other, result.kept().get(1));
    }

    @Test
    public void filterSeenKeepsUnknownShapes() {
        Object unknown = new Object();

        StatusPrivacyAckFilter.Result result = StatusPrivacyAckFilter.filterSeen(
                Arrays.asList(new Entry(3, "100"), unknown), 3, entry -> ((Entry) entry).type);

        assertEquals(1, result.dropped());
        assertEquals(1, result.kept().size());
        assertSame(unknown, result.kept().get(0));
    }

    @Test
    public void filterAckTypesKeepsSeenAndDeliveryIndependent() {
        Entry delivered = new Entry(2, "100");
        Entry seen = new Entry(3, "100");
        Entry other = new Entry(1, "100");

        StatusPrivacyAckFilter.Result deliveryOnly = StatusPrivacyAckFilter.filterAckTypes(
                Arrays.asList(delivered, seen, other), false, true,
                entry -> ((Entry) entry).type, entry -> ((Entry) entry).owner, null);
        assertEquals(1, deliveryOnly.dropped());
        assertEquals(0, deliveryOnly.droppedSeen());
        assertEquals(1, deliveryOnly.droppedDelivery());
        assertTrue(deliveryOnly.droppedSeenEntries().isEmpty());
        assertEquals(Arrays.asList(seen, other), deliveryOnly.kept());

        StatusPrivacyAckFilter.Result both = StatusPrivacyAckFilter.filterAckTypes(
                Arrays.asList(delivered, seen, other), true, true,
                entry -> ((Entry) entry).type, entry -> ((Entry) entry).owner, null);
        assertEquals(2, both.dropped());
        assertEquals(1, both.droppedSeen());
        assertEquals(1, both.droppedDelivery());
        assertEquals(Arrays.asList(seen), both.droppedSeenEntries());
        assertEquals(Arrays.asList(other), both.kept());

        StatusPrivacyAckFilter.Result neither = StatusPrivacyAckFilter.filterAckTypes(
                Arrays.asList(delivered, seen, other), false, false,
                entry -> ((Entry) entry).type, entry -> ((Entry) entry).owner, null);
        assertEquals(0, neither.dropped());
        assertEquals(3, neither.kept().size());
    }

    @Test
    public void manualReadBypassScopesToSingleConversationAndExpires() {
        AtomicLong now = new AtomicLong(1_000L);
        StatusPrivacyAckFilter.ManualReadBypass bypass =
                new StatusPrivacyAckFilter.ManualReadBypass(now::get);
        bypass.allow("peer_a", 5_000L);
        bypass.allow("", 5_000L);
        bypass.allow("peer_zero", 0L);

        assertTrue(bypass.isAllowed("peer_a"));
        assertFalse(bypass.isAllowed("peer_b"));
        assertFalse(bypass.isAllowed("peer_zero"));
        assertFalse(bypass.isAllowed(null));

        Entry seenA = new Entry(3, "peer_a");
        Entry seenB = new Entry(3, "peer_b");
        Entry deliveryA = new Entry(2, "peer_a");
        StatusPrivacyAckFilter.Result filtered = StatusPrivacyAckFilter.filterAckTypes(
                Arrays.asList(seenA, seenB, deliveryA), true, true,
                entry -> ((Entry) entry).type, entry -> ((Entry) entry).owner, bypass);
        assertEquals(Arrays.asList(seenA), filtered.kept());
        assertEquals(1, filtered.droppedSeen());
        assertEquals(1, filtered.droppedDelivery());
        assertEquals(Arrays.asList(seenB), filtered.droppedSeenEntries());

        StatusPrivacyAckFilter.Result batch = StatusPrivacyAckFilter.filterTransportSeenBatch(
                Arrays.asList(seenA, seenB), entry -> ((Entry) entry).owner, bypass);
        assertEquals(Arrays.asList(seenA), batch.kept());
        assertEquals(Arrays.asList(seenB), batch.droppedSeenEntries());

        now.set(6_001L);
        assertFalse(bypass.isAllowed("peer_a"));
        bypass.allow("peer_b", 2_000L);
        bypass.revoke("peer_b");
        assertFalse(bypass.isAllowed("peer_b"));
        bypass.allow("peer_c", 100L);
        now.set(6_200L);
        bypass.pruneExpired();
        assertFalse(bypass.isAllowed("peer_c"));
    }

    @Test
    public void directAckUsesIndependentSeenAndDeliveryFlags() {
        assertTrue(StatusPrivacyAckFilter.shouldBlockDirectAck(true));
        assertFalse(StatusPrivacyAckFilter.shouldBlockDirectAck(false));

        assertFalse(StatusPrivacyAckFilter.shouldBlockDirectAck(true, false, false));
        assertFalse(StatusPrivacyAckFilter.shouldBlockDirectAck(false, false, false));
        assertTrue(StatusPrivacyAckFilter.shouldBlockDirectAck(true, true, false));
        assertFalse(StatusPrivacyAckFilter.shouldBlockDirectAck(false, true, false));
        assertFalse(StatusPrivacyAckFilter.shouldBlockDirectAck(true, false, true));
        assertTrue(StatusPrivacyAckFilter.shouldBlockDirectAck(false, false, true));
        assertTrue(StatusPrivacyAckFilter.shouldBlockDirectAck(true, true, true));
        assertTrue(StatusPrivacyAckFilter.shouldBlockDirectAck(false, true, true));
    }

    @Test
    public void sharedTransportClassifiesSeenAndDeliveryOpcodesIndependently() {
        assertTrue(StatusPrivacyAckFilter.isSeenTransportType(203));
        assertTrue(StatusPrivacyAckFilter.isSeenTransportType(107));
        assertFalse(StatusPrivacyAckFilter.isSeenTransportType(102));
        assertFalse(StatusPrivacyAckFilter.isSeenTransportType(202));
        assertFalse(StatusPrivacyAckFilter.isSeenTransportType(10113));
        assertFalse(StatusPrivacyAckFilter.isSeenTransportType(10213));

        assertTrue(StatusPrivacyAckFilter.isDeliveryTransportType(102));
        assertTrue(StatusPrivacyAckFilter.isDeliveryTransportType(202));
        assertTrue(StatusPrivacyAckFilter.isDeliveryTransportType(10113));
        assertTrue(StatusPrivacyAckFilter.isDeliveryTransportType(10213));
        assertFalse(StatusPrivacyAckFilter.isDeliveryTransportType(107));
        assertFalse(StatusPrivacyAckFilter.isDeliveryTransportType(203));

        assertEquals(StatusPrivacyAckFilter.TransportAction.DROP_SEEN,
                StatusPrivacyAckFilter.classifyTransport(true, 107, true, false));
        assertEquals(StatusPrivacyAckFilter.TransportAction.PASS,
                StatusPrivacyAckFilter.classifyTransport(true, 107, false, true));
        assertEquals(StatusPrivacyAckFilter.TransportAction.DROP_DELIVERY,
                StatusPrivacyAckFilter.classifyTransport(false, 102, false, true));
        assertEquals(StatusPrivacyAckFilter.TransportAction.DROP_DELIVERY,
                StatusPrivacyAckFilter.classifyTransport(true, 102, true, true));
        assertEquals(StatusPrivacyAckFilter.TransportAction.PASS,
                StatusPrivacyAckFilter.classifyTransport(true, 102, false, true));
        assertEquals(StatusPrivacyAckFilter.TransportAction.STRIP_SEEN_FLAG,
                StatusPrivacyAckFilter.classifyTransport(true, 102, true, false));
        assertEquals(StatusPrivacyAckFilter.TransportAction.PASS,
                StatusPrivacyAckFilter.classifyTransport(false, 202, true, false));
        assertEquals(StatusPrivacyAckFilter.TransportAction.PASS,
                StatusPrivacyAckFilter.classifyTransport(true, 999, true, true));
    }

    private static final class Entry {
        final int type;
        final String owner;

        Entry(int type, String owner) {
            this.type = type;
            this.owner = owner;
        }
    }
}
