package com.ez.zalopatch;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.HttpsURLConnection;

public final class ModuleUpdateClient {
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 10_000;
    private static final int DOWNLOAD_READ_TIMEOUT_MS = 30_000;
    private static final int MAX_RELEASE_JSON_BYTES = 512 * 1024;
    private static final long MAX_APK_BYTES = 64L * 1024L * 1024L;
    private static final int MAX_REDIRECTS = 3;

    public interface ProgressListener {
        void onProgress(long downloadedBytes, long totalBytes);
    }

    public static final class CheckResult {
        public final String status;
        public final ModuleUpdatePolicy.ReleaseInfo release;
        public final String etag;
        public final long retryAfterMs;

        private CheckResult(String status, ModuleUpdatePolicy.ReleaseInfo release,
                            String etag, long retryAfterMs) {
            this.status = status;
            this.release = release;
            this.etag = etag == null ? "" : etag;
            this.retryAfterMs = retryAfterMs;
        }

        static CheckResult ok(ModuleUpdatePolicy.ReleaseInfo release, String etag) {
            return new CheckResult("ok", release, etag, 0L);
        }

        static CheckResult notModified(String etag) {
            return new CheckResult("not_modified", null, etag, 0L);
        }

        static CheckResult rateLimited(long retryAfterMs) {
            return new CheckResult("rate_limited", null, "", retryAfterMs);
        }

        static CheckResult failure(String status) {
            return new CheckResult(status, null, "", 0L);
        }
    }

    public static final class DownloadResult {
        public final boolean ok;
        public final File file;
        public final String error;

        private DownloadResult(boolean ok, File file, String error) {
            this.ok = ok;
            this.file = file;
            this.error = error == null ? "" : error;
        }

        static DownloadResult success(File file) {
            return new DownloadResult(true, file, "");
        }

        static DownloadResult failure(String error) {
            return new DownloadResult(false, null, error);
        }
    }

    private ModuleUpdateClient() {
    }

