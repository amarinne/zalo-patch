package com.ez.zalopatch.xposed.features;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/** Pure decision logic for disabling Zalo's built-in DoH resolver. */
@NullMarked
public final class NetworkDohDecision {
    public static final String NATIVE_SOCKET_CLASS =
            "com.zing.zalocore.connection.socket.NativeSocket";
    public static final String NATIVE_SET_DOH_URL_METHOD = "nativeSetDohUrl";
    public static final String CONFIG_DOH_SERVER_KEY = "network@doh_server";
    public static final String DISABLED_DOH_URL = "";

    private NetworkDohDecision() {
    }

    public static @Nullable String effectiveDohUrl(boolean enabled, @Nullable String nativeUrl) {
        return enabled ? DISABLED_DOH_URL : nativeUrl;
    }

    public static @Nullable String effectiveConfigString(boolean enabled,
                                                         @Nullable String key,
                                                         @Nullable String nativeValue) {
        if (enabled && CONFIG_DOH_SERVER_KEY.equals(key)) {
            return DISABLED_DOH_URL;
        }
        return nativeValue;
    }
}
