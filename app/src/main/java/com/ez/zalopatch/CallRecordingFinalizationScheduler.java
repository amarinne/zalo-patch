package com.ez.zalopatch;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.app.job.JobWorkItem;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;

final class CallRecordingFinalizationScheduler {
    static final String PROCESS_SUFFIX = ":call_recording";
    private static final int JOB_ID = 0x5a200000;
    private static final String JOB_CLASS_NAME =
            ModuleIpcContract.MODULE_PACKAGE + ".CallRecordingFinalizationJob";

    private CallRecordingFinalizationScheduler() {
    }

    static boolean isScheduled(Context context) {
        return context.getSystemService(JobScheduler.class).getPendingJob(JOB_ID) != null;
    }

    static boolean enqueue(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
        JobInfo.Builder builder = new JobInfo.Builder(JOB_ID,
                new ComponentName(context, JOB_CLASS_NAME))
                .setBackoffCriteria(10_000L, JobInfo.BACKOFF_POLICY_LINEAR);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setExpedited(true);
        JobInfo job = builder.build();
        try {
            return context.getSystemService(JobScheduler.class)
                    .enqueue(job, new JobWorkItem(null)) == JobScheduler.RESULT_SUCCESS;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
