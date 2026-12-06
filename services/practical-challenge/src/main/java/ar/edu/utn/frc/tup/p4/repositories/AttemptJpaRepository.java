package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * JPA repository of {@link AttemptEntity}.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface AttemptJpaRepository extends JpaRepository<AttemptEntity, String> {

    /**
     * Finds an attempt and fetches its practical challenge in the same
     * query, so the challenge can be read after the repository transaction
     * has closed.
     * @param id the attempt id
     * @return the attempt with its challenge, or empty when it does not exist
     */
    @Query("select a from AttemptEntity a join fetch a.practicalChallenge where a.id = :id")
    Optional<AttemptEntity> findByIdWithChallenge(@Param("id") String id);

    /**
     * Finds an attempt with its practical challenge and catalog type loaded,
     * so deadline handling can select the correct resolution flow safely.
     * @param id the attempt id
     * @return the attempt with its challenge type, or empty when it does not exist
     */
    @Query("select a from AttemptEntity a join fetch a.practicalChallenge c "
            + "join fetch c.challengeType where a.id = :id")
    Optional<AttemptEntity> findByIdWithChallengeType(@Param("id") String id);

    /**
     * Finds an attempt with its challenge while serializing tutor interactions
     * for that attempt. In particular, this prevents two simultaneous first
     * messages from opening two different provider conversations.
     * @param id the attempt id
     * @return the locked attempt with its challenge, or empty when it does not exist
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AttemptEntity a "
            + "join fetch a.practicalChallenge c "
            + "join fetch c.challengeType ct "
            + "join fetch ct.profile p "
            + "join fetch p.language "
            + "where a.id = :id")
    Optional<AttemptEntity> findByIdWithChallengeForUpdate(@Param("id") String id);

    /**
     * Finds an attempt and fetches the whole chain the sandbox dispatch reads
     * (challenge, type, profile, language) in the same query, so it survives
     * a closed repository transaction (e.g. {@code open-in-view=false}).
     * @param id the attempt id
     * @return the attempt with its full context, or empty when it does not exist
     */
    @Query("select a from AttemptEntity a "
            + "join fetch a.practicalChallenge c "
            + "join fetch c.challengeType ct "
            + "join fetch ct.profile p "
            + "join fetch p.language "
            + "where a.id = :id")
    Optional<AttemptEntity> findByIdWithEvaluationContext(@Param("id") String id);

    /**
     * Finds an attempt while holding a pessimistic write lock on its row, so
     * the check-and-freeze transition run by {@code AttemptFreezeService} is
     * atomic across concurrent callers.
     * @param id the attempt id
     * @return the locked attempt, or empty when it does not exist
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AttemptEntity a where a.id = :id")
    Optional<AttemptEntity> findByIdForUpdate(@Param("id") String id);

    /**
     * Checks an attempt's persisted organization before retrying local asynchronous work.
     * @param id the attempt identifier
     * @param organizationId the expected organization identifier
     * @return true when the attempt and its challenge belong to the expected organization
     */
    @Query("select case when count(a) > 0 then true else false end from AttemptEntity a "
            + "join a.practicalChallenge challenge "
            + "where a.id = :id and a.organizationId = :organizationId "
            + "and challenge.organizationId = :organizationId")
    boolean existsByIdAndOrganizationId(@Param("id") String id, @Param("organizationId") UUID organizationId);

    /**
     * Lists all attempts, from the most recent to the oldest.
     * @return the attempts ordered by creation date descending
     */
    List<AttemptEntity> findAllByOrderByCreationDatetimeDesc();

    /**
     * Lists attempts belonging to one organization.
     * @param organizationId the organization identifier
     * @return attempts ordered by creation date descending
     */
    List<AttemptEntity> findAllByOrganizationIdOrderByCreationDatetimeDesc(UUID organizationId);

    /**
     * Lists the distinct cohorts represented by consistent organization-owned attempts.
     * @param organizationId the caller organization
     * @return candidate cohorts to authorize once each
     */
    @Query("select distinct a.courseCohortId from AttemptEntity a join a.practicalChallenge c "
            + "where a.organizationId = :organizationId and c.organizationId = :organizationId")
    List<String> findDistinctCohortsByOrganizationId(@Param("organizationId") UUID organizationId);

    /**
     * Lists attempts only in the organization and cohorts already authorized for a teacher.
     * @param organizationId the caller organization
     * @param cohortIds the authorized cohorts
     * @return attempts ordered by creation date descending
     */
    @Query("select a from AttemptEntity a join fetch a.practicalChallenge c "
            + "where a.organizationId = :organizationId and c.organizationId = :organizationId "
            + "and a.courseCohortId in :cohortIds order by a.creationDatetime desc")
    List<AttemptEntity> findTeacherAttempts(@Param("organizationId") UUID organizationId,
            @Param("cohortIds") List<String> cohortIds);

    /**
     * Lists the attempts of a student, from the most recent to the oldest.
     * @param studentId the student identifier
     * @return the attempts of the student ordered by creation date descending
     */
    List<AttemptEntity> findAllByStudentIdOrderByCreationDatetimeDesc(String studentId);

    /**
     * Lists one student's attempts inside one organization.
     * @param studentId the student identifier
     * @param organizationId the organization identifier
     * @return attempts ordered by creation date descending
     */
    List<AttemptEntity> findAllByStudentIdAndOrganizationIdOrderByCreationDatetimeDesc(
            String studentId, UUID organizationId);

    /**
     * Lists the ids of the variant rows, among the given ones, on which a student has an attempt
     * that did not end FAILED. Those rows are the ones the student has already seen in the pool.
     * @param studentId the student
     * @param challengeIds the variant row ids to check; must not be empty
     * @param failed the provisioning status of a failed attempt, which does not count
     * @return the distinct ids of the rows with a counted attempt
     */
    @Query("select distinct a.practicalChallenge.id from AttemptEntity a "
            + "where a.studentId = :studentId and a.practicalChallenge.id in :challengeIds "
            + "and a.provisioningStatus <> :failed")
    List<String> findAttemptedChallengeIds(@Param("studentId") String studentId,
            @Param("challengeIds") Collection<String> challengeIds,
            @Param("failed") ProvisioningStatus failed);

    /**
     * Reads the provisioning phase and the failure code of an attempt, nothing
     * else, for the bounded wait of the start.
     * @param id the attempt id
     * @return the projection, or empty when the attempt does not exist
     */
    @Query("select a.provisioningStatus as provisioningStatus, a.provisioningErrorCode as provisioningErrorCode, "
            + "a.provisioningErrorFields as provisioningErrorFields "
            + "from AttemptEntity a where a.id = :id")
    Optional<AttemptProvisioningState> findProvisioningState(@Param("id") String id);

    /**
     * Queues a FAILED provisioning again with a fresh attempt budget, so a replay
     * of the start resumes the work. Only a FAILED row matches.
     * @param id the attempt id
     * @param failed the FAILED status
     * @param provisioning the PROVISIONING status
     * @param now the instant of the transition
     * @return 1 when the row was queued again, 0 when it is not FAILED
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.provisioningStatus = :provisioning, a.provisioningErrorCode = null, "
            + "a.provisioningErrorFields = null, "
            + "a.provisioningAttempts = 0, a.provisioningClaimedUntil = null, a.provisioningClaimToken = null, "
            + "a.provisioningUpdatedAt = :now where a.id = :id and a.provisioningStatus = :failed "
            + "and a.technicalAbortedAt is null")
    int requeueFailed(@Param("id") String id, @Param("failed") ProvisioningStatus failed,
            @Param("provisioning") ProvisioningStatus provisioning, @Param("now") Instant now);

    /**
     * Takes the lease of an attempt that is being provisioned and nobody is
     * working on, counting the attempt and stamping the token of the new owner.
     * The conditional update is what makes the provisioning exactly-once under
     * concurrent dispatches: only one caller can match a row whose previous lease
     * is absent or expired. A row that already used its whole attempt budget is
     * never claimed again, so a job that dies hard cannot be re-claimed forever.
     * @param id the attempt id
     * @param provisioning the status a claimable row must have
     * @param now the instant the claim happens, compared with the current lease
     * @param leasedUntil the instant the lease expires
     * @param claimToken the token that fences every write of the claimed run
     * @param maxAttempts the attempt budget; a row that used it is not claimable
     * @return 1 when the row was claimed, 0 when it is not claimable (done, failed, leased, exhausted or unknown)
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.provisioningAttempts = a.provisioningAttempts + 1, "
            + "a.provisioningClaimedUntil = :leasedUntil, a.provisioningClaimToken = :token "
            + "where a.id = :id and a.provisioningStatus = :provisioning "
            + "and a.provisioningAttempts < :maxAttempts "
            + "and (a.provisioningClaimedUntil is null or a.provisioningClaimedUntil < :now)")
    int claimForProvisioning(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("now") Instant now, @Param("leasedUntil") Instant leasedUntil, @Param("token") String claimToken,
            @Param("maxAttempts") int maxAttempts);

    /**
     * Renews the lease of the run that still holds the claim, so a healthy slow run
     * never loses its row to a sweeper. It is token-fenced: a run whose lease was
     * taken over cannot renew.
     * @param id the attempt id
     * @param provisioning the status a renewable row must have
     * @param claimToken the token of the claiming run
     * @param leasedUntil the new instant the lease expires
     * @return 1 when the lease was renewed, 0 when the row is not owned by that token anymore
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.provisioningClaimedUntil = :until "
            + "where a.id = :id and a.provisioningStatus = :provisioning and a.provisioningClaimToken = :token")
    int renewClaim(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("token") String claimToken, @Param("until") Instant leasedUntil);

    /**
     * Lists the ids of the attempts still being provisioned whose lease is absent
     * or expired and that still have attempts left, oldest first, so the sweeper
     * recovers them after a restart or a lost hand-over.
     * @param provisioning the status of the rows looked for
     * @param now the instant compared with the lease
     * @param maxAttempts the attempt budget; exhausted rows are left to {@link #failExhausted}
     * @param page the maximum number of ids to return
     * @return the claimable attempt ids
     */
    @Query("select a.id from AttemptEntity a where a.provisioningStatus = :provisioning "
            + "and a.provisioningAttempts < :maxAttempts "
            + "and (a.provisioningClaimedUntil is null or a.provisioningClaimedUntil < :now) "
            + "order by a.creationDatetime asc")
    List<String> findDueForProvisioning(@Param("provisioning") ProvisioningStatus provisioning,
            @Param("now") Instant now, @Param("maxAttempts") int maxAttempts, Pageable page);

    /**
     * Gives up the rows that used their whole attempt budget and whose lease
     * expired (a job that died hard after its last claim): they become FAILED
     * instead of staying PROVISIONING forever. The last recorded code is kept.
     * @param provisioning the status of the rows looked for
     * @param failed the FAILED status
     * @param maxAttempts the attempt budget
     * @param fallbackCode the code stored when the row has none
     * @param now the instant of the transition, compared with the lease
     * @return how many rows were failed
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.provisioningStatus = :failed, "
            + "a.provisioningErrorCode = coalesce(a.provisioningErrorCode, :code), a.provisioningClaimedUntil = null, "
            + "a.provisioningClaimToken = null, a.provisioningUpdatedAt = :now "
            + "where a.provisioningStatus = :provisioning and a.provisioningAttempts >= :maxAttempts "
            + "and (a.provisioningClaimedUntil is null or a.provisioningClaimedUntil < :now)")
    int failExhausted(@Param("provisioning") ProvisioningStatus provisioning,
            @Param("failed") ProvisioningStatus failed, @Param("maxAttempts") int maxAttempts,
            @Param("code") String fallbackCode, @Param("now") Instant now);

    /**
     * Reschedules a provisioning attempt that failed with a retryable error: the
     * lease moves to the instant the next attempt may start, which is the capped
     * backoff, and the code of the failed attempt is kept for the status. The
     * write is fenced by the claim token, so a stale run cannot postpone a live
     * run's lease.
     * @param id the attempt id
     * @param provisioning the status a row must have
     * @param claimToken the token of the run that still owns the row
     * @param errorCode the stable code of the failed attempt
     * @param fields the bounded names of the facts that changed, or null
     * @param claimedUntil the instant the next attempt may start
     * @param now the instant of the transition
     * @return 1 when the row was rescheduled, 0 when it is not owned by that token anymore
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.provisioningErrorCode = :code, a.provisioningErrorFields = :fields, "
            + "a.provisioningClaimedUntil = :until, a.provisioningUpdatedAt = :now "
            + "where a.id = :id and a.provisioningStatus = :provisioning and a.provisioningClaimToken = :token")
    int releaseForRetry(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("token") String claimToken, @Param("code") String errorCode, @Param("fields") String fields,
            @Param("until") Instant claimedUntil, @Param("now") Instant now);

    /**
     * Releases a retry without field detail, for callers that have none.
     * @param id the attempt id
     * @param provisioning the status a row must have
     * @param claimToken the token of the run that still owns the row
     * @param errorCode the stable code of the failure
     * @param until the next eligible instant
     * @param now the instant of the transition
     * @return 1 when the row was released, 0 when it is not owned by that token anymore
     */
    default int releaseForRetry(String id, ProvisioningStatus provisioning, String claimToken, String errorCode,
            Instant until, Instant now) {
        return releaseForRetry(id, provisioning, claimToken, errorCode, null, until, now);
    }

    /**
     * Marks a provisioning FAILED with its stable error code, releasing the lease
     * and its token so nothing keeps claiming it. The write is fenced by the claim
     * token: a stale run that lost its lease can never fail a live one.
     * @param id the attempt id
     * @param provisioning the status a row must have
     * @param failed the FAILED status
     * @param claimToken the token of the run that still owns the row
     * @param errorCode the stable code of the failure
     * @param fields the bounded names of the facts that changed, or null
     * @param now the instant of the transition
     * @return 1 when the row was marked, 0 when it is not owned by that token anymore
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.provisioningStatus = :failed, a.provisioningErrorCode = :code, "
            + "a.provisioningErrorFields = :fields, "
            + "a.provisioningClaimedUntil = null, a.provisioningClaimToken = null, a.provisioningUpdatedAt = :now "
            + "where a.id = :id and a.provisioningStatus = :provisioning and a.provisioningClaimToken = :token")
    int markFailed(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("failed") ProvisioningStatus failed, @Param("token") String claimToken,
            @Param("code") String errorCode, @Param("fields") String fields, @Param("now") Instant now);

    /**
     * Marks a provisioning FAILED without field detail, for callers that have none.
     * @param id the attempt id
     * @param provisioning the status a row must have
     * @param failed the FAILED status
     * @param claimToken the token of the run that still owns the row
     * @param errorCode the stable code of the failure
     * @param now the instant of the transition
     * @return 1 when the row was marked, 0 when it is not owned by that token anymore
     */
    default int markFailed(String id, ProvisioningStatus provisioning, ProvisioningStatus failed, String claimToken,
            String errorCode, Instant now) {
        return markFailed(id, provisioning, failed, claimToken, errorCode, null, now);
    }

    /**
     * Finds bounded candidates whose stored repository URL ends with the
     * already-escaped suffix pattern. The caller builds the pattern with the
     * {@code escape '!'} character and must canonicalize every candidate
     * against the trusted configuration: this prefilter is not the
     * authorization decision. It uses the stored provider URL because the
     * attempt table does not keep a canonical owner/name column.
     * @param pattern the lower-case suffix pattern, escaped for the query
     * @param page the bounded result window
     * @return the candidates, at most the requested page size
     */
    @Query("select a from AttemptEntity a "
            + "where lower(a.repositoryUrl) like :pattern escape '!' order by a.id")
    List<AttemptEntity> findCandidatesByRepositoryFullName(@Param("pattern") String pattern, Pageable page);

    /**
     * Lists the frozen attempts whose inline grading still has no quality, oldest first, so a bounded sweeper can
     * retry the correction while Sandbox is unavailable.
     * @param notAfter only attempts frozen at or before this instant
     * @param page the bounded result window
     * @return the attempt ids, at most the requested page size
     */
    @Query("select a.id from AttemptEntity a where a.submissionDatetime is not null "
            + "and a.inlineQuality is null and a.inlineGradingVersionId is not null "
            + "and a.submissionDatetime <= :notAfter order by a.submissionDatetime asc")
    List<String> findPendingInlineCorrectionIds(@Param("notAfter") Instant notAfter, Pageable page);

    /**
     * Checkpoints the exact head generated by the provisioning run, once, without
     * changing the lifecycle status. It is idempotent and safe after an abort, so
     * the cleanup can prove a late unbound repository.
     * @param id the attempt id
     * @param providerRepositoryId provider identifier observed, may be null
     * @param headSha exact generated head
     * @param now checkpoint instant
     * @return 1 when the head was recorded, 0 when it was already present
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.repositoryGeneratedHead = :head, a.repositoryGeneratedAt = :now, "
            + "a.repositoryProviderId = coalesce(a.repositoryProviderId, :providerId) "
            + "where a.id = :id and a.repositoryGeneratedHead is null")
    int recordGeneratedRepository(@Param("id") String id, @Param("providerId") String providerRepositoryId,
            @Param("head") String headSha, @Param("now") Instant now);

    /**
     * Lists the activation-required attempts still waiting for their desktop after
     * READY whose technical wait lifetime expired: the absolute deadline passed, or
     * READY is older than the existing session credential TTL. It exposes the row
     * to the terminal technical abort, so a pending attempt is never immortal.
     * @param ready the READY status
     * @param now current instant compared with the absolute deadline
     * @param readyCutoff instant before which READY is past its technical lifetime
     * @param page bounded window
     * @return the ids of the expired pending attempts
     */
    @Query("select a.id from AttemptEntity a where a.provisioningStatus = :ready "
            + "and a.activationRequired = true and a.activatedAt is null and a.technicalAbortedAt is null "
            + "and ((a.absoluteDeadline is not null and a.absoluteDeadline <= :now) "
            + "or a.provisioningUpdatedAt <= :readyCutoff) order by a.provisioningUpdatedAt asc")
    List<String> findExpiredDesktopWaitIds(@Param("ready") ProvisioningStatus ready, @Param("now") Instant now,
            @Param("readyCutoff") Instant readyCutoff, Pageable page);

    /**
     * Lists the PROVISIONING attempts whose preparation lifetime expired (the
     * two-minute limit or an earlier absolute deadline), oldest first.
     * @param provisioning the PROVISIONING status
     * @param cutoff instant before which the preparation is expired
     * @param page bounded window
     * @return the ids of the expired preparations
     */
    @Query("select a.id from AttemptEntity a where a.provisioningStatus = :provisioning "
            + "and a.activationRequired = true and a.technicalAbortedAt is null "
            + "and a.creationDatetime <= :cutoff order by a.creationDatetime asc")
    List<String> findExpiredPreparationIds(@Param("provisioning") ProvisioningStatus provisioning,
            @Param("cutoff") Instant cutoff, Pageable page);

    /**
     * Lists the cleanups due now and not leased by another run.
     * @param pending the PENDING cleanup state
     * @param now current instant
     * @param page bounded window
     * @return the ids of the due cleanups
     */
    @Query("select a.id from AttemptEntity a where a.cleanupState = :pending "
            + "and (a.cleanupNotBefore is null or a.cleanupNotBefore <= :now) "
            + "and (a.cleanupClaimedUntil is null or a.cleanupClaimedUntil < :now) "
            + "order by a.cleanupNotBefore asc")
    List<String> findDueForCleanup(@Param("pending") String pending, @Param("now") Instant now, Pageable page);

    /**
     * Takes the cleanup lease with a conditional update, so two instances never
     * process the same row at once.
     * @param id the attempt id
     * @param pending the PENDING cleanup state
     * @param now current instant
     * @param leasedUntil expiring lease
     * @param token token of the cleaning run
     * @return 1 when claimed, 0 when another run owns it or it left PENDING
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.cleanupAttempts = a.cleanupAttempts + 1, "
            + "a.cleanupClaimedUntil = :leasedUntil, a.cleanupClaimToken = :token "
            + "where a.id = :id and a.cleanupState = :pending "
            + "and (a.cleanupNotBefore is null or a.cleanupNotBefore <= :now) "
            + "and (a.cleanupClaimedUntil is null or a.cleanupClaimedUntil < :now)")
    int claimCleanup(@Param("id") String id, @Param("pending") String pending, @Param("now") Instant now,
            @Param("leasedUntil") Instant leasedUntil, @Param("token") String token);

    /**
     * Confirms a claimed cleanup, keeping the row terminal.
     * @param id the attempt id
     * @param token token of the cleaning run
     * @param confirmed the CONFIRMED cleanup state
     * @return 1 when the row was confirmed
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.cleanupState = :confirmed, a.cleanupReason = null, "
            + "a.cleanupClaimedUntil = null, a.cleanupClaimToken = null "
            + "where a.id = :id and a.cleanupClaimToken = :token")
    int confirmCleanup(@Param("id") String id, @Param("token") String token,
            @Param("confirmed") String confirmed);

    /**
     * Preserves a claimed cleanup terminally.
     * @param id the attempt id
     * @param token token of the cleaning run
     * @param preserved the PRESERVED cleanup state
     * @param reason stable preservation reason
     * @return 1 when the row was preserved
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.cleanupState = :preserved, a.cleanupReason = :reason, "
            + "a.cleanupClaimedUntil = null, a.cleanupClaimToken = null "
            + "where a.id = :id and a.cleanupClaimToken = :token")
    int preserveCleanup(@Param("id") String id, @Param("token") String token,
            @Param("preserved") String preserved, @Param("reason") String reason);

    /**
     * Reschedules a failed cleanup with a backoff and releases its lease.
     * @param id the attempt id
     * @param token token of the cleaning run
     * @param pending the PENDING cleanup state
     * @param nextAttempt earliest next run
     * @param reason stable pending reason
     * @return 1 when the row was rescheduled
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AttemptEntity a set a.cleanupState = :pending, a.cleanupReason = :reason, "
            + "a.cleanupNotBefore = :nextAttempt, a.cleanupClaimedUntil = null, a.cleanupClaimToken = null "
            + "where a.id = :id and a.cleanupClaimToken = :token")
    int rescheduleCleanup(@Param("id") String id, @Param("token") String token, @Param("pending") String pending,
            @Param("nextAttempt") Instant nextAttempt, @Param("reason") String reason);

    /**
     * Starts the clock of the current tutor hint step, once.
     * @param id the attempt id
     * @param now the instant of the first tutor question
     * @return 1 when the clock started, 0 when it was already running
     */
    @Transactional
    @Modifying
    @Query(value = "update attempts set tutor_hint_step_since = :now "
            + "where attempt_id = :id and tutor_hint_step_since is null", nativeQuery = true)
    int startTutorHintClock(@Param("id") String id, @Param("now") Instant now);

    /**
     * Raises the tutor hint step; it never goes down.
     * @param id the attempt id
     * @param step the new step
     * @param now the instant the step was reached
     * @return 1 when the step was raised, 0 when the stored step is already at least that high
     */
    @Transactional
    @Modifying
    @Query(value = "update attempts set tutor_hint_step = :step, tutor_hint_step_since = :now "
            + "where attempt_id = :id and tutor_hint_step < :step", nativeQuery = true)
    int raiseTutorHintStep(@Param("id") String id, @Param("step") int step, @Param("now") Instant now);

    /**
     * Stores the student key mode of an attempt that opened without one. It writes once: only a row that is
     * still {@code UNRESOLVED} changes, so a concurrent first use cannot overwrite a stored mode.
     * @param id the attempt id
     * @param mode the resolved mode
     * @return 1 when this call stored the mode, 0 when the attempt was no longer unresolved
     */
    @Transactional
    @Modifying
    @Query(value = "update attempts set student_key_mode = :mode "
            + "where attempt_id = :id and student_key_mode = 'UNRESOLVED'", nativeQuery = true)
    int resolveStudentKeyMode(@Param("id") String id, @Param("mode") String mode);
}
