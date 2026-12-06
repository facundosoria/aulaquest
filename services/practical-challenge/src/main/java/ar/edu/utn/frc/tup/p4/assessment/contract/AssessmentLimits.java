package ar.edu.utn.frc.tup.p4.assessment.contract;

/**
 * Size bounds applied while validating a client batch (CON-204, ING-007).
 *
 * @param maxEvents largest number of events accepted in one batch
 * @param maxEventBytes largest canonical payload accepted per event
 */
public record AssessmentLimits(int maxEvents, long maxEventBytes) {

    /** CON-204 default event count limit. */
    private static final int DEFAULT_MAX_EVENTS = 500;

    /** CON-204 default canonical payload byte limit. */
    private static final long DEFAULT_MAX_EVENT_BYTES = 262_144L;

    /** Smallest accepted bound. */
    private static final int MIN_LIMIT = 1;

    /** Validates the bounds at construction time. */
    public AssessmentLimits {
        if (maxEvents < MIN_LIMIT) {
            throw new IllegalArgumentException("maxEvents must be positive");
        }
        if (maxEventBytes < MIN_LIMIT) {
            throw new IllegalArgumentException("maxEventBytes must be positive");
        }
    }

    /**
     * Gives the CON-204 defaults, used when no configured limits are supplied.
     *
     * @return the default limits
     */
    public static AssessmentLimits defaults() {
        return new AssessmentLimits(DEFAULT_MAX_EVENTS, DEFAULT_MAX_EVENT_BYTES);
    }
}
