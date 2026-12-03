package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class MeItemClassifier {
    public static final int HIDE_NONE = 0;
    public static final int HIDE_QR_WALLET = 1;
    public static final int HIDE_ZCLOUD = 2;
    public static final int HIDE_ZSTYLE = 3;
    public static final int HIDE_ZBUSINESS = 4;
    public static final int ID_UNKNOWN = Integer.MIN_VALUE;

    public static final String[] DEFAULT_ZSTYLE_MARKERS = {
            "zstyle", "z style", "music library", "background and music library"
    };
    public static final String[] DEFAULT_QR_WALLET_MARKERS = {
            "qr wallet", "qr code", "my qr", "mã qr", "vi qr"
    };
    public static final String[] DEFAULT_ZCLOUD_MARKERS = {
            "zcloud", "z cloud", "zalo cloud", "cloud của tôi", "my cloud"
    };
    public static final String[] DEFAULT_ZBUSINESS_MARKERS = {
            "zbusiness", "z business", "zalo business", "zalo for business",
            "tài khoản kinh doanh", "tai khoan kinh doanh", "doanh nghiệp", "doanh nghiep"
    };

    public static final class Rules {
        public final int qrId;
        public final int cloudId;
        public final List<String> zstyleMarkers;
        public final List<String> qrWalletMarkers;
        public final List<String> zcloudMarkers;
        public final List<String> zbusinessMarkers;

        public Rules(int qrId, int cloudId,
                     List<String> zstyleMarkers, List<String> qrWalletMarkers,
                     List<String> zcloudMarkers, List<String> zbusinessMarkers) {
            this.qrId = qrId;
            this.cloudId = cloudId;
            this.zstyleMarkers = normalize(zstyleMarkers);
            this.qrWalletMarkers = normalize(qrWalletMarkers);
            this.zcloudMarkers = normalize(zcloudMarkers);
            this.zbusinessMarkers = normalize(zbusinessMarkers);
        }

        private static List<String> normalize(List<String> markers) {
            if (markers == null || markers.isEmpty()) {
                return Collections.emptyList();
            }
            List<String> copy = new ArrayList<>(markers.size());
            for (String marker : markers) {
                if (marker != null && !marker.isEmpty()) {
                    copy.add(marker.toLowerCase(Locale.ROOT));
                }
            }
            return Collections.unmodifiableList(copy);
        }
    }

    private MeItemClassifier() {
    }

    public static int classifyById(Rules rules, int itemId,
                                   boolean hideQrWallet, boolean hideZCloud) {
        if (rules == null || itemId == ID_UNKNOWN) {
            return HIDE_NONE;
        }
        if (hideQrWallet && rules.qrId != ID_UNKNOWN && itemId == rules.qrId) {
            return HIDE_QR_WALLET;
        }
        if (hideZCloud && rules.cloudId != ID_UNKNOWN && itemId == rules.cloudId) {
            return HIDE_ZCLOUD;
        }
        return HIDE_NONE;
    }

    public static int classifyByMarkers(Rules rules, String title, String desc,
                                        boolean hideQrWallet, boolean hideZCloud,
                                        boolean hideZStyle, boolean hideZBusiness) {
        if (rules == null) {
            return HIDE_NONE;
        }
        if (hideQrWallet && containsMarker(title, desc, rules.qrWalletMarkers)) {
            return HIDE_QR_WALLET;
        }
        if (hideZCloud && containsMarker(title, desc, rules.zcloudMarkers)) {
            return HIDE_ZCLOUD;
        }
        if (hideZStyle && (containsZStyleMarker(rules, title) || containsZStyleMarker(rules, desc))) {
            return HIDE_ZSTYLE;
        }
        if (hideZBusiness && containsMarker(title, desc, rules.zbusinessMarkers)) {
            return HIDE_ZBUSINESS;
        }
        return HIDE_NONE;
    }

    public static int classifyItem(Rules rules, int itemId, String title, String desc,
                                   boolean hideQrWallet, boolean hideZCloud,
                                   boolean hideZStyle, boolean hideZBusiness) {
        if (rules == null) {
            return HIDE_NONE;
        }
        int byId = classifyById(rules, itemId, hideQrWallet, hideZCloud);
        if (byId != HIDE_NONE) {
            return byId;
        }
        return classifyByMarkers(rules, title, desc,
                hideQrWallet, hideZCloud, hideZStyle, hideZBusiness);
    }

    public static int classifyVisibleText(Rules rules, String text,
                                          boolean hideQrWallet, boolean hideZCloud,
                                          boolean hideZStyle, boolean hideZBusiness) {
        if (rules == null) {
            return HIDE_NONE;
        }
        if (hideQrWallet && containsMarker(text, "", rules.qrWalletMarkers)) {
            return HIDE_QR_WALLET;
        }
        if (hideZCloud && containsMarker(text, "", rules.zcloudMarkers)) {
            return HIDE_ZCLOUD;
        }
        if (hideZStyle && containsZStyleMarker(rules, text)) {
            return HIDE_ZSTYLE;
        }
        if (hideZBusiness && containsMarker(text, "", rules.zbusinessMarkers)) {
            return HIDE_ZBUSINESS;
        }
        return HIDE_NONE;
    }

    public static boolean containsZStyleMarker(Rules rules, String value) {
        if (rules == null || value == null || value.isEmpty()) {
            return false;
        }
        return containsNormalized(value.toLowerCase(Locale.ROOT), rules.zstyleMarkers);
    }

    public static String knownNonZstyleMarker(Rules rules, String rendered) {
        if (rules == null || rendered == null || containsZStyleMarker(rules, rendered)) {
            return "";
        }
        String lower = rendered.toLowerCase(Locale.ROOT);
        if (lower.contains("my documents") || lower.contains("cloud của tôi")) {
            return "documents";
        }
        if (containsNormalized(lower, rules.zcloudMarkers)) {
            return "zcloud";
        }
        if (containsNormalized(lower, rules.qrWalletMarkers)) {
            return "qr_wallet";
        }
        if (containsNormalized(lower, rules.zbusinessMarkers)) {
            return "zbusiness";
        }
        return "";
    }

    public static String reasonDetail(int reason) {
        if (reason == HIDE_QR_WALLET) {
            return "qr=1";
        }
        if (reason == HIDE_ZCLOUD) {
            return "zcloud=1";
        }
        if (reason == HIDE_ZSTYLE) {
            return "zstyle=1";
        }
        if (reason == HIDE_ZBUSINESS) {
            return "zbusiness=1";
        }
        return "";
    }

    private static boolean containsMarker(String title, String desc, List<String> markers) {
        String text = ((title == null ? "" : title) + " " + (desc == null ? "" : desc))
                .toLowerCase(Locale.ROOT);
        return containsNormalized(text, markers);
    }

    private static boolean containsNormalized(String lowerText, List<String> markers) {
        if (lowerText == null || lowerText.isEmpty() || markers.isEmpty()) {
            return false;
        }
        for (String marker : markers) {
            if (lowerText.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
