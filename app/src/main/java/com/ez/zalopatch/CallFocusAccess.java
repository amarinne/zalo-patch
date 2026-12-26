package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Companion-only root control for Android 15+ {@code TAKE_AUDIO_FOCUS} app-op on a validated
 * same-user Zalo target. Lets Zalo pause playing media when a call arrives in the background.
 *
 * <p>Never writes literal {@code default} ({@code MODE_DEFAULT} = 3), which Android 15/16
 * {@code HardeningEnforcer} treats as blocked even in the foreground. Before applying
 * {@code allow}, records the observed prior mode per host so Undo restores the previous policy.
 */
final class CallFocusAccess {
    static final String MODE_ALLOW = "allow";
    static final String MODE_FOREGROUND = "foreground";
    static final String MODE_IGNORE = "ignore";
    static final String MODE_DENY = "deny";
    static final String MODE_GET = "get";
    static final String MODE_UNDO = "undo";

    private static final String PREFS = "call_focus_v1";
    private static final String KEY_PREVIOUS_MODE = "previous_mode";
    private static final Pattern OP_LINE = Pattern.compile(
            "TAKE_AUDIO_FOCUS\\s*:\\s*([A-Za-z]+)");
    private static final Pattern DEFAULT_MODE_LINE = Pattern.compile(
            "(?i)^\\s*default\\s+mode\\s*:\\s*([A-Za-z]+)");
    private static final Object OP_LOCK = new Object();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "call-focus-access");
        thread.setDaemon(true);
        return thread;
    });

    private record ReadOutcome(Status status, boolean noOperationsExitZero) {
    }

    private record ApplyOutcome(Status status, boolean definitelyUnwritten) {
    }

    enum Mode {
        ALLOW,
        FOREGROUND,
        DEFAULT,
        IGNORE,
        DENY,
        UNKNOWN;

        String wireValue() {
            return name().toLowerCase(Locale.US);
        }

        boolean isBlockedInForeground() {
            return this == DEFAULT || this == IGNORE || this == DENY;
        }
    }

    record Status(Mode mode, boolean ok, boolean rootDenied, boolean canUndo, String rawOutput) {
        Status {
            mode = mode == null ? Mode.UNKNOWN : mode;
            rawOutput = rawOutput == null ? "" : rawOutput;
        }
    }

    interface Callback {
        void onResult(Status status);
    }

    @FunctionalInterface
    interface CommandRunner {
        DiagnosticRootProcessRunner.Result run(String command, long timeoutMs);
    }

    private CallFocusAccess() {
    }

    static boolean supported(int sdkInt) {
        return sdkInt >= 35;
    }

    static boolean isValidWriteMode(String mode) {
        return MODE_ALLOW.equals(mode)
                || MODE_FOREGROUND.equals(mode)
                || MODE_IGNORE.equals(mode)
                || MODE_DENY.equals(mode);
    }

    static String getCommand(String packageName, int userId) {
        validateTarget(packageName, userId);
        return "cmd appops get --user " + userId + " " + packageName + " TAKE_AUDIO_FOCUS";
    }

    static String setCommand(String packageName, int userId, String mode) {
        validateTarget(packageName, userId);
        if (!isValidWriteMode(mode)) {
            throw new IllegalArgumentException("Unsupported TAKE_AUDIO_FOCUS mode: " + mode);
        }
        return "cmd appops set --user " + userId + " " + packageName
                + " TAKE_AUDIO_FOCUS " + mode;
    }

    private static void validateTarget(String packageName, int userId) {
        if (!ZaloInstance.validPackage(packageName) || userId < 0) {
            throw new IllegalArgumentException("Invalid TAKE_AUDIO_FOCUS target");
        }
    }

    /**
     * Parses {@code cmd appops get} output using AOSP {@code AppOpsService} precedence: a
     * non-default UID mode overrides package mode; otherwise package mode applies; otherwise
     * {@code Default mode:} applies.
     */
    static Mode parseMode(String output) {
        if (output == null) return Mode.UNKNOWN;
        String trimmed = output.trim();
        if (trimmed.isEmpty()) return Mode.UNKNOWN;
        Mode uidMode = null;
        Mode pkgMode = null;
        Mode defaultMode = null;
        for (String line : trimmed.split("\\r?\\n")) {
            String stripped = line.trim();
            if (stripped.isEmpty()) continue;
            Matcher defaultMatcher = DEFAULT_MODE_LINE.matcher(stripped);
            if (defaultMatcher.find()) {
                Mode parsed = parseToken(defaultMatcher.group(1));
                if (parsed != Mode.UNKNOWN) defaultMode = parsed;
                continue;
            }
            Matcher opMatcher = OP_LINE.matcher(stripped);
            if (!opMatcher.find()) continue;
            Mode parsed = parseToken(opMatcher.group(1));
            if (parsed == Mode.UNKNOWN) continue;
            if (stripped.toLowerCase(Locale.US).startsWith("uid mode:")) {
                uidMode = parsed;
            } else {
                pkgMode = parsed;
            }
        }
        if (uidMode != null) return uidMode;
        if (pkgMode != null && pkgMode != Mode.DEFAULT) return pkgMode;
        if (pkgMode == Mode.DEFAULT) return Mode.DEFAULT;
        if (defaultMode != null) return defaultMode;
        return Mode.UNKNOWN;
    }

    static boolean readBackMatches(String requestedMode, Mode actualMode) {
        if (requestedMode == null || actualMode == null) return false;
        return switch (requestedMode) {
            case MODE_ALLOW -> actualMode == Mode.ALLOW;
            case MODE_FOREGROUND -> actualMode == Mode.FOREGROUND;
            case MODE_IGNORE -> actualMode == Mode.IGNORE;
            case MODE_DENY -> actualMode == Mode.DENY;
            default -> false;
        };
    }

    /** Maps an observed pre-Allow mode to the safe shell token to restore on Undo. */
    static String restorableModeToken(Mode observed) {
        if (observed == null || observed == Mode.ALLOW) return null;
        if (observed == Mode.IGNORE) return MODE_IGNORE;
        if (observed == Mode.DENY) return MODE_DENY;
        // Observed foreground, unknown, or broken literal MODE_DEFAULT all restore to foreground.
        return MODE_FOREGROUND;
    }

    static String recordedPreviousMode(Context hostContext) {
        if (hostContext == null) return null;
        String stored = preferences(hostContext).getString(KEY_PREVIOUS_MODE, null);
        return stored != null && isValidWriteMode(stored) && !MODE_ALLOW.equals(stored)
                ? stored : null;
    }

    static boolean canUndo(Context hostContext) {
        return recordedPreviousMode(hostContext) != null;
    }

    static void recordPreviousMode(Context hostContext, String modeToken) {
        if (hostContext == null || modeToken == null
                || !isValidWriteMode(modeToken) || MODE_ALLOW.equals(modeToken)) {
            return;
        }
        preferences(hostContext).edit().putString(KEY_PREVIOUS_MODE, modeToken).commit();
    }

    static void clearPreviousMode(Context hostContext) {
        if (hostContext == null) return;
        preferences(hostContext).edit().remove(KEY_PREVIOUS_MODE).commit();
    }

    static Status readBlocking(ZaloRestart.InstanceTarget target, CommandRunner runner) {
        if (target == null || !target.valid() || runner == null) {
            return new Status(Mode.UNKNOWN, false, false, false, "");
        }
        return readValidated(target.context(), target.selection.packageName(),
                target.selection.androidUserId(), runner);
    }

    static Status readValidated(
            Context hostContext, String packageName, int userId, CommandRunner runner) {
        if (!ZaloInstance.validPackage(packageName) || userId < 0 || runner == null) {
            return new Status(Mode.UNKNOWN, false, false, false, "");
        }
        synchronized (OP_LOCK) {
            return readLocked(hostContext, packageName, userId, runner).status();
        }
    }

    private static ReadOutcome readLocked(
            Context hostContext, String packageName, int userId, CommandRunner runner) {
        DiagnosticRootProcessRunner.Result result = runner.run(
                getCommand(packageName, userId),
                DiagnosticReportContract.COMMAND_TIMEOUT_MS);
        boolean undoAvailable = canUndo(hostContext);
        if (!result.successful()) {
            return new ReadOutcome(new Status(Mode.UNKNOWN, false, isRootDenied(result.output()),
                    undoAvailable, result.output()), false);
        }
        Mode mode = parseMode(result.output());
        Status status = new Status(mode, mode != Mode.UNKNOWN, false,
                mode == Mode.ALLOW && undoAvailable, result.output());
        return new ReadOutcome(status, mode == Mode.UNKNOWN && isNoOperationsOutput(result.output()));
    }

    static Status allowBlocking(ZaloRestart.InstanceTarget target, CommandRunner runner) {
        if (target == null || !target.valid() || runner == null) {
            return new Status(Mode.UNKNOWN, false, false, false, "");
        }
        return allowValidated(target.context(), target.selection.packageName(),
                target.selection.androidUserId(), target::valid, runner);
    }

    static Status allowValidated(
            Context hostContext,
            String packageName,
            int userId,
            BooleanSupplier stillValid,
            CommandRunner runner) {
        if (!ZaloInstance.validPackage(packageName) || userId < 0
                || stillValid == null || runner == null || !stillValid.getAsBoolean()) {
            return new Status(Mode.UNKNOWN, false, false, false, "");
        }
        synchronized (OP_LOCK) {
            if (!stillValid.getAsBoolean()) {
                return new Status(Mode.UNKNOWN, false, false, false, "");
            }
            ReadOutcome readBefore = readLocked(hostContext, packageName, userId, runner);
            Status before = readBefore.status();
            if (before.rootDenied) return before;
            String priorStored = recordedPreviousMode(hostContext);
            boolean savedPrior = false;
            if ((before.ok && before.mode != Mode.ALLOW) || readBefore.noOperationsExitZero()) {
                String priorToken = restorableModeToken(before.mode);
                if (priorToken != null) {
                    recordPreviousMode(hostContext, priorToken);
                    savedPrior = true;
                }
            }
            ApplyOutcome outcome = applyLocked(hostContext, packageName, userId,
                    MODE_ALLOW, stillValid, runner);
            Status after = outcome.status();
            if (!after.ok && savedPrior
                    && (outcome.definitelyUnwritten()
                    || (after.mode != Mode.ALLOW && after.mode != Mode.UNKNOWN))) {
                restorePreviousMode(hostContext, priorStored);
            }
            return new Status(after.mode, after.ok, after.rootDenied,
                    after.mode == Mode.ALLOW && canUndo(hostContext), after.rawOutput);
        }
    }

    static Status undoBlocking(ZaloRestart.InstanceTarget target, CommandRunner runner) {
        if (target == null || !target.valid() || runner == null) {
            return new Status(Mode.UNKNOWN, false, false, false, "");
        }
        return undoValidated(target.context(), target.selection.packageName(),
                target.selection.androidUserId(), target::valid, runner);
    }

    static Status undoValidated(
            Context hostContext,
            String packageName,
            int userId,
            BooleanSupplier stillValid,
            CommandRunner runner) {
        synchronized (OP_LOCK) {
            String prior = recordedPreviousMode(hostContext);
            if (prior == null) {
                return new Status(Mode.UNKNOWN, false, false, false, "");
            }
            Status after = applyLocked(hostContext, packageName, userId, prior, stillValid, runner)
                    .status();
            if (after.ok) {
                clearPreviousMode(hostContext);
                return new Status(after.mode, true, false, false, after.rawOutput);
            }
            return new Status(after.mode, false, after.rootDenied,
                    (after.mode == Mode.ALLOW || after.mode == Mode.UNKNOWN)
                            && canUndo(hostContext),
                    after.rawOutput);
        }
    }

    static Status setExplicitBlocking(
            ZaloRestart.InstanceTarget target, String mode, CommandRunner runner) {
        if (!isValidWriteMode(mode) || target == null || !target.valid() || runner == null) {
            return new Status(Mode.UNKNOWN, false, false, false, "");
        }
        if (MODE_ALLOW.equals(mode)) {
            return allowBlocking(target, runner);
        }
        synchronized (OP_LOCK) {
            Status after = applyLocked(target.context(), target.selection.packageName(),
                    target.selection.androidUserId(), mode, target::valid, runner).status();
            if (after.ok) {
                clearPreviousMode(target.context());
                return new Status(after.mode, true, false, false, after.rawOutput);
            }
            return after;
        }
    }

    private static ApplyOutcome applyLocked(
            Context hostContext,
            String packageName,
            int userId,
            String mode,
            BooleanSupplier stillValid,
            CommandRunner runner) {
        if (!isValidWriteMode(mode) || !ZaloInstance.validPackage(packageName)
                || userId < 0 || stillValid == null || runner == null || !stillValid.getAsBoolean()) {
            return new ApplyOutcome(new Status(Mode.UNKNOWN, false, false, canUndo(hostContext), ""), true);
        }
        DiagnosticRootProcessRunner.Result setResult = runner.run(
                setCommand(packageName, userId, mode),
                DiagnosticReportContract.COMMAND_TIMEOUT_MS);
        if (!setResult.successful()) {
            return new ApplyOutcome(
                    new Status(Mode.UNKNOWN, false, isRootDenied(setResult.output()),
                            canUndo(hostContext), setResult.output()),
                    !setResult.timedOut() && setResult.exitCode() > 0);
        }
        if (!stillValid.getAsBoolean()) {
            return new ApplyOutcome(
                    new Status(Mode.UNKNOWN, false, false, canUndo(hostContext), ""), false);
        }
        Status readBack = readLocked(hostContext, packageName, userId, runner).status();
        boolean ok = readBack.ok && readBackMatches(mode, readBack.mode);
        return new ApplyOutcome(
                new Status(readBack.mode, ok, readBack.rootDenied,
                        readBack.mode == Mode.ALLOW && canUndo(hostContext), readBack.rawOutput),
                false);
    }

    private static boolean isNoOperationsOutput(String output) {
        return output != null && output.toLowerCase(Locale.US).contains("no operations");
    }

    private static void restorePreviousMode(Context hostContext, String priorStored) {
        if (priorStored == null) {
            clearPreviousMode(hostContext);
        } else {
            recordPreviousMode(hostContext, priorStored);
        }
    }

    static void readAsync(ZaloRestart.InstanceTarget target, Callback callback) {
        submitAsync(() -> readBlocking(target, new DiagnosticRootProcessRunner()::run), callback);
    }

    static void allowAsync(ZaloRestart.InstanceTarget target, Callback callback) {
        submitAsync(() -> allowBlocking(target, new DiagnosticRootProcessRunner()::run), callback);
    }

    static void undoAsync(ZaloRestart.InstanceTarget target, Callback callback) {
        submitAsync(() -> undoBlocking(target, new DiagnosticRootProcessRunner()::run), callback);
    }

    private static void submitAsync(java.util.function.Supplier<Status> work, Callback callback) {
        EXECUTOR.execute(() -> {
            Status status;
            try {
                status = work.get();
            } catch (Throwable ignored) {
                status = new Status(Mode.UNKNOWN, false, false, false, "");
            }
            Status completed = status;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (callback != null) callback.onResult(completed);
            });
        });
    }

    private static Mode parseToken(String token) {
        if (token == null) return Mode.UNKNOWN;
        return switch (token.toLowerCase(Locale.US)) {
            case "allow" -> Mode.ALLOW;
            case "foreground" -> Mode.FOREGROUND;
            case "default" -> Mode.DEFAULT;
            case "ignore" -> Mode.IGNORE;
            case "deny", "errored" -> Mode.DENY;
            default -> Mode.UNKNOWN;
        };
    }

    private static boolean isRootDenied(String output) {
        if (output == null) return false;
        String lower = output.toLowerCase(Locale.US);
        return lower.contains("denied") || lower.contains("not allowed")
                || lower.contains("permission");
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
