package com.ez.zalopatch.xposed.core;

import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public final class XpReflectMemberCacheTest {
    @SuppressWarnings("unused")
    static class Base {
        private String shared = "base";
        private int onlyBase = 7;
    }

    @SuppressWarnings("unused")
    static final class Child extends Base {
        private String shared = "child";
    }

    @Test
    public void nearestDeclaredFieldWinsAndPrivateFieldsAreReadable() throws Exception {
        Field shared = XpReflect.cachedField(Child.class, "shared");
        assertEquals("child", shared.get(new Child()));
        assertEquals(7, XpReflect.cachedField(Child.class, "onlyBase").getInt(new Child()));
        assertSame(shared, XpReflect.cachedField(Child.class, "shared"));
        assertNull(XpReflect.cachedField(Child.class, "missing"));
        assertNull(XpReflect.cachedField(Child.class, ""));
        assertNull(XpReflect.cachedField(null, "shared"));
    }

    @Test
    public void hitsAndMissesScanOnceButFailuresAreRetried() {
        XpReflect.MemberCache<Field> cache = new XpReflect.MemberCache<>();
        AtomicInteger scans = new AtomicInteger();
        for (int i = 0; i < 3; i++) {
            assertNull(cache.get("miss", () -> {
                scans.incrementAndGet();
                return null;
            }));
        }
        assertEquals(1, scans.get());
        for (int i = 0; i < 2; i++) {
            assertThrows(NoClassDefFoundError.class, () -> cache.get("broken", () -> {
                scans.incrementAndGet();
                throw new NoClassDefFoundError();
            }));
        }
        assertEquals(3, scans.get());
    }
}
