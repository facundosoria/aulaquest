package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import java.util.List;
import java.util.Optional;

/**
 * Shared compare-and-swap coordinator of every authored template write, used by
 * web authoring and by the teacher Smart HTTP Git proxy.
 *
 * <p>The contract is deliberately small: a caller acquires the exclusive guard
 * of a challenge, reads the full upstream branch map <em>after</em> acquiring it,
 * journals the intention, renews before the external HTTP call, performs the
 * write, and only reports success after {@link #complete} committed. No
 * database transaction is held across the external call.
 *
 * <p>An unknown upstream outcome must be left pending. It keeps blocking every
 * other write of the challenge until recovery can prove the candidate map was
 * applied; expiry of the lease is diagnostic and never permission to steal it.
 */
@SuppressWarnings("PMD.CommentSize")
public interface TemplateWriteCoordinator {

    /**
     * Acquires the exclusive write guard of a challenge.
     * @param challengeId challenge to write
     * @param operationId idempotency key of the operation
     * @param source origin of the write
     * @return the acquired lease
     * @throws TemplateWriteBusyException when another live write holds the guard,
     *         the same operation already completed, or an expired pending write
     *         still cannot be reconciled safely
     * @throws TemplateWriteRecoveryException when an expired pending write exists
     *         but its upstream state cannot be read
     */
    TemplateWriteLease acquire(String challengeId, String operationId, TemplateVersionSource source);

    /**
     * Looks up the stored result of an operation id that already finished, so a repeated request is answered
     * without writing again.
     * @param challengeId challenge the operation belongs to
     * @param operationId idempotency key of the operation
     * @param payloadHash digest of the repeated request
     * @return the stored result of an accepted or partial operation, empty when the operation never ran, failed
     *         or its lease expired (the normal acquisition path then decides)
     * @throws TemplateOperationInFlightException when the operation is still running
     * @throws TemplateOperationPayloadMismatchException when the finished operation had another payload
     */
    default Optional<TemplateOperationResult> replay(String challengeId, String operationId, String payloadHash) {
        return Optional.empty();
    }

    /**
     * Journals the observed base and the intended changes before any upstream write.
     * @param lease the acquired lease
     * @param intent the full observation and the journaled changes
     * @return the baseline and the known expected map
     * @throws TemplateRefConflictException when a touched ref does not match the
     *         observed map, the observation is stale or the lease is not live
     */
    TemplateWritePlan plan(TemplateWriteLease lease, TemplateWriteIntent intent);

    /**
     * Renews the lease before an external call.
     * @param lease the lease to renew
     * @return the lease with its new expiry
     * @throws TemplateWriteBusyException when the token no longer owns the row
     */
    TemplateWriteLease renew(TemplateWriteLease lease);

    /**
     * Records the commit object prepared for one web ref before that ref is updated.
     * @param lease the live lease
     * @param refName full branch ref name
     * @param candidateSha the prepared immutable commit sha
     * @return the lease
     * @throws TemplateRefConflictException when the ref is not a CONTENT change of this operation
     */
    TemplateWriteLease recordCandidate(TemplateWriteLease lease, String refName, String candidateSha);

    /**
     * Finalizes a definitive outcome and moves the read-model scalars in one short
     * transaction. Repeated completion returns the already finalized version.
     * @param lease the lease that performed the write
     * @param completion the complete actual upstream map and certification
     * @return the accepted, partial or failed version
     */
    TemplateVersion complete(TemplateWriteLease lease, TemplateWriteCompletion completion);

    /**
     * Marks a write that definitively applied nothing upstream. Never call it
     * after an unknown transport outcome: that must stay pending for recovery.
     * @param lease the lease that failed before any upstream change
     * @param failureCode stable failure code
     * @return the failed journal row
     */
    TemplateVersion fail(TemplateWriteLease lease, String failureCode);

    /**
     * Privileged reconciliation after an operator proved the previous writer and
     * the upstream repository are quiescent. It records the evidence and
     * finalizes the definitive actual map as accepted, partial or failed,
     * idempotently. It never replays a write.
     * @param lease the stored lease of the pending operation
     * @param completion the fresh complete upstream map
     * @param operatorId the operator that proved quiescence
     * @param reason why quiescence is considered proven
     * @return the finalized version
     */
    TemplateVersion finalizeAfterQuiescence(TemplateWriteLease lease, TemplateWriteCompletion completion,
            String operatorId, String reason);

    /**
     * Finds an operation by its idempotency key.
     * @param challengeId challenge id
     * @param operationId operation id
     * @return the journal row, if present
     */
    Optional<TemplateVersion> find(String challengeId, String operationId);

    /**
     * Reads the version history of a challenge, newest first.
     * @param challengeId challenge id
     * @param limit maximum number of versions
     * @return accepted, partial and baseline versions, newest first
     */
    List<TemplateVersion> history(String challengeId, int limit);

    /**
     * Reads the newest version that describes the actual remote map: accepted or partial.
     * @param challengeId challenge id
     * @return the newest accepted or partial version, if any
     */
    Optional<TemplateVersion> latestAccepted(String challengeId);

    /**
     * Records the baseline of a freshly provisioned template when its ledger has no accepted or partial version
     * yet, so a challenge that became READY without an authored save is not left without a ledger version.
     * An existing accepted or partial version is returned as it is and never duplicated.
     * @param challengeId the challenge that just became READY
     * @param observed the branch map the provisioned template carries; it must name {@code refs/heads/main}
     * @return the newest accepted or partial version after the call; empty when a pending write holds the guard
     *         or the observed map has no main branch
     */
    Optional<TemplateVersion> recordProvisionedBaseline(String challengeId, TemplateRefMap observed);
}
