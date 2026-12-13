package com.ez.zalopatch.xposed.features;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class InboxRowFilterTest {
    @Test
    public void businessBoxSentinelMatchesOnlySyntheticBizBoxUid() {
        assertTrue(InboxRowFilter.isBizBoxSentinel("-20251126"));
        assertFalse(InboxRowFilter.isBizBoxSentinel("-8"));
        assertFalse(InboxRowFilter.isBizBoxSentinel("-2"));
        assertFalse(InboxRowFilter.isBizBoxSentinel("100617995"));
        assertFalse(InboxRowFilter.isBizBoxSentinel(""));
        assertFalse(InboxRowFilter.isBizBoxSentinel(null));
    }

    @Test
    public void zstyleOaMatcherRecognizesVietnameseAndEnglishNames() {
        assertTrue(InboxRowFilter.isZStyleOaName("zStyle – Phong cách Zalo"));
        assertTrue(InboxRowFilter.isZStyleOaName("zStyle - Phong cach Zalo"));
        assertTrue(InboxRowFilter.isZStyleOaName("zStyle"));
        assertTrue(InboxRowFilter.isZStyleOaName("  ZSTYLE  "));
        assertTrue(InboxRowFilter.isZStyleOaName("z Style"));
        assertTrue(InboxRowFilter.isZStyleOaName("zStyle Zalo Official"));
        assertTrue(InboxRowFilter.isZStyleOaName("Phong cách Zalo"));
    }

    @Test
    public void zstyleOaMatcherRejectsUnrelatedNames() {
        assertFalse(InboxRowFilter.isZStyleOaName(null));
        assertFalse(InboxRowFilter.isZStyleOaName(""));
        assertFalse(InboxRowFilter.isZStyleOaName("   "));
        assertFalse(InboxRowFilter.isZStyleOaName("Vietcombank"));
        assertFalse(InboxRowFilter.isZStyleOaName("Zalo Official"));
        assertFalse(InboxRowFilter.isZStyleOaName("Style Boutique"));
        assertFalse(InboxRowFilter.isZStyleOaName("My Style"));
    }

    @Test
    public void oaHideAppliesOnlyInMainMessagesListAndPreservesOaChip() {
        assertTrue(InboxRowFilter.shouldHideOaInCategory(true, "focused", "focused"));
        assertFalse(InboxRowFilter.shouldHideOaInCategory(true, "oa", "focused"));
        assertFalse(InboxRowFilter.shouldHideOaInCategory(true, "groups", "focused"));
        assertFalse(InboxRowFilter.shouldHideOaInCategory(false, "focused", "focused"));
    }

    @Test
    public void zstyleOaHideRequiresOaFlagAndMainList() {
        assertTrue(InboxRowFilter.shouldHideZStyleOaInCategory(
                true, "focused", "focused", true, "zStyle – Phong cách Zalo"));
        assertFalse(InboxRowFilter.shouldHideZStyleOaInCategory(
                true, "focused", "focused", false, "zStyle – Phong cách Zalo"));
        assertFalse(InboxRowFilter.shouldHideZStyleOaInCategory(
                true, "oa", "focused", true, "zStyle – Phong cách Zalo"));
        assertFalse(InboxRowFilter.shouldHideZStyleOaInCategory(
                true, "focused", "focused", true, "Vietcombank"));
        assertFalse(InboxRowFilter.shouldHideZStyleOaInCategory(
                false, "focused", "focused", true, "zStyle – Phong cách Zalo"));
    }
}
