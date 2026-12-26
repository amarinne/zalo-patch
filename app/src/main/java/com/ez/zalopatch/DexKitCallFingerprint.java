package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.List;

/**
 * DexKit fingerprint for the ZRTC call callback implementation.
 *
 * <p>Zalo registers a concrete {@code CallCallback} subclass with the native peer, and that
 * subclass overrides every lifecycle method. Hooking the stable base class therefore
 * installs hooks that never receive a call: on 260901903 the implementation is
 * {@code lb2.q1}, and the mapped letter ({@code l92.z1}) is gone from the APK. The stable
 * anchor is the class relation, not a name: the unique subclass of
 * {@code com.vng.zing.vn.zrtc.CallCallback} that overrides at least one observed callback.
 */
public final class DexKitCallFingerprint {

    /** Stable ZRTC callback base; its name survives because the native layer needs it. */
    public static final String CALLBACK_BASE = "com.vng.zing.vn.zrtc.CallCallback";

    public static final String ANCHOR_CALLBACK_CLASS = "symbols.call_recording.callback_class";

    private DexKitCallFingerprint() {
    }

    /** One candidate subclass, with the observed callbacks it declares. */
    public record Candidate(String className, List<String> overriddenCallbacks) {
    }

    /**
     * Picks the unique subclass that overrides at least one observed callback. Zero or
     * several matching candidates stay unavailable: with more than one implementation the
     * relation no longer identifies the registered callback.
     */
    public static DexMatch<String> evaluate(List<Candidate> candidates) {
        List<String> matching = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (!candidate.overriddenCallbacks().isEmpty()) matching.add(candidate.className());
        }
        return DexMatch.unique(matching,
                candidates.isEmpty() ? "no_callback_subclass" : "no_overriding_subclass",
                "ambiguous_callback_subclass");
    }
}
