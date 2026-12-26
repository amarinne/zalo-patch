package com.ez.zalopatch;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure-JVM i18n structural guard: ensures locale registries, string tables, format placeholders,
 * plural quantities, and string arrays stay synchronized across English, Vietnamese, and Chinese.
 */
public final class LocalizationResourcesTest {
    private static final Pattern FORMAT_SPEC = Pattern.compile("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z]");
    private static final Pattern BANNED_COPY = Pattern.compile(
            "\\b(unverified|unreviewed|simply|easily|allows you to|lets you)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final String[] STRING_RESOURCE_FILES = {
            "values/strings.xml",
            "values/strings_emoji.xml",
            "values-vi/strings.xml",
            "values-vi/strings_emoji.xml",
            "values-zh/strings.xml",
            "values-zh/strings_emoji.xml"
    };

    @Test
    public void chineseTranslationCoversAllStringsAndMatchesFormatSpecifiers() throws Exception {
        Map<String, String> baseStrings = new LinkedHashMap<>();
        baseStrings.putAll(readTranslatableStrings(resFile("values/strings.xml")));
        baseStrings.putAll(readTranslatableStrings(resFile("values/strings_emoji.xml")));

        Map<String, String> zhStrings = new LinkedHashMap<>();
        zhStrings.putAll(readStrings(resFile("values-zh/strings.xml")));
        zhStrings.putAll(readStrings(resFile("values-zh/strings_emoji.xml")));

        assertEquals("values-zh keys must match translatable base keys", baseStrings.keySet(), zhStrings.keySet());
        for (Map.Entry<String, String> entry : baseStrings.entrySet()) {
            String key = entry.getKey();
            String zhValue = zhStrings.get(key);
            assertFalse("Empty Chinese string for " + key, zhValue == null || zhValue.trim().isEmpty());
            assertEquals("Format specifiers mismatch for " + key,
                    extractFormatSpecs(entry.getValue()), extractFormatSpecs(zhValue));
        }

        Map<String, Map<String, String>> basePlurals = readPlurals(resFile("values/strings.xml"));
        Map<String, Map<String, String>> zhPlurals = readPlurals(resFile("values-zh/strings.xml"));
        assertEquals("values-zh plurals must match base plurals", basePlurals.keySet(), zhPlurals.keySet());
        for (Map.Entry<String, Map<String, String>> entry : basePlurals.entrySet()) {
            String key = entry.getKey();
            Map<String, String> zhQuantities = zhPlurals.get(key);
            assertEquals("Chinese plurals must declare only quantity=\"other\" for " + key,
                    Collections.singleton("other"), zhQuantities.keySet());
            assertEquals("Plural format specifiers mismatch for " + key,
                    extractFormatSpecs(entry.getValue().get("other")),
                    extractFormatSpecs(zhQuantities.get("other")));
        }
    }

    @Test
    public void languagePickerStringsStayConstantAndUntranslatedAcrossLocales() throws Exception {
        Set<String> nonTranslatable = readNonTranslatableKeys(resFile("values/strings.xml"));
        for (String key : new String[] {
                "zp_language_title",
                "zp_embedded_language_system",
                "zp_language_english",
                "zp_language_vietnamese",
                "zp_language_chinese"}) {
            assertTrue(key + " must be marked translatable=\"false\"", nonTranslatable.contains(key));
        }
        for (String qualifier : new String[] {"values-vi", "values-zh"}) {
            Map<String, String> localized = readStrings(resFile(qualifier + "/strings.xml"));
            for (String key : nonTranslatable) {
                assertFalse(qualifier + "/strings.xml must not override non-translatable " + key,
                        localized.containsKey(key));
            }
        }
    }

    @Test
    public void localizedArraysMatchBaseLengths() throws Exception {
        Map<String, List<String>> baseArrays = readArrays(resFile("values/arrays.xml"));
        for (String qualifier : new String[] {"values-vi", "values-zh"}) {
            Map<String, List<String>> localized = readArrays(resFile(qualifier + "/arrays.xml"));
            assertFalse(qualifier + "/arrays.xml must not be empty", localized.isEmpty());
            for (Map.Entry<String, List<String>> entry : localized.entrySet()) {
                List<String> base = baseArrays.get(entry.getKey());
                assertTrue(qualifier + " defines unknown array " + entry.getKey(), base != null);
                assertEquals(qualifier + " array length mismatch for " + entry.getKey(),
                        base.size(), entry.getValue().size());
            }
        }
    }

