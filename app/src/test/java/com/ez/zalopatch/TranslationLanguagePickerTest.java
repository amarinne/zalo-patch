package com.ez.zalopatch;

import org.junit.Test;

import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class TranslationLanguagePickerTest {
    private static List<TranslationLanguagePicker.Option> allChoices() {
        return TranslationLanguagePicker.optionsForChoicePref("Auto (device language)", Locale.US);
    }

    @Test
    public void matchesLanguageCodesAndRanksExactFirst() {
        List<TranslationLanguagePicker.Option> vi = TranslationLanguagePicker.filter(allChoices(), "vi");
        assertFalse(vi.isEmpty());
        assertEquals("vi", vi.get(0).code());

        List<TranslationLanguagePicker.Option> zhCn = TranslationLanguagePicker.filter(allChoices(), "zh-cn");
        assertFalse(zhCn.isEmpty());
        assertEquals("zh-CN", zhCn.get(0).code());

        List<TranslationLanguagePicker.Option> ja = TranslationLanguagePicker.filter(allChoices(), "ja");
        assertFalse(ja.isEmpty());
        assertEquals("ja", ja.get(0).code());
    }

    @Test
    public void matchesFuzzyNamesTyposAndSubsequences() {
        List<TranslationLanguagePicker.Option> typo = TranslationLanguagePicker.filter(allChoices(), "veitnamese");
        assertFalse(typo.isEmpty());
        assertEquals("vi", typo.get(0).code());

        List<TranslationLanguagePicker.Option> typoJa = TranslationLanguagePicker.filter(allChoices(), "japenese");
        assertFalse(typoJa.isEmpty());
        assertEquals("ja", typoJa.get(0).code());

        List<TranslationLanguagePicker.Option> subseq = TranslationLanguagePicker.filter(allChoices(), "jpn");
        assertTrue(subseq.stream().anyMatch(o -> "ja".equals(o.code())));

        List<TranslationLanguagePicker.Option> nativeDiacritic = TranslationLanguagePicker.filter(allChoices(), "tieng viet");
        assertFalse(nativeDiacritic.isEmpty());
        assertEquals("vi", nativeDiacritic.get(0).code());

        List<TranslationLanguagePicker.Option> miss = TranslationLanguagePicker.filter(allChoices(), "zzzzqqqq");
        assertTrue(miss.isEmpty());
    }

    @Test
    public void legacySectionAliasesResolveToConsolidatedSystemSection() {
        assertEquals(Tweaks.Section.SYSTEM, Tweaks.Section.of("telemetry"));
        assertEquals(Tweaks.Section.SYSTEM, Tweaks.Section.of("backup"));
        assertEquals(Tweaks.Section.SYSTEM, Tweaks.Section.of("security"));
        assertEquals(Tweaks.Section.SYSTEM, Tweaks.Section.of("network"));
        assertEquals(Tweaks.Section.SYSTEM, Tweaks.Section.of("system"));
        assertEquals(7, Tweaks.TELEMETRY_KEYS.size());
    }
}
