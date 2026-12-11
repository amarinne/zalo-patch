package com.ez.zalopatch;

import android.os.Handler;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.LongSupplier;

/** Shared translation scheduler: 4 workers, bounded 32-job priority queue, weak subscribers, route health/cooldowns. */
public final class TranslationRequests {
    public static final int WORKER_COUNT = 4, MAX_QUEUED_JOBS = 32;
    public static final long DEFAULT_RATE_LIMIT_MS = 10_000L, DEFAULT_QUOTA_MS = 60_000L, DEFAULT_TRANSIENT_MS = 8_000L;
    public enum Priority { MANUAL, ACTIVE_DRAFT, VISIBLE_AUTO }
    public enum HealthStatus { HEALTHY, DEGRADED, COOLDOWN, PAUSED }
    public interface Subscriber { default boolean isAlive() { return true; } void onResult(Result result); }
    public interface ExecutorFn { TranslationEngine.Outcome execute(int mode, TranslationApiConfig cfg, String text, String src, String tgt, List<String> ctx); }

    public record Request(Priority priority, String threadId, String msgKey, long frameGeneration, int engineMode,
                          TranslationApiConfig apiConfig, long configRevision, String text, String sourceHint, String targetLang, List<String> recentContext) {
        public String providerFingerprint() { return Optional.ofNullable(apiConfig).map(TranslationApiConfig::cacheFingerprint).orElse(""); }
        public String contextDigest() { return TranslationCacheStore.contextDigest(recentContext); }
        public String dedupeKey() { return engineMode + "|" + configRevision + "|" + TranslationModes.canonicalCode(sourceHint) + "|" + TranslationModes.canonicalCode(targetLang) + "|" + contextDigest() + "|" + text; }
    }
    public record Result(Request request, TranslationEngine.Outcome outcome, boolean fromCache, long requestId) {}
    public record HealthSnapshot(HealthStatus status, TranslationEngine.FailureKind lastFailureKind, String lastError, long cooldownUntilMs, long configRevision) {
        public static final HealthSnapshot HEALTHY = new HealthSnapshot(HealthStatus.HEALTHY, TranslationEngine.FailureKind.NONE, "", 0L, 0L);
    }

    private static final EnumSet<TranslationEngine.FailureKind> HARD_PAUSE = EnumSet.of(
            TranslationEngine.FailureKind.AUTH, TranslationEngine.FailureKind.NOT_CONFIGURED, TranslationEngine.FailureKind.MODEL_UNAVAILABLE);
    private static final Map<TranslationEngine.FailureKind, Long> COOLDOWN_DEFAULTS = Map.of(
            TranslationEngine.FailureKind.RATE_LIMITED, DEFAULT_RATE_LIMIT_MS, TranslationEngine.FailureKind.QUOTA, DEFAULT_QUOTA_MS);

    private static final class RouteHealth {
        long configRevision, cooldownUntilMs;
        boolean hardPaused;
        TranslationEngine.FailureKind lastKind = TranslationEngine.FailureKind.NONE;
        String lastError = "";
    }

    private static final class Job {
        final long id; final String dedupeKey; final Request request; Priority priority;
        final List<WeakReference<Subscriber>> subscribers = new ArrayList<>();
        Job(long id, Request req, Subscriber sub) { this.id = id; this.dedupeKey = req.dedupeKey(); this.request = req; this.priority = req.priority; this.subscribers.add(new WeakReference<>(sub)); }
        boolean hasLiveSubscribers() { subscribers.removeIf(r -> { Subscriber s = r.get(); return s == null || !s.isAlive(); }); return !subscribers.isEmpty(); }
        List<Subscriber> liveSubscribers() { return subscribers.stream().map(WeakReference::get).filter(s -> s != null && s.isAlive()).collect(java.util.stream.Collectors.toList()); }
    }

    private final Object lock = new Object();
    private final TranslationCacheStore cache;
    private final Executor workerExecutor, deliveryExecutor;
    private final ExecutorFn engineFn;
    private final LongSupplier clockMs;
    private final Handler coalescingHandler;
    private final int maxWorkers;
    private final Map<String, Job> activeJobs = new HashMap<>();
    private final List<Job> queued = new ArrayList<>();
    private final Map<Object, Set<Subscriber>> anchorPins = Collections.synchronizedMap(new WeakHashMap<>());
    private final RouteHealth aiHealth = new RouteHealth(), googleHealth = new RouteHealth();
    private final AtomicLong seqGen = new AtomicLong();
    private final AtomicInteger autoDispatchCount = new AtomicInteger();
    private final Set<String> pendingRefreshes = Collections.synchronizedSet(new LinkedHashSet<>());
    private int runningWorkers;

