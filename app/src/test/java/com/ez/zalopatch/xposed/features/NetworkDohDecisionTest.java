package com.ez.zalopatch.xposed.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import com.ez.zalopatch.Tweaks;

import org.junit.Test;

public final class NetworkDohDecisionTest {
    @Test
    public void clearsDohUrlWhenEnabled() {
        assertEquals("", NetworkDohDecision.effectiveDohUrl(
                true, "https://doh.zconf.me/dns-query"));
        assertEquals("https://doh.zconf.me/dns-query", NetworkDohDecision.effectiveDohUrl(
                false, "https://doh.zconf.me/dns-query"));
    }

    @Test
    public void clearsOnlyDohServerConfigKeyWhenEnabled() {
        assertEquals("", NetworkDohDecision.effectiveConfigString(
                true, NetworkDohDecision.CONFIG_DOH_SERVER_KEY, "https://doh.zconf.me/dns-query"));
        assertEquals("https://doh.zconf.me/dns-query", NetworkDohDecision.effectiveConfigString(
                false, NetworkDohDecision.CONFIG_DOH_SERVER_KEY, "https://doh.zconf.me/dns-query"));
        assertEquals("other-value", NetworkDohDecision.effectiveConfigString(
                true, "network@other_key", "other-value"));

        Tweaks.SettingDef setting = Tweaks.find(Tweaks.KEY_DISABLE_DOH);
        assertNotNull(setting);
        assertEquals(Boolean.FALSE, setting.defaultValue());
    }
}
