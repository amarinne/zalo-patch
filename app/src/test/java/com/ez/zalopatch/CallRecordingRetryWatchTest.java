package com.ez.zalopatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import org.junit.Test;

public final class CallRecordingRetryWatchTest {
    private static final CallRecordingFinalization PENDING =
            new CallRecordingFinalization(0, true, "", 0L, CallRecordingFinalization.Outcome.PENDING);

    @Test
    public void pollingOutlastsSlowConversionAndStopsOnceSettled() {
        long completesAt = 9_000L;
        long now = 0L;
        long delay = 0L;
        int polls = 0;
        boolean observedDone = false;
        while (true) {
            delay = CallRecordingsActivity.RetryWatch.nextDelay(delay, now, now < completesAt);
            if (delay < 0L) {
                observedDone = now >= completesAt;
                break;
            }
            now += delay;
            polls++;
        }
        assertTrue("A conversion finishing after 1.5 s must still be observed", observedDone);
        assertTrue(now > 1_500L);
        assertEquals(4, polls);
    }

    @Test
    public void backoffIsCappedAndBoundedByDeadline() {
        assertEquals(CallRecordingsActivity.RetryWatch.FIRST_DELAY_MS,
                CallRecordingsActivity.RetryWatch.nextDelay(0L, 0L, true));
        assertEquals(CallRecordingsActivity.RetryWatch.MAX_DELAY_MS,
                CallRecordingsActivity.RetryWatch.nextDelay(4_000L, 10_000L, true));
        assertEquals(-1L, CallRecordingsActivity.RetryWatch.nextDelay(
                1_000L, CallRecordingsActivity.RetryWatch.DEADLINE_MS, true));
        assertEquals(-1L, CallRecordingsActivity.RetryWatch.nextDelay(1_000L, 2_000L, false));
    }

    @Test
    public void processingFollowsFinalizationState() throws Exception {
        File dir = Files.createTempDirectory("retry-watch").toFile();
        File wav = new File(dir, "zalo-call-0000000000001-incoming-0123abcd.processing.wav");
        try {
            assertFalse(CallRecordingsActivity.RetryWatch.processing(null));
            assertFalse(CallRecordingsActivity.RetryWatch.processing(wav));
            assertTrue(wav.createNewFile());
            PENDING.resetForRetry(wav);
            assertTrue(CallRecordingsActivity.RetryWatch.processing(wav));
            PENDING.complete(wav, CallRecordingFinalization.Outcome.FAILED);
            assertFalse(CallRecordingsActivity.RetryWatch.processing(wav));
            PENDING.complete(wav, CallRecordingFinalization.Outcome.SAVED);
            assertFalse(CallRecordingsActivity.RetryWatch.processing(wav));
        } finally {
            CallRecordingFinalization.file(wav).delete();
            wav.delete();
            dir.delete();
        }
    }
}
