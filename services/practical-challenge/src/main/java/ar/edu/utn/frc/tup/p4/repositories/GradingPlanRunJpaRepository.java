package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Attempt/run lock order is enforced by the application service. */
@SuppressWarnings("PMD.CommentSize")
public interface GradingPlanRunJpaRepository extends JpaRepository<GradingPlanRunEntity, UUID> {
    /**
     * Resolves the unique initial run. A retest run of the same attempt is never the answer.
     * @param attemptId original attempt
     * @return initial run
     */
    @Query("select r from GradingPlanRunEntity r where r.attemptId = :attemptId and r.kind = "
            + "ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.Kind.ORIGINAL")
    Optional<GradingPlanRunEntity> findByAttemptId(@Param("attemptId") String attemptId);

    /**
     * Resolves the retest run that scores the AI criteria against one re-correction.
     * @param regradeId the re-correction
     * @return its retest run, empty when none was started
     */
    @Query("select r from GradingPlanRunEntity r where r.retestRegradeId = :regradeId")
    Optional<GradingPlanRunEntity> findByRetestRegradeId(@Param("regradeId") UUID regradeId);

    /**
     * Reads the re-correction a retest run scores against, without loading the run.
     * @param id the run
     * @return the re-correction, empty for an original run or an unknown run
     */
    @Query("select r.retestRegradeId from GradingPlanRunEntity r where r.id = :id and r.retestRegradeId is not null")
    Optional<UUID> findRetestRegradeId(@Param("id") UUID id);

    /**
     * Resolves lock ownership without preloading a versioned run into the JPA context.
     * @param id original run identity
     * @return owning attempt identity
     */
    @Query("select r.attemptId from GradingPlanRunEntity r where r.id = :id")
    Optional<String> findAttemptIdentity(@Param("id") UUID id);

    /**
     * Locks only after the caller owns the attempt lock.
     * @param id original run
     * @return locked run
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from GradingPlanRunEntity r where r.id = :id")
    Optional<GradingPlanRunEntity> findLocked(@Param("id") UUID id);

    /**
     * Finds durable handoffs without claiming them or allocating new operations.
     * @param states recoverable internal states
     * @param now due cutoff
     * @param page bounded scan
     * @return candidate run identities
     */
    @Query("select r.id from GradingPlanRunEntity r where r.state in :states "
            + "and r.nextActionAt <= :now order by r.nextActionAt, r.id")
    List<UUID> findDue(@Param("states") Collection<GradingPlanRunEntity.State> states, @Param("now") Instant now, Pageable page);

    /**
     * Finds runs whose only pending work is an external operation old enough to reconcile, oldest first.
     *
     * <p>While the shared ledger owns an item the run keeps a null scan hint, so the ordinary
     * scheduler never selects it again. This is the durable trail a reconcile pass reads. An operation
     * still inside its grace window is not a candidate yet: letting it occupy the bounded page would
     * hide the runs behind it until it aged, so the cutoff is applied here instead of only after the read.
     * @param now due cutoff, so a stale hint is reconciled too
     * @param reconcilableBefore latest operation creation instant that may be selected
     * @param page bounded scan
     * @return run identities waiting for an external answer
     */
    @Query("select r.id from GradingPlanRunEntity r where r.state = "
            + "ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.State.RUNNING "
            + "and (r.nextActionAt is null or r.nextActionAt <= :now) "
            + "and exists (select i.id from GradingPlanRunItemEntity i where i.runId = r.id and i.state = "
            + "ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.WAITING_EXTERNAL "
            + "and not exists (select x.id from LlmGradingInferenceEntity x where x.id = i.id "
            + "and x.createdAt > :reconcilableBefore)) "
            + "order by r.createdAt, r.id")
    List<UUID> findWaitingExternal(@Param("now") Instant now,
            @Param("reconcilableBefore") Instant reconcilableBefore, Pageable page);

    /**
     * Finds original runs whose every criterion is already accepted, oldest first. A retest run is ready too, but
     * it is never published: its grade is a proposal that a retest batch confirms.
     * @param page bounded scan
     * @return run identities ready for the global publication
     */
    @Query("select r.id from GradingPlanRunEntity r where r.state = "
            + "ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.State.READY_TO_PUBLISH and r.kind = "
            + "ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.Kind.ORIGINAL order by r.createdAt, r.id")
    List<UUID> findReadyToPublish(Pageable page);
}
