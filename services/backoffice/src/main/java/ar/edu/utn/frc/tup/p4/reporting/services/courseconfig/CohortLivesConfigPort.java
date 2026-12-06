package ar.edu.utn.frc.tup.p4.reporting.services.courseconfig;

import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;

/**
 * Port to the effective PAR-12 of a cohort (HU24). The cohort configuration
 * is owned by course-service (T02); the global PAR-12 is the fallback.
 */
public interface CohortLivesConfigPort {

    /**
     * Resolves the lives capacity of a cohort. It never fails: when T02 is
     * off or does not answer a valid PAR-12, the global one is used.
     *
     * @param cohortId cohort (course) identifier
     * @return the lives capacity and where it was read from, never null
     */
    CohortLivesConfigDto resolve(String cohortId);
}
