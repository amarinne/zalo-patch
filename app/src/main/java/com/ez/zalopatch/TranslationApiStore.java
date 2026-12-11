package com.ez.zalopatch;

import android.content.Context;

/** Loads and saves the optional OpenAI-compatible translation API config across companion and host. */
public final class TranslationApiStore {
    public static final String MIRROR_KEY = ModulePreferences.KEY_TRANSLATION_API_MIRROR;
    static final String PREF_KEY = ModulePreferences.KEY_TRANSLATION_API_PREF;

    private TranslationApiStore() {
    }

    public static TranslationApiConfig load(Context context) {
        if (context == null) return TranslationApiConfig.empty();
        String raw = RuntimeMode.current().isHostOwned()
                ? EmbeddedConfig.loadTranslationApiRaw(context)
                : ModulePreferences.open(context).getString(PREF_KEY, null);
        return TranslationApiConfig.decode(raw);
    }

    public static boolean save(Context context, TranslationApiConfig config) {
        if (context == null) return false;
        String encoded = TranslationApiConfig.encode(config);
        return RuntimeMode.current().isHostOwned()
                ? EmbeddedConfig.saveTranslationApiRaw(context, encoded)
                : SettingsStore.save(context, java.util.Collections.singletonMap(PREF_KEY, encoded));
    }

    public static TranslationApiConfig loadForHooks() {
        return TranslationApiConfig.decode(HookConfig.readBlob(MIRROR_KEY));
    }
}