    public TranslationRequests(TranslationCacheStore cache, Handler mainHandler) {
        this(cache, Executors.newFixedThreadPool(WORKER_COUNT), mainHandler::post, TranslationEngine::translate, SystemClock::elapsedRealtime, mainHandler, WORKER_COUNT);
    }

    TranslationRequests(TranslationCacheStore cache, Executor workerExecutor, Executor deliveryExecutor,
                        ExecutorFn engineFn, LongSupplier clockMs, Handler coalescingHandler, int maxWorkers) {
        this.cache = cache; this.workerExecutor = workerExecutor; this.deliveryExecutor = deliveryExecutor;
        this.engineFn = engineFn; this.clockMs = clockMs; this.coalescingHandler = coalescingHandler; this.maxWorkers = Math.max(1, maxWorkers);
    }

    public long submit(Request req, Subscriber subscriber) { return submit(req, null, subscriber); }

    public long submit(Request req, Object anchor, Subscriber subscriber) {
        if (req == null || subscriber == null || !subscriber.isAlive()) return -1L;
        Optional.ofNullable(anchor).ifPresent(a -> { synchronized (anchorPins) { anchorPins.computeIfAbsent(a, k -> new LinkedHashSet<>()).add(subscriber); } });
        Job toRun; long jobId;
        synchronized (lock) {
            Job existing = activeJobs.get(req.dedupeKey());
            if (existing != null) {
                existing.subscribers.add(new WeakReference<>(subscriber));
                existing.priority = req.priority.ordinal() < existing.priority.ordinal() ? req.priority : existing.priority;
                return existing.id;
            }
            pruneObsoleteLocked();
            if (queued.size() >= MAX_QUEUED_JOBS && !evictForLocked(req.priority)) return -1L;
            Job job = new Job(seqGen.incrementAndGet(), req, subscriber);
            jobId = job.id; activeJobs.put(job.dedupeKey, job); queued.add(job); toRun = pollNextLocked();
        }
        Optional.ofNullable(toRun).ifPresent(this::dispatch);
        return jobId;
    }

    public int queuedCount() { synchronized (lock) { return queued.size(); } }
    public int inFlightCount() { synchronized (lock) { return runningWorkers; } }

    public HealthSnapshot health(TranslationEngine.Route route, long configRevision) {
        synchronized (lock) {
            RouteHealth h = route == TranslationEngine.Route.AI ? aiHealth : googleHealth;
            if (route == TranslationEngine.Route.AI && h.configRevision != configRevision) return HealthSnapshot.HEALTHY;
            if (h.hardPaused) return new HealthSnapshot(HealthStatus.PAUSED, h.lastKind, h.lastError, 0L, h.configRevision);
            long now = clockMs.getAsLong();
            if (now < h.cooldownUntilMs) return new HealthSnapshot(HealthStatus.COOLDOWN, h.lastKind, h.lastError, h.cooldownUntilMs, h.configRevision);
            return h.lastKind != TranslationEngine.FailureKind.NONE ? new HealthSnapshot(HealthStatus.DEGRADED, h.lastKind, h.lastError, 0L, h.configRevision) : HealthSnapshot.HEALTHY;
        }
    }

