package com.ez.zalopatch;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Shared call and message alert reliability checks, evaluation rules, and safe settings launchers.
 *
 * <p>Used by both the companion UI and the in-Zalo embedded UI, plus the hook-side runtime
 * reporter. Evaluation methods are pure so JVM tests exercise every rule without Android mocks.
 */
public final class CallReliability {
    public static final int SCHEMA_VERSION = 1;
    public static final float RING_QUIET_DB_THRESHOLD = -24.0f;
    public static final int RING_QUIET_RATIO_PERCENT = 15;
    public static final String CALL_CHANNEL_PREFIX = "zalo_03_call_channel_";
    public static final String CHAT_CHANNEL_PREFIX = "zalo_010_chat_channel_";
    static final String ACTION_XIAOMI_AUTOSTART = "miui.intent.action.OP_AUTO_START";
    static final String ACTION_ZEN_MODE_SETTINGS = "android.settings.ZEN_MODE_SETTINGS";

    // Wire constants matching Android API values so pure JVM tests stay independent of stubs.
    public static final int RINGER_SILENT = 0;
    public static final int RINGER_VIBRATE = 1;
    public static final int RINGER_NORMAL = 2;
    public static final int DND_ALL = 1;
    public static final int DND_PRIORITY = 2;
    public static final int DND_NONE = 3;
    public static final int DND_ALARMS = 4;
    public static final int DATA_DISABLED = 1;
    public static final int DATA_WHITELISTED = 2;
    public static final int DATA_ENABLED = 3;

    public enum State {
        OK,
        WARN,
        NEUTRAL,
        UNKNOWN
    }

    public enum CheckId {
        RING,
        DND,
        BATTERY,
        NOTIFICATIONS,
        CALL_CHANNEL,
        CHAT_CHANNEL,
        FULL_SCREEN,
        BACKGROUND_RESTRICTED,
        DATA_RESTRICTED
    }

    public enum Action {
        NONE,
        OPEN_SOUND_SETTINGS,
        OPEN_DND_SETTINGS,
        OPEN_APP_INFO,
        OPEN_APP_NOTIFICATIONS,
        OPEN_FULL_SCREEN_INTENT,
        OPEN_DATA_SAVER,
        OPEN_XIAOMI_AUTOSTART
    }

    /** Device-level readings that any process can observe directly without root or IPC. */
    public record DeviceInputs(
            int ringerMode,
            int ringVolume,
            int ringMaxVolume,
            float ringVolumeDb,
            int vibrateWhenRinging,
            int interruptionFilter,
            int batteryIgnoringOptimizations) {
    }

    /** Host-only runtime state read inside the Zalo process (live or stored from IPC). */
    public record HostSnapshot(
            boolean reported,
            int schemaVersion,
            int moduleVersionCode,
            long zaloVersionCode,
            long updatedAtMs,
            int notificationsEnabled,
            int callChannelImportance,
            int chatChannelImportance,
            int fullScreenIntent,
            int backgroundRestricted,
            int dataRestricted) {

        public static HostSnapshot notChecked(long zaloVersionCode) {
            return new HostSnapshot(false, SCHEMA_VERSION, BuildConfig.VERSION_CODE,
                    zaloVersionCode, 0L, -1, -1, -1, -1, -1, -1);
        }

        public boolean samePayload(HostSnapshot other) {
            if (other == null) return false;
            return reported == other.reported
                    && schemaVersion == other.schemaVersion
                    && moduleVersionCode == other.moduleVersionCode
                    && zaloVersionCode == other.zaloVersionCode
                    && notificationsEnabled == other.notificationsEnabled
                    && callChannelImportance == other.callChannelImportance
                    && chatChannelImportance == other.chatChannelImportance
                    && fullScreenIntent == other.fullScreenIntent
                    && backgroundRestricted == other.backgroundRestricted
                    && dataRestricted == other.dataRestricted;
        }
    }

