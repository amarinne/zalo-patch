package com.ez.zalopatch;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import io.github.libxposed.service.XposedService;

/**
 * Inspects and requests LSPosed/LibXposed module scope for Zalo and registered clone packages.
 *
 * <p>Only modern builds bound to a non-LSPatch/NPatch {@link XposedService} expose scope requests.
 */
final class LsposedScopeHelper {
    static final long REQUEST_TIMEOUT_MS = 60_000L;
    private static final RequestGate DEFAULT_GATE = new RequestGate();

    enum Status {
        UNAVAILABLE("unavailable"),
        NO_TARGETS("no_targets"),
        MISSING("missing"),
        IN_SCOPE("in_scope"),
        UNKNOWN("unknown");

        final String wireValue;

        Status(String wireValue) {
            this.wireValue = wireValue;
        }
    }

    enum OutcomeKind {
        APPROVED("approved"),
        ALREADY_IN_SCOPE("already_in_scope"),
        FAILED("failed"),
        UNAVAILABLE("unavailable"),
        NO_TARGETS("no_targets"),
        IN_FLIGHT("in_flight");

        final String wireValue;

        OutcomeKind(String wireValue) {
            this.wireValue = wireValue;
        }
    }

    interface PackageProbe {
        boolean isInstalled(String packageName);
    }

    interface ScopeCallback {
        void onApproved(List<String> approved);

        void onFailed(String reason);
    }

    interface ServiceBridge {
        List<String> getScope();

        void requestScope(List<String> packages, ScopeCallback callback);
    }

    static final class Snapshot {
        final Status status;
        final List<String> installedTargets;
        final List<String> currentScope;
        final List<String> missingTargets;
        final boolean scopeReadable;
        final String error;
        final boolean multiUserProfiles;

        Snapshot(Status status, List<String> installedTargets, List<String> currentScope,
                 List<String> missingTargets, boolean scopeReadable, String error) {
            this(status, installedTargets, currentScope, missingTargets, scopeReadable, error, false);
        }

        Snapshot(Status status, List<String> installedTargets, List<String> currentScope,
                 List<String> missingTargets, boolean scopeReadable, String error,
                 boolean multiUserProfiles) {
            this.status = status;
            this.installedTargets = unmodifiableCopy(installedTargets);
            this.currentScope = unmodifiableCopy(currentScope);
            this.missingTargets = unmodifiableCopy(missingTargets);
            this.scopeReadable = scopeReadable;
            this.error = error == null ? "" : error;
            this.multiUserProfiles = multiUserProfiles;
        }

        boolean isVisible() {
            return status != Status.UNAVAILABLE;
        }

        List<String> requestablePackages() {
            return status == Status.MISSING || status == Status.UNKNOWN
                    ? missingTargets : Collections.emptyList();
        }
    }

    static final class RequestOutcome {
        final OutcomeKind kind;
        final List<String> packages;
        final String detail;
        final Snapshot snapshot;

        RequestOutcome(OutcomeKind kind, List<String> packages, String detail, Snapshot snapshot) {
            this.kind = kind;
            this.packages = unmodifiableCopy(packages);
            this.detail = detail == null ? "" : detail;
            this.snapshot = snapshot;
        }
    }

    static final class DispatchResult {
        final String outcome;
        final boolean requested;
        final List<String> requestedPackages;
        final String error;
        final Snapshot snapshot;

        DispatchResult(String outcome, boolean requested, List<String> requestedPackages,
                       String error, Snapshot snapshot) {
            this.outcome = outcome;
            this.requested = requested;
            this.requestedPackages = unmodifiableCopy(requestedPackages);
            this.error = error == null ? "" : error;
            this.snapshot = snapshot;
        }
    }

    static final class RequestGate {
        private long nextToken = 1L;
        private long activeToken;
        private long startedAtMs;

        synchronized long tryAcquire(long nowMs) {
            if (activeToken != 0L && nowMs - startedAtMs < REQUEST_TIMEOUT_MS) {
                return 0L;
            }
            activeToken = nextToken++;
            startedAtMs = nowMs;
            return activeToken;
        }

        synchronized void release(long token) {
            if (activeToken == token) {
                activeToken = 0L;
                startedAtMs = 0L;
            }
        }

