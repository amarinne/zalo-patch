package com.ez.zalopatch;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** JVM tests for the WebView-externalize DexKit fingerprints. */
public final class DexKitWebviewFingerprintTest {
    private static final Predicate<String> INTERFACES = name -> name.endsWith("Callback");

    @Test
    public void redirectResolvesSingleStaticUriMethod() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(redirect("A8"));
        DexMatch<String> resolution =
                DexKitWebviewFingerprint.evaluateRedirect(hits);
        assertEquals("resolved", resolution.status());
        assertEquals("A8", resolution.get());
    }

    @Test
    public void redirectRejectsWrongShape() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(new DexMethod(
                DexKitWebviewFingerprint.OWNER_WEB_VIEW, "k", "void",
                Arrays.asList("android.net.Uri"), true));
        hits.add(new DexMethod(
                "com.other.View", "A8", "android.net.Uri",
                Arrays.asList("android.net.Uri"), true));
        DexMatch<String> resolution =
                DexKitWebviewFingerprint.evaluateRedirect(hits);
        assertFalse("resolved".equals(resolution.status()));
    }

    @Test
    public void redirectAmbiguousStaysUnavailable() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(redirect("A8"));
        hits.add(redirect("A9"));
        DexMatch<String> resolution =
                DexKitWebviewFingerprint.evaluateRedirect(hits);
        assertEquals("ambiguous_margin", resolution.status());
    }

    @Test
    public void companionResolvesSingleOwningClass() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(dispatch("com.zing.zalo.ui.zviews.vt", "k"));
        DexMatch<String> resolution =
                DexKitWebviewFingerprint.evaluateCompanion(hits, INTERFACES);
        assertEquals("resolved", resolution.status());
        assertEquals("com.zing.zalo.ui.zviews.vt", resolution.get());
    }

    @Test
    public void companionIgnoresForeignPackageAndWebView() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(dispatch("com.zing.zalo.ui.zviews.vt", "k"));
        hits.add(dispatch("com.zing.zalo.other.Foo", "k"));
        hits.add(dispatch(DexKitWebviewFingerprint.OWNER_WEB_VIEW, "k"));
        DexMatch<String> resolution =
                DexKitWebviewFingerprint.evaluateCompanion(hits, INTERFACES);
        assertEquals("resolved", resolution.status());
        assertEquals("com.zing.zalo.ui.zviews.vt", resolution.get());
    }

    @Test
    public void companionAmbiguousAcrossOwners() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(dispatch("com.zing.zalo.ui.zviews.vt", "k"));
        hits.add(dispatch("com.zing.zalo.ui.zviews.xt", "k"));
        DexMatch<String> resolution =
                DexKitWebviewFingerprint.evaluateCompanion(hits, INTERFACES);
        assertFalse("resolved".equals(resolution.status()));
    }

    @Test
    public void companionFieldResolvesTheStableViewCompanion() {
        // 261102901: ZaloWebView.Companion is e3w, and two owners carry a dispatch shape,
        // so the global scan alone is ambiguous while the stable field is exact.
        List<DexMethod> hits = new ArrayList<>();
        hits.add(dispatch("e3w", "g"));
        hits.add(dispatch("other.Companion", "k"));
        assertFalse("resolved".equals(DexKitWebviewFingerprint.evaluateCompanion(
                hits, INTERFACES).status()));
        DexMatch<String> field =
                DexKitWebviewFingerprint.evaluateCompanionField(
                        "e3w", hits, INTERFACES);
        assertEquals("resolved", field.status());
        assertEquals("e3w", field.get());
    }

    @Test
    public void companionFieldFailsClosedWithoutEvidence() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(dispatch("e3w", "g"));
        assertEquals("no_companion_field", DexKitWebviewFingerprint.evaluateCompanionField(
                "", hits, INTERFACES).status());
        assertEquals("companion_self", DexKitWebviewFingerprint.evaluateCompanionField(
                DexKitWebviewFingerprint.OWNER_WEB_VIEW, hits, INTERFACES).status());
        assertEquals("no_dispatch_on_companion",
                DexKitWebviewFingerprint.evaluateCompanionField(
                        "e3w", new ArrayList<DexMethod>(), INTERFACES).status());
        List<DexMethod> doubled = new ArrayList<>();
        doubled.add(dispatch("e3w", "g"));
        doubled.add(dispatch("e3w", "h"));
        assertEquals("ambiguous_dispatch_on_companion",
                DexKitWebviewFingerprint.evaluateCompanionField(
                        "e3w", doubled, INTERFACES).status());
    }

    @Test
    public void dispatchResolvesOnKnownCompanion() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(dispatch("com.zing.zalo.ui.zviews.vt", "k"));
        DexMatch<String> resolution =
                DexKitWebviewFingerprint.evaluateDispatch("com.zing.zalo.ui.zviews.vt",
                        hits, INTERFACES);
        assertEquals("resolved", resolution.status());
        assertEquals("k", resolution.get());
    }

    @Test
    public void dispatchWithoutCompanionStaysUnavailable() {
        List<DexMethod> hits = new ArrayList<>();
        hits.add(dispatch("com.zing.zalo.ui.zviews.vt", "k"));
        DexMatch<String> resolution =
                DexKitWebviewFingerprint.evaluateDispatch("", hits, INTERFACES);
        assertFalse("resolved".equals(resolution.status()));
    }

    @Test
    public void dispatchShapeRequiresInterfacesAtBothEnds() {
        DexMethod plain = new DexMethod(
                "com.zing.zalo.ui.zviews.vt", "k", "void",
                Arrays.asList("java.lang.Object", "java.lang.String", "android.os.Bundle",
                        "boolean", "int", "java.lang.Object"),
                true);
        assertFalse(DexKitWebviewFingerprint.isDispatchShape(plain, INTERFACES));
    }

    private DexMethod redirect(String name) {
        return new DexMethod(
                DexKitWebviewFingerprint.OWNER_WEB_VIEW, name, "android.net.Uri",
                Arrays.asList("android.net.Uri"), true);
    }

    private DexMethod dispatch(String owner, String name) {
        return new DexMethod(owner, name, "void",
                Arrays.asList("com.zing.zalo.SomeCallback", "java.lang.String",
                        "android.os.Bundle", "boolean", "int", "com.zing.zalo.OtherCallback"),
                true);
    }
}