    /** Evaluated row ready to render in either companion or embedded settings UI. */
    public record Check(
            CheckId id,
            State state,
            int titleRes,
            int badgeRes,
            int summaryRes,
            int arg1,
            int arg2,
            Action action) {
        Check(CheckId id, State state, int titleRes, int badgeRes, int summaryRes, Action action) {
            this(id, state, titleRes, badgeRes, summaryRes, 0, 0, action);
        }
    }

    private CallReliability() {
    }

    public static List<Check> evaluate(DeviceInputs device, HostSnapshot host) {
        List<Check> checks = new ArrayList<>();
        checks.addAll(evaluateDevice(device));
        if (device != null) {
            checks.add(evaluateBattery(device.batteryIgnoringOptimizations(), host));
        }
        checks.addAll(evaluateHost(host));
        return Collections.unmodifiableList(checks);
    }

    public static List<Check> evaluateDevice(DeviceInputs inputs) {
        if (inputs == null) return Collections.emptyList();
        List<Check> checks = new ArrayList<>(2);
        checks.add(evaluateRing(inputs));
        checks.add(evaluateDnd(inputs.interruptionFilter));
        return Collections.unmodifiableList(checks);
    }

    public static List<Check> evaluateHost(HostSnapshot host) {
        if (host == null || !host.reported) return Collections.emptyList();
        List<Check> checks = new ArrayList<>(5);
        checks.add(evaluateNotifications(host.notificationsEnabled));
        if (host.notificationsEnabled != 0 && host.callChannelImportance >= 0) {
            checks.add(evaluateCallChannel(host.callChannelImportance));
        }
        if (host.notificationsEnabled != 0 && host.chatChannelImportance >= 0) {
            checks.add(evaluateChatChannel(host.chatChannelImportance));
        }
        if (host.fullScreenIntent >= 0) {
            checks.add(evaluateFullScreen(host.fullScreenIntent));
        }
        if (host.dataRestricted >= 0) {
            checks.add(evaluateDataRestricted(host.dataRestricted));
        }
        return Collections.unmodifiableList(checks);
    }

    private static Check evaluateRing(DeviceInputs inputs) {
        if (inputs.ringerMode == RINGER_SILENT) {
            return new Check(CheckId.RING, State.NEUTRAL, R.string.zp_reliability_ring_title,
                    R.string.zp_reliability_state_silent, 0, Action.OPEN_SOUND_SETTINGS);
        }
        if (inputs.ringerMode == RINGER_VIBRATE) {
            return new Check(CheckId.RING, State.NEUTRAL, R.string.zp_reliability_ring_title,
                    R.string.zp_reliability_state_vibrate, 0, Action.OPEN_SOUND_SETTINGS);
        }
        if (inputs.ringerMode == RINGER_NORMAL && inputs.ringMaxVolume > 0) {
            boolean vibrationOff = inputs.vibrateWhenRinging == 0;
            if (inputs.ringVolume <= 0) {
                return new Check(CheckId.RING, State.WARN, R.string.zp_reliability_ring_title,
                        R.string.zp_reliability_state_muted,
                        vibrationOff ? R.string.zp_reliability_ring_zero_no_vibrate
                                : R.string.zp_reliability_ring_zero,
                        Action.OPEN_SOUND_SETTINGS);
            }
            if (isRingVolumeQuiet(inputs.ringVolume, inputs.ringMaxVolume, inputs.ringVolumeDb)) {
                return new Check(CheckId.RING, State.WARN, R.string.zp_reliability_ring_title,
                        R.string.zp_reliability_state_low,
                        vibrationOff ? R.string.zp_reliability_ring_low_no_vibrate
                                : R.string.zp_reliability_ring_low,
                        inputs.ringVolume, inputs.ringMaxVolume, Action.OPEN_SOUND_SETTINGS);
            }
            return new Check(CheckId.RING, State.OK, R.string.zp_reliability_ring_title,
                    R.string.zp_reliability_state_ok,
                    vibrationOff ? R.string.zp_reliability_ring_ok_no_vibrate
                            : R.string.zp_reliability_ring_ok,
                    inputs.ringVolume, inputs.ringMaxVolume, Action.OPEN_SOUND_SETTINGS);
        }
        return new Check(CheckId.RING, State.UNKNOWN, R.string.zp_reliability_ring_title,
                R.string.zp_reliability_state_unknown, 0, Action.OPEN_SOUND_SETTINGS);
    }

