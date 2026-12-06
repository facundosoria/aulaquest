package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;

import java.util.Map;

/**
 * Outcome of one projection transaction.
 *
 * @param projectedEvents events read past the checkpoint
 * @param changedStudents students whose counters changed, true when the
 *     batch created their summary (they were never evaluated)
 * @param hasMore true when the batch was full and more events may be waiting
 */
public record ProjectionBatchResult(int projectedEvents, Map<CohortStudentId, Boolean> changedStudents,
        boolean hasMore) {

    /** Result of a run that found nothing new. */
    public static final ProjectionBatchResult EMPTY = new ProjectionBatchResult(0, Map.of(), false);
}
