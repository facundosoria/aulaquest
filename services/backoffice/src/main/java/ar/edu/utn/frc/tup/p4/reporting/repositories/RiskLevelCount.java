package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;

/**
 * Number of enrollments (student in a course) at one risk level.
 */
public interface RiskLevelCount {

    /**
     * Risk level of the enrollments.
     *
     * @return the risk level
     */
    RiskLevel getRiskLevel();

    /**
     * Enrollments at that level.
     *
     * @return the count, at least 1
     */
    long getEnrollments();
}
