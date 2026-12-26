package com.ez.zalopatch;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class DexMatchTest {
    @Test
    public void onlyExactlyOneCandidateResolves() {
        DexMatch<String> one = DexMatch.unique(List.of("a"), "none", "many");
        assertTrue(one.resolved());
        assertEquals("a", one.get());
        assertEquals("resolved", one.status());
        assertEquals("none", DexMatch.unique(List.of(), "none", "many").status());
        assertEquals("many", DexMatch.unique(List.of("a", "b"), "none", "many").status());
        assertEquals("many", DexMatch.unique(List.of("a", "a"), "none", "many").status());
    }

    @Test
    public void unresolvedMatchNeverYieldsAValue() {
        DexMatch<String> none = DexMatch.none("no_candidates");
        assertFalse(none.resolved());
        assertEquals("no_candidates", assertThrows(IllegalStateException.class, none::get).getMessage());
    }

    @Test
    public void methodShapeComparesStaticnessReturnAndEveryParameter() {
        DexMethod method = new DexMethod("a.b", "c", "int", List.of("int", "boolean"), true);
        assertTrue(method.hasShape(true, "int", "int", "boolean"));
        assertFalse(method.hasShape(false, "int", "int", "boolean"));
        assertFalse(method.hasShape(true, "long", "int", "boolean"));
        assertFalse(method.hasShape(true, "int", "int"));
        assertEquals("a.b#c", method.identity());
        assertFalse(new DexMethod("", "c", "int", List.of(), true).named());
    }

    @Test
    public void jvmDescriptorsNormalizeAndReadableNamesPassThrough() {
        assertEquals("bl.g", DexMethod.normalizeType("Lbl/g;"));
        assertEquals("long", DexMethod.normalizeType("J"));
        assertEquals("java.lang.String", DexMethod.normalizeType("java.lang.String"));
        assertEquals("", DexMethod.normalizeType(null));
    }
}
