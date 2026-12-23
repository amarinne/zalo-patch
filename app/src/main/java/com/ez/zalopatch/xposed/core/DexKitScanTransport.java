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
import com.ez.zalopatch.EmbeddedConfig;
import com.ez.zalopatch.HashUtils;
import com.ez.zalopatch.HookConfig;
import com.ez.zalopatch.HostPackages;
import com.ez.zalopatch.ModuleIpcContract;
import com.ez.zalopatch.RuntimeMode;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

final class DexKitScanTransport {
    private static final AtomicBoolean FAMILY_SCAN_KICKED = new AtomicBoolean(false);
    private static volatile CachedHeaderDigest cachedHeaderDigest;

    private static final class CachedHeaderDigest {
        final String key;
        final String digest;

        CachedHeaderDigest(String key, String digest) {
            this.key = key;
            this.digest = digest;
        }
    }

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
        if (HookConfig.isStandaloneEmbedded()) {
            EmbeddedConfig.clearDexKitCache(context);
            return;
        }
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
        if (HookConfig.isStandaloneEmbedded()) {
            return;
        }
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
        if (HookConfig.isStandaloneEmbedded()) {
            boolean saved = EmbeddedConfig.writeDexKitCache(context, json);
            Bundle result = new Bundle();
            result.putBoolean("recorded", saved);
            return result;
        }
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

    static final class ClaimResult implements AutoCloseable {
        final Bundle bundle;
        private final EmbeddedConfig.ScanLease lease;

        ClaimResult(Bundle bundle, EmbeddedConfig.ScanLease lease) {
            this.bundle = bundle;
            this.lease = lease;
        }

        @Override
        public void close() {
            if (lease != null) {
                lease.close();
            }
        }
    }

    static ClaimResult claimScan(Context context, HostIdentity host) {
        if (HookConfig.isStandaloneEmbedded()) {
            EmbeddedConfig.ScanLease lease = EmbeddedConfig.tryClaimDexKitScanLock(context);
            Bundle embedded = new Bundle();
            if (lease != null) {
                embedded.putBoolean("allowed", true);
                embedded.putString("reason", "embedded");
                embedded.putInt("failures", 0);
            } else {
                embedded.putBoolean("allowed", false);
                embedded.putString("reason", "embedded scan already in progress");
                embedded.putInt("failures", 0);
            }
            return new ClaimResult(embedded, lease);
        }
        Bundle provider = providerCall(context, ModuleIpcContract.METHOD_CLAIM_DEXKIT_SCAN,
                String.valueOf(host.versionCode), claimExtras(host));
        if (provider != null) {
            return new ClaimResult(provider, null);
        }
        if (HostPackages.renamed(context)) {
            Bundle unavailable = new Bundle();
            unavailable.putBoolean("allowed", false);
            unavailable.putString("reason", "Clone provider unavailable");
            return new ClaimResult(unavailable, null);
        }
        DexKitMirror.Claim claim = DexKitMirror.claimFromMirror(
                DexKitMirror.readBudget(), mirrorScope(host), System.currentTimeMillis());
        Bundle mirror = new Bundle();
        mirror.putBoolean("allowed", claim.allowed);
        mirror.putString("reason", claim.reason.isEmpty() ? "mirror budget" : claim.reason);
        mirror.putInt("failures", claim.failures);
        return new ClaimResult(mirror, null);
    }

    static boolean reportCacheFallback(Context context, String json) {
        if (HookConfig.isStandaloneEmbedded() || json == null || json.isEmpty()) {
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
        if (host == null) return false;
        return DexKitCache.bindsHeader(entry, host.versionCode, host.headerDigest,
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
            String dexApkPath = RuntimeMode.resolveHostDexApkPath(context, application.sourceDir);
            long apkSize = resolveHostApkSize(application.sourceDir, dexApkPath);
            String headerDigest = resolveHostHeaderDigest(
                    application.sourceDir, dexApkPath, info.lastUpdateTime, apkSize);
            return new HostIdentity(versionCode, info.lastUpdateTime, dexApkPath,
                    apkSize, headerDigest, context.getClassLoader());
        } catch (Throwable ignored) {
            return null;
        }
    }

    static long resolveHostApkSize(String pmSourceDir, String dexApkPath) {
        long installedSize = fileLength(pmSourceDir);
        return installedSize > 0L ? installedSize : fileLength(dexApkPath);
    }

    static String resolveHostHeaderDigest(String pmSourceDir, String dexApkPath,
                                          long lastUpdateTime, long apkSize) {
        String path = fileLength(pmSourceDir) > 0L ? pmSourceDir : dexApkPath;
        if (path == null || path.isEmpty()) return "";
        String key = path + "\0" + lastUpdateTime + "\0" + apkSize;
        CachedHeaderDigest cached = cachedHeaderDigest;
        if (cached != null && key.equals(cached.key)) return cached.digest;
        String digest = computeHeaderDigest(path);
        if (!digest.isEmpty()) cachedHeaderDigest = new CachedHeaderDigest(key, digest);
        return digest;
    }

    static String computeHeaderDigest(String path) {
        try { return path == null || path.isEmpty() ? "" : HashUtils.apkHeaderDigest(new File(path)); }
        catch (Throwable ignored) { return ""; }
    }

    static long fileLength(String path) {
        try { long len = path == null || path.isEmpty() ? -1L : new File(path).length(); return len > 0L ? len : -1L; }
        catch (Throwable ignored) { return -1L; }
    }

    static CacheRead readCache(Context context, HostIdentity host) {
        if (HookConfig.isStandaloneEmbedded()) {
            CacheRead read = new CacheRead();
            String json = EmbeddedConfig.readDexKitCache(context);
            if (json != null && !json.isEmpty()) {
                try {
                    read.entry = DexKitCache.parse(json);
                } catch (Throwable ignored) {
                }
            }
            read.scanAllowed = true;
            read.scanFailures = 0;
            read.scanReason = "embedded";
            return read;
        }
        if (HostPackages.renamed(context)) return readProviderCache(context);
        if (HookConfig.hasAuthoritativeSnapshot()) {
            CacheRead mirror = readMirrorCache(host);
            if (!RuntimeMode.current().hasLspatchEvidence()
                    || (mirror != null && mirror.entry != null)) {
                return mirror;
            }
            CacheRead provider = readProviderCache(context);
            return provider != null ? provider : mirror;
        }
        CacheRead provider = readProviderCache(context);
        return provider != null ? provider : readMirrorCache(host);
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
                    host.headerDigest, host.lastUpdateTime, host.apkSize,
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
        final String headerDigest;
        final ClassLoader loader;

        HostIdentity(long versionCode, long lastUpdateTime, String sourceDir, long apkSize,
                     String headerDigest, ClassLoader loader) {
            this.versionCode = versionCode;
            this.lastUpdateTime = lastUpdateTime;
            this.sourceDir = sourceDir == null ? "" : sourceDir;
            this.apkSize = apkSize;
            this.headerDigest = headerDigest == null ? "" : headerDigest;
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
