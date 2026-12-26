package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared DexKit fingerprint definition for the Zinstant ad-bind pilot.
 *
 * <p>This is the single definition consumed by both offline checks and the on-device resolver.
 * It is deliberately dependency-free (no DexKit, no Android): the runtime adapter converts DexKit
 * {@code MethodData} into {@link MethodHit}, and JVM tests construct hits directly, so the
 * mandatory predicates below are verified without a native library.
 *
 * <p>Pilot anchors (non-recording, low-risk, small dependency set):
 * <ul>
 *   <li>{@code zinstant.ad_bind_method}: void method with 3 parameters, owned by the stable
 *       public view {@code com.zing.zalo.ui.widget.ZinstantAdItemView}.</li>
 *   <li>{@code zinstant.feed_bind_method}: void method with 4 parameters, owned by the stable
 *       public view {@code com.zing.zalo.social.presentation.timeline.components.ads.FeedItemZInstantAds}.</li>
 * </ul>
 *
 * <p>Mandatory predicates (every one must hold; score never compensates):
 * <ol>
 *   <li>The owner equals the stable public view class above. An obfuscated name, a candidate
 *       score, or structural shape alone is never semantic proof.</li>
 *   <li>Return type is {@code void}.</li>
 *   <li>Parameter count is exactly 3 (message) or 4 (feed).</li>
 *   <li>The owner is an {@code android.view.View} subtype with at least one constructor
 *       (the "constructor plus void binding" fingerprint). At runtime this is checked by loading
 *       the stable owner; offline fixtures carry the flag explicitly.</li>
 * </ol>
 *
 * <p>Zero or multiple qualifying candidates stay unavailable.
 *
 * <p>Public because the hook-process preflight ({@code SymbolPreflight}) and resolver live in
 * another package; the definition itself stays a closed vocabulary of constants and predicates.
 */
public final class DexKitZinstantFingerprint {
    /**
     * Revision of the whole scan query set, bound to the cache scope and the mirror
     * budget. Bump whenever the scan gains or changes a family query: a bound cache
     * never rescans, so without a bump new families would never resolve on an
     * already-cached artifact. History: 1 = zinstant/webview/passcode/telemetry,
     * 2 = bottom-tabs state class and method dump, 3 = bottom-tabs scan forensics,
     * 4 = bottom-tabs candidate forensics, 5 = constructor exclusion in shape gates,
     * 6 = calibration values forensics and uniform-state abstention,
     * 7 = order-isomorphism calibration for filtered positions,
     * 8 = inbox normal-item and category queries,
     * 9 = unused (inbox row-anchored uid/flag method queries, superseded),
     * 10 = inbox row uid field via static subtype class relation,
     * 11 = inbox deleted-group store anchored on the table literal,
     * 12 = call callback implementation anchored on the ZRTC base relation,
     * 13 = call peer manager anchored on the PeerJNI predicate invoker,
     * 14 = bottom-tab structural field gate without pinned member letters,
     * 15 = compact October tab state,
     * 16 = sponsored config, story-view serializers, and native Original-photo relationships.
     * 17 = Adtima offline-window and active-view Boolean gates.
     * 18 = dedicated story-ad bind semantic query.
     * 19 = independent Zalo Video ad-view candidates,
     * 20 = combined six-feature query set and both framework adapters.
     * 23 = native emoji reaction send chain anchored on ReactionPickerView#getListener.
     * 33 = chat safety & ergonomics (call confirm, conversation protection guard, quick-message limits).
     */
    public static final int QUERY_REVISION = 34;
    public static final String ANCHOR_AD_BIND = "zinstant.ad_bind_method";
    public static final String ANCHOR_FEED_BIND = "zinstant.feed_bind_method";

    public static final String OWNER_AD_VIEW =
            "com.zing.zalo.ui.widget.ZinstantAdItemView";
    public static final String OWNER_FEED_ADS =
            "com.zing.zalo.social.presentation.timeline.components.ads.FeedItemZInstantAds";

    public static final String RETURN_VOID = "void";
    public static final int AD_PARAM_COUNT = 3;
    public static final int FEED_PARAM_COUNT = 4;

    private DexKitZinstantFingerprint() {
    }

    /**
     * Evaluates one anchor against candidate hits. The owner must also be a live, constructible
     * View, which the caller reads from the host loader.
     */
    public static DexMatch<String> evaluate(String anchor, List<DexMethod> hits, boolean constructibleView) {
        List<String> matches = new ArrayList<>();
        for (DexMethod hit : hits) {
            if (constructibleView && expectedOwner(anchor).equals(hit.owner())
                    && RETURN_VOID.equals(hit.returnType()) && hit.paramCount() == expectedParamCount(anchor)) {
                matches.add(hit.name());
            }
        }
        return DexMatch.unique(matches,
                hits.isEmpty() ? DexMatch.NO_CANDIDATES : DexMatch.NO_QUALIFYING_CANDIDATE,
                DexMatch.AMBIGUOUS_CANDIDATES);
    }

    public static String expectedOwner(String anchor) {
        return ANCHOR_FEED_BIND.equals(anchor) ? OWNER_FEED_ADS : OWNER_AD_VIEW;
    }

    public static int expectedParamCount(String anchor) {
        return ANCHOR_FEED_BIND.equals(anchor) ? FEED_PARAM_COUNT : AD_PARAM_COUNT;
    }
}
