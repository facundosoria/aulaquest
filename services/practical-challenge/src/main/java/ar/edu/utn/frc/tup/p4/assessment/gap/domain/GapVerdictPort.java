package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Projects the state of a sequence gap as {@code GAP_VERDICT} events of the SERVER stream (CON-108,
 * ING-006). Verdicts are appended, never updated: a reconciliation adds a RECONCILED verdict that
 * refers to the earlier UNEXPLAINED one. Implementations run inside the transaction that holds the
 * lock of the session row.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GapVerdictPort {

    /**
     * Appends the UNEXPLAINED verdict of a newly detected sequence gap.
     *
     * @param gap the detected gap
     */
    void projectUnexplained(AssessmentGap gap);

    /**
     * Appends the RECONCILED verdict of a gap whose range was fully recovered. When the gap has no
     * UNEXPLAINED verdict yet (it was found by the sweep), that verdict is appended first so the
     * RECONCILED one always has something to refer to. Projecting the same gap twice appends
     * nothing the second time.
     *
     * @param gap the reconciled gap
     * @param reconciledByBatchId batch whose events recovered the range
     * @param at when the reconciliation was recorded
     */
    void projectReconciled(AssessmentGap gap, UUID reconciledByBatchId, Instant at);
}
