package ar.edu.utn.frc.tup.p4.assessment.observability;

import java.time.Instant;

/**
 * Read-only population aggregate; no entities, locks, or complete ID lists.
 */
@FunctionalInterface
public interface AssessmentPopulationQuery {
    /** Reads one database-consistent population sample.
     * @param now snapshot observation time
     * @param silentBefore shared liveness cutoff
     * @param overdueBefore configured dispatch observation cutoff
     * @return aggregate snapshot from one database statement
     */
    AssessmentPopulationSnapshot read(Instant now, Instant silentBefore, Instant overdueBefore);
}
