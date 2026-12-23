package com.ez.zalopatch;

import java.util.*;

/** Pure translation configuration modes, language catalog, and foreign/outgoing helpers. */
public final class TranslationModes {
    public static final int TRIGGER_PER_CHAT_BAR = 0, TRIGGER_ALWAYS_AUTO = 1, TRIGGER_LONG_PRESS_ONLY = 3;
    public static final int DISPLAY_TRANSLATED_FIRST = 0, DISPLAY_BILINGUAL = 1, DISPLAY_TRANSLATED_ONLY = 2;
    public static final int ENGINE_GOOGLE_FREE = 0, ENGINE_CUSTOM_AI = 1, ENGINE_AI_WITH_FREE_FALLBACK = 2;
    public static final int OUTGOING_OFF = 0, OUTGOING_NATIVE_PREVIEW = 1, OUTGOING_BUTTON = 2;
    public static final int LANG_AUTO = 0, LANG_EN = 1, LANG_VI = 2, LANG_ZH = 3, LANG_JA = 4, LANG_KO = 5;
    public static final int LANG_TH = 6, LANG_ID = 7, LANG_FR = 8, LANG_DE = 9, LANG_ES = 10, LANG_RU = 11;

    public static final class Language {
        public final int id;
        public final String code, label;
        Language(int id, String code, String label) { this.id = id; this.code = code; this.label = label; }
    }

    private static final String[] LANG_SPECS = {
            "en|English", "vi|Tiếng Việt", "zh-CN|中文 (简体)", "ja|日本語", "ko|한국어", "th|ไทย",
            "id|Bahasa Indonesia", "fr|Français", "de|Deutsch", "es|Español", "ru|Русский", "zh-TW|中文 (繁體)",
            "pt|Português", "it|Italiano", "nl|Nederlands", "pl|Polski", "tr|Türkçe", "ar|العربية (Arabic)",
            "hi|हिन्दी (Hindi)", "ms|Bahasa Melayu", "tl|Filipino (Tagalog)", "km|ភាសាខ្មែរ (Khmer)", "lo|ລາວ (Lao)", "my|မြန်မာ (Burmese)",
            "uk|Українська (Ukrainian)", "cs|Čeština", "sv|Svenska", "no|Norsk", "da|Dansk", "fi|Suomi",
            "el|Ελληνικά (Greek)", "he|עברית (Hebrew)", "fa|فارسی (Persian)", "bn|বাংলা (Bengali)", "ur|اردو (Urdu)", "ta|தமிழ் (Tamil)",
            "te|తెలుగు (Telugu)", "mr|मराठी (Marathi)", "gu|ગુજરાતી (Gujarati)", "pa|ਪੰਜਾਬੀ (Punjabi)", "ro|Română", "hu|Magyar",
            "bg|Български (Bulgarian)", "hr|Hrvatski", "sk|Slovenčina", "sr|Српски (Serbian)", "ca|Català", "kk|Қазақша (Kazakh)",
            "uz|Oʻzbekcha", "sw|Kiswahili"};

    public static final List<Language> LANGUAGES;
    public static final Integer[] CHOICE_VALUES;
    private static final Map<String, String> CODE_LABELS = new LinkedHashMap<>();
    static {
        List<Language> list = new ArrayList<>(LANG_SPECS.length);
        Integer[] values = new Integer[LANG_SPECS.length + 1];
        values[0] = 0;
        for (int i = 0; i < LANG_SPECS.length; i++) {
            int sep = LANG_SPECS[i].indexOf('|');
            Language lang = new Language(i + 1, LANG_SPECS[i].substring(0, sep), LANG_SPECS[i].substring(sep + 1));
            list.add(lang);
            values[i + 1] = i + 1;
            CODE_LABELS.put(normalizeCode(lang.code), lang.label);
        }
        LANGUAGES = Collections.unmodifiableList(list);
        CHOICE_VALUES = values;
        Map.of("zh", "中文 (简体)", "zh-hans", "中文 (简体)", "zh-hant", "中文 (繁體)",
                "fil", "Filipino (Tagalog)", "iw", "עברית (Hebrew)", "nb", "Norsk").forEach(CODE_LABELS::put);
    }

