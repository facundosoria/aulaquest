package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

/**
 * Stores the final academic status counts of the archived cohorts.
 */
public interface CohortOutcomeIngestionService {

    /**
     * Stores the counts of an archived cohort, replacing the stored ones:
     * the archive is terminal, so a replay carries the same numbers.
     *
     * @param archived normalized counts, organization already resolved
     */
    void record(CohortArchived archived);
}
