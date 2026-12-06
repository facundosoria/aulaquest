package ar.edu.utn.frc.tup.p4.challenges.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;
import java.util.UUID;

/**
 * Read-only view of one publication freeze journal row, safe to use outside its transaction.
 * @param id row identity
 * @param challengeId challenge the freeze belongs to
 * @param operationId idempotency key of the freeze
 * @param status freeze state
 * @param draftRevision Motor digest the freeze was requested for
 * @param publicationId opaque publication identity, null until CONFIRMED
 * @param revision opaque Practical revision, null until CONFIRMED
 * @param identity Practical identity, null until CONFIRMED
 */
@SuppressWarnings("PMD.CommentSize")
public record PublicationJournal(UUID id, UUID challengeId, UUID operationId, PublicationRevisionStatus status,
        String draftRevision, String publicationId, String revision, PracticalIdentity identity) {

    /** Copies a row into a view.
     * @param row journal row
     * @return immutable view
     */
    public static PublicationJournal of(ChallengePublicationRevisionEntity row) {
        PracticalIdentity identity = row.getStatus() == PublicationRevisionStatus.CONFIRMED
                ? new PracticalIdentity(row.getMainSha(), row.getTestsSha(), row.getLedgerVersionId(),
                        row.getCompositionSha256(), row.getEvaluationSha256())
                : null;
        return new PublicationJournal(row.getId(), row.getChallengeId(), row.getOperationId(), row.getStatus(),
                row.getDraftRevision(), row.getPublicationId(), row.getPracticalRevision(), identity);
    }
}
