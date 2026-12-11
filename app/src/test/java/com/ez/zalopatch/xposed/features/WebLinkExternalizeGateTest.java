package com.ez.zalopatch.xposed.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ez.zalopatch.xposed.features.WebLinkExternalizeGate.Decision;

import org.junit.Test;

public final class WebLinkExternalizeGateTest {
    @Test
    public void contentLinkGoesExternal() {
        assertEquals(Decision.EXTERNAL,
                WebLinkExternalizeGate.classify(true, false, false,
                        "https://example.com/page?utm_source=zalo"));
        assertEquals(Decision.EXTERNAL,
                WebLinkExternalizeGate.classify(true, false, false, "http://example.com/"));
    }

    @Test
    public void missingSourceLinkKeepsInternalPagesInApp() {
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(false, false, false,
                        "https://zalo.me/settings"));
    }

    @Test
    public void miniAppAndOaH5StayInAppEvenWithSourceLink() {
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, true, false,
                        "https://mini.zalo.me/app"));
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, false, true,
                        "https://oa.zalo.me/h5"));
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, true, true,
                        "https://mini.zalo.me/app"));
    }

    @Test
    public void zaloOwnedActionsStayInApp() {
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, false, false,
                        "https://bankcard-action.zalo.me/?action=transfer&content=*"));
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, false, false,
                        "https://zalo.me/some-action"));
        assertFalse(WebLinkExternalizeGate.isZaloOwnedUrl("https://evilzalo.me/action"));
    }

    @Test
    public void nonHttpSchemesNeverGoExternal() {
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, false, false, "javascript:alert(1)"));
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, false, false, "file:///sdcard/x.html"));
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, false, false, "intent://example.com"));
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, false, false, ""));
    }

    @Test
    public void nullUrlStaysInApp() {
        assertEquals(Decision.LEAVE_IN_APP,
                WebLinkExternalizeGate.classify(true, false, false, null));
    }

    @Test
    public void schemeMatchIsCaseInsensitiveAndToleratesPadding() {
        assertEquals(Decision.EXTERNAL,
                WebLinkExternalizeGate.classify(true, false, false,
                        "  HTTPS://Example.com/Page "));
    }

    @Test
    public void webUrlCheckMatchesClassifier() {
        assertTrue(WebLinkExternalizeGate.isWebUrl("http://a"));
        assertFalse(WebLinkExternalizeGate.isWebUrl("httpx://a"));
        assertFalse(WebLinkExternalizeGate.isWebUrl(null));
    }

    @Test
    public void explanationNamesEveryGateInputWithoutLeakingTheUrl() {
        String external = WebLinkExternalizeGate.explain(
                true, false, false, "https://example.com/private/path?token=secret");
        assertEquals("source_link=1 mini_app=0 oa_h5=0 scheme=https zalo_owned=0 "
                + "decision=EXTERNAL", external);
        assertFalse(external.contains("example.com"));
        assertFalse(external.contains("secret"));

        assertEquals("source_link=1 mini_app=1 oa_h5=0 scheme=https zalo_owned=1 "
                        + "decision=LEAVE_IN_APP",
                WebLinkExternalizeGate.explain(true, true, false, "https://zalo.me/page"));
        assertEquals("source_link=0 mini_app=0 oa_h5=1 scheme=intent zalo_owned=0 "
                        + "decision=LEAVE_IN_APP",
                WebLinkExternalizeGate.explain(false, false, true, "intent://example.com"));
        assertEquals("source_link=1 mini_app=0 oa_h5=0 scheme=none zalo_owned=0 "
                        + "decision=LEAVE_IN_APP",
                WebLinkExternalizeGate.explain(true, false, false, null));
    }

    @Test
    public void schemeIsCoarseAndBounded() {
        assertEquals("https", WebLinkExternalizeGate.scheme(" HTTPS://Example.com "));
        assertEquals("http", WebLinkExternalizeGate.scheme("http://a"));
        assertEquals("javascript", WebLinkExternalizeGate.scheme("javascript:alert(1)"));
        assertEquals("none", WebLinkExternalizeGate.scheme("no-scheme"));
        assertEquals("none", WebLinkExternalizeGate.scheme(null));
        assertEquals("abcdefghijklmnop",
                WebLinkExternalizeGate.scheme("abcdefghijklmnopqrstuvwxyz://x"));
    }

    @Test
    public void jumpLinkModeOverridesBrowserModeOutsideSettingsScreens() {
        assertTrue(WebLinkExternalizeGate.shouldOverrideJumpLinkMode(
                "JUMP_LINK_MODE_SETTING_12345", 0,
                new String[]{"defpackage.olj", "defpackage.w6e", "com.zing.zalo.ui.chat.ChatView"}));
        assertFalse(WebLinkExternalizeGate.shouldOverrideJumpLinkMode(
                "JUMP_LINK_MODE_SETTING_12345", 1,
                new String[]{"defpackage.w6e"}));
        assertFalse(WebLinkExternalizeGate.shouldOverrideJumpLinkMode(
                "SaveActiveTimePasscodeSetting", 0,
                new String[]{"defpackage.w6e"}));
        assertFalse(WebLinkExternalizeGate.shouldOverrideJumpLinkMode(
                null, 0, new String[]{"defpackage.w6e"}));
    }

    @Test
    public void jumpLinkModePreservesRealPreferenceInSettingsScreens() {
        assertFalse(WebLinkExternalizeGate.shouldOverrideJumpLinkMode(
                "JUMP_LINK_MODE_SETTING_12345", 0,
                new String[]{"com.zing.zalo.ui.settings.subsettings.SettingUtilitiesView"}));
        assertFalse(WebLinkExternalizeGate.shouldOverrideJumpLinkMode(
                "JUMP_LINK_MODE_SETTING_12345", 0,
                new String[]{"com.zing.zalo.ui.settings.SettingPrivateView"}));
        assertFalse(WebLinkExternalizeGate.shouldOverrideJumpLinkMode(
                "JUMP_LINK_MODE_SETTING_12345", 0,
                new String[]{"com.zing.zalo.ui.zviews.JumpLinkListSettingView$1"}));
        assertFalse(WebLinkExternalizeGate.shouldOverrideJumpLinkMode(
                "JUMP_LINK_MODE_SETTING_12345", 0,
                new String[]{"com.zing.zalo.ui.zviews.JumpLinkSettingBottomView"}));
    }

    @Test
    public void externalMenuUrlNormalizesWebUrlsAndRejectsInternalOrNonWeb() {
        assertEquals("https://example.com/a",
                WebLinkExternalizeGate.normalizeExternalMenuUrl(" https://example.com/a "));
        assertEquals("http://example.com/page",
                WebLinkExternalizeGate.normalizeExternalMenuUrl("example.com/page"));
        assertEquals("http://example.com:8080/page",
                WebLinkExternalizeGate.normalizeExternalMenuUrl("example.com:8080/page"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("example.com:99999/page"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("http://"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("http:///path"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("http://:8080/path"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("//example.com/page"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("hello world"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("http://exa mple.com"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("https://zalo.me/x"));
        assertEquals(null,
                WebLinkExternalizeGate.normalizeExternalMenuUrl("https://bankcard-action.zalo.me/?a=1"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("mailto:test@example.com"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("tel:+84123456789"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("javascript:alert(1)"));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl("   "));
        assertEquals(null, WebLinkExternalizeGate.normalizeExternalMenuUrl(null));
    }

    @Test
    public void linkContextMenuAugmentationRequiresExternalLink() {
        assertTrue(WebLinkExternalizeGate.shouldAugmentLinkContextMenu(
                true, false, false, "https://example.com/"));
        assertTrue(WebLinkExternalizeGate.shouldAugmentLinkContextMenu(
                true, false, false, "example.com"));
        assertFalse(WebLinkExternalizeGate.shouldAugmentLinkContextMenu(
                false, false, false, "https://example.com/"));
        assertFalse(WebLinkExternalizeGate.shouldAugmentLinkContextMenu(
                true, true, false, "https://example.com/"));
        assertFalse(WebLinkExternalizeGate.shouldAugmentLinkContextMenu(
                true, false, true, "https://example.com/"));
        assertFalse(WebLinkExternalizeGate.shouldAugmentLinkContextMenu(
                true, false, false, "https://zalo.me/settings"));
    }

    @Test
    public void openWithOtherAppLabelFollowsLocaleOrHostLabel() {
        assertEquals("Open with other app",
                WebLinkExternalizeGate.openWithOtherAppLabel("en", "Open link with browser"));
        assertEquals("M\u1edf b\u1eb1ng \u1ee9ng d\u1ee5ng kh\u00e1c",
                WebLinkExternalizeGate.openWithOtherAppLabel("vi", "Open link with browser"));
        assertEquals("M\u1edf b\u1eb1ng \u1ee9ng d\u1ee5ng kh\u00e1c",
                WebLinkExternalizeGate.openWithOtherAppLabel(" vi ", "Open link with browser"));
        assertEquals("M\u1edf b\u1eb1ng \u1ee9ng d\u1ee5ng kh\u00e1c",
                WebLinkExternalizeGate.openWithOtherAppLabel("en", "M\u1edf link b\u1eb1ng tr\u00ecnh duy\u1ec7t"));
        assertEquals("\u7528\u5176\u4ed6\u5e94\u7528\u6253\u5f00",
                WebLinkExternalizeGate.openWithOtherAppLabel("zh", "Open link with browser"));
        assertEquals("\u7528\u5176\u4ed6\u5e94\u7528\u6253\u5f00",
                WebLinkExternalizeGate.openWithOtherAppLabel(" zh-CN ", "Open link with browser"));
    }
}
