package com.ez.zalopatch;

import android.os.Bundle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import io.github.libxposed.service.HookedTarget;

/**
 * Maps LibXposed Service 102 {@link HookedTarget} snapshots to pure status values for the
 * Dashboard identity chip, rootless apply flow, and CLI provider diagnostics.
 */
final class RunningTargetStatus {
    enum TargetState {
        UP_TO_DATE("up_to_date"),
        STALE("stale"),
        RELOADING("reloading"),
        FAILED("failed");

        final String wireValue;

        TargetState(String wireValue) {
            this.wireValue = wireValue;
        }
    }

    enum SummaryState {
        UNAVAILABLE("unavailable"),
        NOT_RUNNING("not_running"),
        UP_TO_DATE("up_to_date"),
        STALE("stale"),
        RELOADING("reloading"),
        FAILED("failed");

        final String wireValue;

        SummaryState(String wireValue) {
            this.wireValue = wireValue;
        }
    }

    enum IdentityBadge {
        LOAD_FAILED,
        RESTART_REQUIRED,
        RELOADING,
        NEXT_LAUNCH,
        PENDING_CHANGES,
        NO_PENDING
    }

    static final class Target {
        final int uid;
        final int androidUserId;
        final int pid;
        final String processName;
        final TargetState state;
        final long loadedVersionCode;

        Target(int uid, int pid, String processName, TargetState state, long loadedVersionCode) {
            this.uid = uid;
            this.androidUserId = ZaloInstance.androidUser(uid);
            this.pid = pid;
            this.processName = processName == null ? "" : processName;
            this.state = state == null ? TargetState.UP_TO_DATE : state;
            this.loadedVersionCode = loadedVersionCode;
        }

        static Target fromHookedTarget(HookedTarget raw) {
            TargetState mapped;
            HookedTarget.State rawState = raw.getState();
            if (rawState == null) {
                mapped = TargetState.UP_TO_DATE;
            } else {
                switch (rawState) {
                    case UP_TO_DATE:
                        mapped = TargetState.UP_TO_DATE;
                        break;
                    case STALE:
                        mapped = TargetState.STALE;
                        break;
                    case RELOADING:
                        mapped = TargetState.RELOADING;
                        break;
                    case FAILED:
                        mapped = TargetState.FAILED;
                        break;
                    default:
                        mapped = TargetState.UP_TO_DATE;
                        break;
                }
            }
            return new Target(
                    raw.getUid(),
                    raw.getPid(),
                    raw.getProcessName(),
                    mapped,
                    raw.getLoadedVersionCode());
        }

        boolean matchesPackage(String packageName) {
            if (packageName == null || packageName.isEmpty() || processName.isEmpty()) {
                return false;
            }
            return processName.equals(packageName) || processName.startsWith(packageName + ":");
        }
    }

    static final class QueryResult {
        final boolean available;
        final List<Target> targets;

        private QueryResult(boolean available, List<Target> targets) {
            this.available = available;
            this.targets = targets == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(targets));
        }

        static QueryResult unavailable() {
            return new QueryResult(false, Collections.emptyList());
        }

