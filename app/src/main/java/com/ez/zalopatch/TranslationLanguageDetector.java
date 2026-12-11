package com.ez.zalopatch;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Pure-Java conservative language detector and neutral-token filter. */
public final class TranslationLanguageDetector {
    public static final int MAX_CODE_POINTS = 2048;

    public enum VerdictKind { NO_PROSE, UNKNOWN, KNOWN, MIXED }

    public static final class Verdict {
        public static final Verdict NO_PROSE = new Verdict(VerdictKind.NO_PROSE, "", Collections.emptyList(), 0, 0);
        public final VerdictKind kind;
        public final String code;
        public final List<String> codes;
        public final int wordCount;
        public final int asciiWordCount;

        Verdict(VerdictKind kind, String code, List<String> codes, int wordCount, int asciiWordCount) {
            this.kind = kind;
            this.code = code;
            this.codes = Collections.unmodifiableList(codes);
            this.wordCount = wordCount;
            this.asciiWordCount = asciiWordCount;
        }

        public boolean isNoProse() { return kind == VerdictKind.NO_PROSE; }
        public boolean isUnknown() { return kind == VerdictKind.UNKNOWN; }
        public boolean isKnown() { return kind == VerdictKind.KNOWN; }
        public boolean isMixed() { return kind == VerdictKind.MIXED; }

        public static Verdict unknown(int words, int asciiWords) { return new Verdict(VerdictKind.UNKNOWN, "", Collections.emptyList(), words, asciiWords); }
        public static Verdict known(String code, int words, int asciiWords) {
            String canon = canonicalCode(code);
            return new Verdict(VerdictKind.KNOWN, canon, Collections.singletonList(canon), words, asciiWords);
        }
        public static Verdict mixed(List<String> codes, int words, int asciiWords) { return new Verdict(VerdictKind.MIXED, "", new ArrayList<>(codes), words, asciiWords); }
    }