    private static final String NON_LATIN_TARGETS = "|zh|ja|ko|th|lo|km|my|ru|uk|bg|sr|kk|ar|he|fa|ur|hi|bn|ta|te|mr|gu|pa|el|";
    private static final String[][] ATTR_TEMPLATES = {
            {"en", "Translated by %s", "Google Translate", "Custom AI"},
            {"vi", "D\u1ecbch b\u1edfi %s", "Google D\u1ecbch", "AI t\u00f9y ch\u1ec9nh"},
            {"zh", "\u7531 %s \u7ffb\u8bd1", "Google \u7ffb\u8bd1", "\u81ea\u5b9a\u4e49 AI"}};

    private TranslationModes() {}

    public static String codeForChoice(int choice, Locale fallbackLocale) {
        return LANGUAGES.stream().filter(l -> l.id == choice).map(l -> l.code).findFirst().orElseGet(() -> localeToCode(fallbackLocale));
    }

    public static String explicitCodeForChoice(int choice) {
        return LANGUAGES.stream().filter(l -> choice != LANG_AUTO && l.id == choice).map(l -> l.code).findFirst().orElse("");
    }

    public static String suggestedEmptyChatOutgoingCode(String incomingTargetCode) {
        return sameLanguage(incomingTargetCode, "vi") ? "en" : "vi";
    }

    /** Auto reply label outside a chat, naming the language the empty-chat picker suggests first. */
    public static String autoReplyLabel(String format, int targetChoice, Locale locale) {
        return String.format(locale, format, labelForCode(suggestedEmptyChatOutgoingCode(codeForChoice(targetChoice, locale))));
    }

    public static String outgoingCodeForChoice(int choice, String chatDetectedLang, String incomingTargetCode) {
        String explicit = explicitCodeForChoice(choice);
        if (!explicit.isEmpty()) return explicit;
        String det = Objects.requireNonNullElse(chatDetectedLang, "");
        return !det.isEmpty() && !sameLanguage(det, incomingTargetCode) ? canonicalCode(det) : "";
    }

    public static String localeToCode(Locale locale) {
        if (locale == null) return "en";
        String lang = locale.getLanguage().toLowerCase(Locale.ROOT);
        if ("zh".equals(lang)) {
            String country = locale.getCountry().toUpperCase(Locale.ROOT);
            return Set.of("TW", "HK", "MO").contains(country) || "Hant".equalsIgnoreCase(locale.getScript()) ? "zh-TW" : "zh-CN";
        }
        return LANGUAGES.stream().map(l -> l.code).filter(c -> baseLang(c).equals(lang)).findFirst().orElse("en");
    }

    public static String labelForCode(String code) {
        String normalized = normalizeCode(code);
        if (normalized.isEmpty()) return "Auto";
        return CODE_LABELS.getOrDefault(normalized, CODE_LABELS.getOrDefault(baseLang(normalized), code.toUpperCase(Locale.ROOT)));
    }

    private static final Map<String, String> SEARCH_ALIASES = buildSearchAliases();

    private static Map<String, String> buildSearchAliases() {
        Map<String, String> m = new HashMap<>();
        String[] pairs = {
                "en|english eng", "vi|vietnamese vn vnm", "zh-cn|chinese simplified mandarin cn zh",
                "zh-tw|chinese traditional tw hk hant zh", "zh|chinese mandarin cn",
                "ja|japanese jp jpn", "ko|korean kr kor", "th|thai", "id|indonesian indo",
                "fr|french", "de|german deu ger", "es|spanish esp", "ru|russian rus",
                "pt|portuguese br", "it|italian", "nl|dutch", "pl|polish", "tr|turkish",
                "ms|malay", "cs|czech", "sv|swedish", "no|norwegian nb", "da|danish",
                "fi|finnish", "ro|romanian", "hu|hungarian", "bg|bulgarian", "hr|croatian",
                "sk|slovak", "sr|serbian", "ca|catalan", "kk|kazakh", "uz|uzbek", "sw|swahili"};
        for (String p : pairs) {
            int sep = p.indexOf('|');
            m.put(p.substring(0, sep), p.substring(sep + 1));
        }
        return Collections.unmodifiableMap(m);
    }