    @Test
    public void languagePickerArraysLocalesConfigAndCodeRegistriesStayInSync() throws Exception {
        Map<String, List<String>> baseArrays = readArrays(resFile("values/arrays.xml"));
        List<String> entries = baseArrays.get("zp_language_entries");
        List<String> values = baseArrays.get("zp_language_values");
        assertEquals(entries.size(), values.size());

        Set<String> arrayLocales = new LinkedHashSet<>(values);
        Set<String> manifestLocales = readLocaleConfig(resFile("xml/locales_config.xml"));
        assertEquals("locales_config.xml must match zp_language_values", arrayLocales, manifestLocales);

        for (String locale : arrayLocales) {
            assertTrue("UiSettings must support " + locale, UiSettings.isSupportedLanguage(locale));
            assertTrue("EmbeddedConfig must support " + locale, EmbeddedConfig.isSupportedOverride(locale));
            assertEquals("UiSettings.languageForTags must resolve " + locale,
                    locale, UiSettings.languageForTags(locale));
        }
    }

    @Test
    public void vietnameseTranslationKeysPluralsAndFormatSpecifiersStayValid() throws Exception {
        Map<String, String> baseStrings = new LinkedHashMap<>();
        baseStrings.putAll(readTranslatableStrings(resFile("values/strings.xml")));
        baseStrings.putAll(readTranslatableStrings(resFile("values/strings_emoji.xml")));

        Map<String, String> viStrings = new LinkedHashMap<>();
        viStrings.putAll(readStrings(resFile("values-vi/strings.xml")));
        viStrings.putAll(readStrings(resFile("values-vi/strings_emoji.xml")));

        assertFalse("values-vi strings must not be empty", viStrings.isEmpty());
        for (Map.Entry<String, String> entry : viStrings.entrySet()) {
            String key = entry.getKey();
            String viValue = entry.getValue();
            assertTrue("values-vi defines unknown or non-translatable key " + key,
                    baseStrings.containsKey(key));
            assertFalse("Empty Vietnamese string for " + key, viValue == null || viValue.trim().isEmpty());
            assertEquals("Vietnamese format specifiers mismatch for " + key,
                    extractFormatSpecs(baseStrings.get(key)), extractFormatSpecs(viValue));
        }

        Map<String, Map<String, String>> basePlurals = readPlurals(resFile("values/strings.xml"));
        Map<String, Map<String, String>> viPlurals = readPlurals(resFile("values-vi/strings.xml"));
        assertFalse("values-vi plurals must not be empty", viPlurals.isEmpty());
        for (Map.Entry<String, Map<String, String>> entry : viPlurals.entrySet()) {
            String key = entry.getKey();
            assertTrue("values-vi defines unknown plural " + key, basePlurals.containsKey(key));
            Map<String, String> viQuantities = entry.getValue();
            assertEquals("Vietnamese plurals must declare only quantity=\"other\" for " + key,
                    Collections.singleton("other"), viQuantities.keySet());
            String viOther = viQuantities.get("other");
            assertFalse("Empty Vietnamese plural for " + key, viOther == null || viOther.trim().isEmpty());
            assertEquals("Vietnamese plural format specifiers mismatch for " + key,
                    extractFormatSpecs(basePlurals.get(key).get("other")),
                    extractFormatSpecs(viOther));
        }
    }

    @Test
    public void stringResourcesEnforceWhitespacePunctuationAndCopyRules() throws Exception {
        for (String relPath : STRING_RESOURCE_FILES) {
            Map<String, String> strings = readStrings(resFile(relPath));
            for (Map.Entry<String, String> entry : strings.entrySet()) {
                String key = entry.getKey();
                String raw = entry.getValue();
                assertFalse("Unquoted leading/trailing whitespace in " + relPath + " " + key,
                        hasUnquotedEdgeWhitespace(raw));
                String text = unquote(raw);
                assertFalse("Trailing ellipsis or colon in " + relPath + " " + key + ": " + raw,
                        text.endsWith("\u2026") || text.endsWith("...")
                                || text.endsWith(":") || text.endsWith("\uFF1A"));
                assertFalse("Banned copy phrase in " + relPath + " " + key + ": " + raw,
                        BANNED_COPY.matcher(text).find());
            }
        }
    }

