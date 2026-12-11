package com.ez.zalopatch;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class UiSettingsTest {
    @Test
    public void emptyLocaleDefaultsToEnglish() {
        assertEquals(UiSettings.LANGUAGE_ENGLISH, UiSettings.languageForTags(""));
    }

    @Test
    public void supportedLanguagesAreSelectedAndUnsupportedFallBackToEnglish() {
        assertEquals(UiSettings.LANGUAGE_VIETNAMESE, UiSettings.languageForTags("vi-VN"));
        assertEquals(UiSettings.LANGUAGE_CHINESE, UiSettings.languageForTags("zh"));
        assertEquals(UiSettings.LANGUAGE_CHINESE, UiSettings.languageForTags("zh-CN"));
        assertEquals(UiSettings.LANGUAGE_CHINESE, UiSettings.languageForTags("zh-Hans-CN"));
        assertEquals(UiSettings.LANGUAGE_CHINESE, UiSettings.languageForTags("zh-TW"));
        assertEquals(UiSettings.LANGUAGE_CHINESE, UiSettings.languageForTags("fr-FR,zh-CN"));
        assertEquals(UiSettings.LANGUAGE_ENGLISH, UiSettings.languageForTags("en-US"));
        assertEquals(UiSettings.LANGUAGE_ENGLISH, UiSettings.languageForTags("fr-FR"));
    }

    @Test
    public void initializationPreservesExplicitLanguageAndDefaultsToEnglish() {
        assertEquals(UiSettings.LANGUAGE_ENGLISH,
                UiSettings.languageForInitialization("", ""));
        assertEquals(UiSettings.LANGUAGE_VIETNAMESE,
                UiSettings.languageForInitialization(UiSettings.LANGUAGE_VIETNAMESE, ""));
        assertEquals(UiSettings.LANGUAGE_CHINESE,
                UiSettings.languageForInitialization(UiSettings.LANGUAGE_CHINESE, ""));
        assertEquals(UiSettings.LANGUAGE_VIETNAMESE,
                UiSettings.languageForInitialization("", "vi-VN"));
        assertEquals(UiSettings.LANGUAGE_CHINESE,
                UiSettings.languageForInitialization("", "zh-Hans-CN"));
        assertEquals(UiSettings.LANGUAGE_VIETNAMESE,
                UiSettings.languageForInitialization(UiSettings.LANGUAGE_VIETNAMESE, "en-US"));
        assertEquals(UiSettings.LANGUAGE_CHINESE,
                UiSettings.languageForInitialization(UiSettings.LANGUAGE_CHINESE, "en-US"));
    }

    /**
     * Android stubs cannot build a Configuration on the JVM, so this pins the source shape: the
     * locale override must start from an empty Configuration. Copying the live configuration
     * freezes uiMode and fontScale, which left the companion dark after a Day/Night switch.
     */
    @Test
    public void localizedContextOverridesOnlyTheLocale() throws Exception {
        String source = Files.readString(
                Paths.get("src/main/java/com/ez/zalopatch/UiSettings.java"), StandardCharsets.UTF_8);
        int start = source.indexOf("static Context localizedContext(Context context) {");
        assertTrue(start >= 0);
        String body = source.substring(start, source.indexOf("\n    }\n", start));
        assertTrue(body.contains("new Configuration()"));
        assertFalse(body.contains("getConfiguration()"));
        assertFalse(body.contains("uiMode"));
        assertFalse(body.contains("fontScale"));
    }
}
