package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Shared DexKit fingerprint definition for the WebView-externalize family.
 *
 * <p>Anchors:
 * <ul>
 *   <li>{@code webview.redirect_transform_method}: static {@code (Uri)->Uri} on the
 *       stable view {@code com.zing.zalo.ui.zviews.ZaloWebView}, exactly one.</li>
 *   <li>{@code webview.companion_class}: a class under
 *       {@code com.zing.zalo.ui.zviews} (excluding the view itself) owning exactly one
 *       dispatch-shaped method; exactly one such class.</li>
 *   <li>{@code webview.open_dispatch_method}: static {@code void} with six parameters
 *       {@code (interface, String, Bundle, boolean, int, interface)} on the resolved
 *       companion; exactly one. Interface positions are checked at runtime by loading
 *       the parameter types; middle positions by exact type name.</li>
 * </ul>
 *
 * <p>Zero or multiple qualifying candidates stay unavailable.
 */
public final class DexKitWebviewFingerprint {
    public static final String ANCHOR_REDIRECT = "symbols.webview.redirect_transform_method";
    public static final String ANCHOR_COMPANION = "symbols.webview.companion_class";
    public static final String ANCHOR_DISPATCH = "symbols.webview.open_dispatch_method";

    public static final String OWNER_WEB_VIEW = "com.zing.zalo.ui.zviews.ZaloWebView";
    public static final String OWNER_PACKAGE = "com.zing.zalo.ui.zviews.";

    public static final String TYPE_URI = "android.net.Uri";
    public static final String TYPE_VOID = "void";
    public static final String TYPE_STRING = "java.lang.String";
    public static final String TYPE_BUNDLE = "android.os.Bundle";
    public static final String TYPE_BOOLEAN = "boolean";
    public static final String TYPE_INT = "int";

    private DexKitWebviewFingerprint() {
    }

    /** Evaluates the redirect anchor against candidate hits. */
    public static DexMatch<String> evaluateRedirect(List<DexMethod> hits) {
        List<String> matches = new ArrayList<>();
        for (DexMethod hit : hits) {
            if (OWNER_WEB_VIEW.equals(hit.owner()) && hit.hasShape(true, TYPE_URI, TYPE_URI)) {
                matches.add(hit.name());
            }
        }
        return DexMatch.unique(matches, noneStatus(hits), DexMatch.AMBIGUOUS_CANDIDATES);
    }

    /** True when the hit has the dispatch method shape (owner checked separately). */
    public static boolean isDispatchShape(DexMethod hit, Predicate<String> isInterface) {
        return hit.isStatic() && TYPE_VOID.equals(hit.returnType()) && hit.paramCount() == 6
                && hit.paramTypes().subList(1, 5).equals(
                        List.of(TYPE_STRING, TYPE_BUNDLE, TYPE_BOOLEAN, TYPE_INT))
                && isInterface.test(hit.paramTypes().get(0)) && isInterface.test(hit.paramTypes().get(5));
    }

    /**
     * Evaluates the companion anchor from the stable view's {@code Companion} field type:
     * the field is the version-independent link (261102901 {@code e3w}, 261101901
     * {@code etv}), and the companion must own exactly one dispatch-shaped method.
     */
    public static DexMatch<String> evaluateCompanionField(String companion, List<DexMethod> hits,
                                                          Predicate<String> isInterface) {
        if (companion.isEmpty()) return DexMatch.none("no_companion_field");
        if (OWNER_WEB_VIEW.equals(companion)) return DexMatch.none("companion_self");
        List<String> owners = new ArrayList<>();
        for (DexMethod hit : hits) {
            if (companion.equals(hit.owner()) && isDispatchShape(hit, isInterface)) owners.add(companion);
        }
        return DexMatch.unique(owners, "no_dispatch_on_companion", "ambiguous_dispatch_on_companion");
    }

    /**
     * Evaluates the companion anchor: groups dispatch-shaped hits by owner package
     * class, keeps owners with exactly one such method, and requires exactly one
     * owner globally.
     */
    public static DexMatch<String> evaluateCompanion(List<DexMethod> hits, Predicate<String> isInterface) {
        Map<String, Set<String>> byOwner = new LinkedHashMap<>();
        for (DexMethod hit : hits) {
            if (hit.owner().startsWith(OWNER_PACKAGE) && !OWNER_WEB_VIEW.equals(hit.owner())
                    && isDispatchShape(hit, isInterface)) {
                byOwner.computeIfAbsent(hit.owner(), ignored -> new LinkedHashSet<>()).add(hit.name());
            }
        }
        List<String> matches = new ArrayList<>();
        byOwner.forEach((owner, methods) -> {
            if (methods.size() == 1) matches.add(owner);
        });
        return DexMatch.unique(matches, noneStatus(byOwner.keySet()), DexMatch.AMBIGUOUS_CANDIDATES);
    }

    /**
     * Evaluates the dispatch anchor once the companion is known: exactly one
     * dispatch-shaped method on that owner.
     */
    public static DexMatch<String> evaluateDispatch(String companion, List<DexMethod> hits,
                                                    Predicate<String> isInterface) {
        List<String> owned = new ArrayList<>();
        List<String> matches = new ArrayList<>();
        for (DexMethod hit : hits) {
            if (companion.isEmpty() || !companion.equals(hit.owner())) continue;
            owned.add(hit.name());
            if (isDispatchShape(hit, isInterface)) matches.add(hit.name());
        }
        return DexMatch.unique(matches, noneStatus(owned), DexMatch.AMBIGUOUS_CANDIDATES);
    }

    private static String noneStatus(Collection<?> candidates) {
        return candidates.isEmpty() ? DexMatch.NO_CANDIDATES : DexMatch.NO_QUALIFYING_CANDIDATE;
    }
}
