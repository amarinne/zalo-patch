package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.List;

/**
 * DexKit fingerprint for the deleted-group store, anchored on the table literal rather
 * than on a remembered class name.
 *
 * <p>The store owns the {@code tbl_deleted_group_info} schema string and is the only
 * table user shaped as a singleton: a static field of its own type plus a
 * {@code (String) -> boolean} membership check. On 260901903 that resolves to
 * {@code eb0.c} (singleton {@code a}, check {@code b}) — the same letters as the
 * 260802903 profile, only the class moved — while the other table user is a database
 * helper with no membership predicate.
 */
public final class DexKitDeletedGroupFingerprint {
    public static final String QUERY_TABLE_OWNERS = "inbox.deleted_group_owners";

    public static final String TABLE = "tbl_deleted_group_info";

    public static final String ANCHOR_CLASS = "symbols.inbox.deleted_group_repository_class";

    public static final String ANCHOR_FIELD = "symbols.inbox.deleted_group_repository_field";

    public static final String ANCHOR_CHECK = "symbols.inbox.deleted_group_check_method";

    private DexKitDeletedGroupFingerprint() {
    }

    /** One class that uses the table, with the shapes read live from the loader. */
    public record Candidate(String className, String singletonField, String checkMethod) {
        boolean complete() {
            return !singletonField.isEmpty() && !checkMethod.isEmpty();
        }
    }

    /**
     * Picks the unique table user that is the store. Zero or several matching
     * candidates stay unavailable: a second singleton-shaped table user would mean the
     * shape no longer identifies the store.
     */
    public static DexMatch<Candidate> evaluate(List<Candidate> candidates) {
        List<Candidate> matching = new ArrayList<>(candidates);
        matching.removeIf(candidate -> !candidate.complete());
        return DexMatch.unique(matching, candidates.isEmpty() ? "no_table_owner" : "no_membership_store",
                "ambiguous_membership_store");
    }
}
