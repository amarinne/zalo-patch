package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.BuildConfig;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitFamilyRetry;
import com.ez.zalopatch.DexKitFamilyState;
import com.ez.zalopatch.DexKitZinstantFingerprint;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Only fixed status codes and validated symbol names belong in the hook log. */
final class DexKitTrace {
    private DexKitTrace() {}

    static String summary(long host, String source, String status, int nativeAttempts, long elapsedMs) {
        return "dexkit_trace host=" + host + " build=" + BuildConfig.DEXKIT_BUILD
                + " format=" + DexKitCache.RESOLVER_FORMAT
                + " query=" + DexKitZinstantFingerprint.QUERY_REVISION
                + " source=" + source + " status=" + status
                + " nativeAttempts=" + nativeAttempts + " elapsedMs=" + elapsedMs;
    }

    static void startup(long host, String source, String status, long started) {
        XpLog.i(summary(host, source, status, 0, (System.nanoTime() - started) / 1_000_000L));
    }

    static void pilot(long host, String status, long started, DexKitCache.Entry entry) {
        XpLog.i(summary(host, "pilot", status, 1, (System.nanoTime() - started) / 1_000_000L));
        XpLog.i("dexkit_family host=" + host + " build=" + BuildConfig.DEXKIT_BUILD
                + " family=zinstant source=pilot status=" + status
                + (entry == null ? "" : " ad=" + entry.adBind() + " feed=" + entry.feedBind()));
    }

    static void families(DexKitCache.Entry entry, Set<String> scanned) {
        Map<String, StringBuilder> names = new LinkedHashMap<>();
        entry.extended().forEach((path, value) -> {
            String family = DexKitFamilyRetry.familyOf(path);
            if (!family.isEmpty()) {
                names.computeIfAbsent(family, ignored -> new StringBuilder())
                        .append(path.substring(path.lastIndexOf('.') + 1)).append('=').append(value).append(',');
            }
        });
        names.put("zinstant", new StringBuilder("ad=").append(entry.adBind())
                .append(",feed=").append(entry.feedBind()));
        for (Map.Entry<String, DexKitFamilyState.State> item : entry.families().entrySet()) {
            String family = item.getKey();
            StringBuilder symbols = names.get(family);
            XpLog.i("dexkit_family host=" + entry.versionCode() + " build=" + BuildConfig.DEXKIT_BUILD
                    + " family=" + family + " source=" + (scanned.contains(family) ? "scan" : "cache")
                    + " status=" + item.getValue().status() + " attempts=" + item.getValue().attempts()
                    + " descriptors=" + (symbols == null ? "-" : symbols));
        }
    }
}
