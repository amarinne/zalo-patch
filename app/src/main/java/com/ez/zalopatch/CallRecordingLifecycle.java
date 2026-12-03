package com.ez.zalopatch;

public final class CallRecordingLifecycle {
    public static final int UNKNOWN_STATE = Integer.MIN_VALUE;
    public static final int CONNECTED_AUDIO_STATE = 32;
    public static final int EMPTY_WAV_BYTES = 44;
    public static final int MAX_CAPTURE_ATTEMPTS = 2;
    public static final int CONNECTED_CALL_STATE = 5;
    public static final int TERMINAL_CALL_STATE = 6;
    public static final String[] PEER_TERMINATION_METHODS = new String[]{
            "zrtc_peer_end_call",
            "zrtc_peer_force_stop",
            "zrtc_peer_delete"
    };

    private CallRecordingLifecycle() {
    }

    public static boolean observes(String methodName) {
        return "onIncomingCall".equals(methodName)
                || "onMakeCall".equals(methodName)
                || "onCallConfirmed".equals(methodName)
                || "onPreConnectSuccessful".equals(methodName)
                || "onCallAudioState".equals(methodName)
                || "onCallVideoState".equals(methodName)
                || "onCallState".equals(methodName)
                || "onCallEnd".equals(methodName)
                || "onCallErr".equals(methodName)
                || "onCallAutoHangup".equals(methodName);
    }

    public static boolean beginsCall(String methodName) {
        return "onIncomingCall".equals(methodName) || "onMakeCall".equals(methodName);
    }

    public static boolean confirmsCall(String methodName, int state) {
        return "onCallConfirmed".equals(methodName)
                || "onPreConnectSuccessful".equals(methodName)
                || ("onCallState".equals(methodName) && state == CONNECTED_CALL_STATE);
    }

    public static boolean connectsAudio(String methodName, int state) {
        return "onCallAudioState".equals(methodName) && state == CONNECTED_AUDIO_STATE;
    }

    public static boolean shouldStartAudio(boolean confirmed, boolean audioConnected) {
        return confirmed && audioConnected;
    }

    public static boolean shouldStopAfterActivityDestroy(boolean peerActive) {
        return !peerActive;
    }

    public static boolean shouldReattachEmptyCapture(int attempts, long bytes) {
        return bytes <= EMPTY_WAV_BYTES && attempts < MAX_CAPTURE_ATTEMPTS;
    }

    public static boolean hasCaptureAudio(long bytes) {
        return bytes > EMPTY_WAV_BYTES;
    }

    public static boolean shouldStopAudio(String methodName, int state) {
        return "onCallEnd".equals(methodName)
                || "onCallErr".equals(methodName)
                || "onCallAutoHangup".equals(methodName)
                || ("onCallState".equals(methodName) && state == TERMINAL_CALL_STATE);
    }

    public static boolean isVideoState(String methodName) {
        return "onCallVideoState".equals(methodName);
    }

    public static boolean isPeerTermination(String methodName) {
        for (String termination : PEER_TERMINATION_METHODS) {
            if (termination.equals(methodName)) {
                return true;
            }
        }
        return false;
    }
}
