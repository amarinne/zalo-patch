package com.ez.zalopatch;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.Build;

import org.jspecify.annotations.Nullable;

public final class ZpApplication extends Application {
    /** Replaces the start-up language after an in-app switch, so toasts and notifications follow it. */
    private volatile @Nullable Context relocalized;

    @Override
    public Resources getResources() {
        Context current = relocalized;
        return current == null ? super.getResources() : current.getResources();
    }

    /** A field, because SharedPreferences keeps listeners weakly. */
    private final SharedPreferences.OnSharedPreferenceChangeListener languageListener = (preferences, key) -> {
        if (UiSettings.KEY_LANGUAGE.equals(key)) relocalized = UiSettings.localizedContext(getBaseContext());
    };

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(isRecordingWorker(base) ? base : UiSettings.localizedContext(base));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (isRecordingWorker(this)) return;
        FrameworkConfig.initialize(this);
        RuntimeStatusTraceStore.archiveCurrent(this);
        UiSettings.ensureDefaultLanguage(this);
        getSharedPreferences(UiSettings.PREFS_NAME, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(languageListener);
    }

    private static boolean isRecordingWorker(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && (context.getPackageName() + CallRecordingFinalizationScheduler.PROCESS_SUFFIX)
                        .equals(Application.getProcessName());
    }
}