    private static final Pattern NEUTRAL_SPAN = Pattern.compile(
            "(?:https?://|www\\.)\\S+|[\\w.%+-]+@[\\w.-]+\\.[a-z]{2,}|(?<![\\p{L}\\p{N}_])@[\\p{L}\\p{N}._-]+"
                    + "|\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b"
                    + "|(?<![\\p{L}\\p{N}])(?:\\+?\\d[\\d\\s().-]{6,}\\d)(?![\\p{L}\\p{N}])"
                    + "|(?<![\\p{L}\\p{N}])(?:[a-z]{1,4}-\\d{2,10}|\\d{2,10}-[a-z]{1,4})(?![\\p{L}\\p{N}])"
                    + "|(?<![\\p{L}\\p{N}])[$€£¥₫]?\\d+(?:[.,]\\d+)*(?:k|m|b|tr|trieu|d|đ|₫|vnd|usd|eur|[$€£¥%])?(?![\\p{L}\\p{N}])",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NEUTRAL_WORD = Pattern.compile("^(?:ok|okay|(?:ha){2,}|k{3,}|6{3,})$");
    private static final Pattern CLAUSE_SPLIT = Pattern.compile("[\\n/;|]+");
    private static final Pattern NON_LETTER = Pattern.compile("[^\\p{L}]+");
    private static final Pattern COMBINING = Pattern.compile("\\p{M}+");
    private static final Pattern VALID_CODE = Pattern.compile("^[a-z]{2,3}(?:-[a-z0-9]{2,4})?$");
    private static final Map<String, String> ZH_CANON = Map.of("zh", "zh-CN", "zh-hans", "zh-CN", "zh-cn", "zh-CN", "zh-hant", "zh-TW", "zh-tw", "zh-TW");
    private static final String VI_UNIQUE = "ăđơưảạấầẩẫậắằẳẵặẻẽẹếềểễệỉĩịỏọốồổỗộớờởỡợủũụứừửữựỷỹỵ";
    private static final String UK_UNIQUE = "їєґі", RU_UNIQUE = "ёыэъ";

    private static final int[][] SCRIPT_RANGES = {
            {0x3040, 0x30FF, 1}, {0x31F0, 0x31FF, 1}, {0xAC00, 0xD7AF, 1}, {0x1100, 0x11FF, 1},
            {0x3130, 0x318F, 1}, {0x0E00, 0x0E7F, 2}, {0x0E80, 0x0EFF, 2}, {0x1780, 0x17FF, 2},
            {0x1000, 0x109F, 2}, {0x0600, 0x06FF, 2}, {0x0590, 0x05FF, 2}, {0x0900, 0x097F, 2},
            {0x0980, 0x09FF, 2}, {0x0B80, 0x0BFF, 2}, {0x0C00, 0x0C7F, 2}, {0x0370, 0x03FF, 2}};
    private static final String[] SCRIPT_CODES = {"ja", "ja", "ko", "ko", "ko", "th", "lo", "km", "my", "ar", "he", "hi", "bn", "ta", "te", "el"};
    private static final String[] ZH_CN_ANCHORS = "你好|谢谢|什么|怎么|没有|请问|我们|你们|他们|这个|那个|不是|好的|可以|吗|们|这|没|谢|请|说|个|还|里|给|让".split("\\|");
    private static final String[] ZH_TW_ANCHORS = "謝謝|什麼|怎麼|沒有|請問|我們|你們|他們|這個|那個|嗎|們|這|沒|謝|請|說|個|還|裡|給|讓".split("\\|");
    private static final Set<String> RU_ANCHORS = Set.of("привет", "спасибо", "пожалуйста", "хорошо", "здравствуйте", "можно", "нужно", "сейчас", "сегодня", "завтра", "работа", "деньги", "отправь", "пришли");
    private static final String[] VI_PHRASES = ("xin chao|giao hang|duoc khong|cam on|khong sao|chao ban|gui cho|bao nhieu|hom nay|ngay mai|toi qua|cho minh|cho em|giup minh|giup em|nho ban|hen gap|dat hang|thanh toan|chuyen khoan|dia chi|dien thoai|ve nha|di lam|an com|ngu ngon|xin loi|khong co|co gi|lam gi|o dau|khi nao|bao gio|tuan sau|thang sau|duoc roi|xong roi|den roi|qua day|xuong day").split("\\|");
    private static final String[] EN_PHRASES = ("please send|can you|thank you|thanks a|how are|good morning|good night|good afternoon|see you|let me|could you|would you|do you|are you|i am|i will|i have|we are|they are|check this|send me|call me|on my way|right now|as soon|no problem|sounds good|of course|make sure|looking forward|have a|what is|where is|when is|this is|that is|it is|there is|dont forget|excuse me|sorry for").split("\\|");
    private static final Set<String> VI_WORDS = Set.of(("khong duoc chao minh nhe nha nhung nguoi ngay hom mai nay gio chua dang roi nua nhieu lam cho giup gui giao tien khach mua dat xem biet noi hoac nho thu tuan thang sang chieu toi nhanh cham som muon xong chac vay dau sao bao truoc trong ngoai cung voi cua thoi het lai len xuong vao ve den gap hoi tra loi chuyen khoan dia thoai dien xin luon chut muoi nghin trieu anh chi qua").split(" "));
    private static final Set<String> EN_WORDS = Set.of(("the and for that with this from have your will would could should please thanks thank hello sorry about there their which where when what because before after today tomorrow yesterday morning evening night meeting message already still really maybe actually however between through without during always never sometimes everyone someone anything nothing something understand check send reply confirm order price delivery shipping address payment account phone number email schedule available ready working waiting coming going need want know think believe hope wish help great good nice awesome perfect welcome friend friends happy busy later soon just only very much many some more most also then here they them were been being does did done make take give get got let see look find keep tell ask work call try use feel seem leave start stop open close sure right wrong true false yes not but you are was has had can might must our his her its who why how").split(" "));

    private TranslationLanguageDetector() {}

    public static Verdict detect(String text) {
        String s = Objects.requireNonNullElse(text, "");
        if (s.isEmpty()) return Verdict.NO_PROSE;
        String capped = s.codePointCount(0, s.length()) > MAX_CODE_POINTS ? s.substring(0, s.offsetByCodePoints(0, MAX_CODE_POINTS)) : s;
        String masked = NEUTRAL_SPAN.matcher(Normalizer.normalize(capped, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)).replaceAll(" ");
        List<String> tokens = lexicalTokens(masked);
        int letters = tokens.stream().mapToInt(String::length).sum();
        boolean hasIdeo = masked.chars().anyMatch(c -> isHan((char) c) || (c >= 0x3040 && c <= 0x30FF) || (c >= 0xAC00 && c <= 0xD7AF));
        if (tokens.isEmpty() || (letters < 2 && !hasIdeo)) return Verdict.NO_PROSE;
        int asciiWords = (int) tokens.stream().filter(TranslationLanguageDetector::isLatinToken).count();
        LinkedHashSet<String> found = new LinkedHashSet<>();
        Arrays.stream(CLAUSE_SPLIT.split(masked)).forEach(cl -> detectClause(cl, found));
        if (found.isEmpty()) detectClause(masked, found);
        return found.size() >= 2 ? Verdict.mixed(new ArrayList<>(found), tokens.size(), asciiWords)
                : (found.size() == 1 ? Verdict.known(found.iterator().next(), tokens.size(), asciiWords)
                : Verdict.unknown(tokens.size(), asciiWords));
    }

    public static String normalizeCode(String code) { return Objects.requireNonNullElse(code, "").trim().replace('_', '-').toLowerCase(Locale.ROOT); }
    public static String baseLang(String code) { String n = normalizeCode(code); int d = n.indexOf('-'); return d > 0 ? n.substring(0, d) : n; }
    public static String canonicalCode(String code) { String n = normalizeCode(code); return n.isEmpty() ? "auto" : ZH_CANON.getOrDefault(n, baseLang(n)); }
    public static boolean sameLanguage(String a, String b) { String na = baseLang(a), nb = baseLang(b); return !na.isEmpty() && na.equals(nb) && (!"zh".equals(na) || canonicalCode(a).equals(canonicalCode(b))); }

    public static String validateProviderCode(String raw) {
        String norm = normalizeCode(raw);
        return (!norm.isEmpty() && !"auto".equals(norm) && !"und".equals(norm) && VALID_CODE.matcher(norm).matches())
                ? canonicalCode(norm) : "";
    }

    public static Verdict resolveProviderEvidence(Verdict local, String providerRawCode) {
        Verdict base = Objects.requireNonNullElse(local, Verdict.NO_PROSE);
        String provider = validateProviderCode(providerRawCode);
        if (base.isMixed() || provider.isEmpty()) return base;
        if (base.isKnown()) {
            return sameLanguage(base.code, provider)
                    ? Verdict.known(provider, base.wordCount, base.asciiWordCount)
                    : Verdict.unknown(base.wordCount, base.asciiWordCount);
        }
        return Verdict.known(provider, base.wordCount, base.asciiWordCount);
    }

    private static void detectClause(String clause, Set<String> out) {
        List<String> tokens = lexicalTokens(clause);
        if (tokens.isEmpty()) return;
        int before = out.size();
        for (int r = 0; r < SCRIPT_RANGES.length; r++) {
            int lo = SCRIPT_RANGES[r][0], hi = SCRIPT_RANGES[r][1], need = SCRIPT_RANGES[r][2];
            if (clause.chars().filter(c -> c >= lo && c <= hi).count() >= need) out.add(SCRIPT_CODES[r]);
        }
        if (out.size() == before && clause.chars().anyMatch(c -> isHan((char) c))) {
            if (Arrays.stream(ZH_TW_ANCHORS).anyMatch(clause::contains)) out.add("zh-TW");
            else if (Arrays.stream(ZH_CN_ANCHORS).anyMatch(clause::contains)) out.add("zh-CN");
        }
        if (clause.chars().anyMatch(c -> c >= 0x0400 && c <= 0x04FF)) {
            if (clause.chars().anyMatch(c -> UK_UNIQUE.indexOf(c) >= 0)) out.add("uk");
            else if (clause.chars().anyMatch(c -> RU_UNIQUE.indexOf(c) >= 0) || tokens.stream().anyMatch(RU_ANCHORS::contains)) out.add("ru");
        }
        List<String> folded = tokens.stream().filter(TranslationLanguageDetector::isLatinToken).map(TranslationLanguageDetector::foldAscii).collect(java.util.stream.Collectors.toList());
        boolean viUnique = clause.chars().anyMatch(c -> VI_UNIQUE.indexOf(c) >= 0);
        if (folded.isEmpty() && !viUnique) return;
        String joined = " " + String.join(" ", folded) + " ";
        Set<String> unique = new LinkedHashSet<>(folded);
        int viPhrase = (viUnique ? 3 : 0) + (int) Arrays.stream(VI_PHRASES).filter(p -> joined.contains(" " + p + " ")).count() * 3;
        int enPhrase = (int) Arrays.stream(EN_PHRASES).filter(p -> joined.contains(" " + p + " ")).count() * 3;
        int viTok = (int) unique.stream().filter(VI_WORDS::contains).count();
        int enTok = (int) unique.stream().filter(EN_WORDS::contains).count();
        if ((viPhrase >= 3 || viTok >= 3) && (viPhrase + viTok) - (enPhrase + enTok) >= 2) out.add("vi");
        if ((enPhrase >= 3 || enTok >= 3) && (enPhrase + enTok) - (viPhrase + viTok) >= 2) out.add("en");
    }

    private static List<String> lexicalTokens(String text) {
        return Arrays.stream(NON_LETTER.split(text))
                .filter(tok -> !tok.isEmpty() && !NEUTRAL_WORD.matcher(tok).matches()).collect(java.util.stream.Collectors.toList());
    }

    private static boolean isLatinToken(String tok) {
        return !tok.isEmpty() && tok.chars().allMatch(c -> (c >= 'a' && c <= 'z') || (c >= 0x00C0 && c <= 0x024F) || (c >= 0x1E00 && c <= 0x1EFF));
    }

    private static String foldAscii(String s) {
        return COMBINING.matcher(Normalizer.normalize(s.replace('đ', 'd'), Normalizer.Form.NFD)).replaceAll("");
    }

    static boolean isHan(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3400 && c <= 0x4DBF) || (c >= 0xF900 && c <= 0xFAFF);
    }
}