    private static Check evaluateDnd(int filter) {
        if (filter == DND_ALL) {
            return new Check(CheckId.DND, State.OK, R.string.zp_reliability_dnd_title,
                    R.string.zp_reliability_state_off, 0, Action.OPEN_DND_SETTINGS);
        }
        if (filter == DND_PRIORITY || filter == DND_NONE || filter == DND_ALARMS) {
            return new Check(CheckId.DND, State.WARN, R.string.zp_reliability_dnd_title,
                    R.string.zp_reliability_state_on, R.string.zp_reliability_dnd_on_summary,
                    Action.OPEN_DND_SETTINGS);
        }
        return new Check(CheckId.DND, State.UNKNOWN, R.string.zp_reliability_dnd_title,
                R.string.zp_reliability_state_unknown, 0, Action.OPEN_DND_SETTINGS);
    }

    /** Combines PowerManager exemption and host background restriction into one Android battery state. */
    public static Check evaluateBattery(int ignoring, HostSnapshot host) {
        if (host != null && host.reported && host.backgroundRestricted == 1) {
            return new Check(CheckId.BATTERY, State.WARN, R.string.zp_reliability_battery_title,
                    R.string.zp_reliability_state_restricted,
                    R.string.zp_reliability_battery_restricted_summary, Action.OPEN_APP_INFO);
        }
        if (ignoring == 1) {
            return new Check(CheckId.BATTERY, State.OK, R.string.zp_reliability_battery_title,
                    R.string.zp_reliability_state_unrestricted, 0, Action.OPEN_APP_INFO);
        }
        if (ignoring == 0) {
            return new Check(CheckId.BATTERY, State.WARN, R.string.zp_reliability_battery_title,
                    R.string.zp_reliability_state_optimized,
                    R.string.zp_reliability_battery_restricted_summary, Action.OPEN_APP_INFO);
        }
        return new Check(CheckId.BATTERY, State.UNKNOWN, R.string.zp_reliability_battery_title,
                R.string.zp_reliability_state_unknown, 0, Action.OPEN_APP_INFO);
    }

    private static Check evaluateNotifications(int enabled) {
        if (enabled == 1) {
            return new Check(CheckId.NOTIFICATIONS, State.OK,
                    R.string.zp_reliability_notifications_title,
                    R.string.zp_reliability_state_allowed, 0, Action.OPEN_APP_NOTIFICATIONS);
        }
        if (enabled == 0) {
            return new Check(CheckId.NOTIFICATIONS, State.WARN,
                    R.string.zp_reliability_notifications_title,
                    R.string.zp_reliability_state_blocked,
                    R.string.zp_reliability_notifications_blocked_summary,
                    Action.OPEN_APP_NOTIFICATIONS);
        }
        return new Check(CheckId.NOTIFICATIONS, State.UNKNOWN,
                R.string.zp_reliability_notifications_title,
                R.string.zp_reliability_state_unknown, 0, Action.OPEN_APP_NOTIFICATIONS);
    }

    private static Check evaluateCallChannel(int importance) {
        if (importance == 0) {
            return new Check(CheckId.CALL_CHANNEL, State.WARN,
                    R.string.zp_reliability_call_channel_title,
                    R.string.zp_reliability_state_blocked,
                    R.string.zp_reliability_call_channel_blocked_summary,
                    Action.OPEN_APP_NOTIFICATIONS);
        }
        if (importance == 1 || importance == 2) {
            return new Check(CheckId.CALL_CHANNEL, State.WARN,
                    R.string.zp_reliability_call_channel_title,
                    R.string.zp_reliability_state_silent,
                    R.string.zp_reliability_call_channel_silent_summary,
                    Action.OPEN_APP_NOTIFICATIONS);
        }
        if (importance == 3) {
            return new Check(CheckId.CALL_CHANNEL, State.WARN,
                    R.string.zp_reliability_call_channel_title,
                    R.string.zp_reliability_state_no_popup,
                    R.string.zp_reliability_call_channel_default_summary,
                    Action.OPEN_APP_NOTIFICATIONS);
        }
        return new Check(CheckId.CALL_CHANNEL, State.OK,
                R.string.zp_reliability_call_channel_title,
                R.string.zp_reliability_state_ok, 0, Action.OPEN_APP_NOTIFICATIONS);
    }

