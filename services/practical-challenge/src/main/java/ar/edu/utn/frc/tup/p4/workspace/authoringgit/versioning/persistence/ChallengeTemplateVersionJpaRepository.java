package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionState;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repository of the template write journal.
 */
public interface ChallengeTemplateVersionJpaRepository
        extends JpaRepository<ChallengeTemplateVersionEntity, UUID> {

    /**
     * Locks one journal row for its state transition.
     * @param id version id
     * @return the locked row, if present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from ChallengeTemplateVersionEntity v where v.id = :id")
    Optional<ChallengeTemplateVersionEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Finds the operation of a challenge by its idempotency key.
     * @param challengeId challenge id
     * @param operationId operation id
     * @return the journal row, if present
     */
    Optional<ChallengeTemplateVersionEntity> findByChallengeIdAndOperationId(String challengeId, String operationId);

    /**
     * Finds the single pending operation of a challenge.
     * @param challengeId challenge id
     * @param state the pending state
     * @return the pending row, if present
     */
    Optional<ChallengeTemplateVersionEntity> findFirstByChallengeIdAndState(String challengeId,
            TemplateVersionState state);

    /**
     * Reads the newest versions that describe an actual remote map.
     * @param challengeId challenge id
     * @param states accepted and partial states
     * @param page the first result
     * @return the newest actual version, if present
     */
    List<ChallengeTemplateVersionEntity> findByChallengeIdAndStateInOrderBySequenceNumberDesc(String challengeId,
            Collection<TemplateVersionState> states, Pageable page);

    /**
     * Reads the version history, newest first.
     * @param challengeId challenge id
     * @param page the first page
     * @return the versions
     */
    List<ChallengeTemplateVersionEntity> findByChallengeIdOrderBySequenceNumberDescCreatedAtDesc(String challengeId,
            Pageable page);

    /**
     * Lists expired pending rows for the bounded recovery sweep.
     * @param state the pending state
     * @param now the instant compared with the lease
     * @param page the bounded page
     * @return the expired pending rows
     */
    List<ChallengeTemplateVersionEntity> findByStateAndLeaseExpiresAtBeforeOrderByLeaseExpiresAtAsc(
            TemplateVersionState state, Instant now, Pageable page);

    /**
     * Assigns the next per-challenge sequence under the pending row lock.
     * @param challengeId challenge id
     * @return the greatest sequence assigned to the challenge, or null
     */
    @Query("select max(v.sequenceNumber) from ChallengeTemplateVersionEntity v where v.challengeId = :challengeId")
    Long maxSequence(@Param("challengeId") String challengeId);
}
