package com.ez.zalopatch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** JVM tests for the passcode/backup string-anchored fingerprints. */
public final class DexKitPasscodeFingerprintTest {
    @Test
    public void pairedReaderAndSetterResolve() {
        List<DexMethod> callers = new ArrayList<>();
        callers.add(caller("a.b.C", "load", reader("v40.q0", "n"), setter("zz.j", "B3")));
        DexMatch<DexMethod> reader =
                DexKitPasscodeFingerprint.evaluateReader(callers);
        DexMatch<DexMethod> setter =
                DexKitPasscodeFingerprint.evaluateSetter(callers, DexMatch.of(reader("v40.q0", "n")));
        assertEquals("resolved", reader.status());
        assertEquals("v40.q0#n", reader.get().identity());
        assertEquals("resolved", setter.status());
        assertEquals("zz.j#B3", setter.get().identity());
    }

    @Test
    public void splitCallersResolveReaderButNotSetter() {
        // Reads and writes live in different key-loading callers on the observed
        // artifact: the reader stays key-bound and unique, but no setter shares the
        // reader's caller, so the preflight-only setter stays unavailable.
        List<DexMethod> callers = new ArrayList<>();
        callers.add(caller("a.b.C", "load", reader("v40.q0", "n")));
        callers.add(caller("a.b.D", "other", setter("zz.j", "B3")));
        DexMatch<DexMethod> reader =
                DexKitPasscodeFingerprint.evaluateReader(callers);
        DexMatch<DexMethod> setter =
                DexKitPasscodeFingerprint.evaluateSetter(callers, DexMatch.of(reader("v40.q0", "n")));
        assertEquals("resolved", reader.status());
        assertEquals("v40.q0#n", reader.get().identity());
        assertFalse("resolved".equals(setter.status()));
    }

    @Test
    public void ambiguousSharingSettersStayUnavailable() {
        List<DexMethod> callers = new ArrayList<>();
        callers.add(caller("a.b.C", "load", reader("v40.q0", "n"), setter("zz.j", "B3")));
        callers.add(caller("a.b.C", "load", reader("v40.q0", "n"), setter("zz.j", "B4")));
        DexMatch<DexMethod> setter =
                DexKitPasscodeFingerprint.evaluateSetter(callers, DexMatch.of(reader("v40.q0", "n")));
        assertFalse("resolved".equals(setter.status()));
    }

    @Test
    public void ambiguousReaderStaysUnavailable() {
        List<DexMethod> callers = new ArrayList<>();
        callers.add(caller("a.b.C", "load", reader("v40.q0", "n"), setter("zz.j", "B3")));
        callers.add(caller("a.b.E", "load", reader("v40.q1", "n"), setter("zz.j", "B3")));
        DexMatch<DexMethod> reader =
                DexKitPasscodeFingerprint.evaluateReader(callers);
        assertFalse("resolved".equals(reader.status()));
    }

    @Test
    public void noCallersStaysUnavailable() {
        DexMatch<DexMethod> backup =
                DexKitPasscodeFingerprint.evaluateBackup(List.of());
        assertFalse("resolved".equals(backup.status()));
    }

    @Test
    public void backupResolvesUniqueShape() {
        List<DexMethod> callers = new ArrayList<>();
        callers.add(caller("a.b.F", "read", backup("v40.q0", "o")));
        DexMatch<DexMethod> resolution =
                DexKitPasscodeFingerprint.evaluateBackup(callers);
        assertEquals("resolved", resolution.status());
        assertEquals("v40.q0#o", resolution.get().identity());
    }

    private DexMethod caller(String owner, String name, DexMethod... invoked) {
        return new DexMethod(owner, name, "void", List.of(), false).withInvoked(Arrays.asList(invoked));
    }

    private DexMethod reader(String owner, String name) {
        return new DexMethod(owner, name, "int",
                Arrays.asList("int", "java.lang.String", "boolean"), true);
    }

    private DexMethod setter(String owner, String name) {
        return new DexMethod(owner, name, "void",
                Arrays.asList("int"), false);
    }

    private DexMethod backup(String owner, String name) {
        return new DexMethod(owner, name, "long",
                Arrays.asList("long", "boolean", "java.lang.String"), true);
    }
}