    private static Check evaluateChatChannel(int importance) {
        if (importance == 0) {
            return new Check(CheckId.CHAT_CHANNEL, State.WARN,
                    R.string.zp_reliability_chat_channel_title,
                    R.string.zp_reliability_state_blocked,
                    R.string.zp_reliability_chat_channel_blocked_summary,
                    Action.OPEN_APP_NOTIFICATIONS);
        }
        if (importance == 1 || importance == 2) {
            return new Check(CheckId.CHAT_CHANNEL, State.WARN,
                    R.string.zp_reliability_chat_channel_title,
                    R.string.zp_reliability_state_silent,
                    R.string.zp_reliability_chat_channel_silent_summary,
                    Action.OPEN_APP_NOTIFICATIONS);
        }
        return new Check(CheckId.CHAT_CHANNEL, State.OK,
                R.string.zp_reliability_chat_channel_title,
                R.string.zp_reliability_state_ok, 0, Action.OPEN_APP_NOTIFICATIONS);
    }

    private static Check evaluateFullScreen(int allowed) {
        if (allowed == 0) {
            return new Check(CheckId.FULL_SCREEN, State.WARN,
                    R.string.zp_reliability_full_screen_title,
                    R.string.zp_reliability_state_denied,
                    R.string.zp_reliability_full_screen_denied_summary,
                    Action.OPEN_FULL_SCREEN_INTENT);
        }
        return new Check(CheckId.FULL_SCREEN, State.OK,
                R.string.zp_reliability_full_screen_title,
                R.string.zp_reliability_state_allowed, 0, Action.OPEN_FULL_SCREEN_INTENT);
    }

    private static Check evaluateDataRestricted(int status) {
        if (status == DATA_ENABLED) {
            return new Check(CheckId.DATA_RESTRICTED, State.WARN,
                    R.string.zp_reliability_data_title,
                    R.string.zp_reliability_state_restricted,
                    R.string.zp_reliability_data_restricted_summary, Action.OPEN_DATA_SAVER);
        }
        if (status == DATA_DISABLED || status == DATA_WHITELISTED) {
            return new Check(CheckId.DATA_RESTRICTED, State.OK,
                    R.string.zp_reliability_data_title,
                    R.string.zp_reliability_state_allowed, 0, Action.OPEN_DATA_SAVER);
        }
        return new Check(CheckId.DATA_RESTRICTED, State.UNKNOWN,
                R.string.zp_reliability_data_title,
                R.string.zp_reliability_state_unknown, 0, Action.OPEN_DATA_SAVER);
    }

    public static boolean isRingVolumeQuiet(int level, int max, float volumeDb) {
        if (max <= 0) return false;
        if (level <= 0) return true;
        if (level * 100 <= max * RING_QUIET_RATIO_PERCENT) {
            return true;
        }
        return !Float.isNaN(volumeDb) && volumeDb <= RING_QUIET_DB_THRESHOLD;
    }

    public static boolean isXiaomiDevice() {
        return isXiaomiBrand(Build.MANUFACTURER, Build.BRAND);
    }

    static boolean isXiaomiBrand(String manufacturer, String brand) {
        return matchesXiaomi(manufacturer) || matchesXiaomi(brand);
    }

    private static boolean matchesXiaomi(String value) {
        if (value == null) return false;
        String lower = value.toLowerCase(Locale.US);
        return lower.contains("xiaomi") || lower.contains("redmi") || lower.contains("poco");
    }

