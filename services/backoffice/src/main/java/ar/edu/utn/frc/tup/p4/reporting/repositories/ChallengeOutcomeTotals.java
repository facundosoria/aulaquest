package ar.edu.utn.frc.tup.p4.reporting.repositories;

/**
 * Challenges passed and failed, added up over every enrollment in scope.
 */
public interface ChallengeOutcomeTotals {

    /**
     * Challenges passed.
     *
     * @return the total, or null when there are no enrollments
     */
    Long getPassed();

    /**
     * Challenges failed.
     *
     * @return the total, or null when there are no enrollments
     */
    Long getFailed();
}
