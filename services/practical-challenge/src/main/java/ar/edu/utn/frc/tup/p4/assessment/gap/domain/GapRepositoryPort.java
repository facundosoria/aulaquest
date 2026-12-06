package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Append-only store of gaps and their reconciliations (ING-006). Implementations never update nor
 * delete a stored row.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GapRepositoryPort {

    /**
     * Records a gap unless the same gap was already recorded: the same seq range of a session, or
     * the same silence (same last signal) of a session.
     *
     * @param gap detection fact to record
     * @return true when the gap was new and is now stored
     */
    boolean recordIfAbsent(AssessmentGap gap);

    /**
     * Finds one gap.
     *
     * @param gapId gap identifier
     * @return the stored gap, if any
     */
    Optional<AssessmentGap> findById(UUID gapId);

    /**
     * Lists the gaps of a session with their derived status, oldest detection first.
     *
     * @param sessionId session identifier
     * @return the gaps, empty when there are none
     */
    List<TrackedGap> findBySession(UUID sessionId);

    /**
     * Appends a reconciliation. When the same batch was already reconciled against the same gap,
     * nothing is written and the first reconciliation is returned.
     *
     * @param reconciliation verdict to append
     * @return the stored reconciliation for that gap and batch
     */
    GapReconciliation appendReconciliation(GapReconciliation reconciliation);

    /**
     * Lists the reconciliations of a gap, oldest first.
     *
     * @param gapId gap identifier
     * @return the reconciliations, empty when there are none
     */
    List<GapReconciliation> findReconciliations(UUID gapId);
}
