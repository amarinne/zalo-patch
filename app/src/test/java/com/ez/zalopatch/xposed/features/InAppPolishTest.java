package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.Tweaks;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class InAppPolishTest {
    @Test
    public void coupledRowDetectionDistinguishesSimpleAndDependentSettings() {
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_FILTER_POPOVER_CATEGORIES));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_HIDE_REACTION_ROW));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_CUSTOM_REACTION));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_OPEN_LINKS_EXTERNALLY));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_AUTO_TRANSLATE));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_TRANSLATE_ENGINE_MODE));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_TRANSLATE_OUTGOING_MODE));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_TRANSLATE_TARGET_LANG));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_DISABLE_EVENT_ANALYTICS));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_BACKUP_FREQUENT_PUSH));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_PASSCODE_GRACE));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_BLOCK_SEEN_STATUS));
        assertTrue(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_KEEP_RECALLED_TEXT));

        assertFalse(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_HIDE_DISCOVERY_TAB));
        assertFalse(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_BLOCK_DELIVERY_STATUS));
        assertFalse(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_MANUAL_MARK_READ_BUTTON));
        assertFalse(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_VIEW_ONLINE_PRIVATELY));
        assertFalse(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_HIDE_PROMO_SERVICES));
        assertFalse(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_DEFAULT_INBOX_FILTER));
        assertFalse(InAppSettingsHost.hasCoupledRows(Tweaks.KEY_BACKUP_PUSH_INTERVAL));
    }

    @Test
    public void embeddedSearchSkipsDeadCollapsedNotificationHistoryKeys() {
        assertFalse(InAppSettingsHost.isSearchableInEmbedded(null));
        assertFalse(InAppSettingsHost.isSearchableInEmbedded(
                Tweaks.find(Tweaks.KEY_RECORD_NOTIFICATION_HISTORY)));
        assertFalse(InAppSettingsHost.isSearchableInEmbedded(
                Tweaks.find(Tweaks.KEY_NOTIFICATION_HISTORY_RETENTION)));
        assertFalse(InAppSettingsHost.isSearchableInEmbedded(
                Tweaks.find(Tweaks.KEY_PREFS_SCHEMA_VERSION)));

        assertTrue(InAppSettingsHost.isSearchableInEmbedded(
                Tweaks.find(Tweaks.KEY_HIDE_PROMO_NOTIFICATIONS)));
        assertTrue(InAppSettingsHost.isSearchableInEmbedded(
                Tweaks.find(Tweaks.KEY_HIDE_DISCOVERY_TAB)));
        assertTrue(InAppSettingsHost.isSearchableInEmbedded(
                Tweaks.find(Tweaks.KEY_AUTO_RECORD_CALLS)));
    }

    @Test
    public void applyBarClearanceMeasuresDynamicallyAndDoesNotShrinkOnHide() {
        assertEquals(216, InAppSettingsHost.computeApplyBarBottomPadding(48, 200, true, 144, 16));
        assertEquals(144, InAppSettingsHost.computeApplyBarBottomPadding(48, 0, true, 144, 16));
        assertEquals(216, InAppSettingsHost.computeApplyBarBottomPadding(216, 200, false, 144, 16));
        assertEquals(240, InAppSettingsHost.computeApplyBarBottomPadding(240, 200, false, 144, 16));
    }

    @Test
    public void updateSheetReopensOnlyWhenHostDialogAndActivityAreOpen() {
        assertTrue(InAppUpdateSheet.shouldReopenAfterCheck(false, false, true));
        assertFalse(InAppUpdateSheet.shouldReopenAfterCheck(false, false, false));
        assertFalse(InAppUpdateSheet.shouldReopenAfterCheck(true, false, true));
        assertFalse(InAppUpdateSheet.shouldReopenAfterCheck(false, true, true));
    }
}
