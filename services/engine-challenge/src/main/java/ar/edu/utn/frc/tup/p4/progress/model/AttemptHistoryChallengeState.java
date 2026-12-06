package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;

/**
 * Normalized per-challenge state for attempt history evaluations.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public enum AttemptHistoryChallengeState {
    /** Challenge completed and approved. */
    PASSED("passed"),
    /** Challenge completed with failure. */
    FAILED("failed"),
    /** Challenge has attempts pending correction. */
    PENDING_CORRECTION("pendingCorrection"),
    /** Challenge has an attempt currently in progress. */
    IN_PROGRESS("inProgress"),
    /** Challenge has not been started yet. */
    NOT_STARTED("notStarted");

    /** Wire representation. */
    private final String value;

    AttemptHistoryChallengeState(String wire) {
        this.value = wire;
    }

    /**
     * Wire representation of this challenge state.
     *
     * @return string value
     */
    public String wireValue() {
        return value;
    }

    /**
     * Evaluates challenge state in priority order matching the frontend grade cell state.
     *
     * @param grade challenge grade evaluated for the student
     * @return evaluated state
     */
    public static AttemptHistoryChallengeState evaluate(ChallengeGrade grade) {
        if (grade.pendingCorrection()) {
            return PENDING_CORRECTION;
        }
        if (grade.verdict() == AcademicResultStatus.PASSED || grade.status() == ChallengeProgressStatus.COMPLETED) {
            return PASSED;
        }
        if (grade.verdict() == AcademicResultStatus.FAILED || grade.status() == ChallengeProgressStatus.FAILED) {
            return FAILED;
        }
        if (grade.status() == ChallengeProgressStatus.IN_PROGRESS) {
            return IN_PROGRESS;
        }
        return NOT_STARTED;
    }

    /**
     * Checks if this challenge state matches the requested filter state.
     *
     * @param filter requested filter state, or null for any
     * @return true when matching
     */
    public boolean matches(AttemptHistoryFilterState filter) {
        if (filter == null) {
            return true;
        }
        return switch (filter) {
            case PASSED -> this == PASSED;
            case FAILED -> this == FAILED;
            case PENDING_CORRECTION -> this == PENDING_CORRECTION;
            case IN_PROGRESS -> this == IN_PROGRESS;
        };
    }
}
