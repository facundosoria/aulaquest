package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;

/**
 * Best-effort evidence of a rejected batch (ING-013, CON-108). The append is independent of
 * the rejected request: a failure to record it never replaces the rejection response.
 */
@SuppressWarnings("PMD.CommentSize")
public interface AssessmentRejectionEvidencePort {

    /**
     * Appends one BATCH_REJECTED event to the SERVER stream of the authenticated session.
     *
     * @param session authenticated session the request was bound to
     * @param batch rejected batch, possibly malformed
     * @param failure stable rejection category
     */
    void record(AuthenticatedAssessmentSession session, AssessmentBatch batch, AssessmentIngestionFailure failure);
}