    @Test
    public void arrayEntryValuePairsAndTranslationLanguagesStayInSync() throws Exception {
        Map<String, List<String>> baseArrays = readArrays(resFile("values/arrays.xml"));
        Set<String> pairedValues = new LinkedHashSet<>();
        for (Map.Entry<String, List<String>> entry : baseArrays.entrySet()) {
            String name = entry.getKey();
            if (!name.endsWith("_entries")) {
                continue;
            }
            String valuesName = (name.equals("zp_translate_target_lang_entries")
                    || name.equals("zp_translate_outgoing_lang_entries"))
                    ? "zp_translate_lang_values"
                    : name.substring(0, name.length() - "_entries".length()) + "_values";
            List<String> values = baseArrays.get(valuesName);
            assertTrue("Missing paired values array " + valuesName + " for " + name, values != null);
            assertFalse("Array " + name + " must not be empty", entry.getValue().isEmpty());
            assertEquals("Entry/value length mismatch for " + name + " vs " + valuesName,
                    entry.getValue().size(), values.size());
            pairedValues.add(valuesName);
        }
        for (String name : baseArrays.keySet()) {
            if (name.endsWith("_values")) {
                assertTrue("Unpaired values array " + name, pairedValues.contains(name));
            }
        }

        List<String> langValues = baseArrays.get("zp_translate_lang_values");
        assertEquals("zp_translate_lang_values count must match TranslationModes.CHOICE_VALUES",
                TranslationModes.CHOICE_VALUES.length, langValues.size());
        for (int i = 0; i < TranslationModes.CHOICE_VALUES.length; i++) {
            assertEquals("zp_translate_lang_values[" + i + "] mismatch",
                    TranslationModes.CHOICE_VALUES[i].intValue(), Integer.parseInt(langValues.get(i)));
        }

        for (String qualifier : new String[] {"values", "values-vi", "values-zh"}) {
            Map<String, List<String>> arrays = readArrays(resFile(qualifier + "/arrays.xml"));
            for (String key : new String[] {
                    "zp_translate_target_lang_entries",
                    "zp_translate_outgoing_lang_entries"}) {
                List<String> entries = arrays.get(key);
                assertTrue("Missing " + key + " in " + qualifier + "/arrays.xml", entries != null);
                assertEquals(qualifier + " " + key + " size must match TranslationModes.LANGUAGES + 1",
                        TranslationModes.LANGUAGES.size() + 1, entries.size());
                assertFalse(qualifier + " " + key + "[0] must not be empty",
                        entries.get(0).trim().isEmpty());
                for (int i = 0; i < TranslationModes.LANGUAGES.size(); i++) {
                    assertEquals(qualifier + " " + key + "[" + (i + 1) + "] order/label mismatch",
                            TranslationModes.LANGUAGES.get(i).label(), entries.get(i + 1));
                }
            }
        }
    }

    @Test
    public void hideAttributionSummaryAlignsWithTranslationModesPerLocale() throws Exception {
        String[] qualifiers = {"values", "values-vi", "values-zh"};
        Locale[] locales = {Locale.US, Locale.forLanguageTag("vi-VN"), Locale.SIMPLIFIED_CHINESE};
        for (int i = 0; i < qualifiers.length; i++) {
            Map<String, String> strings = readStrings(resFile(qualifiers[i] + "/strings.xml"));
            String summary = strings.get("zp_translate_hide_attribution_summary");
            assertTrue("Missing zp_translate_hide_attribution_summary in " + qualifiers[i],
                    summary != null && !summary.trim().isEmpty());
            String sentinel = "__MODEL__";
            String sample = TranslationModes.attributionLabel(
                    "ai", TranslationModes.ENGINE_CUSTOM_AI, sentinel, locales[i]);
            int pos = sample.indexOf(sentinel);
            assertTrue("Sentinel missing from attributionLabel for " + qualifiers[i], pos >= 0);
            String prefix = sample.substring(0, pos).trim();
            String suffix = sample.substring(pos + sentinel.length()).trim();
            String expected = suffix.isEmpty() ? prefix : sample.replace(sentinel, "\u2026");
            assertTrue(qualifiers[i] + " zp_translate_hide_attribution_summary (" + summary
                            + ") must reference \"" + expected + "\" from TranslationModes.attributionLabel",
                    summary.contains(expected));
        }
    }

