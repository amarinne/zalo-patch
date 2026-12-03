package com.ez.zalopatch;

final class ZaloArtifactKeys {
    static final String KEY_STATUS = "internal.zalo_artifact.status";
    static final String KEY_LIGHTWEIGHT = "internal.zalo_artifact.lightweight";
    static final String KEY_GENERATION = "internal.zalo_artifact.generation";
    static final String KEY_VERSION_CODE = "internal.zalo_artifact.version_code";
    static final String KEY_BASE_SHA256 = "internal.zalo_artifact.base_sha256";
    static final String KEY_SIGNER_SHA256 = "internal.zalo_artifact.signer_sha256";
    static final String KEY_PROFILE_REVISION = "internal.zalo_artifact.profile_revision";
    static final String KEY_PROFILE_SHA256 = "internal.zalo_artifact.profile_sha256";
    static final String KEY_PROFILE_SOURCE = "internal.zalo_artifact.profile_source";
    static final String KEY_VERIFICATION = "internal.zalo_artifact.verification";
    static final String KEY_EVIDENCE = "internal.zalo_artifact.evidence";
    static final String KEY_ERROR = "internal.zalo_artifact.error";
    static final String KEY_CHECKED_AT = "internal.zalo_artifact.checked_at";
    static final String KEY_CATALOG_STATUS = "internal.zalo_catalog.status";
    static final String KEY_CATALOG_SEQUENCE = "internal.zalo_catalog.sequence";
    static final String KEY_CATALOG_DIGEST = "internal.zalo_catalog.digest";
    static final String KEY_CATALOG_ERROR = "internal.zalo_catalog.error";
    static final String KEY_CATALOG_CHECKED_AT = "internal.zalo_catalog.checked_at";
    static final String KEY_CATALOG_MODULE_VERSION = "internal.zalo_catalog.module_version";
    static final String KEY_CATALOG_RETRY_AT = "internal.zalo_catalog.module_too_old_retry_at";
    static final String KEY_CATALOG_RETRY_KEY = "internal.zalo_catalog.module_too_old_retry_key";
    static final String KEY_REMAP_UPLOAD_PENDING = "internal.zalo_catalog.remap_upload_pending";

    static final String EVIDENCE_EXACT_APK = "exact_apk";
    static final String EVIDENCE_VERSION_SIGNER = "version_signer";
    static final String EVIDENCE_VERSION_ONLY = "version_only";
    static final String EVIDENCE_NONE = "none";
    static final String EVIDENCE_UNKNOWN = "unknown";

    static final String JOB_HOST_PACKAGE = "host_package";

    static final String[] ARTIFACT_MIRROR_KEYS = {
            KEY_STATUS,
            KEY_LIGHTWEIGHT,
            KEY_GENERATION,
            KEY_PROFILE_SHA256,
            KEY_EVIDENCE,
            KEY_ERROR
    };

    private ZaloArtifactKeys() {
    }
}
