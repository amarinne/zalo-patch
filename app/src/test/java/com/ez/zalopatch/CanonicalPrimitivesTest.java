package com.ez.zalopatch;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class CanonicalPrimitivesTest {
    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void hashUtilsComputesStandardSha256() throws Exception {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                HashUtils.sha256(""));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                HashUtils.sha256("abc"));
        assertEquals(HashUtils.sha256("abc"),
                HashUtils.sha256("abc".getBytes(StandardCharsets.UTF_8)));

        File file = temp.newFile("sample.bin");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("abc".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                HashUtils.sha256(file));
    }

    @Test
    public void hashUtilsFramedSeparatesAmbiguousConcatenations() {
        assertNotEquals(
                HashUtils.sha256Framed("ab", "c"),
                HashUtils.sha256Framed("a", "bc"));
        assertEquals(
                HashUtils.sha256Framed("a", "bc"),
                HashUtils.sha256Framed("a", "bc"));
    }

    @Test
    public void byteStreamsReadsWithinLimitAndRejectsOverflow() throws Exception {
        byte[] payload = "hello world".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(payload, ByteStreams.readBounded(
                new ByteArrayInputStream(payload), payload.length, "too large"));
        assertEquals("hello world", ByteStreams.readBoundedUtf8(
                new ByteArrayInputStream(payload), payload.length, "too large"));
        assertEquals("hello world", ByteStreams.readUtf8(new ByteArrayInputStream(payload)));

        try {
            ByteStreams.readBounded(
                    new ByteArrayInputStream(payload), payload.length - 1, "custom overflow");
            fail("expected overflow");
        } catch (IllegalArgumentException expected) {
            assertEquals("custom overflow", expected.getMessage());
        }
    }

    @Test
    public void systemPropsFallsBackSafelyOnJvm() {
        assertEquals("fallback", SystemProps.get("debug.zalopatch", "fallback"));
        assertNull(SystemProps.getOrNull("debug.zalopatch"));
        assertFalse(SystemProps.getBooleanFlag("debug.zalopatch"));
    }

    @Test
    public void schemaCacheGenerationAdvancesOnInvalidate() {
        long before = SchemaCacheGeneration.current();
        SchemaCacheGeneration.invalidate();
        assertEquals(before + 1L, SchemaCacheGeneration.current());
        SymbolSchema.invalidate();
        assertEquals(before + 2L, SchemaCacheGeneration.current());
    }

    @Test
    public void diagnosticReportDraftRoundTripsValidJsonAndRejectsInvalid() {
        String id = DiagnosticReportContract.newReportId();
        String json = "{\"envelopeVersion\":1,\"reportId\":\"" + id + "\","
                + "\"product\":\"zalo_patch\",\"productReportVersion\":1,"
                + "\"category\":\"other\",\"description\":\"sample issue\","
                + "\"createdAtUtc\":\"2026-11-28T00:00:00Z\","
                + "\"commonMetadata\":{},\"productMetadata\":{},\"capture\":{},"
                + "\"rawDiagnostics\":{\"runtimeSettings\":{}}}";
        DiagnosticReportDraft parsed = DiagnosticReportDraft.fromJson(json);
        assertEquals(id, parsed.reportId());
        assertEquals("other", parsed.category());
        assertEquals("sample issue", parsed.description());
        assertNull(DiagnosticReportDraft.fromJson("{\"reportId\":\"\"}"));
        assertNull(DiagnosticReportDraft.fromJson("not-json"));
    }

    @Test
    public void diagnosticReportContractAllowsAllVisibleSettingsAndRejectsOverflow() {
        long visible = 0;
        StringBuilder entries = new StringBuilder();
        for (Tweaks.SettingDef setting : Tweaks.ALL) {
            if (!setting.visible()) continue;
            if (visible > 0) entries.append(',');
            entries.append('"').append(setting.key()).append("\":false");
            visible++;
        }
        String id = DiagnosticReportContract.newReportId();
        String base = "{\"envelopeVersion\":1,\"reportId\":\"" + id + "\","
                + "\"product\":\"zalo_patch\",\"productReportVersion\":1,"
                + "\"category\":\"other\",\"description\":\"sample issue\","
                + "\"createdAtUtc\":\"2026-11-28T00:00:00Z\","
                + "\"commonMetadata\":{},\"productMetadata\":{},\"capture\":{},"
                + "\"rawDiagnostics\":{\"runtimeSettings\":{";
        assertTrue("MAX_RUNTIME_SETTINGS must fit all " + visible + " visible settings",
                DiagnosticReportContract.validDraftJson(base + entries + "}}}")) ;
        StringBuilder overflow = new StringBuilder();
        for (int i = 0; i <= DiagnosticReportContract.MAX_RUNTIME_SETTINGS; i++) {
            if (i > 0) overflow.append(',');
            overflow.append("\"k").append(i).append("\":false");
        }
        assertFalse(DiagnosticReportContract.validDraftJson(base + overflow + "}}}"));
    }
}
