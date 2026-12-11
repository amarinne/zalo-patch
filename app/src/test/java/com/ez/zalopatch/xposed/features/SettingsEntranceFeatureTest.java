package com.ez.zalopatch.xposed.features;

import android.os.Bundle;
import android.view.View;

import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public final class SettingsEntranceFeatureTest {
    private static final class ValidSettingView {
        @SuppressWarnings("unused")
        public void I5(View view, Bundle bundle) {}

        @SuppressWarnings("unused")
        public View other(View view, Bundle bundle) { return view; }
    }

    private static final class AmbiguousSettingView {
        @SuppressWarnings("unused")
        public void a(View view, Bundle bundle) {}

        @SuppressWarnings("unused")
        public void b(View view, Bundle bundle) {}
    }

    private static final class MissingSettingView {
        @SuppressWarnings("unused")
        public void init(View view) {}
    }

    @Test
    public void resolvesUniqueVoidViewBundleLifecycleMethod() {
        Method found = SettingsEntranceFeature.findViewCreatedMethod(ValidSettingView.class);
        assertNotNull(found);
        assertEquals("I5", found.getName());
        assertNull(SettingsEntranceFeature.findViewCreatedMethod(AmbiguousSettingView.class));
        assertNull(SettingsEntranceFeature.findViewCreatedMethod(MissingSettingView.class));
    }
}
