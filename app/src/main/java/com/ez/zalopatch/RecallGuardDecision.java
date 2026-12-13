package com.ez.zalopatch;

/**
 * Conservative qualification for the recall coordinator and deferred-undo gates.
 *
 * <p>The gate keeps a received recall from rewriting a message that is already on this
 * device (or dropping one arriving in the same reconnect sync batch). By default it covers
 * ordinary direct-chat plain text only; group chats and locally cached media types are
 * explicitly opt-in. Self-recall, E2EE messages, tombstones, delete-for-everyone, and
 * uncertain shapes always stay native.
 *
 * <p>Dependency-free by design: this is the JVM-tested seam, not the hook.
 */
public final class RecallGuardDecision {
    /** Zalo's ordinary text message type. */
    public static final int TEXT_TYPE = 0;

    /** Statically verified Zalo media message types (from 26.12.01 wire mapping). */
    public static final int DOODLE_TYPE = 2;
    public static final int PHOTO_TYPE = 3;
    public static final int PHOTO_ALBUM_TYPE = 4;
    public static final int VOICE_TYPE = 6;
    public static final int STICKER_TYPE = 10;
    public static final int VIDEO_TYPE = 19;
    public static final int FILE_TYPE = 22;
    public static final int GIF_TYPE = 23;
    public static final int VIDEO_MEMO_TYPE = 28;
    public static final int PHOTO_MULTI_TYPE = 31;

    private RecallGuardDecision() {
    }

    /** True only when every identity and scope condition is positively satisfied (1:1 text). */
    public static boolean qualifies(String sender, String account, String conversationOwner,
                                    int type, String text) {
        return qualifies(sender, account, conversationOwner, type, text, false, false);
    }

    /** True when identity, conversation scope, and content type satisfy the active toggles. */
    public static boolean qualifies(String sender, String account, String conversationOwner,
                                    int type, String text, boolean allowGroups,
                                    boolean allowMedia) {
        if (isEmpty(sender) || isEmpty(account) || isEmpty(conversationOwner)) {
            return false;
        }
        if (sender.equals(account)) {
            return false;
        }
        if (!allowGroups && !directConversation(conversationOwner)) {
            return false;
        }
        if (type == TEXT_TYPE) {
            return !isEmpty(text);
        }
        return allowMedia && isSupportedMediaType(type);
    }

    /**
     * Qualification for a deferred/offline undo entry queued before the target message is
     * inserted into the local database during reconnect sync. Never blocks self-recall,
     * delete-for-everyone, sync-delete-from-PC, or hard deletes.
     */
    public static boolean qualifiesDeferredUndo(String sender, String account,
                                                String conversationOwner, boolean isUndo,
                                                boolean isDeleteForEveryone, boolean isTombstone,
                                                boolean allowGroups) {
        if (isEmpty(sender) || isEmpty(account) || isEmpty(conversationOwner)) {
            return false;
        }
        if (sender.equals(account)) {
            return false;
        }
        if (!isUndo || isDeleteForEveryone || !isTombstone) {
            return false;
        }
        return allowGroups || directConversation(conversationOwner);
    }

    /** Locally cached media types safe to preserve; excludes E2EE (51/52), tombstones (33/36), and system rows. */
    public static boolean isSupportedMediaType(int type) {
        switch (type) {
            case DOODLE_TYPE:
            case PHOTO_TYPE:
            case PHOTO_ALBUM_TYPE:
            case VOICE_TYPE:
            case STICKER_TYPE:
            case VIDEO_TYPE:
            case FILE_TYPE:
            case GIF_TYPE:
            case VIDEO_MEMO_TYPE:
            case PHOTO_MULTI_TYPE:
                return true;
            default:
                return false;
        }
    }

    /** A direct conversation uses the peer's numeric uid, not the stable group prefix. */
    public static boolean directConversation(String owner) {
        return !isEmpty(owner) && !owner.startsWith("group_");
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }
}
