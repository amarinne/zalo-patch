package com.ez.zalopatch;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Shared DexKit fingerprint definition for the Me TabMe-builder family.
 *
 * <p>The builder lives on the stable {@code TabMeView} and returns the settings
 * item list (one parameter, {@code ArrayList}/{@code List} return). Item classes,
 * fields, and integer ids are NOT resolved here: they are derived at runtime from
 * the builder's own products (observed classes plus item-shape duck-typing plus
 * title/description text markers), so a release that renames only the item layer
 * keeps working with zero mapping.
 */
public final class DexKitMeFingerprint {
    public static final String ANCHOR_BUILDER = "symbols.me.current_builder_method";
    public static final String ANCHOR_FULL_ZINSTANT_PREDICATE =
            "symbols.me.full_zinstant_predicate_method";

    public static final String QUERY_BUILDERS = "me.builders";
    public static final String QUERY_FULL_ZINSTANT_PREDICATE = "me.full_zinstant_predicate";

    public static final String OWNER_TAB_ME = "com.zing.zalo.ui.maintab.me.TabMeView";
    public static final String FULL_ZINSTANT_CONFIG_KEY = "features@tabme@fullzins@enable";

    private DexKitMeFingerprint() {
    }

    /** Exactly one list-returning one-parameter method name on the stable owner. */
    public static DexMatch<String> evaluate(List<DexMethod> hits) {
        return uniqueName(hits, 1, Set.of("java.util.ArrayList", "java.util.List"));
    }

    /** The unique zero-arg boolean method on {@code TabMeView} matching the config key query. */
    public static DexMatch<String> evaluateFullZinstantPredicate(List<DexMethod> hits) {
        return uniqueName(hits, 0, Set.of("boolean"));
    }

    private static DexMatch<String> uniqueName(List<DexMethod> hits, int paramCount, Set<String> returns) {
        Set<String> names = new LinkedHashSet<>();
        for (DexMethod hit : hits) {
            if (OWNER_TAB_ME.equals(hit.owner()) && hit.paramCount() == paramCount
                    && returns.contains(DexMethod.normalizeType(hit.returnType()))) {
                names.add(hit.name());
            }
        }
        return DexMatch.unique(names, DexMatch.NO_CANDIDATES, "ambiguous");
    }
}
