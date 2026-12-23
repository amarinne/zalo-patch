package com.ez.zalopatch;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class DexKitNotificationFingerprintTest {
    static final class ValidSevenBoolHolder {
        final boolean a, b, c, d, e, f, g;

        ValidSevenBoolHolder(boolean a, boolean b, boolean c, boolean d,
                             boolean e, boolean f, boolean g) {
            this.a = a; this.b = b; this.c = c; this.d = d;
            this.e = e; this.f = f; this.g = g;
        }

        @Override
        public String toString() {
            return "InputDataHolder(isOffNotiSetting=" + a
                    + ", isMentionMe=" + b
                    + ", isMentionAll=" + c
                    + ", isMutedChat=" + d
                    + ", isAllowedByMuteMentionException=" + e
                    + ", isStranger=" + f
                    + ", isHiddenChat=" + g + ")";
        }
    }

    static final class ValidEightBoolHolder {
        final boolean a, b, c, d, e, f, g, h;

        ValidEightBoolHolder(boolean a, boolean b, boolean c, boolean d,
                             boolean e, boolean f, boolean g, boolean h) {
            this.a = a; this.b = b; this.c = c; this.d = d;
            this.e = e; this.f = f; this.g = g; this.h = h;
        }

        @Override
        public String toString() {
            return "InputDataHolder(isOffNotiSetting=" + a
                    + ", isOffNotiUserSetting=" + b
                    + ", isMentionMe=" + c
                    + ", isMentionAll=" + d
                    + ", isMutedChat=" + e
                    + ", isAllowedByMuteMentionException=" + f
                    + ", isStranger=" + g
                    + ", isHiddenChat=" + h + ")";
        }
    }

    static final class MissingToStringHolder {
        final boolean a, b, c, d, e, f, g;

        MissingToStringHolder(boolean a, boolean b, boolean c, boolean d,
                              boolean e, boolean f, boolean g) {
            this.a = a; this.b = b; this.c = c; this.d = d;
            this.e = e; this.f = f; this.g = g;
        }
    }

    static final class MissingKeyHolder {
        final boolean a, b, c, d, e, f, g, h;

        MissingKeyHolder(boolean a, boolean b, boolean c, boolean d,
                         boolean e, boolean f, boolean g, boolean h) {
            this.a = a; this.b = b; this.c = c; this.d = d;
            this.e = e; this.f = f; this.g = g; this.h = h;
        }

        @Override
        public String toString() {
            return "InputDataHolder(isOffNotiSetting=" + a
                    + ", isOffNotiUserSetting=" + b
                    + ", isMentionMe=" + c
                    + ", isMentionAll=" + d
                    + ", isMutedChat=" + e
                    + ", isStranger=" + g
                    + ", isHiddenChat=" + h + ")";
        }
    }

    static final class NonBooleanFieldHolder {
        final String tag = "x";

        NonBooleanFieldHolder(boolean a, boolean b, boolean c, boolean d,
                              boolean e, boolean f, boolean g) {
        }

        @Override
        public String toString() {
            return "InputDataHolder(isOffNotiSetting=false, isMentionMe=false, isMentionAll=false, "
                    + "isMutedChat=false, isAllowedByMuteMentionException=false)";
        }
    }

    static final class WrongArityHolder {
        WrongArityHolder(boolean a, boolean b, boolean c) {
        }
    }

    abstract static class AbstractInputHolder {
        AbstractInputHolder(boolean a, boolean b, boolean c, boolean d,
                            boolean e, boolean f, boolean g) {
        }
    }

    private static DexKitNotificationFingerprint.Hit hit(boolean hasCtor, boolean isStatic) {
        return new DexKitNotificationFingerprint.Hit(
                "d94", "toString", "java.lang.String", 0, isStatic, hasCtor);
    }

    @Test
    public void selectsUniqueValidInputDataHolderHit() {
        DexKitNotificationFingerprint.Hit expected = hit(true, false);
        assertSame(expected, DexKitNotificationFingerprint.select(
                1, Collections.singletonList(expected), ""));
    }

    @Test
    public void rejectsMissingAmbiguousErroredOrMalformedHits() {
        List<DexKitNotificationFingerprint.Hit> one = Collections.singletonList(hit(true, false));
        assertNull(DexKitNotificationFingerprint.select(0, Collections.emptyList(), ""));
        assertNull(DexKitNotificationFingerprint.select(2, Arrays.asList(one.get(0), one.get(0)), ""));
        assertNull(DexKitNotificationFingerprint.select(2, one, ""));
        assertNull(DexKitNotificationFingerprint.select(1, one, "native query failed"));
        assertNull(DexKitNotificationFingerprint.select(
                1, Collections.singletonList(hit(false, false)), ""));
        assertNull(DexKitNotificationFingerprint.select(
                1, Collections.singletonList(hit(true, true)), ""));
        assertNull(DexKitNotificationFingerprint.select(
                1, Collections.singletonList(new DexKitNotificationFingerprint.Hit(
                        "d94", "other", "java.lang.String", 0, false, true)), ""));
    }

    @Test
    public void validatesSevenAndEightBooleanInputHolderLayouts() {
        DexKitNotificationFingerprint.InputHolderLayout seven =
                DexKitNotificationFingerprint.resolveInputHolderLayout(ValidSevenBoolHolder.class);
        assertNotNull(seven);
        assertEquals(7, seven.paramCount);
        assertEquals(1, seven.mentionMeIndex);
        assertEquals(2, seven.mentionAllIndex);
        assertEquals(3, seven.mutedChatIndex);
        assertEquals(4, seven.allowedByMuteMentionExceptionIndex);
        assertEquals("#<init>(ZZZZZZZ)", seven.signature());
        assertEquals(seven.constructor,
                DexKitNotificationFingerprint.inputHolderConstructor(ValidSevenBoolHolder.class));

        DexKitNotificationFingerprint.InputHolderLayout eight =
                DexKitNotificationFingerprint.resolveInputHolderLayout(ValidEightBoolHolder.class);
        assertNotNull(eight);
        assertEquals(8, eight.paramCount);
        assertEquals(2, eight.mentionMeIndex);
        assertEquals(3, eight.mentionAllIndex);
        assertEquals(4, eight.mutedChatIndex);
        assertEquals(5, eight.allowedByMuteMentionExceptionIndex);
        assertEquals("#<init>(ZZZZZZZZ)", eight.signature());
        assertEquals(eight.constructor,
                DexKitNotificationFingerprint.inputHolderConstructor(ValidEightBoolHolder.class));

        assertNull(DexKitNotificationFingerprint.resolveInputHolderLayout(MissingToStringHolder.class));
        assertNull(DexKitNotificationFingerprint.resolveInputHolderLayout(MissingKeyHolder.class));
        assertNull(DexKitNotificationFingerprint.resolveInputHolderLayout(NonBooleanFieldHolder.class));
        assertNull(DexKitNotificationFingerprint.inputHolderConstructor(WrongArityHolder.class));
        assertNull(DexKitNotificationFingerprint.inputHolderConstructor(AbstractInputHolder.class));
        assertNull(DexKitNotificationFingerprint.inputHolderConstructor(null));
    }

    @Test
    public void suppressesOnlyMutedGroupMentionAllBypass() {
        // Muted group bypassed solely by @All -> suppress!
        assertTrue(DexKitNotificationFingerprint.shouldSuppressGroupAll(
                false, true, false, true));
        // Direct @me mention + @All -> keep alerting!
        assertFalse(DexKitNotificationFingerprint.shouldSuppressGroupAll(
                true, true, false, true));
        // Unmuted group with @All (allowedByMuteMentionException == false) -> keep alerting!
        assertFalse(DexKitNotificationFingerprint.shouldSuppressGroupAll(
                false, true, false, false));
        // Already muted -> no rewrite needed!
        assertFalse(DexKitNotificationFingerprint.shouldSuppressGroupAll(
                false, true, true, false));
        // Ordinary message in muted/unmuted chat -> unaffected!
        assertFalse(DexKitNotificationFingerprint.shouldSuppressGroupAll(
                false, false, false, false));
        // Direct @me mention only -> keep alerting!
        assertFalse(DexKitNotificationFingerprint.shouldSuppressGroupAll(
                true, false, false, true));
    }

    @Test
    public void bundledProfilesMapInputDataHolderAndStrangerConfigReader() throws Exception {
        String bundle = BundledSymbolSchemaJson.json();
        SymbolProfile p261101 = SymbolSchema.select(bundle, "Test", 261101901L);
        SymbolProfile p261102 = SymbolSchema.select(bundle, "Test", 261102901L);
        SymbolProfile p261201 = SymbolSchema.select(bundle, "Test", 261201901L);
        SymbolProfile p261202 = SymbolSchema.select(bundle, "Test", 261202901L);

        assertEquals("p44", p261101.string(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS, ""));
        assertEquals("q74", p261102.string(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS, ""));
        assertEquals("d94", p261201.string(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS, ""));
        assertEquals("hh4", p261202.string(DexKitNotificationFingerprint.ANCHOR_INPUT_HOLDER_CLASS, ""));

        assertEquals("p9l", p261101.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, ""));
        assertEquals("xfl", p261102.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, ""));
        assertEquals("vpl", p261201.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, ""));
        assertEquals("e3m", p261202.string(DexKitRemoteConfigFingerprint.ANCHOR_READER_CLASS, ""));
    }

    @Test
    public void notificationUpgradeSettingsHaveSafeDefaultsAndAllowedChoices() {
        assertEquals(Boolean.FALSE, Tweaks.find(Tweaks.KEY_NOTIFICATION_MARK_READ_ACTION).defaultValue());
        assertEquals(Boolean.FALSE, Tweaks.find(Tweaks.KEY_NOTIFICATION_MUTE_GROUP_ALL).defaultValue());
        assertEquals(Boolean.FALSE, Tweaks.find(Tweaks.KEY_NOTIFICATION_COOLDOWN_ENABLED).defaultValue());
        assertEquals(Boolean.FALSE, Tweaks.find(Tweaks.KEY_NOTIFICATION_ENABLE_STRANGER_ALERTS).defaultValue());

        assertEquals(15, Tweaks.defaultInt(Tweaks.KEY_NOTIFICATION_COOLDOWN_SECONDS));
        assertEquals(Tweaks.KEY_NOTIFICATION_COOLDOWN_ENABLED,
                Tweaks.find(Tweaks.KEY_NOTIFICATION_COOLDOWN_SECONDS).dependsOn());
        for (int valid : new int[]{10, 15, 30, 60, 120}) {
            assertEquals(valid, Tweaks.coerceInt(Tweaks.KEY_NOTIFICATION_COOLDOWN_SECONDS, valid));
        }
        assertEquals(15, Tweaks.coerceInt(Tweaks.KEY_NOTIFICATION_COOLDOWN_SECONDS, 999));
    }
}
