package ar.edu.utn.frc.tup.p4.authoring.repository;

import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * JPA repository of {@link AuthoringOperationEntity}. The conditional updates
 * are the fencing of the dispatcher and of the expiry sweep: two workers can
 * never both own the same operation.
 */
@SuppressWarnings("PMD.CommentSize")
public interface AuthoringOperationRepository extends JpaRepository<AuthoringOperationEntity, String> {

    /** Named parameter of the fencing token. */
    String TOKEN_PARAM = "token";

    /** Named parameter of the transition instant. */
    String NOW_PARAM = "now";

    /** Pending dispatch state parameter. */
    String PENDING_PARAM = "pending";

    /** Predicate that fences an update to a live poller token and lease. */
    String POLL_OWNED = "where o.id = :id and o.pollClaimToken = :token "
            + "and o.pollClaimedUntil is not null and o.pollClaimedUntil > :now";

    /** Predicate for a pending dispatch with a live lease and TTL. */
    String DISPATCH_OWNED = "where o.id = :id and o.dispatchClaimToken = :token "
            + "and o.status = ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus.PENDING_DISPATCH "
            + "and o.dispatchClaimedUntil is not null and o.dispatchClaimedUntil > :now and o.expiresAt > :now";

    /** Predicate for expiry, including the TTL boundary. */
    String DISPATCH_OWNED_EXPIRING = "where o.id = :id and o.dispatchClaimToken = :token and o.status = :" + PENDING_PARAM + " "
            + "and o.dispatchClaimedUntil is not null and o.dispatchClaimedUntil > :now";

    /** Clears the poll lease and records the transition instant. */
    String CLEAR_POLL_LEASE = "o.pollClaimToken = null, o.pollClaimedUntil = null, o.updatedAt = :now ";

    /**
     * Finds an operation owned by the professor.
     * @param id the operation id
     * @param teacherId the professor id
     * @return the operation, or empty
     */
    Optional<AuthoringOperationEntity> findByIdAndTeacherId(String id, String teacherId);

    /**
     * Loads an operation under a write lock to serialize reconciliations.
     * @param id the operation id
     * @return the locked operation, or empty
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from AuthoringOperationEntity o where o.id = :id")
    Optional<AuthoringOperationEntity> findByIdForUpdate(@Param("id") String id);

    /**
     * Finds the operation accepted by the LLM under a durable request id.
     * @param remoteRequestId the durable request id returned by the LLM
     * @return the operation, or empty when it is unknown here
     */
    Optional<AuthoringOperationEntity> findByRemoteRequestId(String remoteRequestId);

    /**
     * Finds an operation by idempotency key.
     * @param teacherId the professor id
     * @param challengeId the challenge id
     * @param idempotencyKey the idempotency key sent by the caller
     * @return the existing operation, or empty
     */
    Optional<AuthoringOperationEntity> findByTeacherIdAndChallengeIdAndIdempotencyKey(
            String teacherId, String challengeId, String idempotencyKey);

    /**
     * Counts the operations of a challenge in any of the given states.
     * @param teacherId the professor id
     * @param challengeId the challenge id
     * @param statuses the states to count
     * @return the number of operations
     */
    long countByTeacherIdAndChallengeIdAndStatusIn(String teacherId, String challengeId,
            Collection<AuthoringOperationStatus> statuses);

    /**
     * Lists the dispatchable operations whose lease is free, oldest first.
     * @param status the dispatchable state
     * @param now the instant compared with the schedule and the lease
     * @param page the batch size
     * @return the claimable operations
     */
    @Query("select o from AuthoringOperationEntity o where o.status = :status "
            + "and o.nextDispatchAt <= :now "
            + "and (o.dispatchClaimedUntil is null or o.dispatchClaimedUntil < :now) "
            + "order by o.createdAt asc")
    List<AuthoringOperationEntity> findDueForDispatch(@Param("status") AuthoringOperationStatus status,
            @Param(NOW_PARAM) Instant now, Pageable page);

