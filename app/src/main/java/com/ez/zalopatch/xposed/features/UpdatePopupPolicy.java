package com.ez.zalopatch.xposed.features;

/** Pure-JVM predicates for Google Play in-app update and review service suppression. */
final class UpdatePopupPolicy {
    static final String ACTION_PLAY_UPDATE_SERVICE =
            "com.google.android.play.core.install.BIND_UPDATE_SERVICE";
    static final String ACTION_PLAY_REVIEW_SERVICE =
            "com.google.android.finsky.BIND_IN_APP_REVIEW_SERVICE";

    private UpdatePopupPolicy() {
    }

    static boolean isBlockedPlayServiceAction(String action) {
        return ACTION_PLAY_UPDATE_SERVICE.equals(action)
                || ACTION_PLAY_REVIEW_SERVICE.equals(action);
    }

    static String labelForAction(String action) {
        if (ACTION_PLAY_UPDATE_SERVICE.equals(action)) {
            return "Play in-app update service";
        }
        if (ACTION_PLAY_REVIEW_SERVICE.equals(action)) {
            return "Play in-app review service";
        }
        return "";
    }

    static Object serviceFallbackFor(Class<?> returnType) {
        if (returnType == Boolean.TYPE || returnType == Boolean.class) {
            return Boolean.FALSE;
        }
        if (returnType == Integer.TYPE || returnType == Integer.class) {
            return 0;
        }
        return null;
    }
}
