package com.ez.zalopatch.xposed.features;

import java.util.Locale;
import java.net.URI;

/**
 * Decision core for opening a tapped chat/feed link outside Zalo. Pure Java so the gate logic is
 * unit-testable without Xposed or Android classes; the hook reads the Bundle and feeds this.
 *
 * <p>Gate order mirrors the hook contract: only links that carry {@code EXTRA_SOURCE_LINK} are
 * content links at all; mini-app and OA H5 opens stay in-app even when they carry it; and only
 * http/https URLs can be handed to the system.
 */
final class WebLinkExternalizeGate {
    static final String KEY_SOURCE_LINK = "EXTRA_SOURCE_LINK";
    static final String KEY_FROM_MINI_APP = "EXTRA_OPEN_FROM_MINI_APP";
    static final String KEY_OA_H5 = "extra_oa_id_open_h5";
    static final String PREF_JUMP_LINK_MODE_PREFIX = "JUMP_LINK_MODE_SETTING_";
    static final int JUMP_LINK_MODE_ZALO = 1;

    private static final String[] JUMP_LINK_SETTINGS_UI_PREFIXES = {
            "com.zing.zalo.ui.settings.SettingPrivateView",
            "com.zing.zalo.ui.settings.subsettings.SettingUtilitiesView",
            "com.zing.zalo.ui.zviews.JumpLinkListSettingView",
            "com.zing.zalo.ui.zviews.JumpLinkSettingBottomView"
    };

    enum Decision {
        EXTERNAL,
        LEAVE_IN_APP
    }

    private WebLinkExternalizeGate() {
    }

    static Decision classify(boolean hasSourceLink, boolean fromMiniApp, boolean oaH5,
                             String url) {
        if (!hasSourceLink || fromMiniApp || oaH5) {
            return Decision.LEAVE_IN_APP;
        }
        // Zalo-owned web actions include payments and bank-card flows. They must keep
        // Zalo's authenticated in-app context even when ordinary content links go external.
        if (isZaloOwnedUrl(url)) {
            return Decision.LEAVE_IN_APP;
        }
        return isWebUrl(url) ? Decision.EXTERNAL : Decision.LEAVE_IN_APP;
    }

    /**
     * Bounded, URL-free description of why a tapped link stayed in app. Every dispatch keeps a
     * record so a report can distinguish "the open dispatch never ran" from "it ran and the gate
     * said no"; the URL itself never reaches the log.
     */
    static String explain(boolean hasSourceLink, boolean fromMiniApp, boolean oaH5, String url) {
        return "source_link=" + (hasSourceLink ? 1 : 0)
                + " mini_app=" + (fromMiniApp ? 1 : 0)
                + " oa_h5=" + (oaH5 ? 1 : 0)
                + " scheme=" + scheme(url)
                + " zalo_owned=" + (isZaloOwnedUrl(url) ? 1 : 0)
                + " decision=" + classify(hasSourceLink, fromMiniApp, oaH5, url);
    }

    /** Coarse scheme for logs; the rest of the URL is never logged. */
    static String scheme(String url) {
        if (url == null) {
            return "none";
        }
        String trimmed = url.trim();
        String lower = trimmed.toLowerCase(Locale.US);
        if (lower.startsWith("https://")) {
            return "https";
        }
        if (lower.startsWith("http://")) {
            return "http";
        }
        int separator = trimmed.indexOf(':');
        if (separator <= 0) {
            return "none";
        }
        String scheme = trimmed.substring(0, separator).toLowerCase(Locale.US);
        return scheme.length() > 16 ? scheme.substring(0, 16) : scheme;
    }