    private static boolean hasUnquotedEdgeWhitespace(String raw) {
        if (raw == null || raw.isEmpty()) {
            return false;
        }
        return Character.isWhitespace(raw.charAt(0))
                || Character.isWhitespace(raw.charAt(raw.length() - 1));
    }

    private static String unquote(String raw) {
        if (raw != null && raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            return raw.substring(1, raw.length() - 1);
        }
        return raw == null ? "" : raw;
    }

    private static File resFile(String relativePath) {
        File direct = new File("src/main/res", relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromModuleRoot = new File("app/src/main/res", relativePath);
        if (fromModuleRoot.isFile()) {
            return fromModuleRoot;
        }
        throw new IllegalStateException("Could not locate res file: " + relativePath
                + " from cwd=" + new File(".").getAbsolutePath());
    }

    private static Document parseXml(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(file);
    }

    private static Map<String, String> readStrings(File file) throws Exception {
        Map<String, String> result = new LinkedHashMap<>();
        NodeList children = parseXml(file).getDocumentElement().getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && "string".equals(node.getNodeName())) {
                Element element = (Element) node;
                result.put(element.getAttribute("name"), element.getTextContent());
            }
        }
        return result;
    }

    private static Map<String, String> readTranslatableStrings(File file) throws Exception {
        Map<String, String> result = new LinkedHashMap<>();
        NodeList children = parseXml(file).getDocumentElement().getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && "string".equals(node.getNodeName())) {
                Element element = (Element) node;
                if (!"false".equals(element.getAttribute("translatable"))) {
                    result.put(element.getAttribute("name"), element.getTextContent());
                }
            }
        }
        return result;
    }

    private static Set<String> readNonTranslatableKeys(File file) throws Exception {
        Set<String> result = new LinkedHashSet<>();
        NodeList children = parseXml(file).getDocumentElement().getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && "string".equals(node.getNodeName())) {
                Element element = (Element) node;
                if ("false".equals(element.getAttribute("translatable"))) {
                    result.add(element.getAttribute("name"));
                }
            }
        }
        return result;
    }

    private static Map<String, Map<String, String>> readPlurals(File file) throws Exception {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        NodeList children = parseXml(file).getDocumentElement().getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && "plurals".equals(node.getNodeName())) {
                Element element = (Element) node;
                Map<String, String> quantities = new LinkedHashMap<>();
                NodeList items = element.getChildNodes();
                for (int j = 0; j < items.getLength(); j++) {
                    Node item = items.item(j);
                    if (item.getNodeType() == Node.ELEMENT_NODE && "item".equals(item.getNodeName())) {
                        Element itemEl = (Element) item;
                        quantities.put(itemEl.getAttribute("quantity"), itemEl.getTextContent());
                    }
                }
                result.put(element.getAttribute("name"), quantities);
            }
        }
        return result;
    }

    private static Map<String, List<String>> readArrays(File file) throws Exception {
        Map<String, List<String>> result = new LinkedHashMap<>();
        NodeList children = parseXml(file).getDocumentElement().getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && "string-array".equals(node.getNodeName())) {
                Element element = (Element) node;
                List<String> items = new ArrayList<>();
                NodeList itemNodes = element.getChildNodes();
                for (int j = 0; j < itemNodes.getLength(); j++) {
                    Node item = itemNodes.item(j);
                    if (item.getNodeType() == Node.ELEMENT_NODE && "item".equals(item.getNodeName())) {
                        items.add(item.getTextContent());
                    }
                }
                result.put(element.getAttribute("name"), items);
            }
        }
        return result;
    }

    private static Set<String> readLocaleConfig(File file) throws Exception {
        Set<String> locales = new LinkedHashSet<>();
        NodeList children = parseXml(file).getDocumentElement().getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && "locale".equals(node.getNodeName())) {
                Element element = (Element) node;
                String name = element.getAttributeNS("http://schemas.android.com/apk/res/android", "name");
                if (name.isEmpty()) {
                    name = element.getAttribute("android:name");
                }
                locales.add(name);
            }
        }
        return locales;
    }

    private static List<String> extractFormatSpecs(String value) {
        List<String> specs = new ArrayList<>();
        if (value == null) {
            return specs;
        }
        Matcher matcher = FORMAT_SPEC.matcher(value);
        while (matcher.find()) {
            specs.add(matcher.group());
        }
        Collections.sort(specs);
        return specs;
    }
}
