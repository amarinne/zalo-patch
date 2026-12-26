package com.ez.zalopatch;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class CallReliabilityTest {
    @Test
    public void ringOneOfFifteenWithVibrationOffWarnsStrongly() {
        CallReliability.DeviceInputs inputs = new CallReliability.DeviceInputs(
                CallReliability.RINGER_NORMAL, 1, 15, -28.0f, 0,
                CallReliability.DND_ALL, 1);
        List<CallReliability.Check> checks = CallReliability.evaluateDevice(inputs);
        assertEquals(2, checks.size());
        CallReliability.Check ring = checks.get(0);
        assertEquals(CallReliability.CheckId.RING, ring.id());
        assertEquals(CallReliability.State.WARN, ring.state());
        assertEquals(R.string.zp_reliability_ring_low_no_vibrate, ring.summaryRes());
        assertEquals(1, ring.arg1());
        assertEquals(15, ring.arg2());
        assertEquals(CallReliability.Action.OPEN_SOUND_SETTINGS, ring.action());
    }

    @Test
    public void ringOneOfFifteenWithVibrationOnWarnsQuiet() {
        CallReliability.DeviceInputs inputs = new CallReliability.DeviceInputs(
                CallReliability.RINGER_NORMAL, 1, 15, -24.0f, 1,
                CallReliability.DND_ALL, 1);
        CallReliability.Check ring = CallReliability.evaluateDevice(inputs).get(0);
        assertEquals(CallReliability.State.WARN, ring.state());
        assertEquals(R.string.zp_reliability_ring_low, ring.summaryRes());
    }

    @Test
    public void ringLowStepWarnsEvenWhenSpeakerDbExceedsMinus24() {
        // Samsung One UI reports > -24 dB at step 1/15, which is still barely audible without vibration.
        CallReliability.DeviceInputs lowStep = new CallReliability.DeviceInputs(
                CallReliability.RINGER_NORMAL, 1, 15, -18.0f, 0,
                CallReliability.DND_ALL, 1);
        CallReliability.Check lowRing = CallReliability.evaluateDevice(lowStep).get(0);
        assertEquals(CallReliability.State.WARN, lowRing.state());
        assertEquals(R.string.zp_reliability_state_low, lowRing.badgeRes());
        assertEquals(R.string.zp_reliability_ring_low_no_vibrate, lowRing.summaryRes());

        // Steep dB curves still warn above 15% when speaker gain stays <= -24 dB.
        assertTrue(CallReliability.isRingVolumeQuiet(3, 15, -25.0f));
        assertFalse(CallReliability.isRingVolumeQuiet(3, 15, -12.0f));
    }

    @Test
    public void ringVolumeZeroWarnsMuted() {
        CallReliability.DeviceInputs noVib = new CallReliability.DeviceInputs(
                CallReliability.RINGER_NORMAL, 0, 15, Float.NEGATIVE_INFINITY, 0,
                CallReliability.DND_ALL, 1);
        CallReliability.Check ringNoVib = CallReliability.evaluateDevice(noVib).get(0);
        assertEquals(CallReliability.State.WARN, ringNoVib.state());
        assertEquals(R.string.zp_reliability_state_muted, ringNoVib.badgeRes());
        assertEquals(R.string.zp_reliability_ring_zero_no_vibrate, ringNoVib.summaryRes());

        CallReliability.DeviceInputs withVib = new CallReliability.DeviceInputs(
                CallReliability.RINGER_NORMAL, 0, 15, Float.NEGATIVE_INFINITY, 1,
                CallReliability.DND_ALL, 1);
        CallReliability.Check ringVib = CallReliability.evaluateDevice(withVib).get(0);
        assertEquals(CallReliability.State.WARN, ringVib.state());
        assertEquals(R.string.zp_reliability_ring_zero, ringVib.summaryRes());
    }

    @Test
    public void ringApi26RatioFallbackWhenDbUnavailable() {
        assertTrue(CallReliability.isRingVolumeQuiet(1, 15, Float.NaN));
        assertTrue(CallReliability.isRingVolumeQuiet(2, 15, Float.NaN));
        assertFalse(CallReliability.isRingVolumeQuiet(3, 15, Float.NaN));
        assertTrue(CallReliability.isRingVolumeQuiet(1, 7, Float.NaN));
        assertFalse(CallReliability.isRingVolumeQuiet(2, 7, Float.NaN));

        CallReliability.DeviceInputs quiet = new CallReliability.DeviceInputs(
                CallReliability.RINGER_NORMAL, 1, 7, Float.NaN, 1,
                CallReliability.DND_ALL, 1);
        assertEquals(CallReliability.State.WARN,
                CallReliability.evaluateDevice(quiet).get(0).state());

        CallReliability.DeviceInputs audible = new CallReliability.DeviceInputs(
                CallReliability.RINGER_NORMAL, 4, 7, Float.NaN, 1,
                CallReliability.DND_ALL, 1);
        CallReliability.Check okRing = CallReliability.evaluateDevice(audible).get(0);
        assertEquals(CallReliability.State.OK, okRing.state());
        assertEquals(R.string.zp_reliability_ring_ok, okRing.summaryRes());
    }

    @Test
    public void silentAndVibrateModesAreNeutralUserChoices() {
        CallReliability.DeviceInputs vibrate = new CallReliability.DeviceInputs(
                CallReliability.RINGER_VIBRATE, 0, 15, Float.NaN, 1,
                CallReliability.DND_ALL, 1);
        CallReliability.Check vibCheck = CallReliability.evaluateDevice(vibrate).get(0);
        assertEquals(CallReliability.State.NEUTRAL, vibCheck.state());
        assertEquals(R.string.zp_reliability_state_vibrate, vibCheck.badgeRes());
        assertEquals(0, vibCheck.summaryRes());

        CallReliability.DeviceInputs silent = new CallReliability.DeviceInputs(
                CallReliability.RINGER_SILENT, 0, 15, Float.NaN, 0,
                CallReliability.DND_ALL, 1);
        CallReliability.Check silentCheck = CallReliability.evaluateDevice(silent).get(0);
        assertEquals(CallReliability.State.NEUTRAL, silentCheck.state());
        assertEquals(R.string.zp_reliability_state_silent, silentCheck.badgeRes());
        assertEquals(0, silentCheck.summaryRes());
    }

    @Test
    public void dndAndUnifiedBatteryEvaluationsMatchStatesAndActions() {
        CallReliability.DeviceInputs restricted = new CallReliability.DeviceInputs(
                CallReliability.RINGER_NORMAL, 10, 15, -5.0f, 1,
                CallReliability.DND_PRIORITY, 0);
        List<CallReliability.Check> checks = CallReliability.evaluateDevice(restricted);
        assertEquals(CallReliability.State.OK, checks.get(0).state());
        assertEquals(CallReliability.State.WARN, checks.get(1).state());
        assertEquals(CallReliability.Action.OPEN_DND_SETTINGS, checks.get(1).action());

        // Not exempt + background allowed -> Optimized (not contradictory Restricted).
        CallReliability.HostSnapshot bgAllowed = new CallReliability.HostSnapshot(
                true, CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L, 100L,
                1, 4, 4, 1, 0, CallReliability.DATA_DISABLED);
        CallReliability.Check optimized = CallReliability.evaluateBattery(0, bgAllowed);
        assertEquals(CallReliability.State.WARN, optimized.state());
        assertEquals(R.string.zp_reliability_state_optimized, optimized.badgeRes());
        assertEquals(CallReliability.Action.OPEN_APP_INFO, optimized.action());

        // Background restricted -> Restricted.
        CallReliability.HostSnapshot bgRestricted = new CallReliability.HostSnapshot(
                true, CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L, 100L,
                1, 4, 4, 1, 1, CallReliability.DATA_DISABLED);
        CallReliability.Check restrictedBattery = CallReliability.evaluateBattery(0, bgRestricted);
        assertEquals(CallReliability.State.WARN, restrictedBattery.state());
        assertEquals(R.string.zp_reliability_state_restricted, restrictedBattery.badgeRes());

        // Exempt + background allowed -> Unrestricted.
        CallReliability.Check unrestricted = CallReliability.evaluateBattery(1, bgAllowed);
        assertEquals(CallReliability.State.OK, unrestricted.state());
        assertEquals(R.string.zp_reliability_state_unrestricted, unrestricted.badgeRes());
    }

    @Test
    public void hostEvaluationHandlesUncheckedAndReportedStates() {
        assertTrue(CallReliability.evaluateHost(
                CallReliability.HostSnapshot.notChecked(261202903L)).isEmpty());

        CallReliability.HostSnapshot blocked = new CallReliability.HostSnapshot(
                true, CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L, 100L,
                0, 0, 0, 0, 1, CallReliability.DATA_ENABLED);
        List<CallReliability.Check> blockedChecks = CallReliability.evaluateHost(blocked);
        // App notifications blocked hides redundant per-channel rows; background is unified under Battery.
        assertEquals(3, blockedChecks.size());
        assertEquals(CallReliability.CheckId.NOTIFICATIONS, blockedChecks.get(0).id());
        assertEquals(CallReliability.State.WARN, blockedChecks.get(0).state());
        assertEquals(CallReliability.CheckId.FULL_SCREEN, blockedChecks.get(1).id());
        assertEquals(CallReliability.State.WARN, blockedChecks.get(1).state());
        assertEquals(CallReliability.CheckId.DATA_RESTRICTED, blockedChecks.get(2).id());
        assertEquals(CallReliability.State.WARN, blockedChecks.get(2).state());

        CallReliability.HostSnapshot mixed = new CallReliability.HostSnapshot(
                true, CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L, 100L,
                1, 3, 2, 1, 0, CallReliability.DATA_WHITELISTED);
        List<CallReliability.Check> mixedChecks = CallReliability.evaluateHost(mixed);
        assertEquals(5, mixedChecks.size());
        assertEquals(CallReliability.State.OK, mixedChecks.get(0).state());
        assertEquals(CallReliability.CheckId.CALL_CHANNEL, mixedChecks.get(1).id());
        assertEquals(CallReliability.State.WARN, mixedChecks.get(1).state());
        assertEquals(R.string.zp_reliability_state_no_popup, mixedChecks.get(1).badgeRes());
        assertEquals(CallReliability.CheckId.CHAT_CHANNEL, mixedChecks.get(2).id());
        assertEquals(CallReliability.State.WARN, mixedChecks.get(2).state());
        assertEquals(R.string.zp_reliability_state_silent, mixedChecks.get(2).badgeRes());
        assertEquals(CallReliability.State.OK, mixedChecks.get(3).state());
        assertEquals(CallReliability.State.OK, mixedChecks.get(4).state());
    }

    @Test
    public void blockedChannelGroupOverridesChannelImportanceToZero() {
        assertEquals(0, CallReliability.effectiveChannelImportance(4, true));
        assertEquals(4, CallReliability.effectiveChannelImportance(4, false));
    }

    @Test
    public void unspecifiedChannelImportanceDoesNotMaskKnownChannel() {
        int lowest = CallReliability.lowestKnownImportance(-1, 2);
        lowest = CallReliability.lowestKnownImportance(lowest, -1000);
        assertEquals(2, lowest);
        assertEquals(-1, CallReliability.lowestKnownImportance(-1, -1000));
        assertEquals(0, CallReliability.lowestKnownImportance(2, 0));
    }

    @Test
    public void xiaomiBrandDetectionMatchesOnlyXiaomiFamily() {
        assertTrue(CallReliability.isXiaomiBrand("Xiaomi", "Xiaomi"));
        assertTrue(CallReliability.isXiaomiBrand("Xiaomi", "Redmi"));
        assertTrue(CallReliability.isXiaomiBrand("Xiaomi", "POCO"));
        assertFalse(CallReliability.isXiaomiBrand("samsung", "samsung"));
        assertFalse(CallReliability.isXiaomiBrand("Google", "google"));
        assertFalse(CallReliability.isXiaomiBrand(null, null));
    }

    @Test
    public void reporterSendsOnChangeAndThrottlesUnchanged() {
        CallReliability.HostSnapshot first = new CallReliability.HostSnapshot(
                true, CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L, 1L,
                1, 4, 3, 1, 0, CallReliability.DATA_DISABLED);
        CallReliability.HostSnapshot same = new CallReliability.HostSnapshot(
                true, CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L, 2L,
                1, 4, 3, 1, 0, CallReliability.DATA_DISABLED);
        CallReliability.HostSnapshot changed = new CallReliability.HostSnapshot(
                true, CallReliability.SCHEMA_VERSION, BuildConfig.VERSION_CODE, 261202903L, 3L,
                1, 4, 3, 0, 0, CallReliability.DATA_DISABLED);

        assertTrue(CallReliabilityReporter.shouldSend(null, 0L, first, 10_000L));
        assertFalse(CallReliabilityReporter.shouldSend(first, 10_000L, same, 20_000L));
        assertTrue(CallReliabilityReporter.shouldSend(
                first, 10_000L, same, 10_000L + CallReliabilityReporter.UNCHANGED_THROTTLE_MS));
        assertTrue(CallReliabilityReporter.shouldSend(first, 10_000L, changed, 10_500L));
    }
}
