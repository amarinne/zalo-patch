package com.ez.zalopatch.xposed.core;

import com.ez.zalopatch.DexKitBottomTabsFingerprint;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class DexKitHardeningTest {
    public static final class HeadlessStateFixture {
        static int singletonCalls;

        public static HeadlessStateFixture get() {
            singletonCalls++;
            throw new AssertionError("singleton must not be invoked without MainLooper");
        }
    }

    public static final class ReflectFixture {
        public ReflectFixture(int ignored, String ignored2, boolean ignored3) { }

        public static int[] staticArrays(String[][] matrix, byte[] raw) {
            return new int[0];
        }

        public void bind(int a, String b, boolean c) { }
    }

    @Test
    public void calibrateBottomTabsAbstainsWithoutMainLooper() {
        HeadlessStateFixture.singletonCalls = 0;
        Map<String, String> extended = new LinkedHashMap<>();
        extended.put(DexKitBottomTabsFingerprint.ANCHOR_STATE_CLASS,
                HeadlessStateFixture.class.getName());
        extended.put(DexKitBottomTabsFingerprint.ANCHOR_SINGLETON, "get");
        extended.put(DexKitBottomTabsFingerprint.ANCHOR_REFRESH, "r");
        assertEquals("inconclusive", DexKitBottomTabsResolver.calibrateBottomTabs(
                HeadlessStateFixture.class.getClassLoader(), extended));
        assertEquals(0, HeadlessStateFixture.singletonCalls);
    }

    @Test
    public void reflectMethodsHandlesArraysPrimitivesStaticAndExcludesConstructors() {
        ClassLoader loader = ReflectFixture.class.getClassLoader();
        String owner = ReflectFixture.class.getName();

        DexKitBridgeRunner.QueryResult all =
                DexKitBridgeRunner.reflectMethods(loader, owner, null, null);
        assertNotNull(all);
        assertEquals("", all.error);
        assertEquals(all.matchCount, all.hits.size());
        for (DexKitBridgeRunner.RawHit hit : all.hits) {
            assertFalse("<init>".equals(hit.methodName));
            assertFalse("<clinit>".equals(hit.methodName));
        }

        DexKitBridgeRunner.QueryResult staticOnly =
                DexKitBridgeRunner.reflectMethods(loader, owner, "int[]", 2);
        assertNotNull(staticOnly);
        assertEquals(1, staticOnly.matchCount);
        DexKitBridgeRunner.RawHit arrayHit = staticOnly.hits.get(0);
        assertEquals("staticArrays", arrayHit.methodName);
        assertTrue(arrayHit.isStatic);
        assertEquals("int[]", arrayHit.returnTypeName);
        assertEquals(Arrays.asList("java.lang.String[][]", "byte[]"), arrayHit.paramTypeNames);

        DexKitBridgeRunner.QueryResult bind =
                DexKitBridgeRunner.reflectMethods(loader, owner, "void", 3);
        assertNotNull(bind);
        assertEquals(1, bind.matchCount);
        DexKitBridgeRunner.RawHit bindHit = bind.hits.get(0);
        assertEquals("bind", bindHit.methodName);
        assertFalse(bindHit.isStatic);
        assertEquals(Arrays.asList("int", "java.lang.String", "boolean"), bindHit.paramTypeNames);

        DexKitBridgeRunner.QueryResult none =
                DexKitBridgeRunner.reflectMethods(loader, owner, "long", 5);
        assertNotNull(none);
        assertEquals(0, none.matchCount);
        assertEquals(Collections.emptyList(), none.hits);

        assertNull(DexKitBridgeRunner.reflectMethods(null, owner, null, null));
        assertNull(DexKitBridgeRunner.reflectMethods(loader, "com.nonexistent.MissingClass", null, null));
    }
}
