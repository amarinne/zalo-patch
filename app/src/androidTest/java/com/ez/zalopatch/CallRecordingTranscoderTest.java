package com.ez.zalopatch;

import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.pm.ProviderInfo;
import android.content.res.Configuration;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.database.sqlite.SQLiteDatabase;
import android.content.Intent;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.os.IBinder;
import android.os.Process;
import android.test.InstrumentationTestCase;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class CallRecordingTranscoderTest extends InstrumentationTestCase {
    public void testSortableFilenamePreservesUnicodeNameAndOptionalPhone() {
        String withPhone = CallRecordingStore.buildDisplayName(
                1785150000000L, "Đặng / An", "+84 912 345 678");
        assertTrue(withPhone.matches(
                "\\d{4}-\\d{2}-\\d{2} \\d{2}-\\d{2}-\\d{2} - Đặng _ An - \\+84912345678\\.m4a"));

        String withoutPhone = CallRecordingStore.buildDisplayName(
                1785150000000L, "Nguyễn An", "");
        assertTrue(withoutPhone.endsWith(" - Nguyễn An.m4a"));
    }

    public void testPcmWaveConvertsToAacM4a() throws Exception {
        File directory = getInstrumentation().getTargetContext().getCacheDir();
        File wav = new File(directory, "call-recording-test.wav");
        File m4a = new File(directory, "call-recording-test.m4a");
        wav.delete();
        m4a.delete();
        try {
            writeSilenceWav(wav, 16_000, 1, 500);
            assertTrue(CallRecordingTranscoder.isPcmWave(wav));
            assertTrue(CallRecordingStore.isNativeImportReady(wav));

            CallRecordingTranscoder.wavToM4a(wav, m4a, () -> {});

            assertTrue(m4a.isFile());
            assertTrue(m4a.length() > 0L);
            MediaExtractor extractor = new MediaExtractor();
            try {
                extractor.setDataSource(m4a.getAbsolutePath());
                assertEquals(1, extractor.getTrackCount());
                MediaFormat format = extractor.getTrackFormat(0);
                assertEquals(MediaFormat.MIMETYPE_AUDIO_AAC,
                        format.getString(MediaFormat.KEY_MIME));
            } finally {
                extractor.release();
            }
        } finally {
            wav.delete();
            m4a.delete();
        }
    }

    public void testIncompleteNativeWaveIsNotReadyForImport() throws Exception {
        File file = new File(getInstrumentation().getTargetContext().getCacheDir(),
                "call-recording-incomplete.part");
        file.delete();
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'A', 'V', 'E'});
        }
        try {
            assertFalse(CallRecordingStore.isNativeImportReady(file));
        } finally {
            file.delete();
        }
    }

    public void testTruncatedNativeWaveIsNotReadyForImport() throws Exception {
        File file = new File(getInstrumentation().getTargetContext().getCacheDir(),
                "call-recording-truncated.part");
        file.delete();
        try {
            writeSilenceWav(file, 16_000, 1, 500);
            try (RandomAccessFile output = new RandomAccessFile(file, "rw")) {
                output.setLength(output.length() - 100L);
            }
            assertFalse(CallRecordingStore.isNativeImportReady(file));
        } finally {
            file.delete();
        }
    }

    public void testNativeWaveHeaderRepairRestoresImportReadiness() throws Exception {
        File file = new File(getInstrumentation().getTargetContext().getCacheDir(),
                "call-recording-unfinalized.part");
        file.delete();
        try {
            writeSilenceWav(file, 16_000, 1, 500);
            try (RandomAccessFile output = new RandomAccessFile(file, "rw")) {
                output.seek(4L);
                writeLittleEndianInt(output, 0);
                output.seek(40L);
                writeLittleEndianInt(output, 0);
            }
            assertFalse(CallRecordingStore.isNativeImportReady(file));
            assertTrue(CallRecordingStore.repairNativeImport(file));
            assertTrue(CallRecordingStore.isNativeImportReady(file));
            try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
                assertEquals(file.length() - 8L, readLittleEndianInt(input, 4L));
                assertEquals(file.length() - 44L, readLittleEndianInt(input, 40L));
            }
        } finally {
            file.delete();
        }
    }

    public void testFailedRawWaveRemainsInCatalogAndCanBeDeleted() throws Exception {
        Context context = getInstrumentation().getTargetContext();
        // The retry path writes the runtime storage self-check row, which the device gate reads
        // as live evidence. A test must not overwrite what a real recording reported.
        Map<String, ?> selfCheckBefore = storageSelfCheck(context);
        File directory = new File(context.getFilesDir(), "call_recordings");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        File raw = new File(directory,
                "zalo-call-1785150000000-incoming-deadbeef.processing.wav");
        raw.delete();
        try (FileOutputStream output = new FileOutputStream(raw)) {
            output.write(new byte[]{'R', 'I', 'F', 'F'});
        }
        try {
            CallRecordingStore.Entry found = null;
            for (CallRecordingStore.Entry entry : CallRecordingStore.list(context)) {
                if (entry.raw() && entry.uri().equals(android.net.Uri.fromFile(raw))) {
                    found = entry;
                    break;
                }
            }
            assertNotNull("Retained raw WAV missing from recording catalog", found);
            assertEquals(CallRecordingStore.RetryResult.INVALID_AUDIO,
                    CallRecordingStore.retry(context, found));
            assertTrue("Failed retry deleted retained raw WAV", raw.isFile());
            assertTrue(CallRecordingStore.delete(context, found));
            assertFalse(raw.exists());
        } finally {
            raw.delete();
            restoreStorageSelfCheck(context, selfCheckBefore);
        }
    }

    private static Map<String, ?> storageSelfCheck(Context context) {
        Map<String, Object> values = new HashMap<>();
        for (Map.Entry<String, ?> entry : TweakStore.preferences(context).getAll().entrySet()) {
            if (entry.getKey().startsWith("selfcheck.calls.auto_record.storage.")) {
                values.put(entry.getKey(), entry.getValue());
            }
        }
        return values;
    }

    private static void restoreStorageSelfCheck(Context context, Map<String, ?> before) {
        SharedPreferences preferences = TweakStore.preferences(context);
        SharedPreferences.Editor editor = preferences.edit();
        for (Map.Entry<String, ?> entry : storageSelfCheck(context).entrySet()) {
            if (!before.containsKey(entry.getKey())) {
                editor.remove(entry.getKey());
            }
        }
        for (Map.Entry<String, ?> entry : before.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof String) {
                editor.putString(key, (String) value);
            } else if (value instanceof Integer) {
                editor.putInt(key, (Integer) value);
            } else if (value instanceof Long) {
                editor.putLong(key, (Long) value);
            } else if (value instanceof Boolean) {
                editor.putBoolean(key, (Boolean) value);
            } else if (value instanceof Float) {
                editor.putFloat(key, (Float) value);
            }
        }
        assertTrue("Self-check state was not restored", editor.commit());
    }

    public void testIdentityAttestationCapturesSourceUid() throws Exception {
        assertEquals(Process.myUid(),
                CallRecordingImportProtocol.attest(CallRecordingImportProtocol.identity()));
    }

    public void testExplicitImportBroadcastResolvesFromZaloContext() throws Exception {
        Context moduleContext = getInstrumentation().getTargetContext();
        Context zaloContext = moduleContext.createPackageContext(
                "com.zing.zalo", Context.CONTEXT_IGNORE_SECURITY);
        File source = new File(moduleContext.getCacheDir(), "recording-provider-test.part");
        CountDownLatch completed = new CountDownLatch(1);
        AtomicBoolean accepted = new AtomicBoolean(true);
        source.delete();
        try {
            writeSilenceWav(source, 16_000, 1, 100);
            IBinder sourceBinder = CallRecordingImportProtocol.source(source, value -> {
                accepted.set(value);
                completed.countDown();
            });
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(moduleContext.getPackageName(),
                    CallRecordingImportReceiver.class.getName()));
            Bundle extras = new Bundle();
            extras.putBinder(CallRecordingImportReceiver.EXTRA_SOURCE_BINDER, sourceBinder);
            extras.putString(CallRecordingImportReceiver.EXTRA_PENDING_NAME, "invalid");
            extras.putString(CallRecordingImportReceiver.EXTRA_DISPLAY_NAME, "Zalo contact");
            extras.putString(CallRecordingImportReceiver.EXTRA_PHONE_NUMBER, "");
            intent.putExtras(extras);
            zaloContext.sendBroadcast(intent);
            assertTrue(completed.await(5, TimeUnit.SECONDS));
            assertFalse(accepted.get());
        } finally {
            source.delete();
        }
    }

    public void testOversizedRecoveryMetadataDoesNotAcknowledgeOrConsumeSource() throws Exception {
        Context base = getInstrumentation().getTargetContext();
        File directory = Files.createTempDirectory(base.getCacheDir().toPath(), "recording-metadata-").toFile();
        File source = new File(directory, "source.part");
        Context context = new ContextWrapper(base) {
            @Override public File getFilesDir() { return directory; }
            @Override public Context getApplicationContext() { return this; }
        };
        AtomicBoolean completed = new AtomicBoolean();
        try {
            writeSilenceWav(source, 16_000, 1, 100);
            char[] name = new char[16 * 1024];
            Arrays.fill(name, 'x');
            try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                    source, ParcelFileDescriptor.MODE_READ_ONLY)) {
                try {
                    CallRecordingStore.enqueueImport(context, descriptor,
                            "zalo-call-1785150000000-incoming-deadbeef.part", new String(name), "",
                            accepted -> completed.set(true));
                    fail("Metadata unreadable by recovery was accepted");
                } catch (IOException expected) {
                    assertTrue(descriptor.getFileDescriptor().valid());
                    assertTrue(CallRecordingStore.isNativeImportReady(source));
                    assertFalse(completed.get());
                }
            }
        } finally {
            source.delete();
            new File(directory, "call_recordings").delete();
            directory.delete();
        }
    }

    public void testZeroRowPublicationKeepsRecoveryAudioAndDoesNotReportSaved() throws Exception {
        assertPublicationOutcome(0, false, false);
    }

    public void testThrownPublicationKeepsRecoveryAudioAndDeletesOnlyOwnedRow() throws Exception {
        assertPublicationOutcome(0, true, false);
    }

    public void testPublicationCleanupFailureStillKeepsRecoveryAudio() throws Exception {
        assertPublicationOutcome(0, false, true);
    }

    public void testConfirmedPublicationRemovesRecoveryAudioAndReportsSaved() throws Exception {
        assertPublicationOutcome(1, false, false);
    }

    public void testRecoveryReusesRowIfPublicationCommittedBeforeConnectionDied() throws Exception {
        assertPublicationOutcome(1, true, false, false, false, true);
    }

    public void testRetryReportsAlreadyQueuedWhileOriginalAttemptPublishes() throws Exception {
        assertPublicationOutcome(1, false, false, false, true);
    }

    public void testNotificationServiceFailureDoesNotUndoSuccessfulPublication() throws Exception {
        assertPublicationOutcome(1, false, false, true);
    }

    public void testNotificationServiceFailureDoesNotEscapeFailedPublication() throws Exception {
        assertPublicationOutcome(0, false, false, true);
    }

    public void testRecordingsListExcludesUnpublishedMedia() throws Exception {
        Context base = getInstrumentation().getTargetContext();
        File directory = Files.createTempDirectory(base.getCacheDir().toPath(),
                "recording-list-").toFile();
        try (SQLiteDatabase database = SQLiteDatabase.create(null)) {
            database.execSQL("CREATE TABLE audio (_id INTEGER, _display_name TEXT, _size INTEGER, "
                    + "duration INTEGER, date_added INTEGER, relative_path TEXT, is_pending INTEGER)");
            database.execSQL("INSERT INTO audio VALUES (1,'saved.m4a',100,500,10,"
                    + "'Recordings/Zalo Call Recordings/',0)");
            database.execSQL("INSERT INTO audio VALUES (2,'saving.m4a',0,0,11,"
                    + "'Recordings/Zalo Call Recordings/',1)");
            database.execSQL("INSERT INTO audio VALUES (3,'other.m4a',100,500,12,'Music/',0)");
            ContentProvider provider = new ContentProvider() {
                @Override public boolean onCreate() { return true; }
                @Override public String getType(Uri uri) { return "audio/mp4"; }
                @Override public Cursor query(Uri uri, String[] projection, String selection,
                        String[] args, String sortOrder) {
                    return database.query("audio", projection, selection, args, null, null, sortOrder);
                }
                @Override public Uri insert(Uri uri, ContentValues values) {
                    throw new UnsupportedOperationException();
                }
                @Override public int update(Uri uri, ContentValues values, String s, String[] args) {
                    throw new UnsupportedOperationException();
                }
                @Override public int delete(Uri uri, String s, String[] args) {
                    throw new UnsupportedOperationException();
                }
            };
            Context context = new ContextWrapper(base) {
                @Override public File getFilesDir() { return directory; }
                @Override public ContentResolver getContentResolver() { return ContentResolver.wrap(provider); }
            };
            ProviderInfo info = new ProviderInfo();
            info.authority = "media";
            provider.attachInfo(context, info);
            java.util.List<CallRecordingStore.Entry> entries = CallRecordingStore.list(context);
            assertEquals(1, entries.size());
            assertEquals("saved.m4a", entries.get(0).name());
        } finally {
            new File(directory, "call_recordings").delete();
            directory.delete();
        }
    }

    private void assertPublicationOutcome(int updated, boolean throwUpdate, boolean throwDelete)
            throws Exception {
        assertPublicationOutcome(updated, throwUpdate, throwDelete, false);
    }

    private void assertPublicationOutcome(int updated, boolean throwUpdate, boolean throwDelete,
            boolean throwNotification)
            throws Exception {
        assertPublicationOutcome(updated, throwUpdate, throwDelete, throwNotification, false);
    }

    private void assertPublicationOutcome(int updated, boolean throwUpdate, boolean throwDelete,
            boolean throwNotification, boolean retryWhilePublishing) throws Exception {
        assertPublicationOutcome(
                updated, throwUpdate, throwDelete, throwNotification, retryWhilePublishing, false);
    }

    private void assertPublicationOutcome(int updated, boolean throwUpdate, boolean throwDelete,
            boolean throwNotification, boolean retryWhilePublishing, boolean throwAfterCommit)
            throws Exception {
        Context base = getInstrumentation().getTargetContext();
        String preferencesName = "recording-publication-fixture-" + UUID.randomUUID();
        File directory = Files.createTempDirectory(base.getCacheDir().toPath(),
                "recording-publication-").toFile();
        File recordings = new File(directory, "call_recordings");
        assertTrue(recordings.mkdir());
        File raw = new File(recordings,
                "zalo-call-1785150000000-incoming-deadbeef.processing.wav");
        File metadata = new File(raw + ".json");
        File published = new File(directory, "published.m4a");
        PublicationFixture provider = new PublicationFixture(published, updated, throwUpdate, throwDelete);
        provider.throwAfterCommit = throwAfterCommit;
        SharedPreferences preferences = base.getSharedPreferences(preferencesName, Context.MODE_PRIVATE);
        // Keep UI localization and self-check state inside this fixture's preferences.
        preferences.edit().putString(UiSettings.KEY_LANGUAGE, UiSettings.LANGUAGE_ENGLISH).commit();
        Context context = new ContextWrapper(base) {
            @Override public File getFilesDir() { return directory; }
            @Override public Context getApplicationContext() { return this; }
            @Override public ContentResolver getContentResolver() { return ContentResolver.wrap(provider); }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return preferences;
            }
            @Override public Context createConfigurationContext(Configuration configuration) { return this; }
            @Override public Object getSystemService(String name) {
                if (throwNotification && NOTIFICATION_SERVICE.equals(name)) {
                    throw new IllegalStateException("Fixture notification service unavailable");
                }
                return NOTIFICATION_SERVICE.equals(name) ? null : super.getSystemService(name);
            }
        };
        ProviderInfo info = new ProviderInfo();
        info.authority = "media";
        provider.attachInfo(context, info);
        provider.context = context;
        try {
            writeSilenceWav(raw, 16_000, 1, 500);
            byte[] audioBefore = Files.readAllBytes(raw.toPath());
            byte[] metadataBefore = ("{\"started_at\":1785150000000,\"direction\":\"incoming\","
                    + "\"display_name\":\"Fixture\",\"phone_number\":\"\"}")
                    .getBytes(StandardCharsets.UTF_8);
            Files.write(metadata.toPath(), metadataBefore);
            String prefix = "selfcheck.calls.auto_record.storage.";
            if (retryWhilePublishing) {
                CallRecordingStore.Entry entry = new CallRecordingStore.Entry(Uri.fromFile(raw),
                        "Fixture", 1785150000000L, raw.length(), 500L, true, raw);
                provider.beforeUpdate = () -> {
                    assertEquals(CallRecordingStore.RetryResult.ALREADY_QUEUED,
                            CallRecordingStore.retry(context, entry));
                    assertFalse(CallRecordingStore.delete(context, entry));
                    assertTrue(raw.isFile());
                };
            }
            // Exercise terminal publication failure without waiting for the previous attempts.
            new CallRecordingFinalization(CallRecordingFinalization.MAX_ATTEMPTS - 1,
                    false, "", 0L, CallRecordingFinalization.Outcome.PENDING).write(raw);
            while (CallRecordingStore.finalizeNext(context, () -> {})) {
                // Drain the same queue used by the JobService.
            }
            boolean saved = "active".equals(preferences.getString(prefix + "status", ""));
            assertEquals(1, provider.inserts);
            assertEquals(1, provider.updates);
            assertTrue("Fixture must reach publication with encoded audio", provider.bytesAtUpdate > 0);
            boolean expectedSaved = updated == 1 && (!throwUpdate || throwAfterCommit);
            assertEquals(expectedSaved, saved);
            assertEquals(expectedSaved ? "active" : "failed", preferences.getString(prefix + "status", ""));
            assertEquals(expectedSaved ? 1 : 0, preferences.getInt(prefix + "hit_count", 0));
            if (throwNotification) {
                assertEquals("failed", preferences.getString(
                        "selfcheck.calls.auto_record.notifications.status", ""));
                assertEquals("state=" + (expectedSaved ? "saved" : "failed"), preferences.getString(
                        "selfcheck.calls.auto_record.notifications.detail", ""));
            }
            assertEquals(expectedSaved ? 0 : 1, provider.deletes);
            if (expectedSaved) {
                assertFalse(raw.exists());
                assertFalse(metadata.exists());
                assertTrue(published.length() > 0);
            } else {
                assertTrue(Arrays.equals(audioBefore, Files.readAllBytes(raw.toPath())));
                assertTrue(Arrays.equals(metadataBefore, Files.readAllBytes(metadata.toPath())));
                assertEquals(throwDelete, published.exists());
            }
        } finally {
            for (File file : recordings.listFiles()) file.delete();
            recordings.delete();
            published.delete();
            directory.delete();
            base.deleteSharedPreferences(preferencesName);
        }
    }

    /** An in-process provider. No operation reaches the device's MediaStore. */
    private static final class PublicationFixture extends ContentProvider {
        private final Uri owned = Uri.parse("content://media/external/audio/media/424242");
        private final File output;
        private final int updated;
        private final boolean throwUpdate;
        private final boolean throwDelete;
        Context context;
        boolean exists;
        boolean throwAfterCommit;
        int pending;
        int inserts;
        int updates;
        int deletes;
        long bytesAtUpdate;
        Runnable beforeUpdate = () -> {};

        PublicationFixture(File output, int updated, boolean throwUpdate, boolean throwDelete) {
            this.output = output;
            this.updated = updated;
            this.throwUpdate = throwUpdate;
            this.throwDelete = throwDelete;
        }

        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return "audio/mp4"; }
        @Override public Cursor query(Uri uri, String[] projection, String selection,
                String[] args, String sortOrder) {
            assertEquals(owned, uri);
            MatrixCursor cursor = new MatrixCursor(projection);
            if (exists) cursor.addRow(new Object[]{pending});
            return cursor;
        }
        @Override public Bundle call(String method, String arg, Bundle extras) {
            assertEquals(CallRecordingStore.REPORT_FINALIZATION, method);
            CallRecordingStore.reportFinalization(context, arg, extras.getLong("size"),
                    extras.getString("error"));
            return Bundle.EMPTY;
        }
        @Override public Uri insert(Uri uri, ContentValues values) {
            assertEquals(Integer.valueOf(1), values.getAsInteger(MediaStore.Audio.Media.IS_PENDING));
            inserts++;
            exists = true;
            pending = 1;
            return owned;
        }
        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            assertEquals(owned, uri);
            return ParcelFileDescriptor.open(output, ParcelFileDescriptor.parseMode(mode));
        }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
            assertEquals(owned, uri);
            assertEquals(Integer.valueOf(0), values.getAsInteger(MediaStore.Audio.Media.IS_PENDING));
            beforeUpdate.run();
            updates++;
            bytesAtUpdate = output.length();
            if (throwAfterCommit) pending = 0;
            if (throwUpdate) throw new IllegalStateException("Injected publication failure");
            if (updated == 1) pending = 0;
            return updated;
        }
        @Override public int delete(Uri uri, String selection, String[] args) {
            assertEquals(owned, uri);
            deletes++;
            if (throwDelete) throw new IllegalStateException("Injected cleanup failure");
            exists = false;
            return output.delete() ? 1 : 0;
        }
    }

    private static void writeSilenceWav(
            File file, int sampleRate, int channels, int durationMs) throws IOException {
        int dataLength = sampleRate * channels * 2 * durationMs / 1000;
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(new byte[]{'R', 'I', 'F', 'F'});
            writeInt(output, 36 + dataLength);
            output.write(new byte[]{'W', 'A', 'V', 'E'});
            output.write(new byte[]{'f', 'm', 't', ' '});
            writeInt(output, 16);
            writeShort(output, 1);
            writeShort(output, channels);
            writeInt(output, sampleRate);
            writeInt(output, sampleRate * channels * 2);
            writeShort(output, channels * 2);
            writeShort(output, 16);
            output.write(new byte[]{'d', 'a', 't', 'a'});
            writeInt(output, dataLength);
            output.write(new byte[dataLength]);
        }
    }

    private static void writeInt(FileOutputStream output, int value) throws IOException {
        output.write(value & 0xff);
        output.write((value >>> 8) & 0xff);
        output.write((value >>> 16) & 0xff);
        output.write((value >>> 24) & 0xff);
    }

    private static void writeShort(FileOutputStream output, int value) throws IOException {
        output.write(value & 0xff);
        output.write((value >>> 8) & 0xff);
    }

    private static void writeLittleEndianInt(RandomAccessFile output, int value)
            throws IOException {
        output.write(value & 0xff);
        output.write((value >>> 8) & 0xff);
        output.write((value >>> 16) & 0xff);
        output.write((value >>> 24) & 0xff);
    }

    private static long readLittleEndianInt(RandomAccessFile input, long offset)
            throws IOException {
        input.seek(offset);
        return (input.readUnsignedByte())
                | ((long) input.readUnsignedByte() << 8)
                | ((long) input.readUnsignedByte() << 16)
                | ((long) input.readUnsignedByte() << 24);
    }
}
