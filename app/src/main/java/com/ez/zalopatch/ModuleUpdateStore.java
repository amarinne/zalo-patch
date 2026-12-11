package com.ez.zalopatch;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ModuleUpdateStore {
    private static final String PREFS = "zalopatch_module_updates_v1";
    private static final String KEY_STATUS = "status";
    private static final String KEY_ERROR = "error";
    private static final String KEY_CHECKED_AT = "checked_at";
    private static final String KEY_RETRY_AFTER = "retry_after";
    private static final String KEY_ETAG = "etag";
    private static final String KEY_VERSION_NAME = "version_name";
    private static final String KEY_VERSION_CODE = "version_code";
    private static final String KEY_TAG_NAME = "tag_name";
    private static final String KEY_RELEASE_URL = "release_url";
    private static final String KEY_ASSET_NAME = "asset_name";
    private static final String KEY_DOWNLOAD_URL = "download_url";
    private static final String KEY_ASSET_SHA256 = "asset_sha256";
    private static final String KEY_ASSET_SIZE = "asset_size";
    private static final String KEY_NOTES = "notes";
    private static final String KEY_LEGACY_ASSET = "legacy_asset";
    private static final String UPDATES_CACHE_DIR = "updates";
    private static final AtomicBoolean CHECK_IN_FLIGHT = new AtomicBoolean(false);

    public interface Callback {
        void onComplete(Snapshot snapshot);
    }

    public static final class Snapshot {
        public final String status;
        public final String error;
        public final long checkedAtMs;
        public final long retryAfterMs;
        public final String etag;
        public final ModuleUpdatePolicy.ReleaseInfo release;

        Snapshot(String status, String error, long checkedAtMs, long retryAfterMs,
                 String etag, ModuleUpdatePolicy.ReleaseInfo release) {
            this.status = status == null ? "idle" : status;
            this.error = error == null ? "" : error;
            this.checkedAtMs = checkedAtMs;
            this.retryAfterMs = retryAfterMs;
            this.etag = etag == null ? "" : etag;
            this.release = release;
        }

        public boolean isUpdateAvailable() {
            return ModuleUpdatePolicy.isUpdateAvailable(
                    BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME, release);
        }
    }

    private ModuleUpdateStore() {
    }

    public static ModuleUpdatePolicy.ModeInfo resolveCompanionMode(
            Context targetContext, String serviceFrameworkName) {
        RuntimeEnvironment.Snapshot runtime = targetContext == null
                ? null : RuntimeEnvironment.current(targetContext);
        boolean reported = runtime != null && runtime.reported;
        String loader = reported ? runtime.loader.wireValue : RuntimeMode.Loader.UNKNOWN.wireValue;
        String owner = reported ? runtime.owner.wireValue : RuntimeMode.ConfigOwner.COMPANION.wireValue;
        String reportedName = reported ? runtime.frameworkName : "";
        return ModuleUpdatePolicy.classifyMode(
                BuildConfig.LSPATCH, reported, loader, owner, reportedName, serviceFrameworkName);
    }

    public static ModuleUpdatePolicy.ModeInfo resolveHostMode() {
        RuntimeMode.Decision decision = RuntimeMode.current();
        return ModuleUpdatePolicy.classifyMode(
                BuildConfig.LSPATCH,
                RuntimeMode.isResolved(),
                decision.loader.wireValue,
                decision.owner.wireValue,
                RuntimeMode.frameworkName(),
                "");
    }

    public static Snapshot load(Context context) {
        if (context == null) {
            return new Snapshot("idle", "", 0L, 0L, "", null);
        }
        SharedPreferences prefs = prefs(context);
        String versionName = prefs.getString(KEY_VERSION_NAME, "");
        ModuleUpdatePolicy.ReleaseInfo release = versionName == null || versionName.isEmpty()
                ? null
                : new ModuleUpdatePolicy.ReleaseInfo(
                        versionName,
                        prefs.getInt(KEY_VERSION_CODE, 0),
                        prefs.getString(KEY_TAG_NAME, ""),
                        prefs.getString(KEY_RELEASE_URL, ""),
                        prefs.getString(KEY_ASSET_NAME, ""),
                        prefs.getString(KEY_DOWNLOAD_URL, ""),
                        prefs.getString(KEY_ASSET_SHA256, ""),
                        prefs.getLong(KEY_ASSET_SIZE, 0L),
                        prefs.getString(KEY_NOTES, ""),
                        prefs.getBoolean(KEY_LEGACY_ASSET, false));
        String storedStatus = prefs.getString(KEY_STATUS, "idle");
        if (release != null && ("update_available".equals(storedStatus) || "up_to_date".equals(storedStatus))) {
            storedStatus = ModuleUpdatePolicy.isUpdateAvailable(
                    BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME, release)
                    ? "update_available" : "up_to_date";
        }
        return new Snapshot(
                storedStatus,
                prefs.getString(KEY_ERROR, ""),
                prefs.getLong(KEY_CHECKED_AT, 0L),
                prefs.getLong(KEY_RETRY_AFTER, 0L),
                prefs.getString(KEY_ETAG, ""),
                release);
    }

    public static boolean isCheckInFlight() {
        return CHECK_IN_FLIGHT.get();
    }

    public static boolean shouldAutoCheck(Context context, boolean autoEnabled) {
        if (context == null) return false;
        Snapshot current = load(context);
        return ModuleUpdatePolicy.shouldAutoCheck(
                autoEnabled,
                instrumentationInstalled(context),
                System.currentTimeMillis(),
                current.checkedAtMs,
                current.retryAfterMs,
                ModuleUpdatePolicy.DEFAULT_AUTO_CHECK_INTERVAL_MS);
    }

    public static boolean checkAsync(
            Context context, boolean forced, boolean autoEnabled, Callback callback) {
        if (context == null) return false;
        Context app = safeAppContext(context);
        if (!forced && !shouldAutoCheck(app, autoEnabled)) {
            return false;
        }
        if (!CHECK_IN_FLIGHT.compareAndSet(false, true)) {
            return false;
        }
        new Thread(() -> {
            Snapshot result;
            try {
                result = performCheck(app, forced);
            } finally {
                CHECK_IN_FLIGHT.set(false);
            }
            if (callback != null) {
                new Handler(Looper.getMainLooper()).post(() -> callback.onComplete(result));
            }
        }, "module-update-check").start();
        return true;
    }

    public static Snapshot checkNow(Context context) {
        Context app = safeAppContext(context);
        if (app == null) return new Snapshot("error", "context_unavailable", 0L, 0L, "", null);
        if (!CHECK_IN_FLIGHT.compareAndSet(false, true)) {
            return load(app);
        }
        try {
            return performCheck(app, true);
        } finally {
            CHECK_IN_FLIGHT.set(false);
        }
    }

    public static File downloadTarget(Context context, ModuleUpdatePolicy.ReleaseInfo release) {
        if (context == null || release == null) return null;
        File dir = new File(safeAppContext(context).getCacheDir(), UPDATES_CACHE_DIR);
        String name = sanitizeFileName(release.assetName.isEmpty()
                ? "zalo-patch-" + release.versionName + ".apk" : release.assetName);
        return new File(dir, name);
    }

    public static void cleanupStaleDownloads(Context context, File keep) {
        if (context == null) return;
        File dir = new File(safeAppContext(context).getCacheDir(), UPDATES_CACHE_DIR);
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (keep != null && file.getAbsolutePath().equals(keep.getAbsolutePath())) {
                continue;
            }
            file.delete();
        }
    }

    public static String verifyDownloadedApk(Context context, File apkFile) {
        if (context == null || apkFile == null || !apkFile.isFile()) {
            return "file_missing";
        }
        PackageManager pm = safeAppContext(context).getPackageManager();
        if (pm == null) return "verify_failed";
        PackageInfo info = pm.getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
        if (info == null || !ModuleIpcContract.MODULE_PACKAGE.equals(info.packageName)) {
            return "invalid_package";
        }
        long archiveCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? info.getLongVersionCode() : info.versionCode;
        if (archiveCode < BuildConfig.VERSION_CODE) {
            return "downgrade_rejected";
        }
        return "";
    }

    private static Snapshot performCheck(Context app, boolean forced) {
        Snapshot previous = load(app);
        long now = System.currentTimeMillis();
        if (!forced && previous.retryAfterMs > now) {
            return previous;
        }
        String etag = forced ? "" : previous.etag;
        ModuleUpdateClient.CheckResult result = ModuleUpdateClient.checkLatest(
                BuildConfig.MODULE_UPDATE_URL, etag, BuildConfig.LSPATCH);
        SharedPreferences.Editor editor = prefs(app).edit();
        if ("ok".equals(result.status) && result.release != null) {
            boolean available = ModuleUpdatePolicy.isUpdateAvailable(
                    BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME, result.release);
            editor.putString(KEY_STATUS, available ? "update_available" : "up_to_date")
                    .putString(KEY_ERROR, "")
                    .putLong(KEY_CHECKED_AT, now)
                    .putLong(KEY_RETRY_AFTER, 0L)
                    .putString(KEY_ETAG, result.etag)
                    .putString(KEY_VERSION_NAME, result.release.versionName)
                    .putInt(KEY_VERSION_CODE, result.release.versionCode)
                    .putString(KEY_TAG_NAME, result.release.tagName)
                    .putString(KEY_RELEASE_URL, result.release.releaseUrl)
                    .putString(KEY_ASSET_NAME, result.release.assetName)
                    .putString(KEY_DOWNLOAD_URL, result.release.downloadUrl)
                    .putString(KEY_ASSET_SHA256, result.release.assetSha256)
                    .putLong(KEY_ASSET_SIZE, result.release.assetSizeBytes)
                    .putString(KEY_NOTES, result.release.notes)
                    .putBoolean(KEY_LEGACY_ASSET, result.release.legacyAsset);
        } else if ("not_modified".equals(result.status)) {
            boolean available = previous.isUpdateAvailable();
            editor.putString(KEY_STATUS, available ? "update_available" : "up_to_date")
                    .putString(KEY_ERROR, "")
                    .putLong(KEY_CHECKED_AT, now)
                    .putLong(KEY_RETRY_AFTER, 0L)
                    .putString(KEY_ETAG, result.etag);
        } else if ("rate_limited".equals(result.status)) {
            editor.putString(KEY_STATUS, "rate_limited")
                    .putString(KEY_ERROR, "rate_limited")
                    .putLong(KEY_CHECKED_AT, now)
                    .putLong(KEY_RETRY_AFTER, result.retryAfterMs);
        } else {
            editor.putString(KEY_STATUS, "error")
                    .putString(KEY_ERROR, result.status)
                    .putLong(KEY_CHECKED_AT, now);
        }
        editor.commit();
        return load(app);
    }

    private static boolean instrumentationInstalled(Context context) {
        try {
            safeAppContext(context).getPackageManager().getPackageInfo("com.ez.zalopatch.test", 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String sanitizeFileName(String raw) {
        String cleaned = raw.replaceAll("[^A-Za-z0-9._-]", "_");
        return cleaned.endsWith(".apk") ? cleaned : cleaned + ".apk";
    }

    private static Context safeAppContext(Context context) {
        if (context == null) return null;
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    private static SharedPreferences prefs(Context context) {
        return safeAppContext(context).getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