    public static CheckResult checkLatest(
            String endpoint, String etag, boolean legacyLspatchBuild) {
        if (!ModuleUpdatePolicy.isAllowedEndpointUrl(endpoint)) {
            return CheckResult.failure("invalid_endpoint");
        }
        HttpsURLConnection connection = null;
        try {
            connection = (HttpsURLConnection) new URL(endpoint).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            connection.setRequestProperty("User-Agent", "ZaloPatch/" + BuildConfig.VERSION_CODE);
            if (etag != null && !etag.isEmpty()) {
                connection.setRequestProperty("If-None-Match", etag);
            }
            int status = connection.getResponseCode();
            String responseEtag = connection.getHeaderField("ETag");
            if (status == HttpURLConnection.HTTP_OK) {
                byte[] body = ByteStreams.readBounded(connection.getInputStream(),
                        MAX_RELEASE_JSON_BYTES, "update response too large");
                ModuleUpdatePolicy.ReleaseInfo release = ModuleUpdatePolicy.parseGitHubRelease(
                        new String(body, StandardCharsets.UTF_8), legacyLspatchBuild);
                if (release == null) {
                    return CheckResult.failure("no_release");
                }
                return CheckResult.ok(release, responseEtag);
            }
            if (status == HttpURLConnection.HTTP_NOT_MODIFIED) {
                return CheckResult.notModified(
                        responseEtag != null && !responseEtag.isEmpty() ? responseEtag : etag);
            }
            if (status == 429 || (status == HttpURLConnection.HTTP_FORBIDDEN
                    && ("0".equals(connection.getHeaderField("X-RateLimit-Remaining"))
                    || connection.getHeaderField("Retry-After") != null))) {
                long retryAt = ModuleUpdatePolicy.parseRateLimitRetryAfterMs(
                        System.currentTimeMillis(),
                        connection.getHeaderField("Retry-After"),
                        connection.getHeaderField("X-RateLimit-Reset"),
                        ModuleUpdatePolicy.DEFAULT_RATE_LIMIT_COOLDOWN_MS);
                return CheckResult.rateLimited(retryAt);
            }
            if (status == HttpURLConnection.HTTP_NOT_FOUND) {
                return CheckResult.failure("no_release");
            }
            if (status >= 300 && status <= 399) {
                return CheckResult.failure("redirect_rejected");
            }
            if (status >= 500) {
                return CheckResult.failure("server_error");
            }
            return CheckResult.failure("http_" + status);
        } catch (Exception ignored) {
            return CheckResult.failure("network_error");
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    public static DownloadResult downloadApk(
            String downloadUrl, File destination, String expectedSha256,
            ProgressListener listener) {
        if (!ModuleUpdatePolicy.isAllowedDownloadUrl(downloadUrl) || destination == null) {
            return DownloadResult.failure("invalid_download_url");
        }
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            return DownloadResult.failure("storage_error");
        }
        File part = new File(destination.getPath() + ".part");
        String currentUrl = downloadUrl;
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            HttpsURLConnection connection = null;
            try {
                connection = (HttpsURLConnection) new URL(currentUrl).openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(DOWNLOAD_READ_TIMEOUT_MS);
                connection.setUseCaches(false);
                connection.setRequestProperty("Accept", "application/octet-stream");
                connection.setRequestProperty("User-Agent", "ZaloPatch/" + BuildConfig.VERSION_CODE);
                int status = connection.getResponseCode();
                if (isRedirect(status)) {
                    String location = connection.getHeaderField("Location");
                    if (!ModuleUpdatePolicy.isAllowedDownloadUrl(location)) {
                        return DownloadResult.failure("redirect_rejected");
                    }
                    currentUrl = location;
                    continue;
                }
                if (status != HttpURLConnection.HTTP_OK) {
                    return DownloadResult.failure("http_" + status);
                }
                long total = connection.getContentLengthLong();
                if (total > MAX_APK_BYTES) {
                    return DownloadResult.failure("apk_too_large");
                }
                streamToFile(connection.getInputStream(), part, total, listener);
                if (expectedSha256 != null && !expectedSha256.isEmpty()) {
                    String actual = HashUtils.sha256(part);
                    if (!expectedSha256.equalsIgnoreCase(actual)) {
                        deleteQuietly(part);
                        return DownloadResult.failure("checksum_mismatch");
                    }
                }
                if (destination.exists()) {
                    deleteQuietly(destination);
                }
                if (!part.renameTo(destination)) {
                    deleteQuietly(part);
                    return DownloadResult.failure("storage_error");
                }
                return DownloadResult.success(destination);
            } catch (Exception ignored) {
                deleteQuietly(part);
                return DownloadResult.failure("network_error");
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
        deleteQuietly(part);
        return DownloadResult.failure("redirect_rejected");
    }

    private static void streamToFile(
            InputStream input, File part, long totalBytes, ProgressListener listener)
            throws IOException {
        try (InputStream in = input; FileOutputStream out = new FileOutputStream(part)) {
            byte[] buffer = new byte[16 * 1024];
            long written = 0L;
            long lastNotify = 0L;
            int read;
            while ((read = in.read(buffer)) != -1) {
                written += read;
                if (written > MAX_APK_BYTES) {
                    throw new IOException("APK exceeds max allowed size");
                }
                out.write(buffer, 0, read);
                if (listener != null && (written - lastNotify >= 64 * 1024 || written == totalBytes)) {
                    lastNotify = written;
                    listener.onProgress(written, totalBytes);
                }
            }
            out.flush();
            if (listener != null) {
                listener.onProgress(written, totalBytes);
            }
        }
    }

    private static boolean isRedirect(int status) {
        return status == HttpURLConnection.HTTP_MOVED_PERM
                || status == HttpURLConnection.HTTP_MOVED_TEMP
                || status == HttpURLConnection.HTTP_SEE_OTHER
                || status == 307
                || status == 308;
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            file.delete();
        }
    }
}
