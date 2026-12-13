package com.ez.zalopatch.xposed.features;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

final class StatusPrivacyAckFilter {
    static final int SEEN_ACK_TYPE = 3;
    static final int DELIVERY_ACK_TYPE = 2;

    private StatusPrivacyAckFilter() {
    }

    interface TypeReader {
        int read(Object entry) throws Throwable;
    }

    interface OwnerReader {
        String read(Object entry) throws Throwable;
    }

    enum TransportAction {
        PASS,
        DROP_SEEN,
        DROP_DELIVERY,
        STRIP_SEEN_FLAG
    }

    /**
     * Narrow, conversation-scoped, time-bounded bypass token for the manual "Mark as read"
     * button. Permits outbound seen ACKs only for the explicitly approved conversation until
     * the short flush window expires; all other conversations remain blocked.
     */
    static final class ManualReadBypass {
        static final long DEFAULT_TTL_MS = 5_000L;

        private final LongSupplier clock;
        private final Map<String, Long> tokens = new ConcurrentHashMap<>();

        ManualReadBypass() {
            this(System::currentTimeMillis);
        }

        ManualReadBypass(LongSupplier clock) {
            this.clock = clock;
        }

        void allow(String ownerId, long ttlMs) {
            if (ownerId == null || ownerId.isEmpty() || ttlMs <= 0L) {
                return;
            }
            tokens.put(ownerId, clock.getAsLong() + ttlMs);
        }

        void revoke(String ownerId) {
            if (ownerId != null) {
                tokens.remove(ownerId);
            }
        }

        boolean isAllowed(String ownerId) {
            if (ownerId == null || ownerId.isEmpty()) {
                return false;
            }
            Long expiresAt = tokens.get(ownerId);
            if (expiresAt == null) {
                return false;
            }
            if (clock.getAsLong() > expiresAt) {
                tokens.remove(ownerId, expiresAt);
                return false;
            }
            return true;
        }

        void pruneExpired() {
            long now = clock.getAsLong();
            tokens.entrySet().removeIf(entry -> now > entry.getValue());
        }
    }

    static Result filterSeen(List<?> source, int seenType, TypeReader reader) {
        return filterAckTypes(source, seenType, -1, true, false, reader, null, null);
    }

    static Result filterAckTypes(List<?> source, boolean blockSeen, boolean blockDelivery,
                                 TypeReader reader, OwnerReader ownerReader,
                                 ManualReadBypass bypass) {
        return filterAckTypes(source, SEEN_ACK_TYPE, DELIVERY_ACK_TYPE, blockSeen, blockDelivery,
                reader, ownerReader, bypass);
    }

    private static Result filterAckTypes(List<?> source, int seenType, int deliveryType,
                                         boolean blockSeen, boolean blockDelivery,
                                         TypeReader reader, OwnerReader ownerReader,
                                         ManualReadBypass bypass) {
        ArrayList<Object> kept = new ArrayList<>(source.size());
        ArrayList<Object> droppedSeenEntries = new ArrayList<>();
        int droppedSeen = 0;
        int droppedDelivery = 0;
        for (Object entry : source) {
            try {
                int type = reader.read(entry);
                if (blockSeen && type == seenType && !isBypassed(entry, ownerReader, bypass)) {
                    droppedSeen++;
                    droppedSeenEntries.add(entry);
                } else if (blockDelivery && type == deliveryType) {
                    droppedDelivery++;
                } else {
                    kept.add(entry);
                }
            } catch (Throwable unknownShape) {
                kept.add(entry);
            }
        }
        return new Result(kept, droppedSeen + droppedDelivery, droppedSeen, droppedDelivery,
                droppedSeenEntries);
    }

    /**
     * Filters a transport batch for read-receipt opcodes (`107`/`203`): entries belonging to
     * a manually bypassed conversation pass while all other conversations remain blocked.
     */
    static Result filterTransportSeenBatch(List<?> source, OwnerReader ownerReader,
                                           ManualReadBypass bypass) {
        ArrayList<Object> kept = new ArrayList<>(source.size());
        ArrayList<Object> droppedSeenEntries = new ArrayList<>();
        int droppedSeen = 0;
        for (Object entry : source) {
            if (isBypassed(entry, ownerReader, bypass)) {
                kept.add(entry);
            } else {
                droppedSeen++;
                droppedSeenEntries.add(entry);
            }
        }
        return new Result(kept, droppedSeen, droppedSeen, 0, droppedSeenEntries);
    }

    static boolean shouldBlockDirectAck(boolean seen) {
        return shouldBlockDirectAck(seen, true, false);
    }

    static boolean shouldBlockDirectAck(boolean seen, boolean blockSeen, boolean blockDelivery) {
        if (seen) {
            return blockSeen;
        }
        return blockDelivery;
    }

    /**
     * Zalo's shared ACK transport uses two read-receipt opcodes: the last-message
     * receipt (`107`) and the group read-receipt path (`203`).
     */
    static boolean isSeenTransportType(int type) {
        return type == 203 || type == 107;
    }

    /**
     * Outbound delivery receipt opcodes sent by {@code MessageRepository#sendAck}:
     * 1:1 (`102`), group (`202`), 1:1 E2EE (`10113`), and group E2EE (`10213`).
     */
    static boolean isDeliveryTransportType(int type) {
        return type == 102 || type == 202 || type == 10113 || type == 10213;
    }

    /**
     * Classifies a shared-transport ACK call. Keeps {@code blockSeen} and {@code blockDelivery}
     * strictly independent: when only {@code blockSeen} is enabled on a delivery opcode carrying
     * {@code seen=true}, the seen flag is stripped so delivery stays intact.
     */
    static TransportAction classifyTransport(boolean seen, int cmd, boolean blockSeen,
                                             boolean blockDelivery) {
        if (isSeenTransportType(cmd)) {
            return (seen && blockSeen) ? TransportAction.DROP_SEEN : TransportAction.PASS;
        }
        if (isDeliveryTransportType(cmd)) {
            if (blockDelivery) {
                if (!seen || blockSeen) {
                    return TransportAction.DROP_DELIVERY;
                }
                return TransportAction.PASS;
            }
            if (seen && blockSeen) {
                return TransportAction.STRIP_SEEN_FLAG;
            }
        }
        return TransportAction.PASS;
    }

    static boolean isBypassed(Object entry, OwnerReader ownerReader, ManualReadBypass bypass) {
        if (bypass == null || ownerReader == null || entry == null) {
            return false;
        }
        try {
            return bypass.isAllowed(ownerReader.read(entry));
        } catch (Throwable ignored) {
            return false;
        }
    }

    static final class Result {
        final ArrayList<Object> kept;
        final int dropped;
        final int droppedSeen;
        final int droppedDelivery;
        final ArrayList<Object> droppedSeenEntries;

        Result(ArrayList<Object> kept, int dropped) {
            this(kept, dropped, dropped, 0, new ArrayList<>());
        }

        Result(ArrayList<Object> kept, int dropped, int droppedSeen, int droppedDelivery,
               ArrayList<Object> droppedSeenEntries) {
            this.kept = kept;
            this.dropped = dropped;
            this.droppedSeen = droppedSeen;
            this.droppedDelivery = droppedDelivery;
            this.droppedSeenEntries = droppedSeenEntries;
        }
    }
}
