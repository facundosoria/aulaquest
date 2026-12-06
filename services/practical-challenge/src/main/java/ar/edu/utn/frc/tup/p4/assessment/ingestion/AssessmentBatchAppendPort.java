package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;

/** Atomic persistence port for verified client batches. */
public interface AssessmentBatchAppendPort {

    /**
     * Appends a batch or returns the receipt for an identical retry.
     * Implementations serialize session writes and reject conflicts and replays.
     *
     * @param session authenticated session context
     * @param batch verified batch
     * @return durable server receipt
     */
    default AssessmentBatchReceipt appendVerified(AuthenticatedAssessmentSession session, AssessmentBatch batch) {
        return appendWithDisposition(session, batch).receipt();
    }

    /**
     * Appends evidence with its disposition; the wire receipt remains unchanged.
     * Callers must observe completion: an enclosing transaction may roll back.
     * @param session authenticated context
     * @param batch verified batch
     * @return receipt and actual insertion disposition
     */
    AssessmentAppendResult appendWithDisposition(AuthenticatedAssessmentSession session, AssessmentBatch batch);
}