    public void clearAiPause(long configRevision) {
        synchronized (lock) { aiHealth.configRevision = configRevision; aiHealth.hardPaused = false; aiHealth.cooldownUntilMs = 0L; aiHealth.lastKind = TranslationEngine.FailureKind.NONE; aiHealth.lastError = ""; }
    }
    /** User retry: also lifts the Google cooldown that automatic requests respect. */
    public void clearCooldowns(long configRevision) { synchronized (lock) { clearAiPause(configRevision); googleHealth.cooldownUntilMs = 0L; } }
    public boolean hasPending(String threadId) { synchronized (lock) { return activeJobs.values().stream().anyMatch(j -> j.request.threadId.equals(threadId) && !j.request.msgKey.isEmpty()); } }
    public void recordManualTestResult(TranslationEngine.Outcome out, long configRevision) {
        Optional.ofNullable(out).ifPresent(o -> { synchronized (lock) { if (o.ok()) clearAiPause(configRevision); else recordRouteFailureLocked(aiHealth, configRevision, o.failureKind, o.error, o.retryAfterMs, true); } });
    }
    public void scheduleCoalescedRefresh(String threadId, Runnable action) {
        if (Objects.requireNonNullElse(threadId, "").isEmpty() || action == null || !pendingRefreshes.add(threadId)) return;
        Runnable run = () -> { pendingRefreshes.remove(threadId); action.run(); };
        Optional.ofNullable(coalescingHandler).ifPresentOrElse(h -> h.postDelayed(run, 32L), () -> deliveryExecutor.execute(run));
    }
    public void shutdown() { if (workerExecutor instanceof ExecutorService es) es.shutdownNow(); }

    private void dispatch(Job job) {
        workerExecutor.execute(() -> {
            try { executeJob(job); } finally {
                Job next;
                synchronized (lock) { activeJobs.remove(job.dedupeKey, job); runningWorkers--; next = pollNextLocked(); }
                Optional.ofNullable(next).ifPresent(this::dispatch);
            }
        });
    }

    private void executeJob(Job job) {
        if (!job.hasLiveSubscribers()) return;
        Request req = job.request;
        boolean manual = job.priority == Priority.MANUAL;
        String ctxDigest = req.contextDigest(), fp = req.providerFingerprint();
        int mode = req.engineMode;
        TranslationEngine.FailureKind degKind = TranslationEngine.FailureKind.NONE; String degErr = "";
        synchronized (lock) {
            long now = clockMs.getAsLong();
            if (aiHealth.configRevision != req.configRevision) clearAiPause(req.configRevision);
            boolean aiBlocked = !manual && (aiHealth.hardPaused || now < aiHealth.cooldownUntilMs);
            if (mode == TranslationModes.ENGINE_CUSTOM_AI && aiBlocked) {
                deliver(job, new TranslationEngine.Outcome("", "", TranslationEngine.Route.AI, aiHealth.lastError, aiHealth.lastKind, Math.max(0L, aiHealth.cooldownUntilMs - now), TranslationEngine.FailureKind.NONE, ""), false);
                return;
            }
            if (mode == TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK && aiBlocked) { degKind = aiHealth.lastKind; degErr = aiHealth.lastError; mode = TranslationModes.ENGINE_GOOGLE_FREE; }
            if (mode == TranslationModes.ENGINE_GOOGLE_FREE && !manual && now < googleHealth.cooldownUntilMs) {
                deliver(job, new TranslationEngine.Outcome("", "", TranslationEngine.Route.GOOGLE, googleHealth.lastError, googleHealth.lastKind, Math.max(0L, googleHealth.cooldownUntilMs - now), degKind, degErr), false);
                return;
            }
        }
        String lookupRoute = mode == TranslationModes.ENGINE_GOOGLE_FREE ? "google" : "ai";
        TranslationCacheStore.Cached hit = Optional.ofNullable(cache)
                .map(c -> c.getOrLoad(TranslationCacheStore.cacheKey(lookupRoute, fp, req.sourceHint, req.targetLang, req.text, ctxDigest))).orElse(null);
        if (hit != null) {
            deliver(job, new TranslationEngine.Outcome(hit.translated, hit.detectedLang,
                    TranslationEngine.Route.fromWire(hit.route.isEmpty() ? lookupRoute : hit.route), "", TranslationEngine.FailureKind.NONE, 0L, degKind, degErr), true);
            return;
        }
        TranslationEngine.Outcome out = engineFn.execute(mode, req.apiConfig, req.text, req.sourceHint, req.targetLang,
                mode == TranslationModes.ENGINE_GOOGLE_FREE ? Collections.emptyList() : req.recentContext);
        if (degKind != TranslationEngine.FailureKind.NONE && out.fallbackKind == TranslationEngine.FailureKind.NONE) {
            out = new TranslationEngine.Outcome(out.translatedText, out.detectedSourceLang, out.actualRoute, out.error, out.failureKind, out.retryAfterMs, degKind, degErr);
        }
        recordOutcome(req.engineMode, req.configRevision, out);
        if (out.ok() && cache != null) {
            cache.put(TranslationCacheStore.cacheKey(out.actualRoute.cacheTag(), fp, req.sourceHint, req.targetLang, req.text, ctxDigest),
                    out.translatedText, out.detectedSourceLang, out.actualRoute.wire);
        }
        deliver(job, out, false);
    }