    public static int statusColorRes(State state) {
        if (state == State.OK) return R.color.zp_status_active;
        if (state == State.WARN) return R.color.zp_status_warn;
        return R.color.zp_status_neutral;
    }

    public static String formatSummary(Context context, Check check) {
        if (context == null || check == null || check.summaryRes == 0) return null;
        if (check.arg2 > 0) {
            return context.getString(check.summaryRes, check.arg1, check.arg2);
        }
        return context.getString(check.summaryRes);
    }

    public static DeviceInputs readDevice(Context context, String hostPackage) {
        int ringerMode = -1;
        int ringVolume = -1;
        int ringMaxVolume = -1;
        float ringVolumeDb = Float.NaN;
        int vibrateWhenRinging = -1;
        int interruptionFilter = -1;
        int batteryIgnoring = -1;

        if (context == null) {
            return new DeviceInputs(ringerMode, ringVolume, ringMaxVolume, ringVolumeDb,
                    vibrateWhenRinging, interruptionFilter, batteryIgnoring);
        }
        try {
            AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (audio != null) {
                ringerMode = audio.getRingerMode();
                ringVolume = audio.getStreamVolume(AudioManager.STREAM_RING);
                ringMaxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_RING);
                if (Build.VERSION.SDK_INT >= 28 && ringVolume >= 0 && ringMaxVolume > 0) {
                    try {
                        ringVolumeDb = audio.getStreamVolumeDb(AudioManager.STREAM_RING,
                                ringVolume, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER);
                    } catch (Throwable ignored) {
                        ringVolumeDb = Float.NaN;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            vibrateWhenRinging = Settings.System.getInt(
                    context.getContentResolver(), "vibrate_when_ringing", -1);
        } catch (Throwable ignored) {
        }
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(
                    Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                interruptionFilter = nm.getCurrentInterruptionFilter();
            }
        } catch (Throwable ignored) {
        }
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null && hostPackage != null && !hostPackage.isEmpty()) {
                batteryIgnoring = pm.isIgnoringBatteryOptimizations(hostPackage) ? 1 : 0;
            }
        } catch (Throwable ignored) {
        }
        return new DeviceInputs(ringerMode, ringVolume, ringMaxVolume, ringVolumeDb,
                vibrateWhenRinging, interruptionFilter, batteryIgnoring);
    }

    /**
     * Reads host-only notification and background restrictions inside the Zalo process.
     * Never exposes channel IDs, account UUIDs, or message content.
     */
    public static HostSnapshot readHostLive(
            Context hostContext, int moduleVersionCode, long zaloVersionCode) {
        int notifications = -1;
        int callImportance = -1;
        int chatImportance = -1;
        int fullScreen = -1;
        int backgroundRestricted = -1;
        int dataRestricted = -1;

        if (hostContext == null) {
            return HostSnapshot.notChecked(zaloVersionCode);
        }
        try {
            NotificationManager nm = (NotificationManager) hostContext.getSystemService(
                    Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                notifications = nm.areNotificationsEnabled() ? 1 : 0;
                List<NotificationChannel> channels = nm.getNotificationChannels();
                if (channels != null) {
                    java.util.Set<String> blockedGroups = blockedChannelGroups(nm);
                    callImportance = minTopLevelImportance(channels, blockedGroups, CALL_CHANNEL_PREFIX);
                    chatImportance = minTopLevelImportance(channels, blockedGroups, CHAT_CHANNEL_PREFIX);
                }
                if (Build.VERSION.SDK_INT >= 34) {
                    fullScreen = nm.canUseFullScreenIntent() ? 1 : 0;
                }
            }
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                ActivityManager am = (ActivityManager) hostContext.getSystemService(
                        Context.ACTIVITY_SERVICE);
                if (am != null) {
                    backgroundRestricted = am.isBackgroundRestricted() ? 1 : 0;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            ConnectivityManager cm = (ConnectivityManager) hostContext.getSystemService(
                    Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                dataRestricted = cm.getRestrictBackgroundStatus();
            }
        } catch (Throwable ignored) {
        }
        return new HostSnapshot(true, SCHEMA_VERSION, moduleVersionCode, zaloVersionCode,
                System.currentTimeMillis(), notifications, callImportance, chatImportance,
                fullScreen, backgroundRestricted, dataRestricted);
    }

    static int effectiveChannelImportance(int channelImportance, boolean groupBlocked) {
        return groupBlocked ? 0 : channelImportance;
    }

    private static java.util.Set<String> blockedChannelGroups(NotificationManager nm) {
        java.util.Set<String> blocked = new java.util.HashSet<>();
        if (Build.VERSION.SDK_INT < 28 || nm == null) return blocked;
        try {
            List<NotificationChannelGroup> groups = nm.getNotificationChannelGroups();
            if (groups != null) {
                for (NotificationChannelGroup group : groups) {
                    if (group != null && group.isBlocked() && group.getId() != null) {
                        blocked.add(group.getId());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return blocked;
    }

    private static int minTopLevelImportance(
            List<NotificationChannel> channels, java.util.Set<String> blockedGroups, String prefix) {
        int lowest = -1;
        for (NotificationChannel channel : channels) {
            if (channel == null) continue;
            String id = channel.getId();
            if (id == null || !id.startsWith(prefix)) continue;
            if (Build.VERSION.SDK_INT >= 30 && channel.getConversationId() != null) continue;
            String groupId = channel.getGroup();
            boolean groupBlocked = groupId != null && blockedGroups.contains(groupId);
            int importance = effectiveChannelImportance(channel.getImportance(), groupBlocked);
            lowest = lowestKnownImportance(lowest, importance);
        }
        return lowest;
    }

    static int lowestKnownImportance(int currentLowest, int importance) {
        if (importance < 0) return currentLowest;
        return currentLowest < 0 || importance < currentLowest ? importance : currentLowest;
    }

    /** Launches the matching Android settings page, always falling back to Zalo App info. */
    public static boolean launchAction(Context context, String hostPackage, Action action) {
        if (context == null || action == null || action == Action.NONE) return false;
        String pkg = (hostPackage == null || hostPackage.isEmpty())
                ? ModuleIpcContract.TARGET_PACKAGE : hostPackage;
        List<Intent> candidates = candidateIntents(pkg, action);
        for (Intent intent : candidates) {
            if (tryStartActivity(context, intent)) {
                return true;
            }
        }
        return false;
    }

    /** Launches the selected Zalo host app so its live runtime report refreshes on resume. */
    public static boolean launchHostApp(Context context, String hostPackage) {
        if (context == null) return false;
        String pkg = (hostPackage == null || hostPackage.isEmpty())
                ? ModuleIpcContract.TARGET_PACKAGE : hostPackage;
        try {
            Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null && tryStartActivity(context, launch)) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return launchAction(context, pkg, Action.OPEN_APP_INFO);
    }

    private static List<Intent> candidateIntents(String hostPackage, Action action) {
        List<Intent> list = new ArrayList<>(3);
        Uri packageUri = Uri.fromParts("package", hostPackage, null);
        switch (action) {
            case OPEN_SOUND_SETTINGS -> list.add(new Intent(Settings.ACTION_SOUND_SETTINGS));
            case OPEN_DND_SETTINGS -> {
                list.add(new Intent(ACTION_ZEN_MODE_SETTINGS));
                list.add(new Intent(Settings.ACTION_SOUND_SETTINGS));
            }
            case OPEN_APP_NOTIFICATIONS -> list.add(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, hostPackage));
            case OPEN_FULL_SCREEN_INTENT -> {
                if (Build.VERSION.SDK_INT >= 34) {
                    list.add(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            packageUri));
                }
            }
            case OPEN_DATA_SAVER -> list.add(
                    new Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,
                            packageUri));
            case OPEN_XIAOMI_AUTOSTART -> list.add(new Intent(ACTION_XIAOMI_AUTOSTART));
            case OPEN_APP_INFO, NONE -> {
            }
        }
        list.add(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri));
        return list;
    }

    private static boolean tryStartActivity(Context context, Intent intent) {
        try {
            if (!(context instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            context.startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
