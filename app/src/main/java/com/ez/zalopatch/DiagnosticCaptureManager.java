package com.ez.zalopatch;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;

/** Owns the bounded debug-property lifecycle for guided capture. */
final class DiagnosticCaptureManager {
    private static final String PREFS = "diagnostic_capture_v1";

    private DiagnosticCaptureManager() {
    }

    static StartResult start(Context context, String category, String description) {
        if (!DiagnosticReportContract.validCategory(category)
                || !DiagnosticReportContract.validDescription(description)) {
            return StartResult.failure(StartFailure.INVALID_INPUT);
        }
        if (!cancel(context)) return StartResult.failure(StartFailure.RESTORE_FAILED);
        DiagnosticsState.clearRuntimeDiscoveryRequest(context);
        DiagnosticDraftStore.clear(context);
        DiagnosticRootProcessRunner runner = new DiagnosticRootProcessRunner();
        boolean scopedTarget = requiresScopedCapture(context);
        RootAccess.State rootState = scopedTarget
                ? (RootAccess.hasFreshCache(context)
                ? RootAccess.cached(context) : RootAccess.State.ABSENT)
                : RootAccess.getOrProbe(context);
        boolean debugLoggingManaged = rootState == RootAccess.State.GRANTED && !scopedTarget;
        Session session = new Session(
                DiagnosticReportContract.newReportId(), category, description,
                System.currentTimeMillis(), SystemClock.elapsedRealtime(),
                debugLoggingManaged && HookConfig.isDebugEnabled(), rootState,
                debugLoggingManaged, HostPackages.transportHost(context), scopedTarget);
        if (!writeSession(context, session)) {
            return StartResult.failure(StartFailure.STATE_WRITE_FAILED);
        }
        // The timeout alarm is a single module-wide broadcast that resolves the original scope.
        // A selected clone capture is metadata-only, so it must not replace or cancel that alarm.
        if (!session.scopedTarget) {
            scheduleTimeout(context, session.startedAtElapsedMs);
        }
        if (debugLoggingManaged && !setDebugLogging(runner, true)) {
            if (setDebugLogging(runner, session.previousDebugLogging)) {
                clearSession(context);
                cancelTimeout(context);
                return StartResult.failure(StartFailure.DEBUG_ENABLE_FAILED);
            }
            return StartResult.failure(StartFailure.RESTORE_FAILED);
        }
        if (!scopedTarget && "compatibility".equals(category)
                && !SymbolSchema.active(context).valid
                && !DiagnosticsState.requestRuntimeDiscovery(context)) {
            DiagnosticsState.clearRuntimeDiscoveryRequest(context);
            if (session.debugLoggingManaged) {
                setDebugLogging(runner, session.previousDebugLogging);
            }
            clearSession(context);
            cancelTimeout(context);
            return StartResult.failure(StartFailure.STATE_WRITE_FAILED);
        }
        return StartResult.success(session);
    }

    /** Root capture commands filter the canonical install; a selected clone is unsupported. */
    static boolean requiresScopedCapture(Context context) {
        if (context == null) return false;
        return !HostPackages.scopeSuffix(context).isEmpty()
                || !HostPackages.ZALO.equals(HostPackages.transportHost(context));
    }

    static FinishedCapture finish(Context context) {
        Session session = readSession(context);
        if (session == null || expired(session, SystemClock.elapsedRealtime())) {
            expireIfNeeded(context);
            return null;
        }
        DiagnosticRootProcessRunner runner = new DiagnosticRootProcessRunner();
        if (session.scopedTarget) {
            // Never substitute canonical process/log evidence for a selected clone. The metadata
            // report remains available and explicitly records that root capture was unavailable.
            if (session.debugLoggingManaged
                    && !setDebugLogging(runner, session.previousDebugLogging)) {
                return null;
            }
            clearSession(context);
            return new FinishedCapture(session, System.currentTimeMillis(),
                    new DiagnosticCaptureCollector.CapturedData(
                            "unavailable_target_scope", session.rootState.reportValue(),
                            "", "", "",
                            java.util.Collections.singletonList("root_capture_target_scope"),
                            java.util.Collections.emptyMap()));
        }
        DiagnosticCaptureCollector.CapturedData data =
                new DiagnosticCaptureCollector(runner).collect(
                        session.startedAtWallMs, session.rootState);
        if (session.debugLoggingManaged
                && !setDebugLogging(runner, session.previousDebugLogging)) {
            return null;
        }
        if ("compatibility".equals(session.category)
                && !SymbolSchema.active(context).valid) {
            DiagnosticsState.clearRuntimeDiscoveryRequest(context);
        }
        clearSession(context);
        cancelTimeout(context);
        return new FinishedCapture(session, System.currentTimeMillis(), data);
    }

