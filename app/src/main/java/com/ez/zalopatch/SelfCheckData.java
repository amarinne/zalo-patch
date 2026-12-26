package com.ez.zalopatch;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import androidx.fragment.app.Fragment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class SelfCheckData {
    static final String HOST_PACKAGE = ModuleIpcContract.PARAM_HOST_PACKAGE;

    private SelfCheckData() {
    }

    /**
     * The provider resolves its own module UID to the original, so a selected clone must be named
     * explicitly in the query. The original keeps its exact URI with no selector.
     */
    static String providerHost(Context context) {
        if (context == null) return "";
        String target = HostPackages.transportHost(context);
        return HostPackages.ZALO.equals(target) ? "" : target;
    }

    static Uri providerUri(Context context) {
        Uri.Builder builder = ModuleIpcContract.selfCheckUri().buildUpon();
        String host = providerHost(context);
        if (!host.isEmpty()) builder.appendQueryParameter(HOST_PACKAGE, host);
        return builder.build();
    }

    static List<Row> load(Context context) {
        ArrayList<Row> rows = new ArrayList<>();
        Cursor cursor = context.getContentResolver().query(
                providerUri(context), null, null, null, null);
        if (cursor == null) {
            return rows;
        }
        try {
            while (cursor.moveToNext()) {
                rows.add(new Row(
                        value(cursor, "feature"),
                        value(cursor, "status"),
                        intValue(cursor, "install_count"),
                        intValue(cursor, "hit_count"),
                        value(cursor, "target"),
                        value(cursor, "detail"),
                        value(cursor, "error"),
                        longValue(cursor, "updated_at"),
                        value(cursor, "artifact_generation"),
                        value(cursor, "run_id")));
            }
        } finally {
            cursor.close();
        }
        return rows;
    }

    static Map<String, Row> byFeature(List<Row> rows) {
        HashMap<String, Row> map = new HashMap<>();
        for (Row row : rows) {
            map.put(row.feature, row);
        }
        return map;
    }

    /** Module-side listener and storage rows do not prove that Zalo loaded the module. */
    static boolean hasHostRuntime(List<Row> rows) {
        for (Row row : rows) {
            if ("symbol_schema".equals(row.feature)
                    && !row.artifactGeneration.isEmpty() && !row.runId.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    static Counts counts(List<Row> rows) {
        Counts counts = new Counts();
        for (Row row : rows) counts.add(row);
        return counts;
    }

    static Counts countsFor(Map<String, Row> rows, String[] features) {
        Counts counts = new Counts();
        for (String feature : features) {
            Row row = rows.get(feature);
            if (row != null) counts.add(row);
        }
        return counts;
    }

    static String formatUpdatedAt(Context context, long updatedAt) {
        if (updatedAt <= 0L) {
            return context.getString(R.string.zp_never);
        }
        return RelativeTime.mediumDateAndTime(context, updatedAt);
    }

    static long latestUpdatedAt(List<Row> rows) {
        long latest = 0L;
        if (rows == null) return 0L;
        for (Row row : rows) {
            if (row.updatedAt > latest) latest = row.updatedAt;
        }
        return latest;
    }

    static List<Row> rowsForStatus(List<Row> rows, SelfCheckStatus status) {
        ArrayList<Row> result = new ArrayList<>();
        for (Row row : rows) {
            if (status == SelfCheckStatus.of(row.status)) {
                result.add(row);
            }
        }
        return result;
    }

    private static String value(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index < 0 || cursor.isNull(index) ? "" : cursor.getString(index);
    }

    private static int intValue(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index < 0 || cursor.isNull(index) ? 0 : cursor.getInt(index);
    }

    private static long longValue(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        return index < 0 || cursor.isNull(index) ? 0L : cursor.getLong(index);
    }

    record Row(String feature, String status, int installCount, int hitCount, String target, String detail,
            String error, long updatedAt, String artifactGeneration, String runId) {

        String listSummary(Context context) {
            StringBuilder summary = new StringBuilder();
            summary.append(context.getString(R.string.zp_hits_value, hitCount));
            if (!target.isEmpty()) {
                summary.append(" · ").append(target);
            }
            if (updatedAt > 0L) {
                summary.append(" · ").append(formatUpdatedAt(context, updatedAt));
            }
            return summary.toString();
        }

        String debugDetails(Context context) {
            StringBuilder details = new StringBuilder();
            details.append(context.getString(R.string.zp_feature_value, feature));
            details.append("\n").append(context.getString(
                    R.string.zp_status_value, context.getString(SelfCheckStatus.of(status).titleRes)));
            details.append("\n").append(context.getString(R.string.zp_installed_value, installCount));
            details.append("\n").append(context.getString(R.string.zp_hits_label_value, hitCount));
            if (!target.isEmpty()) {
                details.append("\n").append(context.getString(R.string.zp_target_value, target));
            }
            if (!detail.isEmpty()) {
                details.append("\n").append(context.getString(R.string.zp_detail_value, detail));
            }
            if (!error.isEmpty()) {
                details.append("\n").append(context.getString(R.string.zp_error_value, error));
            }
            details.append("\n").append(context.getString(
                    R.string.zp_updated_value, formatUpdatedAt(context, updatedAt)));
            if (!artifactGeneration.isEmpty()) {
                details.append("\nArtifact: ").append(shortId(artifactGeneration));
            }
            if (!runId.isEmpty()) {
                details.append("\nRun: ").append(shortId(runId));
            }
            return details.toString();
        }

        private static String shortId(String value) {
            return value.length() <= 12 ? value : value.substring(0, 12);
        }
    }

    static final class Counts {
        private final int[] rows = new int[SelfCheckStatus.values().length];

        void add(Row row) {
            rows[SelfCheckStatus.of(row.status).ordinal()]++;
        }

        int of(SelfCheckStatus status) {
            return rows[status.ordinal()];
        }

        int total() {
            return Arrays.stream(rows).sum();
        }

        /** Worst status with a row, or {@code OTHER} when no row has a known status. */
        SelfCheckStatus worst() {
            for (SelfCheckStatus status : SelfCheckStatus.values()) if (of(status) > 0) return status;
            return SelfCheckStatus.OTHER;
        }

        /** Takes the screen because the settings target's context keeps the language the process started with. */
        ZpRowStyle.Chip chip(Fragment screen, SelfCheckStatus status) {
            return new ZpRowStyle.Chip(screen.getString(status.countRes, of(status)), status.colorRes);
        }
    }
}
