package ar.edu.utn.frc.tup.p4.progress.model;

import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.List;

/**
 * Allowed query filter states for attempt history queries.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public enum AttemptHistoryFilterState {
    /** Challenge completed and approved. */
    PASSED("passed"),
    /** Challenge completed with failure or exhausted retries. */
    FAILED("failed"),
    /** Challenge has attempts awaiting correction or manual grading. */
    PENDING_CORRECTION("pendingCorrection"),
    /** Challenge has an active attempt in progress. */
    IN_PROGRESS("inProgress");

    /** Exact wire representation. */
    private final String value;

    AttemptHistoryFilterState(String wire) {
        this.value = wire;
    }

    /**
     * Wire value for this state.
     *
     * @return the wire string
     */
    public String wireValue() {
        return value;
    }

    /**
     * Resolves a filter state from its wire string, throwing standard validation errors on unknown values.
     *
     * @param input wire representation
     * @return matching enum constant, or null when value is null
     */
    public static AttemptHistoryFilterState fromWire(String input) {
        if (input == null) {
            return null;
        }
        for (AttemptHistoryFilterState state : values()) {
            if (state.value.equals(input)) {
                return state;
            }
        }
        throw ValidationException.notAllowed(
                "State must be one of passed, failed, pendingCorrection, inProgress",
                "state",
                input,
                List.of("passed", "failed", "pendingCorrection", "inProgress"));
    }
}
