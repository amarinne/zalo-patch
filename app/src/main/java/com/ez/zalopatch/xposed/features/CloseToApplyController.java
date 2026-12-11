package com.ez.zalopatch.xposed.features;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import com.ez.zalopatch.EmbeddedConfig;

import java.util.ArrayList;
import java.util.List;

/**
 * Isolated controller for the Integrated-mode "Close Zalo" apply sequence (Decision 21).
 *
 * <p>Publishes and verifies the atomic snapshot first; if publish fails, leaves the editor open
 * and never kills any process. On success, shows the reopen toast, dismisses the dialog, kills
 * sibling processes belonging to this host package, removes the task, and terminates this process.
 */
final class CloseToApplyController {
    static final long CLOSE_DELAY_MS = 180L;

    interface Actions {
        boolean publishAndVerify();
        void showSaveFailedToast();
        void showCloseReopenToast();
        void dismissDialog();
        void postDelayed(Runnable action, long delayMs);
        List<Integer> findSiblingHostPids();
        void killProcess(int pid);
        void finishAndRemoveTask();
        int myPid();
        void exitProcess();
    }

    private CloseToApplyController() {
    }

    /** Executes the Close-Zalo apply flow against injectable actions (pure-JVM testable). */
    static boolean execute(Actions actions) {
        if (actions == null || !actions.publishAndVerify()) {
            if (actions != null) {
                actions.showSaveFailedToast();
            }
            return false;
        }
        actions.showCloseReopenToast();
        actions.dismissDialog();
        actions.postDelayed(() -> {
            int self = actions.myPid();
            List<Integer> siblings = actions.findSiblingHostPids();
            if (siblings != null) {
                for (Integer pid : siblings) {
                    if (pid != null && pid != self) {
                        try {
                            actions.killProcess(pid);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
            try {
                actions.finishAndRemoveTask();
            } catch (Throwable ignored) {
            }
            actions.killProcess(self);
            actions.exitProcess();
        }, CLOSE_DELAY_MS);
        return true;
    }

    /** Builds default Android actions bound to the live host activity. */
    static Actions forActivity(
            Activity hostActivity,
            Runnable showSaveFailedToast,
            Runnable showCloseReopenToast,
            Runnable dismissDialog) {
        return new Actions() {
            @Override
            public boolean publishAndVerify() {
                return EmbeddedConfig.publishSnapshot(hostActivity);
            }

            @Override
            public void showSaveFailedToast() {
                showSaveFailedToast.run();
            }

            @Override
            public void showCloseReopenToast() {
                showCloseReopenToast.run();
            }

            @Override
            public void dismissDialog() {
                dismissDialog.run();
            }

            @Override
            public void postDelayed(Runnable action, long delayMs) {
                new Handler(Looper.getMainLooper()).postDelayed(action, delayMs);
            }

            @Override
            public List<Integer> findSiblingHostPids() {
                List<Integer> pids = new ArrayList<>();
                try {
                    ActivityManager am = (ActivityManager) hostActivity.getSystemService(
                            Context.ACTIVITY_SERVICE);
                    if (am == null) {
                        return pids;
                    }
                    List<ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
                    if (processes == null) {
                        return pids;
                    }
                    int selfPid = Process.myPid();
                    int selfUid = Process.myUid();
                    String hostPkg = hostActivity.getPackageName();
                    for (ActivityManager.RunningAppProcessInfo proc : processes) {
                        if (proc.uid == selfUid && proc.pid != selfPid
                                && belongsToHostPackage(proc, hostPkg)) {
                            pids.add(proc.pid);
                        }
                    }
                } catch (Throwable ignored) {
                }
                return pids;
            }

            @Override
            public void killProcess(int pid) {
                Process.killProcess(pid);
            }

            @Override
            public void finishAndRemoveTask() {
                try {
                    hostActivity.finishAndRemoveTask();
                } catch (Throwable ignored) {
                    try {
                        hostActivity.finishAffinity();
                    } catch (Throwable ignoredAgain) {
                    }
                }
            }

            @Override
            public int myPid() {
                return Process.myPid();
            }

            @Override
            public void exitProcess() {
                Runtime.getRuntime().exit(0);
            }
        };
    }

    static boolean belongsToHostPackage(
            ActivityManager.RunningAppProcessInfo proc, String hostPackage) {
        if (proc == null || hostPackage == null || hostPackage.isEmpty()) {
            return false;
        }
        if (proc.processName != null
                && (proc.processName.equals(hostPackage)
                || proc.processName.startsWith(hostPackage + ":"))) {
            return true;
        }
        if (proc.pkgList != null) {
            for (String pkg : proc.pkgList) {
                if (hostPackage.equals(pkg)) {
                    return true;
                }
            }
        }
        return false;
    }
}
