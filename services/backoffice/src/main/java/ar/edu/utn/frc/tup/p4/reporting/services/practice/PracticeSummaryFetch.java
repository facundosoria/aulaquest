package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.reporting.dtos.practice.PracticeSummaryResponse;

/**
 * Outcome of the read of the attempt summary of one course.
 *
 * @param kind what happened
 * @param attempts the counters, only for {@link Kind#FOUND}
 */
public record PracticeSummaryFetch(Kind kind, PracticeSummaryResponse.Attempts attempts) {

    /** What the read of one course ended in. */
    public enum Kind {

        /** Practicals answered counters that are coherent. */
        FOUND,

        /** The course has no attempts: Practicals explicitly answered NO_DATA. */
        NO_DATA,

        /** This course cannot be read; the next ones may be. */
        SKIP,

        /** The peer would fail every course the same way: stop asking. */
        STOP
    }

    /**
     * The course has coherent counters.
     *
     * @param attempts the counters
     * @return the outcome
     */
    public static PracticeSummaryFetch found(PracticeSummaryResponse.Attempts attempts) {
        return new PracticeSummaryFetch(Kind.FOUND, attempts);
    }

    /**
     * The course has no attempts.
     *
     * @return the outcome
     */
    public static PracticeSummaryFetch noData() {
        return new PracticeSummaryFetch(Kind.NO_DATA, null);
    }

    /**
     * The course cannot be read.
     *
     * @return the outcome
     */
    public static PracticeSummaryFetch skip() {
        return new PracticeSummaryFetch(Kind.SKIP, null);
    }

    /**
     * The peer fails every course the same way.
     *
     * @return the outcome
     */
    public static PracticeSummaryFetch stop() {
        return new PracticeSummaryFetch(Kind.STOP, null);
    }
}
