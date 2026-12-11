package com.ez.zalopatch;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class SearchMatcherTest {
    @Test
    public void blankOrNullQueryMatchesEverything() {
        assertTrue(SearchMatcher.matches(null, "Any tweak"));
        assertTrue(SearchMatcher.matches("", "Any tweak", "Any summary"));
        assertTrue(SearchMatcher.matches("   ", "Any tweak"));
    }

    @Test
    public void foldsCaseAndVietnameseDiacriticsIncludingDStroke() {
        assertTrue(SearchMatcher.matches("khoanh khac", "Xem khoảnh khắc ẩn danh"));
        assertTrue(SearchMatcher.matches("KHOANH AN DANH", "Xem khoảnh khắc ẩn danh"));
        assertTrue(SearchMatcher.matches("dang nhap", "Đang nhập"));
        assertTrue(SearchMatcher.matches("dat lai", "Đặt lại tất cả cài đặt"));
    }

    @Test
    public void requiresEveryWordAcrossCandidateFields() {
        assertTrue(SearchMatcher.matches("tabs discover", "Hide Discovery tab", "", "Tabs and startup"));
        assertTrue(SearchMatcher.matches("audio call", "Record call audio automatically", null, "Calls"));
        assertFalse(SearchMatcher.matches("call video", "Record call audio automatically", "Calls"));
    }

    @Test
    public void matchesChineseMultiWordQueries() {
        assertTrue(SearchMatcher.matches("隐藏 发现", "隐藏“发现”标签", "标签栏与启动"));
        assertFalse(SearchMatcher.matches("隐藏 动态", "隐藏“发现”标签", "标签栏与启动"));
    }
}