    static boolean cancel(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        // A first capture in a clone scope has no stored host yet, so decide from the context as
        // well: the module-wide timeout alarm belongs to the original and must survive.
        boolean scopedTarget = requiresScopedCapture(context) || scopedTarget(prefs);
        if (!prefs.getBoolean(KEY_ACTIVE, false)) {
            DiagnosticsState.clearRuntimeDiscoveryRequest(context);
            if (!scopedTarget) cancelTimeout(context);
            return true;
        }
        boolean previous = prefs.getBoolean(KEY_PREVIOUS_DEBUG, false);
        if (debugManaged(prefs)
                && !setDebugLogging(new DiagnosticRootProcessRunner(), previous)) return false;
        if ("compatibility".equals(prefs.getString(KEY_CATEGORY, ""))) {
            DiagnosticsState.clearRuntimeDiscoveryRequest(context);
        }
        clearSession(context);
        if (!scopedTarget) cancelTimeout(context);
        DiagnosticDraftStore.clear(context);
        return true;
    }

    static boolean expireIfNeeded(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_ACTIVE, false)) return false;
        boolean scopedTarget = requiresScopedCapture(context) || scopedTarget(prefs);
        Session session = readSession(context);
        if (session != null && !expired(session, SystemClock.elapsedRealtime())) return false;
        boolean previous = prefs.getBoolean(KEY_PREVIOUS_DEBUG, false);
        if (debugManaged(prefs)
                && !setDebugLogging(new DiagnosticRootProcessRunner(), previous)) return false;
        if ("compatibility".equals(prefs.getString(KEY_CATEGORY, ""))) {
            DiagnosticsState.clearRuntimeDiscoveryRequest(context);
        }
        clearSession(context);
        if (!scopedTarget) cancelTimeout(context);
        DiagnosticDraftStore.clear(context);
        return true;
    }

    static Session current(Context context) {
        return readSession(context);
    }

    static boolean expired(Session session, long nowElapsedMs) {
        return session == null || session.startedAtElapsedMs < 0L
                || nowElapsedMs < session.startedAtElapsedMs
                || nowElapsedMs - session.startedAtElapsedMs >= DiagnosticReportContract.TTL_MS;
    }

    private static boolean setDebugLogging(
            DiagnosticRootProcessRunner runner, boolean enabled) {
        DiagnosticRootProcessRunner.Result write = runner.run(
                "setprop debug.zalopatch " + (enabled ? "1" : "0"),
                DiagnosticReportContract.COMMAND_TIMEOUT_MS);
        if (!write.successful()) return false;
        DiagnosticRootProcessRunner.Result read = runner.run(
                "getprop debug.zalopatch", DiagnosticReportContract.COMMAND_TIMEOUT_MS);
        if (!read.successful()) return false;
        String value = lastNonBlankLine(read.output);
        return enabled ? "1".equals(value) || "true".equalsIgnoreCase(value)
                : !"1".equals(value) && !"true".equalsIgnoreCase(value);
    }

    private static String lastNonBlankLine(String value) {
        String result = "";
        if (value == null) return result;
        for (String line : value.split("\\r?\\n")) {
            if (!line.trim().isEmpty()) result = line.trim();
        }
        return result;
    }

    private static Session readSession(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(KEY_ACTIVE, false)) return null;
        String reportId = prefs.getString(KEY_REPORT_ID, "");
        String category = prefs.getString(KEY_CATEGORY, "");
        String description = prefs.getString(KEY_DESCRIPTION, "");
        if (!DiagnosticReportContract.validReportId(reportId)
                || !DiagnosticReportContract.validCategory(category)
                || !DiagnosticReportContract.validDescription(description)) {
            return null;
        }
        boolean managed = debugManaged(prefs);
        String hostPackage = prefs.getString(KEY_HOST_PACKAGE, HostPackages.ZALO);
        return new Session(reportId, category, description,
                prefs.getLong(KEY_STARTED_WALL, -1L),
                prefs.getLong(KEY_STARTED_ELAPSED, -1L),
                prefs.getBoolean(KEY_PREVIOUS_DEBUG, false),
                prefs.contains(KEY_ROOT_STATE)
                        ? parseRootState(prefs.getString(KEY_ROOT_STATE, ""))
                        : managed ? RootAccess.State.GRANTED : RootAccess.State.ABSENT,
                managed, hostPackage, !HostPackages.ZALO.equals(hostPackage));
    }

    private static boolean writeSession(Context context, Session session) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ACTIVE, true)
                .putString(KEY_REPORT_ID, session.reportId)
                .putString(KEY_CATEGORY, session.category)
                .putString(KEY_DESCRIPTION, session.description)
                .putLong(KEY_STARTED_WALL, session.startedAtWallMs)
                .putLong(KEY_STARTED_ELAPSED, session.startedAtElapsedMs)
                .putBoolean(KEY_PREVIOUS_DEBUG, session.previousDebugLogging)
                .putString(KEY_ROOT_STATE, session.rootState.name())
                .putBoolean(KEY_DEBUG_MANAGED, session.debugLoggingManaged)
                .putString(KEY_HOST_PACKAGE, session.hostPackage)
                .commit();
    }

    private static void clearSession(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit();
    }

    private static void scheduleTimeout(Context context, long startedAtElapsedMs) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms != null) {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    startedAtElapsedMs + DiagnosticReportContract.TTL_MS,
                    timeoutIntent(context));
        }
    }

    private static void cancelTimeout(Context context) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms != null) alarms.cancel(timeoutIntent(context));
    }

    private static PendingIntent timeoutIntent(Context context) {
        return PendingIntent.getBroadcast(context, 0,
                new Intent().setClassName(context,
                        ModuleIpcContract.MODULE_PACKAGE + ".DiagnosticCaptureTimeoutReceiver"),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    enum StartFailure {
        INVALID_INPUT,
        ROOT_DENIED,
        ROOT_ERROR,
        RESTORE_FAILED,
        STATE_WRITE_FAILED,
        DEBUG_ENABLE_FAILED
    }

    static final class StartResult {
        final Session session;
        final StartFailure failure;

        private StartResult(Session session, StartFailure failure) {
            this.session = session;
            this.failure = failure;
        }

        static StartResult success(Session session) {
            return new StartResult(session, null);
        }

        static StartResult failure(StartFailure failure) {
            return new StartResult(null, failure);
        }

        boolean successful() {
            return session != null;
        }
    }

    static final class Session {
        final String reportId;
        final String category;
        final String description;
        final long startedAtWallMs;
        final long startedAtElapsedMs;
        final boolean previousDebugLogging;
        final RootAccess.State rootState;
        final boolean debugLoggingManaged;
        final String hostPackage;
        final boolean scopedTarget;

        Session(String reportId, String category, String description, long startedAtWallMs,
                long startedAtElapsedMs, boolean previousDebugLogging,
                RootAccess.State rootState, boolean debugLoggingManaged, String hostPackage,
                boolean scopedTarget) {
            this.reportId = reportId;
            this.category = category;
            this.description = description;
            this.startedAtWallMs = startedAtWallMs;
            this.startedAtElapsedMs = startedAtElapsedMs;
            this.previousDebugLogging = previousDebugLogging;
            this.rootState = rootState == null ? RootAccess.State.ABSENT : rootState;
            this.debugLoggingManaged = debugLoggingManaged;
            this.hostPackage = hostPackage == null ? HostPackages.ZALO : hostPackage;
            this.scopedTarget = scopedTarget;
        }
    }

    static final class FinishedCapture {
        final Session session;
        final long finishedAtWallMs;
        final DiagnosticCaptureCollector.CapturedData data;

        FinishedCapture(Session session, long finishedAtWallMs,
                        DiagnosticCaptureCollector.CapturedData data) {
            this.session = session;
            this.finishedAtWallMs = finishedAtWallMs;
            this.data = data;
        }
    }

    private static final String KEY_ACTIVE = "active";
    private static final String KEY_REPORT_ID = "report_id";
    private static final String KEY_CATEGORY = "category";
    private static final String KEY_DESCRIPTION = "description";
    private static final String KEY_STARTED_WALL = "started_wall";
    private static final String KEY_STARTED_ELAPSED = "started_elapsed";
    private static final String KEY_PREVIOUS_DEBUG = "previous_debug";
    private static final String KEY_ROOT_STATE = "root_state";
    private static final String KEY_DEBUG_MANAGED = "debug_managed";
    private static final String KEY_HOST_PACKAGE = "host_package";

    private static RootAccess.State parseRootState(String value) {
        try {
            return RootAccess.State.valueOf(value);
        } catch (IllegalArgumentException ignored) {
            return RootAccess.State.ABSENT;
        }
    }

    private static boolean debugManaged(SharedPreferences prefs) {
        // Sessions created before capability-aware capture always required and managed root.
        return !prefs.contains(KEY_DEBUG_MANAGED)
                || prefs.getBoolean(KEY_DEBUG_MANAGED, false);
    }

    private static boolean scopedTarget(SharedPreferences prefs) {
        return !HostPackages.ZALO.equals(prefs.getString(KEY_HOST_PACKAGE, HostPackages.ZALO));
    }
}
