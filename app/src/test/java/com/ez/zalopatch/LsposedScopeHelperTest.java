package com.ez.zalopatch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LsposedScopeHelperTest {
    private static final String CLONE_A = "com.zing.zalo.clonea";
    private static final String CLONE_B = "com.zing.zalo.cloneb";

    @Test
    public void inspectReturnsUnavailableWhenUnsupportedOrUnbound() {
        FakeBridge bridge = new FakeBridge(Collections.singletonList(HostPackages.ZALO));
        LsposedScopeHelper.Snapshot unsupported = LsposedScopeHelper.inspect(
                false, Collections.emptySet(), pkg -> true, bridge);
        assertEquals(LsposedScopeHelper.Status.UNAVAILABLE, unsupported.status());
        assertFalse(unsupported.isVisible());
        assertTrue(unsupported.requestablePackages().isEmpty());

        LsposedScopeHelper.Snapshot unbound = LsposedScopeHelper.inspect(
                true, Collections.emptySet(), pkg -> true, null);
        assertEquals(LsposedScopeHelper.Status.UNAVAILABLE, unbound.status());
        assertFalse(unbound.isVisible());
    }

    @Test
    public void inspectResolvesInScopeAndMissingAcrossOriginalAndInstalledClones() {
        Set<String> clones = new LinkedHashSet<>(Arrays.asList(CLONE_B, CLONE_A));
        // CLONE_B is registered but not installed, so it must not be treated as missing.
        LsposedScopeHelper.PackageProbe probe = pkg -> HostPackages.ZALO.equals(pkg) || CLONE_A.equals(pkg);
        FakeBridge bridge = new FakeBridge(Collections.singletonList(HostPackages.ZALO));

        LsposedScopeHelper.Snapshot missing = LsposedScopeHelper.inspect(true, clones, probe, bridge);
        assertEquals(LsposedScopeHelper.Status.MISSING, missing.status());
        assertTrue(missing.isVisible());
        assertTrue(missing.scopeReadable());
        assertEquals(Arrays.asList(HostPackages.ZALO, CLONE_A), missing.installedTargets());
        assertEquals(Collections.singletonList(CLONE_A), missing.missingTargets());
        assertEquals(Collections.singletonList(CLONE_A), missing.requestablePackages());

        bridge.scope.add(CLONE_A);
        LsposedScopeHelper.Snapshot complete = LsposedScopeHelper.inspect(true, clones, probe, bridge);
        assertEquals(LsposedScopeHelper.Status.IN_SCOPE, complete.status());
        assertTrue(complete.missingTargets().isEmpty());
        assertTrue(complete.requestablePackages().isEmpty());
    }

    @Test
    public void inspectHandlesNoInstalledTargetsAndUnreadableScope() {
        FakeBridge bridge = new FakeBridge(Collections.emptyList());
        LsposedScopeHelper.Snapshot noTargets = LsposedScopeHelper.inspect(
                true, Collections.singleton(CLONE_A), pkg -> false, bridge);
        assertEquals(LsposedScopeHelper.Status.NO_TARGETS, noTargets.status());
        assertTrue(noTargets.isVisible());
        assertTrue(noTargets.installedTargets().isEmpty());

        bridge.scopeFailure = new RuntimeException("binder died");
        LsposedScopeHelper.Snapshot unknown = LsposedScopeHelper.inspect(
                true, Collections.emptySet(), HostPackages.ZALO::equals, bridge);
        assertEquals(LsposedScopeHelper.Status.UNKNOWN, unknown.status());
        assertFalse(unknown.scopeReadable());
        assertEquals("binder died", unknown.error());
        assertEquals(Collections.singletonList(HostPackages.ZALO), unknown.requestablePackages());
    }

    @Test
    public void requestApprovesMissingPackagesAndRefreshesSnapshot() {
        FakeBridge bridge = new FakeBridge(Collections.emptyList());
        LsposedScopeHelper.RequestGate gate = new LsposedScopeHelper.RequestGate();
        AtomicLong clock = new AtomicLong(1_000L);
        AtomicReference<LsposedScopeHelper.RequestOutcome> outcome = new AtomicReference<>();

        LsposedScopeHelper.request(true, Collections.singleton(CLONE_A),
                pkg -> HostPackages.ZALO.equals(pkg) || CLONE_A.equals(pkg),
                bridge, null, false, gate, clock::get, outcome::set);

        assertTrue(gate.isInFlight(clock.get()));
        assertEquals(Arrays.asList(HostPackages.ZALO, CLONE_A), bridge.lastRequested);

        // Concurrent request while in flight is rejected cleanly without issuing a second IPC.
        AtomicReference<LsposedScopeHelper.RequestOutcome> duplicate = new AtomicReference<>();
        LsposedScopeHelper.request(true, Collections.singleton(CLONE_A),
                pkg -> HostPackages.ZALO.equals(pkg) || CLONE_A.equals(pkg),
                bridge, null, false, gate, clock::get, duplicate::set);
        assertEquals(LsposedScopeHelper.OutcomeKind.IN_FLIGHT, duplicate.get().kind());
        assertEquals(1, bridge.requestCount);

        bridge.scope.add(HostPackages.ZALO);
        bridge.scope.add(CLONE_A);
        bridge.lastCallback.onApproved(Arrays.asList(HostPackages.ZALO, CLONE_A));

        assertFalse(gate.isInFlight(clock.get()));
        assertEquals(LsposedScopeHelper.OutcomeKind.APPROVED, outcome.get().kind());
        assertEquals(LsposedScopeHelper.Status.IN_SCOPE, outcome.get().snapshot().status());
        assertEquals(Arrays.asList(HostPackages.ZALO, CLONE_A), outcome.get().packages());
    }

    @Test
    public void requestShortCircuitsWhenAlreadyInScopeUnlessForced() {
        FakeBridge bridge = new FakeBridge(Collections.singletonList(HostPackages.ZALO));
        LsposedScopeHelper.RequestGate gate = new LsposedScopeHelper.RequestGate();
        AtomicReference<LsposedScopeHelper.RequestOutcome> outcome = new AtomicReference<>();

        LsposedScopeHelper.request(true, Collections.emptySet(), HostPackages.ZALO::equals,
                bridge, null, false, gate, () -> 500L, outcome::set);
        assertEquals(LsposedScopeHelper.OutcomeKind.ALREADY_IN_SCOPE, outcome.get().kind());
        assertEquals(0, bridge.requestCount);

        LsposedScopeHelper.request(true, Collections.emptySet(), HostPackages.ZALO::equals,
                bridge, null, true, gate, () -> 500L, outcome::set);
        assertEquals(1, bridge.requestCount);
        assertEquals(Collections.singletonList(HostPackages.ZALO), bridge.lastRequested);
        bridge.lastCallback.onApproved(Collections.singletonList(HostPackages.ZALO));
        assertEquals(LsposedScopeHelper.OutcomeKind.APPROVED, outcome.get().kind());
    }

    @Test
    public void requestRejectsUnregisteredExplicitPackageAndHandlesFailures() {
        FakeBridge bridge = new FakeBridge(Collections.emptyList());
        LsposedScopeHelper.RequestGate gate = new LsposedScopeHelper.RequestGate();
        AtomicReference<LsposedScopeHelper.RequestOutcome> outcome = new AtomicReference<>();

        LsposedScopeHelper.request(true, Collections.emptySet(), pkg -> true, bridge,
                Collections.singletonList(CLONE_A), false, gate, () -> 1_000L, outcome::set);
        assertEquals(LsposedScopeHelper.OutcomeKind.NO_TARGETS, outcome.get().kind());
        assertEquals(0, bridge.requestCount);

        // Framework rejection callback releases gate and returns failure detail.
        LsposedScopeHelper.request(true, Collections.emptySet(), HostPackages.ZALO::equals,
                bridge, null, false, gate, () -> 1_000L, outcome::set);
        bridge.lastCallback.onFailed("User rejected");
        assertFalse(gate.isInFlight(1_000L));
        assertEquals(LsposedScopeHelper.OutcomeKind.FAILED, outcome.get().kind());
        assertEquals("User rejected", outcome.get().detail());

        // Empty approved list with missing scope does not claim approval.
        LsposedScopeHelper.request(true, Collections.emptySet(), HostPackages.ZALO::equals,
                bridge, null, false, gate, () -> 2_000L, outcome::set);
        bridge.lastCallback.onApproved(Collections.emptyList());
        assertEquals(LsposedScopeHelper.OutcomeKind.FAILED, outcome.get().kind());

        // Synchronous throw from requestScope releases gate and reports error.
        bridge.requestFailure = new IllegalStateException("service error");
        LsposedScopeHelper.request(true, Collections.emptySet(), HostPackages.ZALO::equals,
                bridge, null, false, gate, () -> 3_000L, outcome::set);
        assertFalse(gate.isInFlight(3_000L));
        assertEquals(LsposedScopeHelper.OutcomeKind.FAILED, outcome.get().kind());
        assertEquals("service error", outcome.get().detail());
    }

    @Test
    public void requestGateExpiresStuckInFlightRequestAfterTimeout() {
        LsposedScopeHelper.RequestGate gate = new LsposedScopeHelper.RequestGate();
        long first = gate.tryAcquire(10_000L);
        assertTrue(first > 0L);
        assertEquals(0L, gate.tryAcquire(10_000L + LsposedScopeHelper.REQUEST_TIMEOUT_MS - 1L));
        long recovered = gate.tryAcquire(10_000L + LsposedScopeHelper.REQUEST_TIMEOUT_MS);
        assertTrue(recovered > first);
        // Releasing the stale token must not clear the newly acquired request.
        gate.release(first);
        assertTrue(gate.isInFlight(10_000L + LsposedScopeHelper.REQUEST_TIMEOUT_MS + 1L));
        gate.release(recovered);
        assertFalse(gate.isInFlight(10_000L + LsposedScopeHelper.REQUEST_TIMEOUT_MS + 1L));
    }

    @Test
    public void dispatchReturnsImmediatelyForProviderCall() {
        FakeBridge bridge = new FakeBridge(Collections.emptyList());
        LsposedScopeHelper.RequestGate gate = new LsposedScopeHelper.RequestGate();

        LsposedScopeHelper.DispatchResult dispatched = LsposedScopeHelper.dispatch(
                true, Collections.emptySet(), HostPackages.ZALO::equals,
                bridge, null, false, gate, () -> 1_000L);
        assertTrue(dispatched.requested());
        assertEquals("dispatched", dispatched.outcome());
        assertEquals(Collections.singletonList(HostPackages.ZALO), dispatched.requestedPackages());
        assertTrue(gate.isInFlight(1_000L));

        bridge.lastCallback.onApproved(Collections.singletonList(HostPackages.ZALO));
        assertFalse(gate.isInFlight(1_000L));
    }

    private static final class FakeBridge implements LsposedScopeHelper.ServiceBridge {
        final List<String> scope;
        RuntimeException scopeFailure;
        RuntimeException requestFailure;
        int requestCount;
        List<String> lastRequested = Collections.emptyList();
        LsposedScopeHelper.ScopeCallback lastCallback;

        FakeBridge(List<String> initialScope) {
            this.scope = new ArrayList<>(initialScope);
        }

        @Override
        public List<String> getScope() {
            if (scopeFailure != null) throw scopeFailure;
            return new ArrayList<>(scope);
        }

        @Override
        public void requestScope(List<String> packages, LsposedScopeHelper.ScopeCallback callback) {
            requestCount++;
            lastRequested = new ArrayList<>(packages);
            lastCallback = callback;
            if (requestFailure != null) throw requestFailure;
        }
    }
}