    private void recordOutcome(int requestedMode, long rev, TranslationEngine.Outcome out) {
        synchronized (lock) {
            if (aiHealth.configRevision != rev) clearAiPause(rev);
            if (out.actualRoute == TranslationEngine.Route.AI) {
                if (out.ok()) clearAiPause(rev); else recordRouteFailureLocked(aiHealth, rev, out.failureKind, out.error, out.retryAfterMs, true);
                return;
            }
            if (requestedMode == TranslationModes.ENGINE_AI_WITH_FREE_FALLBACK && out.fallbackKind != TranslationEngine.FailureKind.NONE) {
                recordRouteFailureLocked(aiHealth, rev, out.fallbackKind, out.fallbackError, out.retryAfterMs, true);
            }
            if (out.actualRoute.isGoogle()) {
                if (out.ok()) { googleHealth.cooldownUntilMs = 0L; googleHealth.lastKind = out.fallbackKind; googleHealth.lastError = out.fallbackError; }
                else recordRouteFailureLocked(googleHealth, rev, out.failureKind, out.error, out.retryAfterMs, false);
            }
        }
    }

    private void recordRouteFailureLocked(RouteHealth h, long rev, TranslationEngine.FailureKind kind, String error, long retryAfterMs, boolean allowHardPause) {
        h.configRevision = rev; h.lastKind = kind; h.lastError = Objects.requireNonNullElse(error, "");
        if (allowHardPause && HARD_PAUSE.contains(kind)) { h.hardPaused = true; h.cooldownUntilMs = 0L; return; }
        h.cooldownUntilMs = clockMs.getAsLong() + (retryAfterMs > 0L ? retryAfterMs : COOLDOWN_DEFAULTS.getOrDefault(kind, DEFAULT_TRANSIENT_MS));
    }

    private void deliver(Job job, TranslationEngine.Outcome out, boolean fromCache) {
        List<Subscriber> live = job.liveSubscribers();
        synchronized (anchorPins) { anchorPins.values().forEach(set -> set.removeAll(live)); }
        if (live.isEmpty()) return;
        Result result = new Result(job.request, out, fromCache, job.id);
        deliveryExecutor.execute(() -> live.stream().filter(Subscriber::isAlive).forEach(s -> s.onResult(result)));
    }

    private void pruneObsoleteLocked() {
        for (Iterator<Job> it = queued.iterator(); it.hasNext(); ) {
            Job j = it.next();
            if (!j.hasLiveSubscribers()) { it.remove(); activeJobs.remove(j.dedupeKey, j); }
        }
    }

    private boolean evictForLocked(Priority incoming) {
        Job victim = queued.stream().filter(j -> j.priority.ordinal() >= incoming.ordinal())
                .max(Comparator.comparingInt((Job j) -> j.priority.ordinal()).thenComparing(Comparator.comparingLong((Job j) -> j.id).reversed())).orElse(null);
        if (victim == null || (victim.priority == Priority.MANUAL && incoming != Priority.MANUAL)) return false;
        queued.remove(victim); activeJobs.remove(victim.dedupeKey, victim); return true;
    }

    private Job pollNextLocked() {
        pruneObsoleteLocked();
        if (runningWorkers >= maxWorkers || queued.isEmpty()) return null;
        boolean pickOldestAuto = queued.stream().noneMatch(j -> j.priority != Priority.VISIBLE_AUTO) && (autoDispatchCount.incrementAndGet() % 4) == 0;
        Job best = Collections.min(queued, Comparator.comparingInt((Job j) -> j.priority.ordinal())
                .thenComparing((a, b) -> a.priority == Priority.VISIBLE_AUTO && !pickOldestAuto ? Long.compare(b.id, a.id) : Long.compare(a.id, b.id)));
        queued.remove(best); runningWorkers++; return best;
    }
}
