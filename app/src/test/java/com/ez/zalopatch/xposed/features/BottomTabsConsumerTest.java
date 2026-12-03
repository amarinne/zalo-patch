package com.ez.zalopatch.xposed.features;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** JVM tests for the runtime consumer-adapter predicate. */
public final class BottomTabsConsumerTest {
    @SuppressWarnings("unused")
    static final class NoArrays {
        int count;
        String name;
    }

    @Test
    public void samePackageArrayHolderQualifies() {
        assertTrue(BottomTabsFeature.looksLikeConsumerAdapter(
                oh1.FakeAdapter.class, "oh1.w"));
    }

    @Test
    public void stateClassItselfExcluded() {
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(
                oh1.FakeAdapter.class, "oh1.FakeAdapter"));
    }

    @Test
    public void missingArrayKindDisqualifies() {
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(
                oh1.FakeOther.class, "oh1.w"));
    }

    @Test
    public void frameworkAndMismatchedPackagesRejected() {
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(
                NoArrays.class, "oh1.w"));
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(
                java.util.ArrayList.class, "oh1.w"));
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(null, "oh1.w"));
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(
                oh1.FakeAdapter.class, ""));
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(
                oh1.FakeAdapter.class, "other.State"));
    }

    @Test
    public void defaultPackageArrayHolderMatchesDefaultPackageState() throws Exception {
        Class<?> defaultAdapter = Class.forName("FakeDefaultTabAdapter");
        assertTrue(BottomTabsFeature.looksLikeConsumerAdapter(defaultAdapter, "ykf"));
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(
                defaultAdapter, "FakeDefaultTabAdapter"));
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(defaultAdapter, "oh1.w"));
        assertFalse(BottomTabsFeature.looksLikeConsumerAdapter(oh1.FakeAdapter.class, "ykf"));
        assertTrue(com.ez.zalopatch.BottomTabsArrays.hasTabArrayFields(defaultAdapter));
        assertFalse(com.ez.zalopatch.BottomTabsArrays.hasTabArrayFields(NoArrays.class));
    }

    @Test
    public void iconResolverRefusesNonDrawableAndUnverifiedIdsEvenBeforeHostArraysAreReady() {
        int viewId = 0x7f0a0001;
        int drawableId = 0x7f080001;
        int otherDrawableId = 0x7f080002;
        assertFalse(BottomTabsFeature.shouldUseIconResolver(false, false, 0, viewId, "id"));
        assertFalse(BottomTabsFeature.shouldUseIconResolver(false, true, 0, viewId, "id"));
        assertFalse(BottomTabsFeature.shouldUseIconResolver(false, true, viewId, viewId, "id"));
        assertFalse(BottomTabsFeature.shouldUseIconResolver(false, false, 0, viewId, null));
        assertFalse(BottomTabsFeature.shouldUseIconResolver(false, true, 0, viewId, null));
        assertFalse(BottomTabsFeature.shouldUseIconResolver(false, true, drawableId, viewId, null));
        assertFalse(BottomTabsFeature.shouldUseIconResolver(true, true, drawableId, drawableId, "drawable"));
        assertFalse(BottomTabsFeature.shouldUseIconResolver(false, true, otherDrawableId, drawableId, "drawable"));
        assertTrue(BottomTabsFeature.shouldUseIconResolver(false, false, 0, drawableId, "drawable"));
        assertTrue(BottomTabsFeature.shouldUseIconResolver(false, true, drawableId, drawableId, "drawable"));
        assertTrue(BottomTabsFeature.shouldUseIconResolver(false, true, drawableId, drawableId, null));
    }
}
