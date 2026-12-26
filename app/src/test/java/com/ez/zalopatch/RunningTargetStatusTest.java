package com.ez.zalopatch;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class RunningTargetStatusTest {
    private static final String CLONE = "com.zing.zalo.clone";

    @Test
    public void evaluateHandlesUnavailableAndNotRunning() {
        RunningTargetStatus.Summary unavailable = RunningTargetStatus.evaluate(
                RunningTargetStatus.QueryResult.unavailable(), HostPackages.ZALO, 433);
        assertEquals(RunningTargetStatus.SummaryState.UNAVAILABLE, unavailable.state());
        assertTrue(RunningTargetStatus.requiresManualForceStop(unavailable));

        RunningTargetStatus.Target unrelated = new RunningTargetStatus.Target(
                10234, 1001, "com.example.other", RunningTargetStatus.TargetState.UP_TO_DATE, 433);
        RunningTargetStatus.Summary notRunning = RunningTargetStatus.evaluate(
                RunningTargetStatus.QueryResult.available(Collections.singletonList(unrelated)),
                HostPackages.ZALO, 433);
        assertEquals(RunningTargetStatus.SummaryState.NOT_RUNNING, notRunning.state());
        assertTrue(notRunning.matchingTargets().isEmpty());
        assertFalse(RunningTargetStatus.requiresManualForceStop(notRunning));
    }

    @Test
    public void evaluateMatchesMainAndSubProcessesAndDetectsVersionMismatchAndUsers() {
        RunningTargetStatus.Target user0Main = new RunningTargetStatus.Target(
                10100, 2001, HostPackages.ZALO, RunningTargetStatus.TargetState.UP_TO_DATE, 433);
        RunningTargetStatus.Target user999Push = new RunningTargetStatus.Target(
                99910100, 2002, HostPackages.ZALO + ":push",
                RunningTargetStatus.TargetState.UP_TO_DATE, 433);
        RunningTargetStatus.Target cloneProc = new RunningTargetStatus.Target(
                10200, 2003, CLONE, RunningTargetStatus.TargetState.FAILED, 433);

        RunningTargetStatus.Summary zalo = RunningTargetStatus.evaluate(
                RunningTargetStatus.QueryResult.available(
                        Arrays.asList(user0Main, user999Push, cloneProc)),
                HostPackages.ZALO, 433);
        assertEquals(RunningTargetStatus.SummaryState.UP_TO_DATE, zalo.state());
        assertEquals(2, zalo.matchingTargets().size());
        assertEquals(Arrays.asList(0, 999), zalo.androidUserIds());
        assertFalse(zalo.versionMismatch());
        assertTrue(RunningTargetStatus.requiresManualForceStop(zalo));

        RunningTargetStatus.Summary staleByVersion = RunningTargetStatus.evaluate(
                RunningTargetStatus.QueryResult.available(Collections.singletonList(user0Main)),
                HostPackages.ZALO, 434);
        assertEquals(RunningTargetStatus.SummaryState.STALE, staleByVersion.state());
        assertTrue(staleByVersion.versionMismatch());

        RunningTargetStatus.Summary cloneSummary = RunningTargetStatus.evaluate(
                RunningTargetStatus.QueryResult.available(
                        Arrays.asList(user0Main, user999Push, cloneProc)),
                CLONE, 433);
        assertEquals(RunningTargetStatus.SummaryState.FAILED, cloneSummary.state());
        assertEquals(Collections.singletonList(0), cloneSummary.androidUserIds());
    }

    @Test
    public void evaluatePrioritizesFailedOverReloadingOverStaleOverUpToDate() {
        RunningTargetStatus.Target ok = new RunningTargetStatus.Target(
                10100, 1, HostPackages.ZALO, RunningTargetStatus.TargetState.UP_TO_DATE, 433);
        RunningTargetStatus.Target stale = new RunningTargetStatus.Target(
                10100, 2, HostPackages.ZALO + ":a", RunningTargetStatus.TargetState.STALE, 433);
        RunningTargetStatus.Target reloading = new RunningTargetStatus.Target(
                10100, 3, HostPackages.ZALO + ":b", RunningTargetStatus.TargetState.RELOADING, 433);
        RunningTargetStatus.Target failed = new RunningTargetStatus.Target(
                10100, 4, HostPackages.ZALO + ":c", RunningTargetStatus.TargetState.FAILED, 433);

        assertEquals(RunningTargetStatus.SummaryState.FAILED,
                RunningTargetStatus.evaluate(
                        RunningTargetStatus.QueryResult.available(
                                Arrays.asList(ok, stale, reloading, failed)),
                        HostPackages.ZALO, 433).state());
        assertEquals(RunningTargetStatus.SummaryState.RELOADING,
                RunningTargetStatus.evaluate(
                        RunningTargetStatus.QueryResult.available(
                                Arrays.asList(ok, stale, reloading)),
                        HostPackages.ZALO, 433).state());
        assertEquals(RunningTargetStatus.SummaryState.STALE,
                RunningTargetStatus.evaluate(
                        RunningTargetStatus.QueryResult.available(Arrays.asList(ok, stale)),
                        HostPackages.ZALO, 433).state());
    }

    @Test
    public void resolveIdentityBadgeCoversEveryTargetStateAndFallback() {
        RunningTargetStatus.Summary unavailable = RunningTargetStatus.Summary.unavailable();
        assertEquals(RunningTargetStatus.IdentityBadge.RESTART_REQUIRED,
                RunningTargetStatus.resolveIdentityBadge(unavailable, true, 0));
        assertEquals(RunningTargetStatus.IdentityBadge.PENDING_CHANGES,
                RunningTargetStatus.resolveIdentityBadge(unavailable, false, 2));
        assertEquals(RunningTargetStatus.IdentityBadge.NO_PENDING,
                RunningTargetStatus.resolveIdentityBadge(unavailable, false, 0));

        RunningTargetStatus.Summary notRunning = new RunningTargetStatus.Summary(
                RunningTargetStatus.SummaryState.NOT_RUNNING,
                Collections.emptyList(), Collections.emptyList(), false);
        assertEquals(RunningTargetStatus.IdentityBadge.NEXT_LAUNCH,
                RunningTargetStatus.resolveIdentityBadge(notRunning, true, 0));
        assertEquals(RunningTargetStatus.IdentityBadge.NEXT_LAUNCH,
                RunningTargetStatus.resolveIdentityBadge(notRunning, false, 3));
        assertEquals(RunningTargetStatus.IdentityBadge.NO_PENDING,
                RunningTargetStatus.resolveIdentityBadge(notRunning, false, 0));

        RunningTargetStatus.Summary failed = new RunningTargetStatus.Summary(
                RunningTargetStatus.SummaryState.FAILED,
                Collections.emptyList(), Collections.emptyList(), false);
        assertEquals(RunningTargetStatus.IdentityBadge.LOAD_FAILED,
                RunningTargetStatus.resolveIdentityBadge(failed, false, 0));

        RunningTargetStatus.Summary stale = new RunningTargetStatus.Summary(
                RunningTargetStatus.SummaryState.STALE,
                Collections.emptyList(), Collections.emptyList(), true);
        assertEquals(RunningTargetStatus.IdentityBadge.RESTART_REQUIRED,
                RunningTargetStatus.resolveIdentityBadge(stale, false, 0));

        RunningTargetStatus.Summary reloading = new RunningTargetStatus.Summary(
                RunningTargetStatus.SummaryState.RELOADING,
                Collections.emptyList(), Collections.emptyList(), false);
        assertEquals(RunningTargetStatus.IdentityBadge.RELOADING,
                RunningTargetStatus.resolveIdentityBadge(reloading, false, 0));
    }
}
