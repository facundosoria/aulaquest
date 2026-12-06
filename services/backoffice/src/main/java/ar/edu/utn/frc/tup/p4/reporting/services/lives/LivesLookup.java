package ar.edu.utn.frc.tup.p4.reporting.services.lives;

/**
 * Answer of accounting-service (T08) for the lives of one student.
 *
 * @param status what T08 answered
 * @param currentLives lives the student has, only when FOUND
 */
public record LivesLookup(LivesLookupStatus status, Integer currentLives) {

    /**
     * A student with an account.
     *
     * @param currentLives lives the student has
     * @return the FOUND answer
     */
    public static LivesLookup found(int currentLives) {
        return new LivesLookup(LivesLookupStatus.FOUND, currentLives);
    }

    /**
     * A student without an account in the cohort.
     *
     * @return the NO_ACCOUNT answer
     */
    public static LivesLookup noAccount() {
        return new LivesLookup(LivesLookupStatus.NO_ACCOUNT, null);
    }

    /**
     * T08 rejected this student only.
     *
     * @return the STUDENT_REJECTED answer
     */
    public static LivesLookup studentRejected() {
        return new LivesLookup(LivesLookupStatus.STUDENT_REJECTED, null);
    }

    /**
     * T08 failed as a service.
     *
     * @return the SERVICE_UNAVAILABLE answer
     */
    public static LivesLookup serviceUnavailable() {
        return new LivesLookup(LivesLookupStatus.SERVICE_UNAVAILABLE, null);
    }
}
