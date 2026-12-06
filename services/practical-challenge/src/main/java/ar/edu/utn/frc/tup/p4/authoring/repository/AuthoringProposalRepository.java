package ar.edu.utn.frc.tup.p4.authoring.repository;

import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalStatus;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.Optional;

/**
 * JPA repository of {@link AuthoringProposalEntity}. The unique operation id
 * guarantees that a retried reconciliation never publishes two proposals for
 * the same LLM request.
 */
public interface AuthoringProposalRepository extends JpaRepository<AuthoringProposalEntity, String> {

    /**
     * Finds a proposal only when it belongs to the professor.
     * @param id the proposal id
     * @param teacherId the professor id
     * @return the proposal, or empty
     */
    Optional<AuthoringProposalEntity> findByIdAndTeacherId(String id, String teacherId);

    /**
     * Loads a proposal under a pessimistic write lock so a decision and an
     * expiry cannot both change its terminal state.
     * @param id the proposal id
     * @return the locked proposal, or empty
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from AuthoringProposalEntity p where p.id = :id")
    Optional<AuthoringProposalEntity> findByIdForUpdate(@Param("id") String id);

    /**
     * Finds the proposal of an operation.
     * @param operationId the operation id
     * @return the proposal, or empty
     */
    Optional<AuthoringProposalEntity> findByOperationId(String operationId);

    /**
     * Current actionable proposal: newest pending wins, id breaks ties.
     * @param teacherId the professor id
     * @param challengeId the challenge id
     * @param status the actionable pending state
     * @param now the instant the review window must still exceed
     * @return the current pending proposal, or empty
     */
    Optional<AuthoringProposalEntity> findFirstByTeacherIdAndChallengeIdAndStatusAndExpiresAtAfterOrderByCreatedAtDescIdDesc(
            String teacherId, String challengeId, AuthoringProposalStatus status, Instant now);

    /**
     * Counts the proposals of a challenge in a state.
     * @param teacherId the professor id
     * @param challengeId the challenge id
     * @param status the state to count
     * @return the number of proposals
     */
    long countByTeacherIdAndChallengeIdAndStatus(String teacherId, String challengeId,
            AuthoringProposalStatus status);

    /**
     * @param teacherId the professor id
     * @param challengeId the challenge id
     * @param pending the pending state
     * @param expired the expired state
     * @param now the instant of the transition
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringProposalEntity p set p.status = :expired, p.updatedAt = :now "
            + "where p.teacherId = :teacherId and p.challengeId = :challengeId "
            + "and p.status = :pending and p.expiresAt < :now")
    void expirePending(@Param("teacherId") String teacherId, @Param("challengeId") String challengeId,
            @Param("pending") AuthoringProposalStatus pending, @Param("expired") AuthoringProposalStatus expired,
            @Param("now") Instant now);

    /**
     * @param id the proposal id
     * @param pending the pending state
     * @param expired the expired state
     * @param now the transition instant
     * @return 1 when the row expired, 0 when it is no longer pending
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringProposalEntity p set p.status = :expired, p.updatedAt = :now "
            + "where p.id = :id and p.status = :pending and p.expiresAt < :now")
    int expireOneIfPending(@Param("id") String id, @Param("pending") AuthoringProposalStatus pending,
            @Param("expired") AuthoringProposalStatus expired, @Param("now") Instant now);
}