    static boolean isZaloOwnedUrl(String url) {
        if (!isWebUrl(url)) {
            return false;
        }
        try {
            String host = new URI(url.trim()).getHost();
            if (host == null) {
                return false;
            }
            String lower = host.toLowerCase(Locale.US);
            return "zalo.me".equals(lower) || lower.endsWith(".zalo.me");
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean isWebUrl(String url) {
        if (url == null) {
            return false;
        }
        String trimmed = url.trim();
        String lower = trimmed.toLowerCase(Locale.US);
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    static boolean shouldOverrideJumpLinkMode(String prefKey, int returnedMode,
                                              String[] callerClassNames) {
        if (prefKey == null || !prefKey.startsWith(PREF_JUMP_LINK_MODE_PREFIX)) {
            return false;
        }
        if (returnedMode == JUMP_LINK_MODE_ZALO) {
            return false;
        }
        if (callerClassNames != null) {
            for (String className : callerClassNames) {
                if (isJumpLinkSettingsUiClass(className)) {
                    return false;
                }
            }
        }
        return true;
    }

    static boolean isJumpLinkSettingsUiClass(String className) {
        if (className == null || className.isEmpty()) {
            return false;
        }
        for (String prefix : JUMP_LINK_SETTINGS_UI_PREFIXES) {
            if (className.equals(prefix) || className.startsWith(prefix + "$")) {
                return true;
            }
        }
        return false;
    }

    static String normalizeExternalMenuUrl(String rawUrl) {
        if (rawUrl == null) {
            return null;
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty() || containsWhitespace(trimmed)) {
            return null;
        }
        String candidate;
        if (isWebUrl(trimmed)) {
            candidate = trimmed;
        } else {
            if (trimmed.startsWith("/") || trimmed.startsWith("?") || trimmed.startsWith("#")) {
                return null;
            }
            int colon = trimmed.indexOf(':');
            int slash = firstDelimiter(trimmed);
            if (colon >= 0 && (slash < 0 || colon < slash)) {
                if (!isHostWithValidPort(trimmed, colon, slash)) {
                    return null;
                }
            }
            candidate = "http://" + trimmed;
        }
        if (!hasValidAuthority(candidate) || isZaloOwnedUrl(candidate)) {
            return null;
        }
        return candidate;
    }

    private static boolean containsWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static int firstDelimiter(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                return i;
            }
        }
        return -1;
    }

    private static boolean isHostWithValidPort(String value, int colon, int endIndex) {
        if (colon <= 0) {
            return false;
        }
        String host = value.substring(0, colon);
        if (host.indexOf('.') <= 0 || host.endsWith(".")) {
            return false;
        }
        int portEnd = endIndex < 0 ? value.length() : endIndex;
        return isValidPort(value, colon + 1, portEnd);
    }

    private static boolean isValidPort(String value, int start, int end) {
        int length = end - start;
        if (length <= 0 || length > 5) {
            return false;
        }
        int port = 0;
        for (int i = start; i < end; i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
            port = port * 10 + (c - '0');
        }
        return port >= 1 && port <= 65535;
    }

    private static boolean hasValidAuthority(String url) {
        if (!isWebUrl(url)) {
            return false;
        }
        int schemeEnd = url.indexOf("://");
        int authStart = schemeEnd + 3;
        if (authStart >= url.length()) {
            return false;
        }
        int authEnd = url.length();
        for (int i = authStart; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                authEnd = i;
                break;
            }
        }
        if (authEnd <= authStart) {
            return false;
        }
        int colon = url.indexOf(':', authStart);
        if (colon >= 0 && colon < authEnd) {
            if (colon == authStart) {
                return false;
            }
            return isValidPort(url, colon + 1, authEnd);
        }
        return true;
    }

    static boolean shouldAugmentLinkContextMenu(boolean isLink, boolean isEmail,
                                                boolean forceInApp, String rawUrl) {
        return isLink && !isEmail && !forceInApp && normalizeExternalMenuUrl(rawUrl) != null;
    }

    static String openWithOtherAppLabel(String localeLanguage, CharSequence openWithBrowserLabel) {
        String normalized = localeLanguage == null ? "" : localeLanguage.trim().toLowerCase(Locale.US);
        if ("vi".equals(normalized)
                || (openWithBrowserLabel != null && openWithBrowserLabel.toString().trim().startsWith("M\u1edf "))) {
            return "M\u1edf b\u1eb1ng \u1ee9ng d\u1ee5ng kh\u00e1c";
        }
        if ("zh".equals(normalized) || normalized.startsWith("zh-") || normalized.startsWith("zh_")) {
            return "\u7528\u5176\u4ed6\u5e94\u7528\u6253\u5f00";
        }
        return "Open with other app";
    }
}
