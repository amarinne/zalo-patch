package com.ez.zalopatch;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.app.job.JobWorkItem;
import android.os.Process;
import android.os.SystemClock;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Runs in a dedicated process so blocked codec and provider calls can be terminated safely. */
public final class CallRecordingFinalizationJob extends JobService {
    private volatile JobParameters active;

    @Override
    public boolean onStartJob(JobParameters params) {
        active = params;
        new Thread(() -> drain(params), "call-recording-finalization").start();
        return true;
    }

    private void drain(JobParameters params) {
        CallRecordingFinalization.Watchdog deadline =
                new CallRecordingFinalization.Watchdog(SystemClock.elapsedRealtime());
        ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor();
        Runnable progress = () -> deadline.progress(SystemClock.elapsedRealtime());
        watchdog.scheduleWithFixedDelay(() -> {
            if (active == params && deadline.expired(SystemClock.elapsedRealtime())) {
                // Interrupting the encoder thread cannot stop a hung native or Binder call.
                // JobScheduler redelivers executing work after an unexpected disconnect.
                Process.killProcess(Process.myPid());
            }
        }, 1L, 1L, TimeUnit.SECONDS);
        try {
            JobWorkItem wakeup;
            while ((wakeup = params.dequeueWork()) != null) {
                while (CallRecordingStore.finalizeNext(this, progress)) progress.run();
                params.completeWork(wakeup);
                progress.run();
            }
        } catch (RuntimeException failure) {
            if (active == params) Process.killProcess(Process.myPid());
        } finally {
            if (active == params) active = null;
            watchdog.shutdownNow();
        }
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (active != null) Process.killProcess(Process.myPid());
        return true;
    }
}