    /**
     * @param id the operation id
     * @param status the dispatchable state
     * @param now the instant compared with the lease
     * @param leasedUntil the instant the new lease expires
     * @param token the token of the claiming worker
     * @return 1 when the row was claimed, 0 when another worker owns it
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.dispatchAttempts = o.dispatchAttempts + 1, "
            + "o.dispatchClaimToken = :token, o.dispatchClaimedUntil = :leasedUntil, o.updatedAt = :now "
            + "where o.id = :id and o.status = :status "
            + "and (o.dispatchClaimedUntil is null or o.dispatchClaimedUntil < :now)")
    int claimForDispatch(@Param("id") String id, @Param("status") AuthoringOperationStatus status,
            @Param(NOW_PARAM) Instant now, @Param("leasedUntil") Instant leasedUntil, @Param(TOKEN_PARAM) String token);

    /**
     * @param id the operation id
     * @param polled the states a poll may transition
     * @param now the instant compared with the poll lease
     * @param leasedUntil the instant the new poll lease expires
     * @param token the token of the claiming poller
     * @return 1 when the row was claimed, 0 when another poller owns it
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.nextPollAt = :leasedUntil, "
            + "o.pollClaimToken = :token, o.pollClaimedUntil = :leasedUntil, o.updatedAt = :now "
            + "where o.id = :id and o.status in :polled and o.nextPollAt is not null and o.nextPollAt <= :now "
            + "and (o.pollClaimedUntil is null or o.pollClaimedUntil < :now)")
    int claimForPoll(@Param("id") String id, @Param("polled") Collection<AuthoringOperationStatus> polled,
            @Param(NOW_PARAM) Instant now, @Param("leasedUntil") Instant leasedUntil, @Param(TOKEN_PARAM) String token);

    /**
     * Claims an operation for an event, without waiting for its poll.
     * @param id the operation id
     * @param polled the states a settlement may transition
     * @param now the instant compared with the lease
     * @param leasedUntil the instant the new lease expires
     * @param token the fencing token
     * @return 1 when claimed, 0 otherwise
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.nextPollAt = :leasedUntil, "
            + "o.pollClaimToken = :token, o.pollClaimedUntil = :leasedUntil, o.updatedAt = :now "
            + "where o.id = :id and o.status in :polled and o.nextPollAt is not null "
            + "and (o.pollClaimedUntil is null or o.pollClaimedUntil < :now)")
    int claimForEvent(@Param("id") String id, @Param("polled") Collection<AuthoringOperationStatus> polled,
            @Param(NOW_PARAM) Instant now, @Param("leasedUntil") Instant leasedUntil, @Param(TOKEN_PARAM) String token);

    /**
     * Lists the operations waiting for a remote status poll.
     * @param statuses the polled states
     * @param now the instant compared with the next poll
     * @param page the batch size
     * @return the operations due for polling
     */
    @Query("select o from AuthoringOperationEntity o where o.status in :statuses "
            + "and o.nextPollAt is not null and o.nextPollAt <= :now order by o.nextPollAt asc")
    List<AuthoringOperationEntity> findDueForPoll(@Param("statuses") Collection<AuthoringOperationStatus> statuses,
            @Param(NOW_PARAM) Instant now, Pageable page);

