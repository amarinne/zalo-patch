package com.ez.zalopatch.xposed.core;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.os.Bundle;

import com.ez.zalopatch.BuildConfig;
import com.ez.zalopatch.DexKitCache;
import com.ez.zalopatch.DexKitMirror;
import com.ez.zalopatch.DexKitPilotPolicy;
import com.ez.zalopatch.DexKitZinstantFingerprint;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.HostPackages;
import com.ez.zalopatch.ModuleIpcContract;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

final class DexKitScanTransport {
    private static final AtomicBoolean FAMILY_SCAN_KICKED = new AtomicBoolean(false);

    private DexKitScanTransport() {
    }

    static boolean markFamilyScanKicked() {
        return FAMILY_SCAN_KICKED.compareAndSet(false, true);
    }

    static boolean familyScanKicked() {
        return FAMILY_SCAN_KICKED.get();
    }

    static boolean preflights(ClassLoader loader, String adBind, String feedBind) {
        try {
            List<String> errors = new ArrayList<>();
            return SymbolPreflight.checkZinstantDescriptors(loader, adBind, feedBind, errors);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static List<DexKitZinstantFingerprint.MethodHit> withViewFlags(
            ClassLoader loader, String anchor, DexKitBridgeRunner.QueryResult result) {
        List<DexKitZinstantFingerprint.MethodHit> hits = new ArrayList<>();
        if (result == null) {
            return hits;
        }
        String owner = DexKitZinstantFingerprint.expectedOwner(anchor);
        boolean viewBoundary = false;
        boolean hasConstructor = false;
        try {
            Class<?> view = Class.forName(owner, false, loader);
            viewBoundary = android.view.View.class.isAssignableFrom(view);
            hasConstructor = view.getDeclaredConstructors().length > 0;
        } catch (Throwable ignored) {
        }
        for (DexKitBridgeRunner.RawHit raw : result.hits) {
            hits.add(new DexKitZinstantFingerprint.MethodHit(raw.className, raw.methodName,
                    raw.returnTypeName, raw.paramCount, viewBoundary, hasConstructor));
        }
        return hits;
    }

    static void clearCache(Context context) {
        try {
            if (context.getContentResolver().call(ModuleIpcContract.providerUri(),
                    ModuleIpcContract.METHOD_CLEAR_DEXKIT_CACHE, null, null) != null) {
                return;
            }
        } catch (Throwable ignored) {
        }
        sendDexkitFallback(context, ModuleIpcContract.ACTION_CLEAR_DEXKIT_CACHE, null);
    }

    static Bundle claimExtras(HostIdentity host) {
        Bundle extras = new Bundle();
        extras.putLong("version_code", host.versionCode);
        extras.putLong("last_update_time", host.lastUpdateTime);
        return extras;
    }

    static void recordFailure(Context context, HostIdentity host, String reason) {
        try {
            Bundle extras = new Bundle();
            extras.putString("reason", reason);
            extras.putLong("version_code", host.versionCode);
            extras.putLong("last_update_time", host.lastUpdateTime);
            Bundle response = context.getContentResolver().call(
                    ModuleIpcContract.providerUri(),
                    ModuleIpcContract.METHOD_RECORD_DEXKIT_SCAN_FAILURE, null, extras);
            if (response != null && response.getBoolean("recorded", false)) {
                return;
            }
        } catch (Throwable ignored) {
        }
        Bundle fallback = new Bundle();
        fallback.putString("scope", mirrorScope(host));
        sendDexkitFallback(context, ModuleIpcContract.ACTION_RECORD_DEXKIT_FAILURE, fallback);
    }

    static Bundle recordCache(Context context, String json) {
        try {
            Bundle extras = new Bundle();
            extras.putString("json", json);
            return context.getContentResolver().call(ModuleIpcContract.providerUri(),
                    ModuleIpcContract.METHOD_RECORD_DEXKIT_CACHE, null, extras);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static Bundle providerCall(Context context, String method, String arg, Bundle extras) {
        try {
            return context.getContentResolver().call(
                    ModuleIpcContract.providerUri(), method, arg, extras);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static Bundle claimScan(Context context, HostIdentity host) {
        Bundle provider = providerCall(context, ModuleIpcContract.METHOD_CLAIM_DEXKIT_SCAN,
                String.valueOf(host.versionCode), claimExtras(host));
        if (provider != null) {
            return provider;
        }
        if (HostPackages.renamed(context)) {
            Bundle unavailable = new Bundle();
            unavailable.putBoolean("allowed", false);
            unavailable.putString("reason", "Clone provider unavailable");
            return unavailable;
        }
        DexKitMirror.Claim claim = DexKitMirror.claimFromMirror(
                DexKitMirror.readBudget(), mirrorScope(host), System.currentTimeMillis());
        Bundle mirror = new Bundle();
        mirror.putBoolean("allowed", claim.allowed);
        mirror.putString("reason", claim.reason.isEmpty() ? "mirror budget" : claim.reason);
        mirror.putInt("failures", claim.failures);
        return mirror;
    }

    static boolean reportCacheFallback(Context context, String json) {
        if (json == null || json.isEmpty()) {
            return false;
        }
        Bundle extras = new Bundle();
        extras.putString("json", json);
        return sendDexkitFallback(context, ModuleIpcContract.ACTION_RECORD_DEXKIT_CACHE,
                extras);
    }

    static boolean sendDexkitFallback(Context context, String action, Bundle extras) {
        try {
            return ModuleIpcContract.sendModuleBroadcast(context, action, extras);
        } catch (Throwable throwable) {
            XpLog.i("ZaloPatch: DexKit fallback failed "
                    + throwable.getClass().getSimpleName());
            return false;
        }
    }

    static boolean cacheBinds(DexKitCache.Entry entry, HostIdentity host) {
        return DexKitCache.bindsTo(entry, host.versionCode, entry.codeDigest,
                host.lastUpdateTime, host.apkSize,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT,
                BuildConfig.VERSION_CODE);
    }

    static HostIdentity hostIdentity(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(
                    HostPackages.target(context), 0);
            ApplicationInfo application = info.applicationInfo;
            if (application == null || application.sourceDir == null) {
                return null;
            }
            long versionCode = android.os.Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            long apkSize = new File(application.sourceDir).length();
            return new HostIdentity(versionCode, info.lastUpdateTime, application.sourceDir,
                    apkSize, context.getClassLoader());
        } catch (Throwable ignored) {
            return null;
        }
    }

    static CacheRead readCache(Context context, HostIdentity host) {
        if (HostPackages.renamed(context)) return readProviderCache(context);
        if (HookConfig.hasAuthoritativeSnapshot()) return readMirrorCache(host);
        CacheRead provider = readProviderCache(context);
        if (provider != null) {
            return provider;
        }
        return readMirrorCache(host);
    }

    static CacheRead readProviderCache(Context context) {
        try (Cursor cursor = context.getContentResolver().query(
                ModuleIpcContract.dexkitCacheUri(), null, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) {
                return null;
            }
            CacheRead read = new CacheRead();
            int jsonIndex = cursor.getColumnIndex("json");
            int validIndex = cursor.getColumnIndex("valid");
            int allowedIndex = cursor.getColumnIndex("scan_allowed");
            int failuresIndex = cursor.getColumnIndex("scan_failures");
            int reasonIndex = cursor.getColumnIndex("scan_reason");
            String json = jsonIndex < 0 ? "" : cursor.getString(jsonIndex);
            boolean valid = validIndex >= 0 && cursor.getInt(validIndex) == 1;
            if (valid && json != null && !json.isEmpty()) {
                try {
                    read.entry = DexKitCache.parse(json);
                } catch (Throwable ignored) {
                }
            }
            read.scanAllowed = allowedIndex >= 0 && cursor.getInt(allowedIndex) == 1;
            read.scanFailures = failuresIndex < 0 ? 0 : cursor.getInt(failuresIndex);
            read.scanReason = reasonIndex < 0 ? "" : cursor.getString(reasonIndex);
            if (read.scanReason == null) {
                read.scanReason = "";
            }
            return read;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static CacheRead readMirrorCache(HostIdentity host) {
        try {
            if (host == null) {
                return null;
            }
            DexKitCache.Entry entry = DexKitMirror.readCacheEntry();
            DexKitMirror.Budget budget = DexKitMirror.readBudget();
            if (entry == null && budget == null) {
                return null;
            }
            String scope = mirrorScope(host);
            DexKitMirror.Claim claim = DexKitMirror.claimFromMirror(
                    budget, scope, System.currentTimeMillis());
            CacheRead read = new CacheRead();
            if (entry != null && DexKitMirror.mirrorBinds(entry, host.versionCode,
                    host.lastUpdateTime, host.apkSize,
                    DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT,
                    BuildConfig.VERSION_CODE)) {
                read.entry = entry;
            }
            read.scanAllowed = claim.allowed;
            read.scanFailures = claim.failures;
            read.scanReason = claim.reason;
            return read;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static String mirrorScope(HostIdentity host) {
        return DexKitPilotPolicy.budgetScope(host.versionCode, host.lastUpdateTime,
                DexKitZinstantFingerprint.QUERY_REVISION, DexKitCache.RESOLVER_FORMAT,
                BuildConfig.VERSION_CODE);
    }

    static final class HostIdentity {
        final long versionCode;
        final long lastUpdateTime;
        final String sourceDir;
        final long apkSize;
        final ClassLoader loader;

        HostIdentity(long versionCode, long lastUpdateTime, String sourceDir, long apkSize,
                     ClassLoader loader) {
            this.versionCode = versionCode;
            this.lastUpdateTime = lastUpdateTime;
            this.sourceDir = sourceDir == null ? "" : sourceDir;
            this.apkSize = apkSize;
            this.loader = loader;
        }
    }

    static final class CacheRead {
        DexKitCache.Entry entry;
        boolean scanAllowed = true;
        int scanFailures;
        String scanReason = "";
    }
}
