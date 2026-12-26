package com.ez.zalopatch;

import static org.junit.Assert.assertEquals;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;

public class SelfCheckStatusTest {
    private static SelfCheckData.Counts counts(String... statuses) {
        Map<String, SelfCheckData.Row> rows = new LinkedHashMap<>();
        for (String status : statuses) {
            String feature = "row" + rows.size();
            rows.put(feature, new SelfCheckData.Row(feature, status, 1, 0, "", "", "", 1L, "", ""));
        }
        SelfCheckData.Counts all = SelfCheckData.counts(new java.util.ArrayList<>(rows.values()));
        String[] features = rows.keySet().toArray(new String[0]);
        assertEquals(all.total(), SelfCheckData.countsFor(rows, features).total());
        assertEquals(all.worst(), SelfCheckData.countsFor(rows, features).worst());
        return all;
    }

    @Test
    public void worstStatusLeads() {
        String[] worstFirst = {"failed", "stale", "active", "installed_no_hits", "disabled", "ok"};
        SelfCheckStatus[] expected = SelfCheckStatus.values();
        for (int i = 0; i < worstFirst.length; i++) {
            String[] rest = java.util.Arrays.copyOfRange(worstFirst, i, worstFirst.length);
            java.util.Collections.reverse(java.util.Arrays.asList(rest));
            assertEquals(expected[i], counts(rest).worst());
        }
    }

    @Test
    public void statusesWithoutABucketStillCount() {
        SelfCheckData.Counts counts = counts("ok", "pending", "", "active");
        assertEquals(3, counts.of(SelfCheckStatus.OTHER));
        assertEquals(4, counts.total());
        assertEquals(SelfCheckStatus.OTHER, counts().worst());
        assertEquals(SelfCheckStatus.OTHER, SelfCheckStatus.of(null));
    }

    @Test
    public void missingRowsAreNotCounted() {
        assertEquals(0, SelfCheckData.countsFor(Map.of(), new String[]{"absent"}).total());
    }
}