        synchronized boolean isInFlight(long nowMs) {
            if (activeToken != 0L && nowMs - startedAtMs >= REQUEST_TIMEOUT_MS) {
                activeToken = 0L;
                startedAtMs = 0L;
            }
            return activeToken != 0L;
        }
    }

    private LsposedScopeHelper() {
    }

    static boolean isRequestInFlight() {
        return DEFAULT_GATE.isInFlight(SystemClock.elapsedRealtime());
    }

    static List<String> installedTargets(Set<String> additionalPackages, PackageProbe probe) {
        List<String> installed = new ArrayList<>();
        for (String packageName : InstanceSelection.candidates(additionalPackages)) {
            if (probe != null && probe.isInstalled(packageName)) {
                installed.add(packageName);
            }
        }
        return Collections.unmodifiableList(installed);
    }

    static Snapshot inspect(boolean supported, Set<String> additionalPackages,
                            PackageProbe probe, ServiceBridge bridge) {
        return inspect(supported, additionalPackages, probe, bridge, false);
    }

    static Snapshot inspect(boolean supported, Set<String> additionalPackages,
                            PackageProbe probe, ServiceBridge bridge,
                            boolean multiUserProfiles) {
        if (!supported || bridge == null) {
            return new Snapshot(Status.UNAVAILABLE, Collections.emptyList(),
                    Collections.emptyList(), Collections.emptyList(), false, "",
                    multiUserProfiles);
        }
        List<String> installed = installedTargets(additionalPackages, probe);
        List<String> scope;
        boolean readable;
        String error = "";
        try {
            scope = normalizePackages(bridge.getScope());
            readable = true;
        } catch (Throwable failure) {
            scope = Collections.emptyList();
            readable = false;
            error = safeError(failure);
        }
        if (installed.isEmpty()) {
            return new Snapshot(Status.NO_TARGETS, installed, scope,
                    Collections.emptyList(), readable, error, multiUserProfiles);
        }
        if (!readable) {
            return new Snapshot(Status.UNKNOWN, installed, scope, installed, false, error,
                    multiUserProfiles);
        }
        Set<String> scopeSet = new LinkedHashSet<>(scope);
        List<String> missing = new ArrayList<>();
        for (String packageName : installed) {
            if (!scopeSet.contains(packageName)) {
                missing.add(packageName);
            }
        }
        Status status = missing.isEmpty() ? Status.IN_SCOPE : Status.MISSING;
        return new Snapshot(status, installed, scope, missing, true, "", multiUserProfiles);
    }

    static Snapshot inspect(Context context) {
        if (context == null) {
            return new Snapshot(Status.UNAVAILABLE, Collections.emptyList(),
                    Collections.emptyList(), Collections.emptyList(), false, "", false);
        }
        Context module = HostPackages.base(context.getApplicationContext());
        return inspect(
                FrameworkConfig.supportsScopeRequests(module),
                HostPackages.additional(module),
                packageProbe(module),
                fromService(FrameworkConfig.currentService()),
                hasMultipleUserProfiles(module, null));
    }

