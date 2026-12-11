package com.ez.zalopatch;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.*;

/** Host-local translation cache (memory LRU + SQLite) and per-chat state. */
public final class TranslationCacheStore {
    private static final String TABLE = "cache", STATE_PREFS = "zp_translation_state";
    private static final String KEY_ENABLED_CHATS = "enabled_chats", KEY_MUTED_CHATS = "muted_chats";
    private static final String KEY_EXCLUDED_LANGS = "excluded_langs", KEY_EXCLUDED_IMPORTED = "excluded_langs_imported";

    public static final class Cached {
        public final String translated, detectedLang, route;
        public Cached(String translated, String detectedLang) { this(translated, detectedLang, ""); }
        public Cached(String translated, String detectedLang, String route) {
            this.translated = translated; this.detectedLang = Objects.requireNonNullElse(detectedLang, ""); this.route = Objects.requireNonNullElse(route, "");
        }
    }

    private final SQLiteOpenHelper helper;
    private final SharedPreferences statePrefs;
    private final Map<String, Cached> memory = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) { return size() > 512; }
    });
    private int writesSincePrune;

    public TranslationCacheStore(Context context) {
        Context app = Objects.requireNonNullElse(context.getApplicationContext(), context);
        this.statePrefs = app.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE);
        this.helper = new SQLiteOpenHelper(app, "zp_translation_cache.db", null, 1) {
            @Override public void onCreate(SQLiteDatabase db) {
                db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " (k TEXT PRIMARY KEY, v TEXT NOT NULL, src TEXT NOT NULL, ts INTEGER NOT NULL)");
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_cache_ts ON " + TABLE + "(ts)");
            }
            @Override public void onUpgrade(SQLiteDatabase db, int o, int n) { db.execSQL("DROP TABLE IF EXISTS " + TABLE); onCreate(db); }
        };
    }

    TranslationCacheStore(SharedPreferences prefs) { this.statePrefs = prefs; this.helper = null; }

    public static String contextDigest(List<String> recentContext) {
        return Optional.ofNullable(recentContext).filter(l -> !l.isEmpty()).map(l -> HashUtils.sha256(String.join("\0", l))).orElse("");
    }

    public static String cacheKey(String route, String providerFingerprint, String sourceHint, String targetLang, String text, String contextDigest) {
        String r = Objects.requireNonNullElse(route, "");
        boolean ai = "ai".equals(r);
        return HashUtils.sha256(r + "\0" + (ai ? Objects.requireNonNullElse(providerFingerprint, "") : "")
                + "\0" + TranslationModes.canonicalCode(sourceHint) + "\0" + TranslationModes.canonicalCode(targetLang)
                + "\0" + (ai ? Objects.requireNonNullElse(contextDigest, "") : "") + "\0" + Objects.requireNonNullElse(text, ""));
    }

    public Cached peekMemory(String key) { return memory.get(Objects.requireNonNullElse(key, "")); }

    public Cached getOrLoad(String key) {
        Cached hit = peekMemory(key);
        if (hit != null || helper == null || Objects.requireNonNullElse(key, "").isEmpty()) return hit;
        try (Cursor c = helper.getReadableDatabase().query(TABLE, new String[]{"v", "src"}, "k=?", new String[]{key}, null, null, null, "1")) {
            if (c.moveToFirst()) {
                String raw = Objects.requireNonNullElse(c.getString(1), "");
                int sep = raw.indexOf('|');
                Cached entry = new Cached(c.getString(0), sep >= 0 ? raw.substring(0, sep) : raw, sep >= 0 ? raw.substring(sep + 1) : "");
                memory.put(key, entry);
                return entry;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public void put(String key, String translated, String detectedLang, String route) {
        if (Objects.requireNonNullElse(key, "").isEmpty() || Objects.requireNonNullElse(translated, "").isEmpty()) return;
        String src = Objects.requireNonNullElse(detectedLang, ""), r = Objects.requireNonNullElse(route, "");
        memory.put(key, new Cached(translated, src, r));
        if (helper == null) return;
        try {
            SQLiteDatabase db = helper.getWritableDatabase();
            ContentValues cv = new ContentValues(4);
            cv.put("k", key); cv.put("v", translated); cv.put("src", r.isEmpty() ? src : src + "|" + r); cv.put("ts", System.currentTimeMillis());
            db.insertWithOnConflict(TABLE, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            if (++writesSincePrune >= 100) {
                writesSincePrune = 0;
                db.execSQL("DELETE FROM " + TABLE + " WHERE k NOT IN (SELECT k FROM " + TABLE + " ORDER BY ts DESC LIMIT 5000)");
            }
        } catch (Throwable ignored) {}
    }

    public boolean isChatTranslating(String threadId, int triggerMode) {
        String tid = Objects.requireNonNullElse(threadId, "");
        return !tid.isEmpty() && triggerMode != TranslationModes.TRIGGER_LONG_PRESS_ONLY
                && (triggerMode == TranslationModes.TRIGGER_ALWAYS_AUTO ? !stringSet(KEY_MUTED_CHATS).contains(tid) : stringSet(KEY_ENABLED_CHATS).contains(tid));
    }

    public void setChatTranslating(String threadId, int triggerMode, boolean enabled) {
        Optional.ofNullable(threadId).filter(s -> !s.isEmpty()).ifPresent(tid -> {
            boolean alwaysAuto = triggerMode == TranslationModes.TRIGGER_ALWAYS_AUTO;
            String key = alwaysAuto ? KEY_MUTED_CHATS : KEY_ENABLED_CHATS;
            Set<String> next = new HashSet<>(stringSet(key));
            if (alwaysAuto == enabled) next.remove(tid); else next.add(tid);
            statePrefs.edit().putStringSet(key, next).apply();
        });
    }

    public Set<String> excludedLanguages() { return Collections.unmodifiableSet(new LinkedHashSet<>(stringSet(KEY_EXCLUDED_LANGS))); }
    public boolean isLanguageExcluded(String langCode) { return stringSet(KEY_EXCLUDED_LANGS).contains(TranslationModes.baseLang(langCode)); }
    public void setLanguageExcluded(String langCode, boolean exclude) {
        Optional.of(TranslationModes.baseLang(langCode)).filter(s -> !s.isEmpty()).ifPresent(base -> {
            Set<String> excluded = new HashSet<>(stringSet(KEY_EXCLUDED_LANGS));
            if (exclude) excluded.add(base); else excluded.remove(base);
            statePrefs.edit().putStringSet(KEY_EXCLUDED_LANGS, excluded).apply();
        });
    }
    public void clearExcludedLanguages() { statePrefs.edit().remove(KEY_EXCLUDED_LANGS).putBoolean(KEY_EXCLUDED_IMPORTED, true).apply(); }
    public Set<String> consumeLegacyExcludedOnce() {
        if (statePrefs.getBoolean(KEY_EXCLUDED_IMPORTED, false)) return Collections.emptySet();
        Set<String> legacy = excludedLanguages();
        statePrefs.edit().putBoolean(KEY_EXCLUDED_IMPORTED, true).remove(KEY_EXCLUDED_LANGS).apply();
        return legacy;
    }
    public Set<String> effectiveReadLanguages(Set<String> settingsReadLangs) {
        Set<String> merged = new LinkedHashSet<>(Objects.requireNonNullElse(settingsReadLangs, Collections.emptySet()));
        merged.addAll(stringSet(KEY_EXCLUDED_LANGS));
        return Collections.unmodifiableSet(merged);
    }

    public String chatTargetOverride(String tid) { return getStr("target_", tid); }
    public void setChatTargetOverride(String tid, String langCode) { putStr("target_", tid, langCode); }
    public String chatDetectedLang(String tid) { return getStr("detected_", tid); }
    public void setChatDetectedLang(String tid, String langCode) { putStr("detected_", tid, Optional.ofNullable(langCode).filter(s -> !s.isEmpty()).map(TranslationModes::canonicalCode).orElse("")); }
    public String chatOutgoingOverride(String tid) { return getStr("outgoing_", tid); }
    public void setChatOutgoingOverride(String tid, String choice) { putStr("outgoing_", tid, choice); }
    public int chatDisplayOverride(String tid) { return Optional.ofNullable(tid).filter(s -> !s.isEmpty()).map(t -> statePrefs.getInt("display_" + t, -1)).orElse(-1); }
    public void setChatDisplayOverride(String tid, int mode) {
        Optional.ofNullable(tid).filter(s -> !s.isEmpty()).ifPresent(t -> {
            SharedPreferences.Editor ed = statePrefs.edit();
            if (mode < 0) ed.remove("display_" + t); else ed.putInt("display_" + t, mode);
            ed.apply();
        });
    }
    public boolean isBarHidden(String tid) { return Optional.ofNullable(tid).filter(s -> !s.isEmpty()).map(t -> statePrefs.getBoolean("bar_hidden_" + t, false)).orElse(false); }
    public void setBarHidden(String tid, boolean hidden) { Optional.ofNullable(tid).filter(s -> !s.isEmpty()).ifPresent(t -> statePrefs.edit().putBoolean("bar_hidden_" + t, hidden).apply()); }

    private String getStr(String prefix, String tid) { return Optional.ofNullable(tid).filter(s -> !s.isEmpty()).map(t -> statePrefs.getString(prefix + t, "")).orElse(""); }
    private void putStr(String prefix, String tid, String val) {
        Optional.ofNullable(tid).filter(s -> !s.isEmpty()).ifPresent(t -> {
            SharedPreferences.Editor ed = statePrefs.edit();
            if (Objects.requireNonNullElse(val, "").isEmpty()) ed.remove(prefix + t); else ed.putString(prefix + t, val);
            ed.apply();
        });
    }
    private Set<String> stringSet(String key) { return Objects.requireNonNullElse(statePrefs.getStringSet(key, null), Collections.emptySet()); }
}
