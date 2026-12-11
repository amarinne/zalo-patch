package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public final class ZaloArtifactIdentityTest {
    @Test
    public void renamedInstallationsCannotShareAnEvidenceGeneration() {
        ZaloArtifactIdentity original = identity("com.zing.zalo");
        ZaloArtifactIdentity clone = identity("vn.example.zalo2");
        assertNotEquals(original.lightweightKey, clone.lightweightKey);
        assertNotEquals(original.generation, clone.generation);
        assertEquals(original.generation, identity("com.zing.zalo").generation);
    }

    private static ZaloArtifactIdentity identity(String packageName) {
        return new ZaloArtifactIdentity(packageName, 261001905L, "26.10.01", 100L,
                "/fixture/base.apk", "base-digest", "signer-digest",
                java.util.Collections.emptyList());
    }

    @Test
    public void lightweightKeyIgnoresSpoofedSignerWhileGenerationRemainsSignerSensitive() {
        ZaloArtifactIdentity companionView = new ZaloArtifactIdentity(
                "com.zing.zalo", 261102901L, "26.11.02", 100L,
                "/data/app/~~salt==/com.zing.zalo-x==/base.apk",
                "base-digest", "lspatch-resigned-signer",
                java.util.Collections.emptyList());
        ZaloArtifactIdentity sigBypassHostView = new ZaloArtifactIdentity(
                "com.zing.zalo", 261102901L, "26.11.02", 100L,
                "/data/app/~~salt==/com.zing.zalo-x==/base.apk",
                "base-digest", "vng-original-signer",
                java.util.Collections.emptyList());
        assertEquals(companionView.lightweightKey, sigBypassHostView.lightweightKey);
        assertNotEquals(companionView.generation, sigBypassHostView.generation);
    }

    @Test
    public void canonicalHashIsDeterministicAndSensitiveToInput() {
        assertEquals(HashUtils.sha256("artifact"),
                HashUtils.sha256("artifact"));
        assertNotEquals(HashUtils.sha256("artifact"),
                HashUtils.sha256("artifact-changed"));
    }
}
