package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * Reconciles pending writes whose lease expired. The implementation is bounded:
 * it only finalizes an operation when the observed upstream map proves that all
 * of its recorded candidates were applied. It never guesses a failure or a
 * partial map from an old base, and it never replays a write.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TemplateWriteRecovery {

    /**
     * Scans a bounded batch of expired pending writes and reconciles the ones
     * whose full candidate map is observed upstream.
     */
    void reconcileExpired();

    /**
     * Reconciles the pending write of one challenge, if its whole candidate map
     * is observed upstream. A still-unknown write remains pending and keeps
     * blocking new writes; it can only be resolved after proven quiescence.
     * @param challengeId challenge id
     */
    void reconcile(String challengeId);

    /**
     * Privileged manual reconciliation after an operator proved the previous
     * writer and the upstream repository are quiescent. It records the evidence
     * and finalizes the fresh full map as accepted, partial or failed. It is not
     * exposed over HTTP and never replays a write.
     * @param challengeId challenge id
     * @param operationId the exact pending operation
     * @param operatorId the operator that proved quiescence
     * @param reason why quiescence is considered proven
     */
    void reconcileAfterQuiescence(String challengeId, String operationId, String operatorId, String reason);
}
