package com.ez.zalopatch;

import android.content.Context;

import androidx.fragment.app.Fragment;

interface SettingsHost {
    Context settingsContext();

    String selectedPackageName();

    Context targetContext(String packageName);

    void onRegistrationChanged();

    void openPage(Fragment fragment, String title);

    void openPage(Fragment fragment, String title, String focusKey);

    void exportSettings();

    void importSettings();

    void exportHistory();

    void recheckRootAccess();

    void restartZalo();

    void openZaloAppInfo();
}
