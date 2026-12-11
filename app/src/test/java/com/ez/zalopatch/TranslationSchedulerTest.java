package com.ez.zalopatch;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public final class TranslationSchedulerTest {
    private static final class ManualExecutor implements java.util.concurrent.Executor {
        final Queue<Runnable> tasks = new ArrayDeque<>();
        @Override public void execute(Runnable command) { tasks.add(command); }
        void drainAll() { while (!tasks.isEmpty()) tasks.poll().run(); }
        void runOne() { if (!tasks.isEmpty()) tasks.poll().run(); }
    }

    private static TranslationRequests.Request req(TranslationRequests.Priority p, int mode, long rev, String text, List<String> ctx) {
        return new TranslationRequests.Request(p, "t1", "m_" + text, 1L, mode,
                new TranslationApiConfig("https://api.example.com/v1", "sk-1234", "gpt-4o-mini", ""),
                rev, text, "auto", "vi", ctx);
    }

    @Test
    public void ordersPriorityWithFairnessAndDeduplicatesSubscribers() {
        ManualExecutor workers = new ManualExecutor();
        List<String> executed = new ArrayList<>();
        TranslationRequests scheduler = new TranslationRequests(null, workers, Runnable::run,
                (m, cfg, text, s, t, ctx) -> {
                    executed.add(text);
                    return new TranslationEngine.Outcome("tr:" + text, "en", "google", "");
                }, () -> 1000L, null, 1);

        List<TranslationRequests.Subscriber> strongRefs = new ArrayList<>();
        List<String> received = new ArrayList<>();
        TranslationRequests.Subscriber sBlock = r -> received.add("block:" + r.outcome().translatedText);
        strongRefs.add(sBlock);
        scheduler.submit(req(TranslationRequests.Priority.MANUAL, 0, 1, "blocker", Collections.emptyList()), sBlock);

        // Enqueue 5 visible auto jobs, 1 draft, 1 manual, and 1 duplicate of auto_1.
        for (int i = 1; i <= 5; i++) {
            int idx = i;
            TranslationRequests.Subscriber sub = r -> received.add("a" + idx + ":" + r.outcome().translatedText);
            strongRefs.add(sub);
            scheduler.submit(req(TranslationRequests.Priority.VISIBLE_AUTO, 0, 1, "auto_" + i, Collections.emptyList()), sub);
        }
        TranslationRequests.Subscriber dupSub = r -> received.add("dup:" + r.outcome().translatedText);
        strongRefs.add(dupSub);
        long dupId = scheduler.submit(req(TranslationRequests.Priority.VISIBLE_AUTO, 0, 1, "auto_1", Collections.emptyList()), dupSub);
        assertTrue(dupId > 0);

        TranslationRequests.Subscriber draftSub = r -> received.add("draft");
        TranslationRequests.Subscriber manualSub = r -> received.add("manual");
        strongRefs.add(draftSub); strongRefs.add(manualSub);
        scheduler.submit(req(TranslationRequests.Priority.ACTIVE_DRAFT, 0, 1, "draft_1", Collections.emptyList()), draftSub);
        scheduler.submit(req(TranslationRequests.Priority.MANUAL, 0, 1, "manual_1", Collections.emptyList()), manualSub);

        workers.drainAll();
        // Order: blocker (already running) -> manual_1 -> draft_1 -> auto_5 -> auto_4 -> auto_3 -> auto_1 (4th auto picks oldest!) -> auto_2
        assertEquals(List.of("blocker", "manual_1", "draft_1", "auto_5", "auto_4", "auto_3", "auto_1", "auto_2"), executed);
        assertTrue(received.contains("dup:tr:auto_1"));
        assertTrue(received.contains("a1:tr:auto_1"));
    }

    @Test
    public void boundsQueueAt32AndEvictsObsoleteBeforeLive() {
        ManualExecutor workers = new ManualExecutor();
        TranslationRequests scheduler = new TranslationRequests(null, workers, Runnable::run,
                (m, cfg, text, s, t, ctx) -> new TranslationEngine.Outcome("ok", "en", "google", ""),
                () -> 0L, null, 1);

        List<TranslationRequests.Subscriber> pins = new ArrayList<>();
        TranslationRequests.Subscriber blocker = r -> {};
        pins.add(blocker);
        scheduler.submit(req(TranslationRequests.Priority.VISIBLE_AUTO, 0, 1, "running", Collections.emptyList()), blocker);

        final boolean[] aliveFirst = {true};
        TranslationRequests.Subscriber obsolete = new TranslationRequests.Subscriber() {
            @Override public boolean isAlive() { return aliveFirst[0]; }
            @Override public void onResult(TranslationRequests.Result result) {}
        };
        pins.add(obsolete);
        scheduler.submit(req(TranslationRequests.Priority.VISIBLE_AUTO, 0, 1, "stale_0", Collections.emptyList()), obsolete);

        for (int i = 1; i < 32; i++) {
            TranslationRequests.Subscriber s = r -> {};
            pins.add(s);
            scheduler.submit(req(TranslationRequests.Priority.VISIBLE_AUTO, 0, 1, "job_" + i, Collections.emptyList()), s);
        }
        assertEquals(32, scheduler.queuedCount());
        aliveFirst[0] = false;
        TranslationRequests.Subscriber extra = r -> {};
        pins.add(extra);
        assertTrue(scheduler.submit(req(TranslationRequests.Priority.MANUAL, 0, 1, "manual_hi", Collections.emptyList()), extra) > 0);
        assertEquals(32, scheduler.queuedCount());
        workers.drainAll();
    }

    @Test
    public void tracksElapsedRealtimeHealthPauseCooldownAndFallbackCacheIsolation() {
        AtomicLong clock = new AtomicLong(10_000L);
        FrameworkConfigPublicationTest.Preferences prefs = new FrameworkConfigPublicationTest.Preferences();
        TranslationCacheStore cache = new TranslationCacheStore(prefs.prefs);
        AtomicInteger calls = new AtomicInteger();
        List<List<String>> seenCtx = new ArrayList<>();

        TranslationRequests scheduler = new TranslationRequests(cache, Runnable::run, Runnable::run,
                (mode, cfg, text, s, t, ctx) -> {
                    int call = calls.incrementAndGet();
                    seenCtx.add(ctx);
                    if (call == 1 && mode == TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK && text.equals("hello")) {
                        // AI AUTH failure + Google fallback success!
                        return new TranslationEngine.Outcome("xin chao", "en", TranslationEngine.Route.GOOGLE,
                                "", TranslationEngine.FailureKind.NONE, 0L,
                                TranslationEngine.FailureKind.AUTH, "HTTP 401");
                    }
                    if (mode == TranslationModes.ENGINE_GOOGLE_FREE) {
                        return new TranslationEngine.Outcome("g:" + text, "en", "google", "");
                    }
                    return new TranslationEngine.Outcome("ai:" + text, "en", "ai", "");
                }, clock::get, null, 2);

        List<TranslationRequests.Result> results = new ArrayList<>();
        TranslationRequests.Subscriber sub = results::add;
        List<String> ctx = List.of("prev 1", "prev 2");

        // 1. AI fails with AUTH and falls back to Google -> AI becomes PAUSED, entry cached under Google (NOT AI!).
        scheduler.submit(req(TranslationRequests.Priority.VISIBLE_AUTO, TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK, 1, "hello", ctx), sub);
        assertEquals(1, results.size());
        assertEquals("xin chao", results.get(0).outcome().translatedText);
        assertTrue(results.get(0).outcome().degraded());
        assertEquals(TranslationRequests.HealthStatus.PAUSED, scheduler.health(TranslationEngine.Route.AI, 1).status());
        assertEquals(ctx, seenCtx.get(0));

        // 2. While AI paused on rev 1, second auto request goes straight to Google cache/route with degraded AI cause!
        scheduler.submit(req(TranslationRequests.Priority.VISIBLE_AUTO, TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK, 1, "hello", ctx), sub);
        assertEquals(1, calls.get()); // Hit Google cache!
        assertTrue(results.get(1).fromCache());
        assertTrue(results.get(1).outcome().degraded());

        // 3. Config revision bumps to 2 -> AI pause clears, AND Google fallback cache entry does NOT satisfy healthy AI lookup!
        assertEquals(TranslationRequests.HealthStatus.HEALTHY, scheduler.health(TranslationEngine.Route.AI, 2).status());
        scheduler.submit(req(TranslationRequests.Priority.VISIBLE_AUTO, TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK, 2, "hello", ctx), sub);
        assertEquals(2, calls.get());
        assertFalse(results.get(2).fromCache());
        assertEquals("ai:hello", results.get(2).outcome().translatedText);

        // 4. Rate limit honors full Retry-After (>30s) via elapsedRealtime clock.
        scheduler.recordManualTestResult(new TranslationEngine.Outcome("", "", TranslationEngine.Route.AI, "HTTP 429",
                TranslationEngine.FailureKind.RATE_LIMITED, 120_000L, TranslationEngine.FailureKind.NONE, ""), 2);
        assertEquals(TranslationRequests.HealthStatus.COOLDOWN, scheduler.health(TranslationEngine.Route.AI, 2).status());
        assertEquals(130_000L, scheduler.health(TranslationEngine.Route.AI, 2).cooldownUntilMs());
        clock.set(130_000L);
        assertNotEquals(TranslationRequests.HealthStatus.COOLDOWN, scheduler.health(TranslationEngine.Route.AI, 2).status());
    }

    @Test
    public void pendingCountsOnlyIncomingJobsAndRetryLiftsGoogleCooldown() {
        ManualExecutor workers = new ManualExecutor();
        TranslationRequests scheduler = new TranslationRequests(null, workers, Runnable::run,
                (m, cfg, text, s, t, ctx) -> new TranslationEngine.Outcome("", "", TranslationEngine.Route.GOOGLE, "HTTP 429",
                        TranslationEngine.FailureKind.RATE_LIMITED, 0L, TranslationEngine.FailureKind.NONE, ""), () -> 1000L, null, 2);
        TranslationRequests.Subscriber sub = r -> { };
        scheduler.submit(req(TranslationRequests.Priority.VISIBLE_AUTO, TranslationModes.ENGINE_GOOGLE_FREE, 1, "hello", Collections.emptyList()), sub);
        scheduler.submit(new TranslationRequests.Request(TranslationRequests.Priority.ACTIVE_DRAFT, "t2", "", 1L, TranslationModes.ENGINE_GOOGLE_FREE,
                null, 1, "draft", "auto", "vi", Collections.emptyList()), sub);
        assertTrue(scheduler.hasPending("t1"));
        assertFalse(scheduler.hasPending("t2"));
        workers.drainAll();
        assertFalse(scheduler.hasPending("t1"));
        assertEquals(TranslationRequests.HealthStatus.COOLDOWN, scheduler.health(TranslationEngine.Route.GOOGLE, 1).status());
        scheduler.clearCooldowns(1);
        assertNotEquals(TranslationRequests.HealthStatus.COOLDOWN, scheduler.health(TranslationEngine.Route.GOOGLE, 1).status());
    }
}
