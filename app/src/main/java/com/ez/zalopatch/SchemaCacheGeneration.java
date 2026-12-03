package com.ez.zalopatch;

import java.util.concurrent.atomic.AtomicLong;

final class SchemaCacheGeneration {
    private static final AtomicLong GENERATION = new AtomicLong();

    private SchemaCacheGeneration() {
    }

    static long current() {
        return GENERATION.get();
    }

    static void invalidate() {
        GENERATION.incrementAndGet();
    }
}