    /** Extra English/ISO aliases so typing language names or codes always finds the entry. */
    public static String searchAliasesForCode(String code) {
        String norm = normalizeCode(code);
        return SEARCH_ALIASES.getOrDefault(norm, SEARCH_ALIASES.getOrDefault(baseLang(norm), ""));
    }

    public static String canonicalCode(String code) { return TranslationLanguageDetector.canonicalCode(code); }
    public static boolean sameLanguage(String a, String b) { return TranslationLanguageDetector.sameLanguage(a, b); }
    public static String normalizeCode(String code) { return TranslationLanguageDetector.normalizeCode(code); }
    public static String baseLang(String code) { return TranslationLanguageDetector.baseLang(code); }

    public static boolean isNonLatinTarget(String targetCode) {
        String base = baseLang(targetCode);
        return !base.isEmpty() && NON_LATIN_TARGETS.contains("|" + base + "|");
    }

    public static String normalizeReadLangs(String raw) {
        TreeSet<String> sorted = new TreeSet<>();
        Arrays.stream(Objects.requireNonNullElse(raw, "").split(","))
                .map(TranslationModes::baseLang).filter(CODE_LABELS::containsKey).forEach(sorted::add);
        return String.join(",", sorted);
    }

    public static Set<String> parseReadLangs(String raw) {
        String norm = normalizeReadLangs(raw);
        return norm.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(norm.split(","))));
    }

    public static String readLangsSummary(String raw, String noneLabel) {
        Set<String> langs = parseReadLangs(raw);
        return langs.isEmpty() ? noneLabel : langs.stream().map(TranslationModes::labelForCode).collect(java.util.stream.Collectors.joining(", "));
    }

    public static boolean isReadableLanguage(String langCode, String targetCode, Set<String> readLangs) {
        String base = baseLang(langCode);
        return !base.isEmpty() && (sameLanguage(langCode, targetCode)
                || Objects.requireNonNullElse(readLangs, Collections.<String>emptySet()).stream()
                .anyMatch(r -> sameLanguage(langCode, r) || base.equals(baseLang(r))));
    }

    public static boolean shouldSkipText(String text) { return TranslationLanguageDetector.detect(text).isNoProse(); }

    public static String guessScriptLanguage(String text) {
        TranslationLanguageDetector.Verdict v = TranslationLanguageDetector.detect(text);
        return v.isKnown() ? v.code : "";
    }

    public static boolean clearlyMatchesTarget(String text, String targetCode) {
        TranslationLanguageDetector.Verdict v = TranslationLanguageDetector.detect(text);
        return v.isKnown() && sameLanguage(v.code, targetCode);
    }

    public static boolean likelyForeign(String text, String targetCode) { return likelyForeign(text, targetCode, Collections.emptySet()); }

    public static boolean likelyForeign(String text, String targetCode, Set<String> readLangs) {
        TranslationLanguageDetector.Verdict v = TranslationLanguageDetector.detect(text);
        return !v.isNoProse() && (v.isKnown() ? !isReadableLanguage(v.code, targetCode, readLangs)
                : (v.isMixed() ? v.codes.stream().anyMatch(c -> !isReadableLanguage(c, targetCode, readLangs))
                : isNonLatinTarget(targetCode) && v.asciiWordCount >= 3));
    }

    public static String attributionLabel(String route, int engineMode, String model, Locale locale) {
        boolean ai = "ai".equals(route) || (!"google".equals(route) && engineMode != ENGINE_GOOGLE_FREE);
        String cleanModel = Objects.requireNonNullElse(model, "").trim();
        String lang = Objects.requireNonNullElse(locale, Locale.US).getLanguage();
        String[] tpl = Arrays.stream(ATTR_TEMPLATES).filter(row -> row[0].equals(lang)).findFirst().orElse(ATTR_TEMPLATES[0]);
        return String.format(Locale.ROOT, tpl[1], ai ? (cleanModel.isEmpty() ? tpl[3] : cleanModel) : tpl[2]);
    }
}
