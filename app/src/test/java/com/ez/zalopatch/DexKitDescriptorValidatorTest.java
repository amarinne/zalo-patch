package com.ez.zalopatch;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class DexKitDescriptorValidatorTest {
    @Test
    public void validatesClassAndMemberShapes() {
        assertTrue(DexKitDescriptorValidator.isValidClass("a"));
        assertTrue(DexKitDescriptorValidator.isValidClass("com.zing.zalo.Foo$Bar"));
        assertFalse(DexKitDescriptorValidator.isValidClass(""));
        assertFalse(DexKitDescriptorValidator.isValidClass("com.zing.zalo;bad"));
        assertFalse(DexKitDescriptorValidator.isValidClass("com.zing.zalo=bad"));
        assertFalse(DexKitDescriptorValidator.isValidClass("1bad"));

        assertTrue(DexKitDescriptorValidator.isValidMember("a"));
        assertTrue(DexKitDescriptorValidator.isValidMember("_bind$1"));
        assertFalse(DexKitDescriptorValidator.isValidMember("a.b"));
        assertFalse(DexKitDescriptorValidator.isValidMember(""));
    }

    @Test
    public void validatesSortedBoundedClassLists() {
        assertTrue(DexKitDescriptorValidator.isValidClassList("a.A,a.B,b.C"));
        assertFalse(DexKitDescriptorValidator.isValidClassList("a.B,a.A"));
        assertFalse(DexKitDescriptorValidator.isValidClassList("a.A,a.A"));
        assertFalse(DexKitDescriptorValidator.isValidClassList("a,b,c,d,e,f,g,h,i"));
    }
}
