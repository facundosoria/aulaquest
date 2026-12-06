package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Reads and writes the publication freeze journal. */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengePublicationRevisionRepository
        extends JpaRepository<ChallengePublicationRevisionEntity, UUID> {

    /** Finds a freeze by its idempotency identity.
     * @param operationId freeze request identity
     * @return matching row, when present
     */
    Optional<ChallengePublicationRevisionEntity> findByOperationId(UUID operationId);

    /** Lists a challenge's rows for one draft digest in the given states; V90 keeps at most one live row.
     * @param challengeId challenge identity
     * @param draftRevision draft digest
     * @param statuses states to match
     * @return matching rows
     */
    List<ChallengePublicationRevisionEntity> findByChallengeIdAndDraftRevisionAndStatusIn(
            UUID challengeId, String draftRevision, Collection<PublicationRevisionStatus> statuses);

    /** Finds the row the challenge was published with.
     * @param challengeId challenge identity
     * @return pinned row, when the challenge was published through the journal
     */
    Optional<ChallengePublicationRevisionEntity> findByChallengeIdAndPublishedAtIsNotNull(UUID challengeId);

    /** Lists a challenge's rows in the given states.
     * @param challengeId challenge identity
     * @param statuses states to match
     * @return matching rows
     */
    List<ChallengePublicationRevisionEntity> findByChallengeIdAndStatusIn(
            UUID challengeId, Collection<PublicationRevisionStatus> statuses);

    /** Compare-and-set from FROZEN_PENDING to a terminal state; a row in any other state is untouched.
     * @param id row identity
     * @param status terminal state to record
     * @return 1 when the row was still pending and changed, 0 otherwise
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE ChallengePublicationRevisionEntity r SET r.status = :status WHERE r.id = :id "
            + "AND r.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus.FROZEN_PENDING")
    int closePending(@Param("id") UUID id, @Param("status") PublicationRevisionStatus status);

    /** Compare-and-set from FROZEN_PENDING to CONFIRMED, recording the Practical identity in one statement.
     * @param id row identity
     * @param confirmation identity and time to record
     * @return 1 when the row was still pending and is now confirmed, 0 otherwise
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE ChallengePublicationRevisionEntity r SET "
            + "r.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus.CONFIRMED, "
            + "r.publicationId = :#{#c.publicationId()}, r.practicalRevision = :#{#c.revision()}, "
            + "r.mainSha = :#{#c.mainSha()}, r.testsSha = :#{#c.testsSha()}, "
            + "r.ledgerVersionId = :#{#c.ledgerVersionId()}, "
            + "r.compositionSha256 = :#{#c.compositionSha256()}, "
            + "r.evaluationSha256 = :#{#c.evaluationSha256()}, "
            + "r.confirmedAt = :#{#c.at()} WHERE r.id = :id AND r.status = "
            + "ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus.FROZEN_PENDING")
    int confirmPending(@Param("id") UUID id, @Param("c") Confirmation confirmation);

    /** Releases the pin of a challenge's previous publication, before the next revision takes it (V90 keeps one).
     * @param id row identity
     * @return 1 when the row was pinned and is now released, 0 otherwise
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE ChallengePublicationRevisionEntity r SET r.publishedAt = NULL WHERE r.id = :id "
            + "AND r.publishedAt IS NOT NULL")
    int unpin(@Param("id") UUID id);

    /** Pins a confirmed revision as the publication new attempts open on.
     * @param id row identity
     * @param at pin time
     * @return 1 when the confirmed row was pinned, 0 otherwise
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE ChallengePublicationRevisionEntity r SET r.publishedAt = :at WHERE r.id = :id "
            + "AND r.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus.CONFIRMED")
    int pin(@Param("id") UUID id, @Param("at") LocalDateTime at);

    /** What a confirmation records, grouped so the compare-and-set takes one parameter.
     * @param publicationId opaque publication identity
     * @param revision opaque Practical revision
     * @param mainSha Practical main commit
     * @param testsSha Practical tests commit
     * @param ledgerVersionId finalized ledger version
     * @param compositionSha256 composition document hash
     * @param evaluationSha256 private evaluation hash
     * @param at confirmation time
     */
    record Confirmation(String publicationId, String revision, String mainSha, String testsSha,
            UUID ledgerVersionId, String compositionSha256, String evaluationSha256, LocalDateTime at) {
    }
}
