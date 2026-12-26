package com.ez.zalopatch;

import java.util.ArrayList;
import java.util.List;

/**
 * DexKit fingerprint for the chat big-file expiry state.
 *
 * <p>Zalo marks large chat files expired through an enum carrying
 * {@code BIG_FILE_EXPIRED} / {@code BIG_FILE_NOT_EXPIRED} and a static classifier
 * method that returns the current state. Keeping an on-device file usable after expiry
 * is a matter of mapping that classifier result back to not-expired, so both anchors
 * must resolve unambiguously.
 */
public final class DexKitMediaFingerprint {

    public static final String STATE_EXPIRED = "BIG_FILE_EXPIRED";

    public static final String STATE_NOT_EXPIRED = "BIG_FILE_NOT_EXPIRED";

    public static final String ANCHOR_STATE_CLASS = "symbols.media.state_class";

    public static final String ANCHOR_CLASSIFIER_CLASS = "symbols.media.state_classifier_class";

    public static final String ANCHOR_CLASSIFIER_METHOD = "symbols.media.state_classifier_method";

    private DexKitMediaFingerprint() {
    }

    /** One candidate enum, with the state names it declares. */
    public record Candidate(String className, List<String> declaredStates) {
    }

    /**
     * Picks the unique candidate declaring both expiry states. Zero or several matching
     * candidates stay unavailable: the classifier rewrite must target exactly one enum.
     */
    public static DexMatch<String> evaluate(List<Candidate> candidates) {
        List<String> matching = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (candidate.declaredStates().containsAll(List.of(STATE_EXPIRED, STATE_NOT_EXPIRED))) {
                matching.add(candidate.className());
            }
        }
        return DexMatch.unique(matching, candidates.isEmpty() ? "no_state_enum" : "no_expiry_states",
                "ambiguous_state_enum");
    }

    /**
     * Picks the unique static classifier reading both expiry states. Zero or several
     * matching candidates stay unavailable: rewriting the wrong method would remap an
     * unrelated state machine.
     */
    public static DexMatch<DexMethod> evaluateClassifier(List<DexMethod> hits, String stateClass) {
        List<DexMethod> candidates = new ArrayList<>(hits);
        candidates.removeIf(hit -> !hit.isStatic() || !hit.named());
        List<DexMethod> matching = new ArrayList<>(candidates);
        matching.removeIf(hit -> !hit.usedFields().containsAll(List.of(
                stateClass + "#" + STATE_EXPIRED, stateClass + "#" + STATE_NOT_EXPIRED)));
        return DexMatch.unique(matching, candidates.isEmpty() ? "no_state_classifier" : "no_expiry_reads",
                "ambiguous_state_classifier");
    }
}
