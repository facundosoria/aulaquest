package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;

/**
 * Selection strategy for the attempt that determines a challenge's counted score (G09-HU41).
 */
@SuppressWarnings("PMD.CommentSize")
public enum CountedAttemptRule {
    /** Selects the attempt with the highest effective score. */
    BEST,
    /** Selects the chronologically last finished attempt. */
    LAST,
    /** Selects the first attempt that attained an approved verdict. */
    FIRST_PASSED;

    /**
     * Resolves the selection strategy from the configured {@link CountedAttempt} value.
     * Defaults to {@link #BEST} when the value is {@code null}.
     *
     * @param countedAttempt configured challenge setting, or {@code null}
     * @return matching counted attempt rule, never {@code null}
     */
    public static CountedAttemptRule from(CountedAttempt countedAttempt) {
        if (countedAttempt == null) {
            return BEST;
        }
        return switch (countedAttempt) {
            case BEST -> BEST;
            case LAST -> LAST;
            case FIRST_PASSED -> FIRST_PASSED;
        };
    }
}