    static boolean hasMultipleUserProfiles(Context context, RunningTargetStatus.QueryResult running) {
        int ownUser = ownAndroidUser();
        if (running != null && running.available) {
            for (RunningTargetStatus.Target target : running.targets) {
                if (target != null && target.androidUserId >= 0 && ownUser >= 0
                        && target.androidUserId != ownUser) {
                    return true;
                }
            }
        }
        if (context == null) return false;
        try {
            UserManager manager = (UserManager) context.getSystemService(Context.USER_SERVICE);
            if (manager != null) {
                List<android.os.UserHandle> profiles = manager.getUserProfiles();
                return profiles != null && profiles.size() > 1;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static int ownAndroidUser() {
        try {
            return ZaloInstance.androidUser(Process.myUid());
        } catch (Throwable ignored) {
            return -1;
        }
    }

    static List<String> missingFromCandidates(
            Context context, Collection<String> candidates) {
        if (context == null || candidates == null || candidates.isEmpty()) {
            return Collections.emptyList();
        }
        Snapshot snapshot = inspect(context);
        if (!snapshot.scopeReadable || snapshot.missingTargets.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> wanted = new LinkedHashSet<>(normalizePackages(candidates));
        List<String> missing = new ArrayList<>();
        for (String packageName : snapshot.missingTargets) {
            if (wanted.contains(packageName)) {
                missing.add(packageName);
            }
        }
        return Collections.unmodifiableList(missing);
    }

    static void request(boolean supported, Set<String> additionalPackages,
                        PackageProbe probe, ServiceBridge bridge,
                        List<String> explicitPackages, boolean force,
                        RequestGate gate, LongSupplier clockMs,
                        Consumer<RequestOutcome> onComplete) {
        Consumer<RequestOutcome> sink = onComplete == null ? ignored -> {} : onComplete;
        Snapshot snapshot = inspect(supported, additionalPackages, probe, bridge);
        if (!supported || bridge == null || snapshot.status == Status.UNAVAILABLE) {
            sink.accept(new RequestOutcome(OutcomeKind.UNAVAILABLE,
                    Collections.emptyList(), "", snapshot));
            return;
        }
        List<String> targets = resolveRequestTargets(
                snapshot, additionalPackages, probe, explicitPackages, force);
        if (targets == null) {
            sink.accept(new RequestOutcome(OutcomeKind.NO_TARGETS,
                    Collections.emptyList(), "", snapshot));
            return;
        }
        if (targets.isEmpty()) {
            sink.accept(new RequestOutcome(OutcomeKind.ALREADY_IN_SCOPE,
                    Collections.emptyList(), "", snapshot));
            return;
        }
        long token = gate.tryAcquire(clockMs.getAsLong());
        if (token == 0L) {
            sink.accept(new RequestOutcome(OutcomeKind.IN_FLIGHT, targets, "", snapshot));
            return;
        }
        AtomicBoolean finished = new AtomicBoolean(false);
        try {
            bridge.requestScope(targets, new ScopeCallback() {
                @Override
                public void onApproved(List<String> approved) {
                    if (!finished.compareAndSet(false, true)) return;
                    gate.release(token);
                    Snapshot refreshed = inspect(supported, additionalPackages, probe, bridge);
                    List<String> normalizedApproved = normalizePackages(approved);
                    OutcomeKind kind = !normalizedApproved.isEmpty()
                            || refreshed.status == Status.IN_SCOPE
                            ? OutcomeKind.APPROVED : OutcomeKind.FAILED;
                    sink.accept(new RequestOutcome(kind, normalizedApproved, "", refreshed));
                }

                @Override
                public void onFailed(String reason) {
                    if (!finished.compareAndSet(false, true)) return;
                    gate.release(token);
                    Snapshot refreshed = inspect(supported, additionalPackages, probe, bridge);
                    sink.accept(new RequestOutcome(OutcomeKind.FAILED, targets,
                            reason == null ? "" : reason.trim(), refreshed));
                }
            });
        } catch (Throwable failure) {
            if (!finished.compareAndSet(false, true)) return;
            gate.release(token);
            sink.accept(new RequestOutcome(OutcomeKind.FAILED, targets,
                    safeError(failure), snapshot));
        }
    }

    /**
     * Synchronous dispatch for {@link ConfigProvider#call} so CLI invocations do not block waiting
     * for the user to tap LSPosed's confirmation dialog.
     */
    static DispatchResult dispatch(boolean supported, Set<String> additionalPackages,
                                   PackageProbe probe, ServiceBridge bridge,
                                   List<String> explicitPackages, boolean force,
                                   RequestGate gate, LongSupplier clockMs) {
        Snapshot snapshot = inspect(supported, additionalPackages, probe, bridge);
        if (!supported || bridge == null || snapshot.status == Status.UNAVAILABLE) {
            return new DispatchResult(OutcomeKind.UNAVAILABLE.wireValue, false,
                    Collections.emptyList(), "", snapshot);
        }
        List<String> targets = resolveRequestTargets(
                snapshot, additionalPackages, probe, explicitPackages, force);
        if (targets == null) {
            return new DispatchResult(OutcomeKind.NO_TARGETS.wireValue, false,
                    Collections.emptyList(), "", snapshot);
        }
        if (targets.isEmpty()) {
            return new DispatchResult(OutcomeKind.ALREADY_IN_SCOPE.wireValue, false,
                    Collections.emptyList(), "", snapshot);
        }
        long token = gate.tryAcquire(clockMs.getAsLong());
        if (token == 0L) {
            return new DispatchResult(OutcomeKind.IN_FLIGHT.wireValue, false,
                    targets, "", snapshot);
        }
        AtomicBoolean finished = new AtomicBoolean(false);
        try {
            bridge.requestScope(targets, new ScopeCallback() {
                @Override
                public void onApproved(List<String> approved) {
                    if (finished.compareAndSet(false, true)) {
                        gate.release(token);
                    }
                }

                @Override
                public void onFailed(String reason) {
                    if (finished.compareAndSet(false, true)) {
                        gate.release(token);
                    }
                }
            });
            return new DispatchResult("dispatched", true, targets, "", snapshot);
        } catch (Throwable failure) {
            if (finished.compareAndSet(false, true)) {
                gate.release(token);
            }
            return new DispatchResult(OutcomeKind.FAILED.wireValue, false,
                    targets, safeError(failure), snapshot);
        }
    }

    /**
     * Runs a scope request on a background thread and posts the result to the main looper. Callers
     * passing UI callbacks should hold only a weak reference to any Activity or Fragment.
     */
    static void requestAsync(Context context, List<String> explicitPackages, boolean force,
                             Consumer<RequestOutcome> onComplete) {
        Context app = HostPackages.base(context.getApplicationContext());
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> request(
                FrameworkConfig.supportsScopeRequests(app),
                HostPackages.additional(app),
                packageProbe(app),
                fromService(FrameworkConfig.currentService()),
                explicitPackages,
                force,
                DEFAULT_GATE,
                SystemClock::elapsedRealtime,
                outcome -> {
                    if (onComplete != null) {
                        main.post(() -> onComplete.accept(outcome));
                    }
                }), "lsposed-scope-request").start();
    }

    static String outcomeMessage(Context context, RequestOutcome outcome) {
        return outcomeMessage(context, outcome, null);
    }

    static String outcomeMessage(Context context, RequestOutcome outcome,
                                 RunningTargetStatus.Summary running) {
        if (context == null || outcome == null) return null;
        switch (outcome.kind) {
            case APPROVED:
                return RunningTargetStatus.requiresManualForceStop(running)
                        ? context.getString(R.string.zp_lsposed_scope_granted)
                        : context.getString(R.string.zp_lsposed_scope_granted_next_launch);
            case ALREADY_IN_SCOPE:
                return context.getString(R.string.zp_lsposed_scope_already);
            case UNAVAILABLE:
                return context.getString(R.string.zp_lsposed_scope_unavailable);
            case NO_TARGETS:
                return context.getString(R.string.zp_dashboard_zalo_missing);
            case IN_FLIGHT:
                return null;
            case FAILED:
                return outcome.detail.isEmpty()
                        ? context.getString(R.string.zp_lsposed_scope_failed)
                        : context.getString(R.string.zp_lsposed_scope_failed_detail, outcome.detail);
        }
        return null;
    }

    static Bundle handleProviderCall(Context context, String requestedHost,
                                     boolean checkOnly, boolean force) {
        Context module = HostPackages.base(context.getApplicationContext());
        boolean supported = FrameworkConfig.supportsScopeRequests(module);
        Set<String> additional = HostPackages.additional(module);
        PackageProbe probe = packageProbe(module);
        ServiceBridge bridge = fromService(FrameworkConfig.currentService());
        boolean multiUser = hasMultipleUserProfiles(module, FrameworkConfig.runningTargets(module));
        List<String> explicit = requestedHost == null || requestedHost.isEmpty()
                ? null : Collections.singletonList(requestedHost);
        Bundle result = new Bundle();
        result.putBoolean("service_bound", FrameworkConfig.currentService() != null);
        result.putBoolean("supported", supported);
        result.putString("framework_name", FrameworkConfig.serviceFrameworkName(module));
        result.putBoolean("current_user_only", true);
        result.putBoolean("multi_user_profiles", multiUser);
        result.putInt("android_user", ownAndroidUser());
        if (checkOnly) {
            Snapshot snapshot = inspect(supported, additional, probe, bridge, multiUser);
            writeSnapshot(result, snapshot);
            result.putString("outcome", snapshot.status.wireValue);
            result.putBoolean("requested", false);
            result.putStringArrayList("requested_packages", new ArrayList<>());
            result.putString("error", snapshot.error);
            return result;
        }
        DispatchResult dispatched = dispatch(supported, additional, probe, bridge,
                explicit, force, DEFAULT_GATE, SystemClock::elapsedRealtime);
        writeSnapshot(result, dispatched.snapshot);
        result.putString("outcome", dispatched.outcome);
        result.putBoolean("requested", dispatched.requested);
        result.putStringArrayList("requested_packages", new ArrayList<>(dispatched.requestedPackages));
        result.putString("error", dispatched.error.isEmpty()
                ? dispatched.snapshot.error : dispatched.error);
        return result;
    }

    private static void writeSnapshot(Bundle result, Snapshot snapshot) {
        result.putString("status", snapshot.status.wireValue);
        result.putBoolean("scope_readable", snapshot.scopeReadable);
        result.putBoolean("all_in_scope", snapshot.status == Status.IN_SCOPE);
        result.putStringArrayList("installed_targets", new ArrayList<>(snapshot.installedTargets));
        result.putStringArrayList("current_scope", new ArrayList<>(snapshot.currentScope));
        result.putStringArrayList("missing_targets", new ArrayList<>(snapshot.missingTargets));
    }

    /**
     * Returns {@code null} when no installed targets exist, an empty list when every target is
     * already in scope, or the non-empty list of packages to request.
     */
    private static List<String> resolveRequestTargets(
            Snapshot snapshot, Set<String> additionalPackages, PackageProbe probe,
            List<String> explicitPackages, boolean force) {
        if (explicitPackages != null && !explicitPackages.isEmpty()) {
            List<String> installedExplicit = new ArrayList<>();
            for (String packageName : normalizePackages(explicitPackages)) {
                if (HostPackages.allows(additionalPackages, packageName)
                        && probe != null && probe.isInstalled(packageName)) {
                    installedExplicit.add(packageName);
                }
            }
            if (installedExplicit.isEmpty()) {
                return null;
            }
            if (force || !snapshot.scopeReadable) {
                return Collections.unmodifiableList(installedExplicit);
            }
            Set<String> scopeSet = new LinkedHashSet<>(snapshot.currentScope);
            List<String> missingExplicit = new ArrayList<>();
            for (String packageName : installedExplicit) {
                if (!scopeSet.contains(packageName)) {
                    missingExplicit.add(packageName);
                }
            }
            return Collections.unmodifiableList(missingExplicit);
        }
        if (snapshot.status == Status.NO_TARGETS) {
            return null;
        }
        if (snapshot.status == Status.IN_SCOPE) {
            return force ? snapshot.installedTargets : Collections.emptyList();
        }
        return snapshot.requestablePackages();
    }

    private static PackageProbe packageProbe(Context context) {
        PackageManager manager = context.getPackageManager();
        return packageName -> InstanceSelection.installed(manager, packageName);
    }

    static ServiceBridge fromService(XposedService service) {
        if (service == null) return null;
        return new ServiceBridge() {
            @Override
            public List<String> getScope() {
                return service.getScope();
            }

            @Override
            public void requestScope(List<String> packages, ScopeCallback callback) {
                service.requestScope(packages, new XposedService.OnScopeEventListener() {
                    @Override
                    public void onScopeRequestApproved(List<String> approved) {
                        callback.onApproved(approved);
                    }

                    @Override
                    public void onScopeRequestFailed(String message) {
                        callback.onFailed(message);
                    }
                });
            }
        };
    }

    private static List<String> normalizePackages(Collection<String> packages) {
        if (packages == null || packages.isEmpty()) {
            return Collections.emptyList();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String item : packages) {
            if (item == null) continue;
            String trimmed = item.trim();
            if (!trimmed.isEmpty()) {
                normalized.add(trimmed);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(normalized));
    }

    private static List<String> unmodifiableCopy(List<String> items) {
        if (items == null || items.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<>(items));
    }

    private static String safeError(Throwable failure) {
        if (failure == null) return "";
        String message = failure.getMessage();
        return message != null && !message.trim().isEmpty()
                ? message.trim() : failure.getClass().getSimpleName();
    }
}
