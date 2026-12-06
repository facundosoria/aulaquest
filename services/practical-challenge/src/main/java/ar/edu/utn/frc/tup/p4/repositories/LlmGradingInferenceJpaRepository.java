package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.List;
import java.time.Instant;
import java.util.UUID;

/** Private inference reservations; callers never return these entities as HTTP responses. */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface LlmGradingInferenceJpaRepository extends JpaRepository<LlmGradingInferenceEntity, UUID> {

    /**
     * Checks exact independent ownership without reading a private payload.
     * @param id original inference
     * @param planOperationId original item operation
     * @return true only for the original plan-owned operation
     */
    boolean existsByIdAndPlanOperationId(UUID id, UUID planOperationId);

    /**
     * Locks one durable claim or outcome for cross-replica transitions.
     * @param id retained inference identity
     * @return original ledger row
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from LlmGradingInferenceEntity i where i.id = :id")
    Optional<LlmGradingInferenceEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Reads lock ordering metadata without caching a stale managed inference.
     * @param id retained inference identity
     * @return owning attempt id, empty when the inference does not exist
     */
    @Query("select i.attemptId from LlmGradingInferenceEntity i where i.id = :id")
    Optional<String> findAttemptId(@Param("id") UUID id);

    /**
     * Blocks implicit regeneration with a new identity for an already reserved attempt.
     * @param attemptId owning attempt
     * @return whether an inference already exists
     */
    boolean existsByAttemptId(String attemptId);

    /**
     * Newest inference of an attempt, for cancellation and reconciliation.
     * @param attemptId owning attempt
     * @return newest inference, empty when none exists
     */
    Optional<LlmGradingInferenceEntity> findFirstByAttemptIdOrderByCreatedAtDesc(String attemptId);

    /**
     * Finds all original operations for teacher takeover, not just the newest item.
     * @param attemptId owning attempt
     * @return operations in stable order
     */
    List<LlmGradingInferenceEntity> findAllByAttemptIdOrderById(String attemptId);

    /**
     * Resolves only the original run's real private operations for global finality.
     * @param planRunId original run
     * @return original operations in stable lock order
     */
    List<LlmGradingInferenceEntity> findAllByPlanRunIdOrderById(UUID planRunId);

    /**
     * Counts the operations already allocated for an original run. It is the durable spending count
     * of the pinned plan: one row per authorised LLM criterion, deduplicated by operation identity.
     * @param planRunId original run
     * @return allocated operations, never more than the criteria of the pinned version
     */
    long countByPlanRunId(UUID planRunId);

    /**
     * Selects only identity and scheduled action of due work, without loading private payloads.
     * @param now eligibility instant
     * @param page bounded batch
     * @return due identities
     */
    @Query("select i.id from LlmGradingInferenceEntity i where i.recoveryAction is not null "
            + "and i.recoveryAction <> ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction.NONE "
            + "and i.recoveryActionAt <= :now "
            + "and (i.recoveryClaimedUntil is null or i.recoveryClaimedUntil < :now) order by i.recoveryActionAt")
    List<UUID> findDueRecoveryIds(@Param("now") Instant now, Pageable page);

    /**
     * Atomically fences one due action so two replicas never handle it at once.
     * @param id inference identity
     * @param token new claim token
     * @param now eligibility instant
     * @param until claim expiry
     * @return 1 when this caller owns the claim
     */
    @Modifying
    @Query("update LlmGradingInferenceEntity i set i.recoveryClaimToken = :token, i.recoveryClaimedUntil = :until "
            + "where i.id = :id and i.recoveryActionAt <= :now "
            + "and (i.recoveryClaimedUntil is null or i.recoveryClaimedUntil < :now)")
    int claimRecovery(@Param("id") UUID id, @Param("token") UUID token, @Param("now") Instant now,
            @Param("until") Instant until);

    /**
     * Brings the next scheduled action of a still pending inference forward to now.
     * Finished work has no scheduled action and is never revived; an action already due is left as is.
     * @param id inference identity
     * @param now new eligibility instant
     * @return 1 when the action was brought forward
     */
    @Modifying
    @Query("update LlmGradingInferenceEntity i set i.recoveryActionAt = :now where i.id = :id "
            + "and i.recoveryAction is not null "
            + "and i.recoveryAction <> ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction.NONE "
            + "and i.recoveryActionAt > :now")
    int wakeRecovery(@Param("id") UUID id, @Param("now") Instant now);

    /**
     * Records the one-time teacher notice only if nobody recorded it before.
     * @param id inference identity
     * @param now notice instant
     * @return 1 when this caller performed the notice
     */
    @Modifying
    @Query("update LlmGradingInferenceEntity i set i.teacherNotifiedAt = :now "
            + "where i.id = :id and i.teacherNotifiedAt is null")
    int markTeacherNotifiedOnce(@Param("id") UUID id, @Param("now") Instant now);

    /**
     * Reverts an unconfirmed notice so a later tick can retry after a delivery failure.
     * @param id inference identity
     * @param claimed notice instant written by the failed attempt
     * @return 1 when the failed notice was cleared
     */
    @Modifying
    @Query("update LlmGradingInferenceEntity i set i.teacherNotifiedAt = null "
            + "where i.id = :id and i.teacherNotifiedAt = :claimed")
    int clearTeacherNotice(@Param("id") UUID id, @Param("claimed") Instant claimed);

    /**
     * Stops scheduling for an attempt whose correction is already teacher-owned.
     * @param attemptId owning attempt
     * @return 1 when a pending action was cancelled
     */
    @Modifying
    @Query("update LlmGradingInferenceEntity i set i.recoveryAction = "
            + "ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction.NONE, "
            + "i.recoveryActionAt = null, i.recoveryClaimToken = null, i.recoveryClaimedUntil = null "
            + "where i.attemptId = :attemptId and i.recoveryAction is not null "
            + "and i.recoveryAction <> ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction.NONE")
    int cancelRecoveryForAttempt(@Param("attemptId") String attemptId);

    /**
     * Selects only IDs in a bounded page; private source and prompt text are never loaded by the cleanup job.
     * @param cutoff inclusive definitive correction cutoff
     * @param page bounded work limit
     * @return candidate identities, rechecked atomically before erasure
     */
    @Query("select i.id from LlmGradingInferenceEntity i where i.payloadErasedAt is null "
            + "and i.retentionHold = false and i.feedbackDraftOpen = false and i.correctionFinalizedAt <= :cutoff "
            + "and i.state in (ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState.COMPLETED, "
            + "ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState.REJECTED) "
            + "order by i.correctionFinalizedAt, i.id")
    List<UUID> findRetentionCandidates(@Param("cutoff") Instant cutoff, Pageable page);

    /**
     * Dedicated payload mutation: immutable input is never rewritten, only erased after finality and hold checks.
     * Database row locking serializes this predicate with concurrent lifecycle updates and callbacks.
     * @param id candidate identity
     * @param cutoff inclusive definitive correction cutoff
     * @param now erasure time
     * @return one if erased, zero if eligibility changed or a different replica already erased it
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update llm_grading_inferences set input_snapshot=null, system_instructions=null, "
            + "prompt_input_json=null, output_schema_json=null, outcome_snapshot=null, "
            + "wire_request_body=null, wire_request_sha256=null, repair_note=null, payload_erased_at=:now "
            + "where inference_id=:id and payload_erased_at is null and retention_hold=false and feedback_draft_open=false "
            + "and correction_finalized_at <= :cutoff and state in ('COMPLETED', 'REJECTED')", nativeQuery = true)
    int eraseRetainedPayload(@Param("id") UUID id, @Param("cutoff") Instant cutoff, @Param("now") Instant now);
}
