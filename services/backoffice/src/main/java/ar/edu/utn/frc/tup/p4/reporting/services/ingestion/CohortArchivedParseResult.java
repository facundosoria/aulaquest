package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

/**
 * Outcome of reading a {@code COURSE_COHORT_ARCHIVED} payload.
 *
 * @param kind what the payload turned out to be
 * @param cohort the counts to store, only for {@link Kind#WITH_COUNTS}
 * @param reason why it was rejected, only for {@link Kind#INVALID}
 */
public record CohortArchivedParseResult(
        Kind kind, CohortArchived cohort, String reason) {

    /** What a {@code COURSE_COHORT_ARCHIVED} payload can be. */
    public enum Kind {

        /** It carries the final academic status counts, well formed. */
        WITH_COUNTS,

        /** It comes from a Courses version without the counts: no error. */
        WITHOUT_COUNTS,

        /** It is malformed: it goes to the dead letter topic. */
        INVALID
    }

    /**
     * Result of a payload with its counts.
     *
     * @param cohort counts to store
     * @return the result
     */
    public static CohortArchivedParseResult withCounts(CohortArchived cohort) {
        return new CohortArchivedParseResult(Kind.WITH_COUNTS, cohort, null);
    }

    /**
     * Result of an event from before the counts existed.
     *
     * @return the result
     */
    public static CohortArchivedParseResult withoutCounts() {
        return new CohortArchivedParseResult(Kind.WITHOUT_COUNTS, null, null);
    }

    /**
     * Result of a malformed payload.
     *
     * @param reason what is wrong with it
     * @return the result
     */
    public static CohortArchivedParseResult invalid(String reason) {
        return new CohortArchivedParseResult(Kind.INVALID, null, reason);
    }
}
