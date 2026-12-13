package com.ez.zalopatch.xposed.features;

import com.ez.zalopatch.DexKitRemoteConfigFingerprint;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class UiNagsPolicyTest {
    @Test
    public void suppressesOnlyVerifiedBirthdayAndOnboardingConfigKeys() {
        assertTrue(UiNagsPolicy.isSuppressedRemoteConfigKey(
                "contacttab@birthdayhub@enable_banner_tab_chat"));
        assertTrue(UiNagsPolicy.isSuppressedRemoteConfigKey(
                "contacttab@birthdayhub@enable_reddot_birthday"));
        assertTrue(UiNagsPolicy.isSuppressedRemoteConfigKey(
                "contacttab@birthdayhub@enable_reddot_tab_contacts"));
        assertTrue(UiNagsPolicy.isSuppressedRemoteConfigKey(
                "features@chat@select_text_onboarding"));
        assertTrue(UiNagsPolicy.isSuppressedRemoteConfigKey(
                "chat@video@showHdOnboardEnable"));
        assertTrue(UiNagsPolicy.isSuppressedRemoteConfigKey(
                "contacttab@show_tooltip_onboard"));

        assertFalse(UiNagsPolicy.isSuppressedRemoteConfigKey(
                DexKitRemoteConfigFingerprint.STORY_KEY));
        assertFalse(UiNagsPolicy.isSuppressedRemoteConfigKey(
                DexKitRemoteConfigFingerprint.ALLOW_ORIGINAL_KEY));
        assertFalse(UiNagsPolicy.isSuppressedRemoteConfigKey(""));
        assertFalse(UiNagsPolicy.isSuppressedRemoteConfigKey(null));
    }

    @Test
    public void matchesOnlyDiscoveryTabRedDotTrackingId() {
        assertTrue(UiNagsPolicy.isDiscoveryRedDotTrackingId("discovery_reddot_tabbar"));
        assertFalse(UiNagsPolicy.isDiscoveryRedDotTrackingId("messages_reddot_tabbar"));
        assertFalse(UiNagsPolicy.isDiscoveryRedDotTrackingId(""));
        assertFalse(UiNagsPolicy.isDiscoveryRedDotTrackingId(null));
    }
}
