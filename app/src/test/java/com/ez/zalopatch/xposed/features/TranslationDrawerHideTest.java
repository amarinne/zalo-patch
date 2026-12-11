package com.ez.zalopatch.xposed.features;

import android.text.Layout;
import android.text.TextPaint;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public final class TranslationDrawerHideTest {
    private static final class FakeLayout extends Layout {
        FakeLayout() {
            super("", new TextPaint(), 100, Alignment.ALIGN_NORMAL, 1f, 0f);
        }

        @Override public int getLineCount() { return 1; }
        @Override public int getLineTop(int line) { return 0; }
        @Override public int getLineDescent(int line) { return 0; }
        @Override public int getLineStart(int line) { return 0; }
        @Override public int getParagraphDirection(int line) { return 1; }
        @Override public boolean getLineContainsTab(int line) { return false; }
        @Override public Directions getLineDirections(int line) { return null; }
        @Override public int getTopPadding() { return 0; }
        @Override public int getBottomPadding() { return 0; }
        @Override public int getEllipsisStart(int line) { return 0; }
        @Override public int getEllipsisCount(int line) { return 0; }
    }

    /** Mirrors Zalo's obfuscated wrapper where the Layout field is typed as Object. */
    private static final class ObjectTypedWrapper {
        final Object layoutField;
        ObjectTypedWrapper(Object layoutField) { this.layoutField = layoutField; }
    }

    @Test
    public void extractLayoutFindsObjectTypedLayoutFieldAndRejectsNonLayouts() {
        assertNotNull(TranslationFeature.extractLayout(new ObjectTypedWrapper(new FakeLayout())));
        assertNull(TranslationFeature.extractLayout(new ObjectTypedWrapper("not a layout")));
        assertNull(TranslationFeature.extractLayout(null));
        assertFalse(TranslationFeature.hideDrawerHeader(new Object(), 3.0f));
    }
}
