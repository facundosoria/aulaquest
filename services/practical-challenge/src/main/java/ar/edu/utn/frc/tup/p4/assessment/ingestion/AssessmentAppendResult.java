package ar.edu.utn.frc.tup.p4.assessment.ingestion;

/** Internal append disposition; never added to the signed or HTTP receipt contract.
 * @param receipt stored receipt
 * @param inserted whether this call inserted new evidence
 * @param placement chain placement of new evidence, absent for a duplicate
 */
public record AssessmentAppendResult(AssessmentBatchReceipt receipt, boolean inserted, Placement placement) {
    /** Closed chain placement catalog. */
    public enum Placement {
        /** Continues the accepted head. */
        CONTIGUOUS,
        /** Starts beyond the accepted head. */
        FORWARD_JUMP,
        /** Fills an existing sequence gap. */
        LATE_FILL
    }
}
