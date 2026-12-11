package com.ez.zalopatch.xposed.features;

import android.app.ActivityManager;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class CloseToApplyControllerTest {
    private static final class RecordingActions implements CloseToApplyController.Actions {
        boolean publishResult = true;
        int myPid = 100;
        List<Integer> siblingPids = Arrays.asList(101, 100, 102);
        final List<String> events = new ArrayList<>();
        Runnable pendingDelayed;

        @Override public boolean publishAndVerify() {
            events.add("publish:" + publishResult);
            return publishResult;
        }
        @Override public void showSaveFailedToast() { events.add("toast:failed"); }
        @Override public void showCloseReopenToast() { events.add("toast:reopen"); }
        @Override public void dismissDialog() { events.add("dismiss"); }
        @Override public void postDelayed(Runnable action, long delayMs) {
            events.add("post:" + delayMs);
            pendingDelayed = action;
        }
        @Override public List<Integer> findSiblingHostPids() { return siblingPids; }
        @Override public void killProcess(int pid) { events.add("kill:" + pid); }
        @Override public void finishAndRemoveTask() { events.add("finishTask"); }
        @Override public int myPid() { return myPid; }
        @Override public void exitProcess() { events.add("exit"); }
    }

    @Test
    public void failedPublishAbortsWithoutClosingOrKillingProcesses() {
        RecordingActions actions = new RecordingActions();
        actions.publishResult = false;
        assertFalse(CloseToApplyController.execute(actions));
        assertEquals(Arrays.asList("publish:false", "toast:failed"), actions.events);
    }

    @Test
    public void successfulPublishToastsDismissesKillsOnlySiblingsThenExits() {
        RecordingActions actions = new RecordingActions();
        assertTrue(CloseToApplyController.execute(actions));
        assertEquals(Arrays.asList(
                "publish:true", "toast:reopen", "dismiss",
                "post:" + CloseToApplyController.CLOSE_DELAY_MS), actions.events);

        actions.pendingDelayed.run();
        assertEquals(Arrays.asList(
                "publish:true", "toast:reopen", "dismiss",
                "post:" + CloseToApplyController.CLOSE_DELAY_MS,
                "kill:101", "kill:102", "finishTask", "kill:100", "exit"), actions.events);
    }

    @Test
    public void siblingFilterMatchesOnlyHostPackageProcesses() {
        ActivityManager.RunningAppProcessInfo main = new ActivityManager.RunningAppProcessInfo();
        main.processName = "com.zing.zalo";
        assertTrue(CloseToApplyController.belongsToHostPackage(main, "com.zing.zalo"));

        ActivityManager.RunningAppProcessInfo push = new ActivityManager.RunningAppProcessInfo();
        push.processName = "com.zing.zalo:push";
        assertTrue(CloseToApplyController.belongsToHostPackage(push, "com.zing.zalo"));

        ActivityManager.RunningAppProcessInfo pkgMatch = new ActivityManager.RunningAppProcessInfo();
        pkgMatch.processName = "com.zing.zalo.worker";
        pkgMatch.pkgList = new String[]{"com.zing.zalo"};
        assertTrue(CloseToApplyController.belongsToHostPackage(pkgMatch, "com.zing.zalo"));

        ActivityManager.RunningAppProcessInfo unrelated = new ActivityManager.RunningAppProcessInfo();
        unrelated.processName = "com.zing.zalo2";
        unrelated.pkgList = new String[]{"com.zing.zalo2"};
        assertFalse(CloseToApplyController.belongsToHostPackage(unrelated, "com.zing.zalo"));
    }
}
