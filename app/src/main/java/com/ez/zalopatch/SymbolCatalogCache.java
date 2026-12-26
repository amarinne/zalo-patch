package com.ez.zalopatch;

import android.content.Context;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;

final class SymbolCatalogCache {
    private static final String FILE_NAME = "zalo-symbol-catalog-v1.json";

    private SymbolCatalogCache() {
    }

    static synchronized SymbolCatalogContract.Entry load(Context context, long versionCode) {
        if (context == null || versionCode <= 0L) {
            return null;
        }
        try {
            AtomicFile file = atomicFile(context);
            byte[] envelope = ByteStreams.readBounded(file.openRead(), SymbolCatalogContract.MAX_ENTRY_BYTES,
                    "catalog entry too large");
            return SymbolCatalogContract.verify(envelope, publicKey(context), versionCode,
                    BuildConfig.VERSION_CODE);
        } catch (Exception ignored) {
            return null;
        }
    }

    static boolean save(Context context, ZaloArtifactIdentity identity, byte[] envelope) {
        return identity != null && save(context, identity.versionCode, envelope);
    }

    static synchronized boolean save(Context context, long versionCode, byte[] envelope) {
        if (context == null || versionCode <= 0L) return false;
        try {
            SymbolCatalogContract.Entry candidate = SymbolCatalogContract.verify(
                    envelope, publicKey(context), versionCode, BuildConfig.VERSION_CODE);
            // Compare before startWrite so a replay cannot discard the last verified profile.
            if (!canReplace(load(context, versionCode), candidate)) return false;
            AtomicFile file = atomicFile(context);
            FileOutputStream output = file.startWrite();
            try {
                output.write(envelope);
                output.flush();
                file.finishWrite(output);
                SchemaCacheGeneration.invalidate();
                return true;
            } catch (Throwable throwable) {
                file.failWrite(output);
                throw throwable;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean canReplace(SymbolCatalogContract.Entry current,
                              SymbolCatalogContract.Entry candidate) {
        return current == null || candidate.sequence() > current.sequence()
                || (candidate.sequence() == current.sequence() && candidate.digest().equals(current.digest()));
    }

    static synchronized void clear(Context context) {
        if (context == null) return;
        atomicFile(context).delete();
        SchemaCacheGeneration.invalidate();
    }

    private static AtomicFile atomicFile(Context context) {
        return new AtomicFile(new File(context.getFilesDir(), FILE_NAME));
    }

    private static byte[] publicKey(Context context) throws Exception {
        return ByteStreams.readBounded(context.getResources().openRawResource(
                R.raw.zp_catalog_public_key), 8 * 1024, "catalog entry too large");
    }
}
