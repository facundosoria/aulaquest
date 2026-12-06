package ar.edu.utn.frc.tup.p4.shared.events;

/**
 * English event-type constants published by the challenges service.
 */
public final class ChallengeEventTypes {

    /** Attempt closed with an academic verdict. */
    public static final String CHALLENGE_COMPLETED = "CHALLENGE_COMPLETED";

    /** Attempt closed without a verdict (expired, cancelled, or abandoned). */
    public static final String CHALLENGE_ABORTED = "CHALLENGE_ABORTED";

    /** Attempt reached its time limit and expired. */
    public static final String ATTEMPT_EXPIRED = "ATTEMPT_EXPIRED";

    /**
     * Refresh signal: an attempt changed status or result without a business
     * event. No business effect.
     */
    public static final String ATTEMPT_STATUS_CHANGED = "ATTEMPT_STATUS_CHANGED";

    /** Draft or published challenge transitioned to archived. */
    public static final String CHALLENGE_ARCHIVED = "CHALLENGE_ARCHIVED";

    /** Draft challenge transitioned to published. */
    public static final String CHALLENGE_PUBLISHED = "CHALLENGE_PUBLISHED";

    /** Professor manually published closed attempt results for a node (#614). */
    public static final String CHALLENGE_RESULTS_PUBLISHED = "CHALLENGE_RESULTS_PUBLISHED";

    /** Settled attempt invalidated by staff, asking Accounting to reverse. */
    public static final String CHALLENGE_REVERSED = "CHALLENGE_REVERSED";

    /** Proposed: result changed by a grade revision; stored, not published. */
    public static final String CHALLENGE_RESULT_RECTIFIED = "CHALLENGE_RESULT_RECTIFIED";

    /** Dynamic parameter catalog snapshot declared on startup (#360). */
    public static final String PARAMETER_CATALOG_DECLARED = "PARAMETER_CATALOG_DECLARED";

    private ChallengeEventTypes() {
        // constants only
    }
}
