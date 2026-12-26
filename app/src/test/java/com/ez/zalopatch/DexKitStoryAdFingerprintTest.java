package com.ez.zalopatch;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public final class DexKitStoryAdFingerprintTest {
    private static DexMethod hit(String name, String returnType, boolean isStatic, String... params) {
        return new DexMethod(Fixture.class.getName(), name, returnType, List.of(params), isStatic);
    }

    @Test
    public void scannedBinderMustMatchTheLiveDeclaredSignature() {
        String[] live = Arrays.stream(DexKitStoryAdFingerprint.binding(Fixture.class, "bind")
                .getParameterTypes()).map(Class::getName).toArray(String[]::new);
        assertTrue(DexKitStoryAdFingerprint.isLiveBinder(hit("bind", "void", false, live), Fixture.class));
        assertFalse(DexKitStoryAdFingerprint.isLiveBinder(hit("bind", "void", true, live), Fixture.class));
        assertFalse(DexKitStoryAdFingerprint.isLiveBinder(hit("bind", "int", false, live), Fixture.class));
        assertFalse(DexKitStoryAdFingerprint.isLiveBinder(hit("bind", "void", false, "other.Type"), Fixture.class));
        assertFalse(DexKitStoryAdFingerprint.isLiveBinder(hit("missing", "void", false, live), Fixture.class));
    }

    @Test
    public void bindingRejectsOverloadsAbstractOwnersAndStaticMethods() {
        assertNotNull(DexKitStoryAdFingerprint.binding(Fixture.class, "bind"));
        assertNull(DexKitStoryAdFingerprint.binding(Overloaded.class, "bind"));
        assertNull(DexKitStoryAdFingerprint.binding(AbstractFixture.class, "bind"));
        assertNull(DexKitStoryAdFingerprint.binding(StaticFixture.class, "bind"));
        assertNull(DexKitStoryAdFingerprint.binding(Fixture.class, "missing"));
    }

    @Test
    public void nativeExceptionsToggleOffAndOtherOwnersRemainUntouched() {
        assertTrue(DexKitStoryAdFingerprint.shouldCollapse(true, true, Fixture.class, new Fixture()));
        assertFalse(DexKitStoryAdFingerprint.shouldCollapse(false, true, Fixture.class, new Fixture()));
        assertFalse(DexKitStoryAdFingerprint.shouldCollapse(true, false, Fixture.class, new Fixture()));
        assertFalse(DexKitStoryAdFingerprint.shouldCollapse(true, true, Fixture.class, new ChildFixture()));
        assertFalse(DexKitStoryAdFingerprint.shouldCollapse(true, true, Fixture.class, null));
    }

    public static class Fixture { public void bind(Object model) { } }
    public static final class ChildFixture extends Fixture { }
    public static final class Overloaded {
        public void bind(Object model) { }
        public void bind(int model) { }
    }
    public abstract static class AbstractFixture { public void bind(Object model) { } }
    public static final class StaticFixture { public static void bind(Object model) { } }
}
