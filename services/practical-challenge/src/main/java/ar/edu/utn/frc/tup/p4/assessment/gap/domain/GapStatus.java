package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.util.Collection;

/**
 * Derived status of a gap (CON-108 {@code GAP_VERDICT.status}). It is never stored: a gap is
 * {@link #UNEXPLAINED} until a {@link ReconciliationOutcome#RECOVERED} reconciliation exists, so the
 * detection row stays untouched (ING-006, append-only).
 */
@SuppressWarnings("PMD.CommentSize")
public enum GapStatus {

    /** No complete and intact late data explains the gap; it raises a flag (TML-011). */
    UNEXPLAINED,

    /** A late batch filled the whole gap with an intact hash chain; it is only informational. */
    RECONCILED;

    /**
     * Derives the status from the reconciliation outcomes recorded for a gap.
     *
     * @param outcomes every outcome recorded for the gap, in any order
     * @return {@link #RECONCILED} when at least one outcome is RECOVERED, otherwise {@link #UNEXPLAINED}
     */
    public static GapStatus derive(Collection<ReconciliationOutcome> outcomes) {
        return outcomes.contains(ReconciliationOutcome.RECOVERED) ? RECONCILED : UNEXPLAINED;
    }
}
