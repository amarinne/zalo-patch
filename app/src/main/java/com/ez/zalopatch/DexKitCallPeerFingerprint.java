package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.List;

/**
 * DexKit fingerprint for the ZRTC active-peer manager.
 *
 * <p>The recorder needs the native peer handle, which lives in Java state:
 * a singleton manager holds a container object whose single {@code long} field is the
 * handle, and one of the manager's methods passes that long to a {@code PeerJNI} call.
 * On 260901903 that is {@code lj.a} (accessor {@code a}, container {@code a}, handle
 * {@code e}) — the same field letters as the 260802903 profile, only the manager class
 * moved from {@code zh.a}. The anchor is the class relation: the class that invokes
 * {@code PeerJNI.zrtc_peer_is_in_call} and holds a single-long container.
 */
public final class DexKitCallPeerFingerprint {

    /** Stable ZRTC peer entry the manager calls with the handle. */
    public static final String PEER_JNI_CLASS = "com.vng.zing.vn.zrtc.PeerJNI";

    public static final String PEER_PREDICATE_METHOD = "zrtc_peer_is_in_call";

    public static final String ANCHOR_MANAGER_CLASS = "symbols.call_recording.peer_manager_class";

    public static final String ANCHOR_ACCESSOR = "symbols.call_recording.peer_manager_instance_method";

    public static final String ANCHOR_CONTAINER = "symbols.call_recording.peer_container_field";

    public static final String ANCHOR_HANDLE = "symbols.call_recording.peer_handle_field";

    private DexKitCallPeerFingerprint() {
    }

    /** One candidate manager, with the shapes read live from the loader. */
    public record Candidate(String className, String accessor, String containerField, String handleField) {
        boolean complete() {
            return !accessor.isEmpty() && !containerField.isEmpty() && !handleField.isEmpty();
        }
    }

    /**
     * Picks the unique candidate carrying a complete quadruple. Zero or several matching
     * candidates stay unavailable: the peer handle must be unambiguous.
     */
    public static DexMatch<Candidate> evaluate(List<Candidate> candidates) {
        List<Candidate> matching = new ArrayList<>(candidates);
        matching.removeIf(candidate -> !candidate.complete());
        return DexMatch.unique(matching,
                candidates.isEmpty() ? "no_peer_manager" : "no_peer_handle_shape", "ambiguous_peer_manager");
    }
}
