package com.ez.zalopatch;

import android.content.Context;
import android.content.res.Configuration;
import android.test.InstrumentationTestCase;

import java.util.List;

/** Messages built from the application context must follow an in-app language switch without a restart. */
public class ApplicationLanguageTest extends InstrumentationTestCase {
    private Context application;
    private String original;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        application = getInstrumentation().getTargetContext().getApplicationContext();
        original = UiSettings.language(application);
    }

    @Override
    protected void tearDown() throws Exception {
        switchTo(original);
        super.tearDown();
    }

    /** The settings screen switches on the main thread, where preference listeners run in place. */
    private void switchTo(String language) {
        getInstrumentation().runOnMainSync(() -> UiSettings.setLanguage(application, language));
    }

    private List<String> messages() {
        return List.of(
                application.getString(R.string.zp_settings_save_failed),
                LsposedScopeHelper.outcomeMessage(application, new LsposedScopeHelper.RequestOutcome(
                        LsposedScopeHelper.OutcomeKind.ALREADY_IN_SCOPE, List.of(), "", null)),
                application.getString(R.string.zp_catalog_checked_at, "x"),
                DiagnosticReportActivity.receiptRetentionSummary(application,
                        new DiagnosticUploader.Receipt("id", "now", null, "")));
    }

    public void testMessagesFollowEverySwitch() {
        for (String language : List.of(UiSettings.LANGUAGE_ENGLISH, UiSettings.LANGUAGE_CHINESE,
                UiSettings.LANGUAGE_ENGLISH)) {
            switchTo(language);
            boolean chinese = UiSettings.LANGUAGE_CHINESE.equals(language);
            for (String message : messages()) {
                assertEquals(language + ": " + message, chinese,
                        message.codePoints().anyMatch(point -> Character.UnicodeScript.of(point)
                                == Character.UnicodeScript.HAN));
            }
        }
    }

    /** Android's own relative times follow the phone's language, so an English phone mixed both in one line. */
    public void testRelativeTimesFollowTheAppLanguage() {
        long minute = 60_000L;
        long now = 40L * 24 * 60 * minute;
        for (String language : List.of(UiSettings.LANGUAGE_ENGLISH, UiSettings.LANGUAGE_CHINESE)) {
            switchTo(language);
            boolean chinese = UiSettings.LANGUAGE_CHINESE.equals(language);
            for (long minutesAgo : new long[]{0, 1, 59, 3 * 60, 24 * 60, 5 * 24 * 60, 30 * 24 * 60}) {
                String text = RelativeTime.ago(application.getResources(), now - minutesAgo * minute, now);
                assertEquals(language + " " + minutesAgo + ": " + text, chinese,
                        text.codePoints().anyMatch(point -> Character.UnicodeScript.of(point)
                                == Character.UnicodeScript.HAN));
            }
        }
        switchTo(UiSettings.LANGUAGE_ENGLISH);
        assertEquals("1 minute ago", RelativeTime.ago(application.getResources(), now - minute, now));
    }

    public void testSwitchKeepsLiveNightModeAndFontScale() {
        switchTo(UiSettings.LANGUAGE_CHINESE);
        Configuration live = getInstrumentation().getContext().getResources().getConfiguration();
        Configuration switched = application.getResources().getConfiguration();
        assertEquals(live.uiMode, switched.uiMode);
        assertEquals(live.fontScale, switched.fontScale, 0f);
    }
}
