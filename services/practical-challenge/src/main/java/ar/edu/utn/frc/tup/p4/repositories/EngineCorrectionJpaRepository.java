package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * JPA repository for {@link EngineCorrectionEntity}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface EngineCorrectionJpaRepository extends JpaRepository<EngineCorrectionEntity, UUID> {

    /**
     * Finds a correction only when both its identifier and attempt match.
     * @param id the id value
     * @param attemptId the authorized attempt identifier
     * @return the authorized read result
     */
    Optional<EngineCorrectionEntity> findByIdAndAttemptId(UUID id, String attemptId);

    /**
     * Finds the correction that originated from an execution. The execution
     * id is the correlation id of a run dispatched to the sandbox.
     * @param executionId the execution's identifier
     * @return the correction, or empty if there is none
     */
    Optional<EngineCorrectionEntity> findByExecutionId(UUID executionId);

    /**
     * Finds the newest correction of an attempt in a given status. It is how a sandbox
     * result finds the partial correction it completes.
     * @param attemptId the attempt's identifier
     * @param status the status to look for
     * @return the newest matching correction, or empty if there is none
     */
    Optional<EngineCorrectionEntity> findFirstByAttemptIdAndStatusOrderByCreationDatetimeDesc(
            String attemptId, EngineCorrectionStatus status);

    /**
     * Finds the newest correction of an attempt, whatever its status. An attempt can have several,
     * because the evaluation endpoint does not deduplicate.
     * @param attemptId the attempt's identifier
     * @return the newest correction, or empty if the attempt has none
     */
    Optional<EngineCorrectionEntity> findFirstByAttemptIdOrderByCreationDatetimeDesc(String attemptId);

    /**
     * Finds the newest finished correction that is a real grade, never LLM evidence.
     * @param attemptId owning attempt
     * @param status excluded status
     * @return newest grade correction, or empty
     */
    Optional<EngineCorrectionEntity> findFirstByAttemptIdAndEvidenceOnlyFalseAndStatusNotOrderByCreationDatetimeDesc(
            String attemptId, EngineCorrectionStatus status);

    /**
     * Finds the newest correction that is a real grade, never LLM evidence.
     * @param attemptId owning attempt
     * @return newest grade correction, or empty
     */
    Optional<EngineCorrectionEntity> findFirstByAttemptIdAndEvidenceOnlyFalseOrderByCreationDatetimeDesc(String attemptId);

    /**
     * Finds the newest exposed correction of an attempt in a given status, never LLM evidence.
     * Asked with {@code NO_COMPILE} it is the deterministic zero of a delivery that did not compile,
     * which a plan-owned attempt also has to read as its terminal outcome.
     * @param attemptId owning attempt
     * @param status the status to look for
     * @return newest exposed matching correction, or empty
     */
    Optional<EngineCorrectionEntity> findFirstByAttemptIdAndStatusAndEvidenceOnlyFalseOrderByCreationDatetimeDesc(
            String attemptId, EngineCorrectionStatus status);

    /**
     * Finds the newest evidence-only correction of an attempt, which carries the deterministic
     * facts used for LLM grading and for the teacher's refactoring review.
     * @param attemptId owning attempt
     * @return newest evidence-only correction, or empty
     */
    Optional<EngineCorrectionEntity> findFirstByAttemptIdAndEvidenceOnlyTrueOrderByCreationDatetimeDesc(String attemptId);

    /**
     * Finds the newest correction of an attempt that is not in a given status. Asked with
     * {@code PARTIAL} it is the newest one that is finished, so an evaluation still in
     * flight does not hide a grade the attempt already has.
     * @param attemptId the attempt's identifier
     * @param status the status to leave out
     * @return the newest correction in another status, or empty if there is none
     */
    Optional<EngineCorrectionEntity> findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(
            String attemptId, EngineCorrectionStatus status);

    /**
     * Whether the Sandbox acknowledged the hand-over of an attempt: some correction of it is final,
     * or still {@code PARTIAL} but already carrying the id of its Sandbox run. A {@code PARTIAL}
     * correction without that id is a hand-over that never reached the Sandbox, so it does not count.
     * @param attemptId the attempt's identifier
     * @return {@code true} when the hand-over was acknowledged
     */
    @Query("select count(c) > 0 from EngineCorrectionEntity c left join c.execution e "
            + "where c.attempt.id = :attemptId and (c.status <> ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.PARTIAL "
            + "or e.sandboxExecutionId is not null)")
    boolean existsAcknowledgedEvaluation(@Param("attemptId") String attemptId);

    /**
     * Whether the attempt has a correction closed with a given status and reason. Asked with
     * {@code ERROR / WEB_STACK_NOT_DISPATCHABLE} it tells the retrier of a frozen attempt that no
     * hand-over can grade it, so its durable intent must stop retrying instead of storing another
     * correction every sweep.
     * @param attemptId the attempt's identifier
     * @param status the status to look for
     * @param reason the closing reason to look for
     * @return {@code true} when such a correction exists
     */
    boolean existsByAttemptIdAndStatusAndReason(String attemptId, EngineCorrectionStatus status,
            CorrectionReason reason);

    /**
     * Finds the ids of the {@code PARTIAL} corrections of an attempt that never got a Sandbox run
     * id, newest first: the hand-overs the Sandbox did not take, which a retry completes in place
     * instead of storing a second correction.
     * @param attemptId the attempt's identifier
     * @param page how many to return
     * @return the ids of the corrections to hand over again
     */
    @Query("select c.id from EngineCorrectionEntity c left join c.execution e "
            + "where c.attempt.id = :attemptId and c.status = ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.PARTIAL "
            + "and (e is null or e.sandboxExecutionId is null) order by c.creationDatetime desc")
    List<UUID> findUnacknowledgedPartialIds(@Param("attemptId") String attemptId, Pageable page);

    /**
     * Finds the corrections in a status whose queue clock started before an instant, oldest first.
     * The queue clock is the instant of the last requeue, or the creation if it was never requeued.
     * It is how the sweeper finds the partial corrections that have waited too long.
     * @param status the status to look for
     * @param queuedBefore the instant their queue clock has to predate
     * @param page how many to return
     * @return the matching corrections, oldest first
     */
    @Query("select c from EngineCorrectionEntity c where c.status = :status "
            + "and coalesce(c.queuedAt, c.creationDatetime) < :queuedBefore "
            + "order by coalesce(c.queuedAt, c.creationDatetime) asc")
    List<EngineCorrectionEntity> findByStatusQueuedBefore(@Param("status") EngineCorrectionStatus status,
            @Param("queuedBefore") Instant queuedBefore, Pageable page);
}
