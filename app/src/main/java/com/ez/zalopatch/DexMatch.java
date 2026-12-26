package com.ez.zalopatch;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Collection;

/** One anchor's outcome. A value exists only when exactly one candidate qualified. */
@NullMarked
public record DexMatch<T>(@Nullable T value, String status) {
    public static final String RESOLVED = "resolved";
    public static final String NO_CANDIDATES = "no_candidates";
    public static final String NO_QUALIFYING_CANDIDATE = "confidence_below_threshold";
    public static final String AMBIGUOUS_CANDIDATES = "ambiguous_margin";

    public static <T> DexMatch<T> of(T value) {
        return new DexMatch<>(value, RESOLVED);
    }

    public static <T> DexMatch<T> none(String status) {
        return new DexMatch<>(null, status);
    }

    public static <T> DexMatch<T> unique(Collection<T> matches, String noneStatus, String ambiguousStatus) {
        return matches.size() == 1 ? of(matches.iterator().next())
                : none(matches.isEmpty() ? noneStatus : ambiguousStatus);
    }

    public boolean resolved() {
        return value != null;
    }

    public T get() {
        if (value == null) throw new IllegalStateException(status);
        return value;
    }
}