        static QueryResult available(List<Target> targets) {
            return new QueryResult(true, targets);
        }
    }

    static final class Summary {
        final SummaryState state;
        final List<Target> matchingTargets;
        final List<Integer> androidUserIds;
        final boolean versionMismatch;

        Summary(SummaryState state, List<Target> matchingTargets,
                List<Integer> androidUserIds, boolean versionMismatch) {
            this.state = state;
            this.matchingTargets = matchingTargets == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(matchingTargets));
            this.androidUserIds = androidUserIds == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(androidUserIds));
            this.versionMismatch = versionMismatch;
        }

        static Summary unavailable() {
            return new Summary(SummaryState.UNAVAILABLE, Collections.emptyList(),
                    Collections.emptyList(), false);
        }
    }

    private RunningTargetStatus() {
    }

    static Summary evaluate(QueryResult query, String packageName, int currentVersionCode) {
        if (query == null || !query.available || packageName == null || packageName.isEmpty()) {
            return Summary.unavailable();
        }
        List<Target> matching = new ArrayList<>();
        Set<Integer> users = new TreeSet<>();
        boolean hasFailed = false;
        boolean hasReloading = false;
        boolean hasStale = false;
        boolean versionMismatch = false;
        for (Target target : query.targets) {
            if (target == null || !target.matchesPackage(packageName)) {
                continue;
            }
            matching.add(target);
            if (target.androidUserId >= 0) {
                users.add(target.androidUserId);
            }
            if (target.state == TargetState.FAILED) {
                hasFailed = true;
            } else if (target.state == TargetState.RELOADING) {
                hasReloading = true;
            } else if (target.state == TargetState.STALE) {
                hasStale = true;
            }
            if (currentVersionCode > 0 && target.loadedVersionCode > 0L
                    && target.loadedVersionCode != currentVersionCode) {
                versionMismatch = true;
                hasStale = true;
            }
        }
        if (matching.isEmpty()) {
            return new Summary(SummaryState.NOT_RUNNING, Collections.emptyList(),
                    Collections.emptyList(), false);
        }
        SummaryState state = hasFailed ? SummaryState.FAILED
                : hasReloading ? SummaryState.RELOADING
                : hasStale ? SummaryState.STALE
                : SummaryState.UP_TO_DATE;
        return new Summary(state, matching, new ArrayList<>(users), versionMismatch);
    }

    static IdentityBadge resolveIdentityBadge(Summary summary, boolean prepare, int pendingCount) {
        SummaryState state = summary == null ? SummaryState.UNAVAILABLE : summary.state;
        switch (state) {
            case FAILED:
                return IdentityBadge.LOAD_FAILED;
            case RELOADING:
                return IdentityBadge.RELOADING;
            case STALE:
                return IdentityBadge.RESTART_REQUIRED;
            case NOT_RUNNING:
                return (prepare || pendingCount > 0)
                        ? IdentityBadge.NEXT_LAUNCH : IdentityBadge.NO_PENDING;
            case UP_TO_DATE:
            case UNAVAILABLE:
                if (prepare) return IdentityBadge.RESTART_REQUIRED;
                if (pendingCount > 0) return IdentityBadge.PENDING_CHANGES;
                return IdentityBadge.NO_PENDING;
        }
        return IdentityBadge.NO_PENDING;
    }

    /**
     * Rootless users only need to manually force-stop Zalo when a hooked process may still be
     * running (or when target status is unavailable).
     */
    static boolean requiresManualForceStop(Summary summary) {
        return summary == null || summary.state != SummaryState.NOT_RUNNING;
    }

    static Bundle toProviderBundle(boolean supported, QueryResult query,
                                   String targetPackage, int currentVersionCode) {
        QueryResult safeQuery = query == null ? QueryResult.unavailable() : query;
        Summary summary = evaluate(safeQuery, targetPackage, currentVersionCode);
        Bundle result = new Bundle();
        result.putBoolean("supported", supported);
        result.putBoolean("available", safeQuery.available);
        result.putString("package_name", targetPackage);
        result.putString("status", summary.state.wireValue);
        result.putBoolean("version_mismatch", summary.versionMismatch);
        result.putBoolean("requires_manual_force_stop", requiresManualForceStop(summary));
        result.putInt("target_count", summary.matchingTargets.size());
        ArrayList<Integer> userIds = new ArrayList<>(summary.androidUserIds);
        ArrayList<Integer> pids = new ArrayList<>(summary.matchingTargets.size());
        ArrayList<String> processNames = new ArrayList<>(summary.matchingTargets.size());
        ArrayList<String> states = new ArrayList<>(summary.matchingTargets.size());
        long[] loadedVersionCodes = new long[summary.matchingTargets.size()];
        for (int index = 0; index < summary.matchingTargets.size(); index++) {
            Target item = summary.matchingTargets.get(index);
            pids.add(item.pid);
            processNames.add(item.processName);
            states.add(item.state.wireValue);
            loadedVersionCodes[index] = item.loadedVersionCode;
        }
        result.putIntegerArrayList("android_user_ids", userIds);
        result.putIntegerArrayList("pids", pids);
        result.putStringArrayList("process_names", processNames);
        result.putStringArrayList("states", states);
        result.putLongArray("loaded_version_codes", loadedVersionCodes);
        return result;
    }
}
