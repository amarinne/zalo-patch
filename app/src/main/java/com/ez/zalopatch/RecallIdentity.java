package com.ez.zalopatch;

import java.util.Objects;

/**
 * Exact local identity for one message. Host {@code MessageId} equality accepts partial
 * matches and sender wildcards, so qualification reads every component explicitly.
 */
public record RecallIdentity(String account, String client, String global, String owner, String sender) {
    public RecallIdentity {
        Objects.requireNonNull(account);
        Objects.requireNonNull(client);
        Objects.requireNonNull(global);
        Objects.requireNonNull(owner);
        Objects.requireNonNull(sender);
    }

    /** Account, conversation owner, sender, and at least one message id are mandatory. */
    public boolean complete() {
        return !account.isEmpty() && !owner.isEmpty() && !sender.isEmpty()
                && (!client.isEmpty() || !global.isEmpty());
    }

    /** Reads the semantically resolved host JSON supplier without coercion or aliases. */
    public static RecallIdentity parse(String account, String serialized) {
        try {
            if (serialized == null || serialized.length() > 2048) {
                return null;
            }
            org.json.JSONObject json = new org.json.JSONObject(serialized);
            String[] keys = {"clientMsgId", "globalMsgId", "ownerId", "senderId"};
            String[] values = new String[4];
            for (int index = 0; index < keys.length; index++) {
                Object value = json.get(keys[index]);
                if (!(value instanceof String) || ((String) value).length() > 256) {
                    return null;
                }
                values[index] = (String) value;
            }
            RecallIdentity id = new RecallIdentity(account, values[0], values[1],
                    values[2], values[3]);
            return id.complete() ? id : null;
        } catch (Exception error) {
            return null;
        }
    }
}
