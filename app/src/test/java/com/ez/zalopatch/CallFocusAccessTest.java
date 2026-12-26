package com.ez.zalopatch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class CallFocusAccessTest {
    @Test
    public void commandBuildersProduceExactAppOpsCommandsAndRejectDefault() {
        assertEquals("cmd appops get --user 0 com.zing.zalo TAKE_AUDIO_FOCUS",
                CallFocusAccess.getCommand("com.zing.zalo", 0));
        assertEquals("cmd appops set --user 0 com.zing.zalo TAKE_AUDIO_FOCUS allow",
                CallFocusAccess.setCommand("com.zing.zalo", 0, CallFocusAccess.MODE_ALLOW));
        assertEquals("cmd appops set --user 10 com.zing.zalo.work TAKE_AUDIO_FOCUS foreground",
                CallFocusAccess.setCommand("com.zing.zalo.work", 10, CallFocusAccess.MODE_FOREGROUND));
        // Never write literal "default" (MODE_DEFAULT=3 blocks even in foreground on API 35+).
        assertThrows(IllegalArgumentException.class,
                () -> CallFocusAccess.setCommand("com.zing.zalo", 0, "default"));
    }

    @Test
    public void commandBuildersRejectInvalidPackagesUsersAndModes() {
        assertThrows(IllegalArgumentException.class,
                () -> CallFocusAccess.getCommand("com.zing.zalo; id", 0));
        assertThrows(IllegalArgumentException.class,
                () -> CallFocusAccess.getCommand("com.ez.zalopatch", 0));
        assertThrows(IllegalArgumentException.class,
                () -> CallFocusAccess.getCommand("com.zing.zalo", -1));
        assertThrows(IllegalArgumentException.class,
                () -> CallFocusAccess.setCommand("com.zing.zalo", 0, "allow; reboot"));
        assertThrows(IllegalArgumentException.class,
                () -> CallFocusAccess.setCommand("com.zing.zalo", 0, "bogus"));
    }

    @Test
    public void parsesAppOpsWithAospUidPrecedenceAndDefaultModeLine() {
        assertEquals(CallFocusAccess.Mode.FOREGROUND,
                CallFocusAccess.parseMode("TAKE_AUDIO_FOCUS: foreground; time=+1h ago\n"));
        assertEquals(CallFocusAccess.Mode.FOREGROUND,
                CallFocusAccess.parseMode("Uid mode: TAKE_AUDIO_FOCUS: foreground\n"));
        assertEquals(CallFocusAccess.Mode.ALLOW,
                CallFocusAccess.parseMode("TAKE_AUDIO_FOCUS: allow\n"));
        // Non-default UID mode overrides package mode in AOSP AppOpsService.
        assertEquals(CallFocusAccess.Mode.IGNORE,
                CallFocusAccess.parseMode("Uid mode: TAKE_AUDIO_FOCUS: ignore\nTAKE_AUDIO_FOCUS: allow\n"));
        assertEquals(CallFocusAccess.Mode.FOREGROUND,
                CallFocusAccess.parseMode("Uid mode: TAKE_AUDIO_FOCUS: foreground\nTAKE_AUDIO_FOCUS: allow\n"));
        // Any explicit UID mode (including literal MODE_DEFAULT=3) overrides package mode on API 35+.
        assertEquals(CallFocusAccess.Mode.DEFAULT,
                CallFocusAccess.parseMode("Uid mode: TAKE_AUDIO_FOCUS: default\nTAKE_AUDIO_FOCUS: allow\n"));
        // Default mode line after "No operations." preserves the real platform default.
        assertEquals(CallFocusAccess.Mode.ALLOW,
                CallFocusAccess.parseMode("No operations.\nDefault mode: allow\n"));
        assertEquals(CallFocusAccess.Mode.FOREGROUND,
                CallFocusAccess.parseMode("No operations.\nDefault mode: foreground\n"));
        assertEquals(CallFocusAccess.Mode.UNKNOWN,
                CallFocusAccess.parseMode("No operations.\n"));
        // Literal package default (MODE_DEFAULT = 3) is parsed as DEFAULT (blocked in foreground).
        assertEquals(CallFocusAccess.Mode.DEFAULT,
                CallFocusAccess.parseMode("TAKE_AUDIO_FOCUS: default\n"));
        assertTrue(CallFocusAccess.Mode.DEFAULT.isBlockedInForeground());
        assertTrue(CallFocusAccess.Mode.IGNORE.isBlockedInForeground());
        assertTrue(CallFocusAccess.Mode.DENY.isBlockedInForeground());
        assertFalse(CallFocusAccess.Mode.FOREGROUND.isBlockedInForeground());
        assertFalse(CallFocusAccess.Mode.ALLOW.isBlockedInForeground());
        assertEquals(CallFocusAccess.Mode.UNKNOWN, CallFocusAccess.parseMode(""));
        assertEquals(CallFocusAccess.Mode.UNKNOWN, CallFocusAccess.parseMode(null));
    }

    @Test
    public void foregroundToAllowToUndoRestoresExactForegroundMode() {
        FrameworkConfigPublicationTest.TestContext host =
                new FrameworkConfigPublicationTest.TestContext();
        AtomicReference<String> liveMode = new AtomicReference<>("foreground");
        List<String> executed = new ArrayList<>();
        CallFocusAccess.CommandRunner runner = (cmd, timeout) -> {
            executed.add(cmd);
            if (cmd.startsWith("cmd appops set")) {
                String[] parts = cmd.split("\\s+");
                liveMode.set(parts[parts.length - 1]);
                return new DiagnosticRootProcessRunner.Result(0, "", false, false);
            }
            return new DiagnosticRootProcessRunner.Result(
                    0, "TAKE_AUDIO_FOCUS: " + liveMode.get() + "; time=+1m ago\n", false, false);
        };

        // 1. Read baseline foreground: no Undo available.
        CallFocusAccess.Status initial = CallFocusAccess.readValidated(
                host, "com.zing.zalo", 0, runner);
        assertTrue(initial.ok());
        assertEquals(CallFocusAccess.Mode.FOREGROUND, initial.mode());
        assertFalse(initial.canUndo());

        // 2. Allow records prior mode "foreground", writes allow, reads back allow, offers Undo.
        CallFocusAccess.Status allowed = CallFocusAccess.allowValidated(
                host, "com.zing.zalo", 0, () -> true, runner);
        assertTrue(allowed.ok());
        assertEquals(CallFocusAccess.Mode.ALLOW, allowed.mode());
        assertTrue(allowed.canUndo());
        assertEquals(CallFocusAccess.MODE_FOREGROUND, CallFocusAccess.recordedPreviousMode(host));

        // 3. Undo writes "foreground" (never "default"), reads back foreground, clears prior record.
        CallFocusAccess.Status undone = CallFocusAccess.undoValidated(
                host, "com.zing.zalo", 0, () -> true, runner);
        assertTrue(undone.ok());
        assertEquals(CallFocusAccess.Mode.FOREGROUND, undone.mode());
        assertFalse(undone.canUndo());
        assertNull(CallFocusAccess.recordedPreviousMode(host));

        assertTrue(executed.contains("cmd appops set --user 0 com.zing.zalo TAKE_AUDIO_FOCUS allow"));
        assertTrue(executed.contains("cmd appops set --user 0 com.zing.zalo TAKE_AUDIO_FOCUS foreground"));
        for (String cmd : executed) {
            assertFalse("Must never run set ... default: " + cmd, cmd.endsWith(" default"));
        }
    }

    @Test
    public void alreadyAllowedExternallyDoesNotOfferOrExecuteUndo() {
        FrameworkConfigPublicationTest.TestContext host =
                new FrameworkConfigPublicationTest.TestContext();
        CallFocusAccess.CommandRunner runner = (cmd, timeout) ->
                new DiagnosticRootProcessRunner.Result(0, "TAKE_AUDIO_FOCUS: allow\n", false, false);

        CallFocusAccess.Status status = CallFocusAccess.readValidated(
                host, "com.zing.zalo", 0, runner);
        assertTrue(status.ok());
        assertEquals(CallFocusAccess.Mode.ALLOW, status.mode());
        assertFalse(status.canUndo());

        CallFocusAccess.Status undoAttempt = CallFocusAccess.undoValidated(
                host, "com.zing.zalo", 0, () -> true, runner);
        assertFalse(undoAttempt.ok());
        assertNull(CallFocusAccess.recordedPreviousMode(host));
    }

    @Test
    public void readBackMismatchAndRootDeniedFailHonest() {
        FrameworkConfigPublicationTest.TestContext host =
                new FrameworkConfigPublicationTest.TestContext();
        // UID override keeps mode blocked even after package set allow -> read-back mismatch.
        CallFocusAccess.Status uidBlocked = CallFocusAccess.allowValidated(
                host, "com.zing.zalo", 0, () -> true,
                (cmd, timeout) -> cmd.startsWith("cmd appops set")
                        ? new DiagnosticRootProcessRunner.Result(0, "", false, false)
                        : new DiagnosticRootProcessRunner.Result(
                        0, "Uid mode: TAKE_AUDIO_FOCUS: ignore\nTAKE_AUDIO_FOCUS: allow\n", false, false));
        assertFalse(uidBlocked.ok());
        assertEquals(CallFocusAccess.Mode.IGNORE, uidBlocked.mode());
        assertNull(CallFocusAccess.recordedPreviousMode(host));

        // Root denied reports rootDenied=true.
        CallFocusAccess.Status denied = CallFocusAccess.allowValidated(
                host, "com.zing.zalo", 0, () -> true,
                (cmd, timeout) -> new DiagnosticRootProcessRunner.Result(
                        1, "Permission denied", false, false));
        assertFalse(denied.ok());
        assertTrue(denied.rootDenied());
    }

    @Test
    public void allowPreservesPriorModeWhenReadBackFailsAndReplacesStaleSavedMode() {
        FrameworkConfigPublicationTest.TestContext host =
                new FrameworkConfigPublicationTest.TestContext();
        // 1. Write succeeds, read-back times out -> prior mode stays recorded so Undo is not lost.
        int[] calls = {0};
        CallFocusAccess.Status timedOut = CallFocusAccess.allowValidated(
                host, "com.zing.zalo", 0, () -> true,
                (cmd, timeout) -> {
                    calls[0]++;
                    if (calls[0] == 1) {
                        return new DiagnosticRootProcessRunner.Result(
                                0, "TAKE_AUDIO_FOCUS: foreground\n", false, false);
                    }
                    if (cmd.startsWith("cmd appops set")) {
                        return new DiagnosticRootProcessRunner.Result(0, "", false, false);
                    }
                    return new DiagnosticRootProcessRunner.Result(-1, "", true, false);
                });
        assertFalse(timedOut.ok());
        assertEquals(CallFocusAccess.MODE_FOREGROUND, CallFocusAccess.recordedPreviousMode(host));

        // 2. Stale saved "ignore" is replaced when transitioning from observed "foreground" -> "allow".
        CallFocusAccess.recordPreviousMode(host, CallFocusAccess.MODE_IGNORE);
        AtomicReference<String> live = new AtomicReference<>("foreground");
        CallFocusAccess.Status allowed = CallFocusAccess.allowValidated(
                host, "com.zing.zalo", 0, () -> true,
                (cmd, timeout) -> {
                    if (cmd.startsWith("cmd appops set")) {
                        live.set("allow");
                        return new DiagnosticRootProcessRunner.Result(0, "", false, false);
                    }
                    return new DiagnosticRootProcessRunner.Result(
                            0, "TAKE_AUDIO_FOCUS: " + live.get() + "\n", false, false);
                });
        assertTrue(allowed.ok());
        assertEquals(CallFocusAccess.MODE_FOREGROUND, CallFocusAccess.recordedPreviousMode(host));
    }

    @Test
    public void undoFailureWithUnknownModePreservesCanUndo() {
        FrameworkConfigPublicationTest.TestContext host =
                new FrameworkConfigPublicationTest.TestContext();
        CallFocusAccess.recordPreviousMode(host, CallFocusAccess.MODE_FOREGROUND);
        CallFocusAccess.Status failed = CallFocusAccess.undoValidated(
                host, "com.zing.zalo", 0, () -> true,
                (cmd, timeout) -> new DiagnosticRootProcessRunner.Result(
                        1, "cmd failed", false, false));
        assertFalse(failed.ok());
        assertEquals(CallFocusAccess.Mode.UNKNOWN, failed.mode());
        assertTrue(failed.canUndo());
        assertEquals(CallFocusAccess.MODE_FOREGROUND, CallFocusAccess.recordedPreviousMode(host));
    }

    @Test
    public void allowDefiniteWriteFailureRollsBackPriorModeAndPreservesExisting() {
        FrameworkConfigPublicationTest.TestContext host =
                new FrameworkConfigPublicationTest.TestContext();
        CallFocusAccess.Status failed = CallFocusAccess.allowValidated(
                host, "com.zing.zalo", 0, () -> true,
                (cmd, timeout) -> cmd.startsWith("cmd appops set")
                        ? new DiagnosticRootProcessRunner.Result(1, "Permission denied", false, false)
                        : new DiagnosticRootProcessRunner.Result(
                        0, "TAKE_AUDIO_FOCUS: foreground\n", false, false));
        assertFalse(failed.ok());
        assertTrue(failed.rootDenied());
        assertNull(CallFocusAccess.recordedPreviousMode(host));

        CallFocusAccess.recordPreviousMode(host, CallFocusAccess.MODE_IGNORE);
        CallFocusAccess.Status failedWithPrior = CallFocusAccess.allowValidated(
                host, "com.zing.zalo", 0, () -> true,
                (cmd, timeout) -> cmd.startsWith("cmd appops set")
                        ? new DiagnosticRootProcessRunner.Result(1, "error", false, false)
                        : new DiagnosticRootProcessRunner.Result(
                        0, "TAKE_AUDIO_FOCUS: foreground\n", false, false));
        assertFalse(failedWithPrior.ok());
        assertEquals(CallFocusAccess.MODE_IGNORE, CallFocusAccess.recordedPreviousMode(host));
    }

    @Test
    public void allowRecordsForegroundWhenGetPrintsNoOperationsOnly() {
        FrameworkConfigPublicationTest.TestContext host =
                new FrameworkConfigPublicationTest.TestContext();
        AtomicReference<String> live = new AtomicReference<>(null);
        CallFocusAccess.Status allowed = CallFocusAccess.allowValidated(
                host, "com.zing.zalo", 0, () -> true,
                (cmd, timeout) -> {
                    if (cmd.startsWith("cmd appops set")) {
                        live.set("allow");
                        return new DiagnosticRootProcessRunner.Result(0, "", false, false);
                    }
                    String output = live.get() == null
                            ? "No operations.\n"
                            : "TAKE_AUDIO_FOCUS: " + live.get() + "\n";
                    return new DiagnosticRootProcessRunner.Result(0, output, false, false);
                });
        assertTrue(allowed.ok());
        assertEquals(CallFocusAccess.Mode.ALLOW, allowed.mode());
        assertTrue(allowed.canUndo());
        assertEquals(CallFocusAccess.MODE_FOREGROUND, CallFocusAccess.recordedPreviousMode(host));
    }

    @Test
    public void allowPreservesPriorModeOnAmbiguousNegativeExitCode() {
        FrameworkConfigPublicationTest.TestContext host =
                new FrameworkConfigPublicationTest.TestContext();
        AtomicReference<String> live = new AtomicReference<>("ignore");
        CallFocusAccess.Status ambiguous = CallFocusAccess.allowValidated(
                host, "com.zing.zalo", 0, () -> true,
                (cmd, timeout) -> {
                    if (cmd.startsWith("cmd appops set")) {
                        live.set("allow");
                        return new DiagnosticRootProcessRunner.Result(-1, "", false, false);
                    }
                    return new DiagnosticRootProcessRunner.Result(
                            0, "TAKE_AUDIO_FOCUS: " + live.get() + "\n", false, false);
                });
        assertFalse(ambiguous.ok());
        assertEquals(CallFocusAccess.MODE_IGNORE, CallFocusAccess.recordedPreviousMode(host));
        CallFocusAccess.Status reread = CallFocusAccess.readValidated(
                host, "com.zing.zalo", 0,
                (cmd, timeout) -> new DiagnosticRootProcessRunner.Result(
                        0, "TAKE_AUDIO_FOCUS: " + live.get() + "\n", false, false));
        assertEquals(CallFocusAccess.Mode.ALLOW, reread.mode());
        assertTrue(reread.canUndo());
    }

    @Test
    public void supportedOnlyOnApi35AndAbove() {
        assertFalse(CallFocusAccess.supported(34));
        assertTrue(CallFocusAccess.supported(35));
        assertTrue(CallFocusAccess.supported(36));
    }
}
