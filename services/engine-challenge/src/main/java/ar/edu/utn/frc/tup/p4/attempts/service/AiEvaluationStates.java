package ar.edu.utn.frc.tup.p4.attempts.service;

import java.util.List;

/**
 * Tema 07 AI evaluation result vocabulary forwarded by Tema 05.
 *
 * <p>Terminal states carry the attempt's effective AI input: a calculated score feeds PAR-05,
 * while terminal states without a score resolve neutrally and must never be confused with a
 * zero score. {@code SCORE_DEFERRED} only announces ongoing evaluation; it never decides XP.
 */
@SuppressWarnings("PMD.CommentSize")
public final class AiEvaluationStates {

    /** Tutor rubric produced a score. Terminal with score. */
    public static final String SCORE_CALCULATED = "SCORE_CALCULATED";

    /** Tutor rubric produced no evaluation. Terminal without score. */
    public static final String SCORE_NOT_EVALUATED = "SCORE_NOT_EVALUATED";

    /** Evaluation still running under Tema 07 retries. Pending. */
    public static final String SCORE_DEFERRED = "SCORE_DEFERRED";

    /** Tema 07 retries exhausted without a score. Terminal without score. */
    public static final String SCORE_DEFERRED_RETRY_EXHAUSTED = "SCORE_DEFERRED_RETRY_EXHAUSTED";

    /** The four known states, in the order a validation error lists them. */
    public static final List<String> KNOWN = List.of(
            SCORE_CALCULATED, SCORE_NOT_EVALUATED, SCORE_DEFERRED, SCORE_DEFERRED_RETRY_EXHAUSTED);

    private AiEvaluationStates() {
    }

    /**
     * Whether the state closes the AI wait and decides the reward input.
     *
     * @param state source event type
     * @return true for calculated, non-evaluated and exhausted states
     */
    public static boolean isTerminal(String state) {
        return SCORE_CALCULATED.equals(state)
                || SCORE_NOT_EVALUATED.equals(state)
                || SCORE_DEFERRED_RETRY_EXHAUSTED.equals(state);
    }

    /**
     * Whether the state is part of the agreed vocabulary.
     *
     * @param state source event type
     * @return true for the four known states
     */
    public static boolean isKnown(String state) {
        return isTerminal(state) || SCORE_DEFERRED.equals(state);
    }
}
