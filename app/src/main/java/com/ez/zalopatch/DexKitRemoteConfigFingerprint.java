package com.ez.zalopatch;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolves the shared integer config reader from the two sponsored-placement key sites. */
public final class DexKitRemoteConfigFingerprint {
    public static final String ANCHOR_READER_CLASS =
            "symbols.remote_config.int_reader_class";
    public static final String ANCHOR_READER_METHOD =
            "symbols.remote_config.int_reader_method";

    public static final String QUERY_STORY_CALLERS = "remote_config.story.key_users";
    public static final String QUERY_COMMUNITY_CALLERS = "remote_config.community.key_users";

    public static final String STORY_KEY = "social@story@story_ads@enable";
    public static final String COMMUNITY_KEY = "community.community_ads.enable";
    /** Picker entitlement key read through the same integer reader. */
    public static final String ALLOW_ORIGINAL_KEY =
            "media_picker@pick_quality@allow_send_original_photo";
    /** Out-of-app Stranger Box notification gate read through the same integer reader. */
    public static final String STRANGER_BOX_NOTI_KEY =
            "features@notification_config@out_app_noti@show_for_stranger_box";

    private DexKitRemoteConfigFingerprint() {
    }

    /**
     * No result is usable unless every caller of both key sites shares one exact static
     * {@code (String, int) -> int} reader.
     */
    public static DexMatch<DexMethod> evaluate(List<DexMethod> storyCallers, List<DexMethod> communityCallers) {
        Map<String, DexMethod> shared = readers(storyCallers);
        shared.keySet().retainAll(readers(communityCallers).keySet());
        return DexMatch.unique(shared.values(), "no_shared_reader", "ambiguous_shared_readers");
    }

    /** Runtime guard shared with the hook: only the two exact host keys are in scope. */
    public static boolean isSponsoredPlacementKey(String key) {
        return STORY_KEY.equals(key) || COMMUNITY_KEY.equals(key);
    }

    private static Map<String, DexMethod> readers(List<DexMethod> callers) {
        Map<String, DexMethod> result = null;
        for (DexMethod caller : callers) {
            Map<String, DexMethod> current = new LinkedHashMap<>();
            for (DexMethod callee : caller.invoked()) {
                if (callee.named() && callee.hasShape(true, "int", "java.lang.String", "int")) {
                    current.put(callee.identity(), callee);
                }
            }
            if (result == null) result = current;
            else result.keySet().retainAll(current.keySet());
        }
        return result == null ? new LinkedHashMap<>() : result;
    }
}