    /**
     * @param id the operation id
     * @param token the fencing token of the caller
     * @param requestId the remote request id returned by the authoring service
     * @param nextPollAt the instant of the first remote status poll
     * @param now the transition instant
     * @return 1 when the live dispatch lease still owns the row, 0 otherwise
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.status = "
            + "ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus.ACCEPTED, "
            + "o.remoteRequestId = :requestId, "
            + "o.nextPollAt = :nextPollAt, o.dispatchClaimToken = null, o.dispatchClaimedUntil = null, "
            + "o.pollClaimToken = null, o.pollClaimedUntil = null, o.errorCode = null, o.updatedAt = :now "
            + DISPATCH_OWNED)
    int markAcceptedFenced(@Param("id") String id, @Param(TOKEN_PARAM) String token,
            @Param("requestId") String requestId, @Param("nextPollAt") Instant nextPollAt,
            @Param(NOW_PARAM) Instant now);

    /**
     * @param id the operation id
     * @param token the fencing token of the caller
     * @param nextDispatchAt the instant of the retry
     * @param code the safe failure code
     * @param now the transition instant
     * @return 1 when the live dispatch lease still owns the row, 0 otherwise
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.nextDispatchAt = :nextDispatchAt, o.errorCode = :code, "
            + "o.dispatchClaimToken = null, o.dispatchClaimedUntil = null, o.updatedAt = :now "
            + DISPATCH_OWNED)
    int scheduleDispatchFenced(@Param("id") String id, @Param(TOKEN_PARAM) String token,
            @Param("nextDispatchAt") Instant nextDispatchAt,
            @Param("code") String code, @Param(NOW_PARAM) Instant now);

    /**
     * @param id the operation id
     * @param token the fencing token of the caller
     * @param code the safe failure code
     * @param now the transition instant
     * @return 1 when the live dispatch lease still owns the row, 0 otherwise
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.status = "
            + "ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus.FAILED, "
            + "o.errorCode = :code, o.nextPollAt = null, "
            + "o.dispatchClaimToken = null, o.dispatchClaimedUntil = null, o.pollClaimToken = null, "
            + "o.pollClaimedUntil = null, o.updatedAt = :now "
            + DISPATCH_OWNED)
    int markFailedFenced(@Param("id") String id, @Param(TOKEN_PARAM) String token,
            @Param("code") String code, @Param(NOW_PARAM) Instant now);

    /**
     * @param id the operation id
     * @param token the fencing token of the caller
     * @param pending the dispatchable state the row must still have
     * @param expired the expired state
     * @param now the post-call transition instant
     * @return 1 when the live dispatch lease still owns the row, 0 otherwise
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.status = :expired, o.nextPollAt = null, "
            + "o.dispatchClaimToken = null, o.dispatchClaimedUntil = null, o.pollClaimToken = null, "
            + "o.pollClaimedUntil = null, o.updatedAt = :now "
            + DISPATCH_OWNED_EXPIRING)
    int markExpiredFenced(@Param("id") String id, @Param(TOKEN_PARAM) String token,
            @Param(PENDING_PARAM) AuthoringOperationStatus pending, @Param("expired") AuthoringOperationStatus expired,
            @Param(NOW_PARAM) Instant now);

    /**
     * @param id the operation id
     * @param token the polling fence token
     * @param nextPollAt the next poll instant
     * @param now the transition instant
     * @return 1 when the row still has the live poller lease, 0 otherwise
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.nextPollAt = :nextPollAt, o.pollClaimToken = null, "
            + "o.pollClaimedUntil = null, o.updatedAt = :now "
            + POLL_OWNED)
    int schedulePollIfPolled(@Param("id") String id, @Param(TOKEN_PARAM) String token,
            @Param("nextPollAt") Instant nextPollAt, @Param(NOW_PARAM) Instant now);

    /**
     * @param id the operation id
     * @param token the polling fence token
     * @param generating the generating state
     * @param nextPollAt the next poll instant
     * @param now the transition instant
     * @return 1 when the row still has the live poller lease, 0 otherwise
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.status = :generating, o.nextPollAt = :nextPollAt, "
            + CLEAR_POLL_LEASE
            + POLL_OWNED)
    int markGeneratingIfPolled(@Param("id") String id, @Param(TOKEN_PARAM) String token,
            @Param("generating") AuthoringOperationStatus generating,
            @Param("nextPollAt") Instant nextPollAt, @Param(NOW_PARAM) Instant now);

    /**
     * @param id the operation id
     * @param token the polling fence token
     * @param failed the failed state
     * @param code the safe failure code
     * @param now the transition instant
     * @return 1 when the row still has the live poller lease, 0 otherwise
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.status = :failed, o.errorCode = :code, o.nextPollAt = null, "
            + CLEAR_POLL_LEASE
            + POLL_OWNED)
    int markFailedIfPolled(@Param("id") String id, @Param(TOKEN_PARAM) String token,
            @Param("failed") AuthoringOperationStatus failed, @Param("code") String code, @Param(NOW_PARAM) Instant now);

    /**
     * @param id the operation id
     * @param token the polling fence token
     * @param expired the expired state
     * @param now the transition instant
     * @return 1 when the row still has the live poller lease, 0 otherwise
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.status = :expired, o.nextPollAt = null, "
            + CLEAR_POLL_LEASE
            + POLL_OWNED)
    int markExpiredIfPolled(@Param("id") String id, @Param(TOKEN_PARAM) String token,
            @Param("expired") AuthoringOperationStatus expired, @Param(NOW_PARAM) Instant now);

    /**
     * @param teacherId the professor id
     * @param challengeId the challenge id
     * @param statuses the active states
     * @param expired the expired state
     * @param now the instant of the transition
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthoringOperationEntity o set o.status = :expired, o.errorCode = null, "
            + "o.nextPollAt = null, o.dispatchClaimToken = null, o.dispatchClaimedUntil = null, "
            + CLEAR_POLL_LEASE
            + "where o.teacherId = :teacherId and o.challengeId = :challengeId "
            + "and o.status in :statuses and o.expiresAt < :now")
    void expireActive(@Param("teacherId") String teacherId, @Param("challengeId") String challengeId,
            @Param("statuses") Collection<AuthoringOperationStatus> statuses,
            @Param("expired") AuthoringOperationStatus expired, @Param(NOW_PARAM) Instant now);
}
