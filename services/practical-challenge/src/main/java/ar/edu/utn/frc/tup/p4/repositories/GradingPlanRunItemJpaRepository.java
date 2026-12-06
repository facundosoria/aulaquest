package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.Optional;

/** Persisted results keyed by original run and item. */
@SuppressWarnings("PMD.CommentSize")
public interface GradingPlanRunItemJpaRepository extends JpaRepository<GradingPlanRunItemEntity, UUID> {
    /**
     * Reads the complete persisted tier barrier.
     * @param runId original run
     * @return all item states
     */
    List<GradingPlanRunItemEntity> findAllByRunIdOrderByItemId(UUID runId);

    /**
     * Reads lock metadata without caching a stale managed operation.
     * @param operation original operation
     * @return original run identity
     */
    @Query("select i.runId from GradingPlanRunItemEntity i where i.id = :operation")
    Optional<UUID> findRunIdentity(@Param("operation") UUID operation);

    /**
     * Finds the operations of AI criteria whose background retry is due, oldest first. An AI criterion in review
     * is included only when someone scheduled it on purpose, such as a teacher asking to retry the AI now.
     * @param now due cutoff
     * @param page bounded scan
     * @return item operation identities, which are also the ledger identities
     */
    @Query("select i.id from GradingPlanRunItemEntity i where i.nextActionAt is not null and i.nextActionAt <= :now "
            + "and (i.state = ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.AI_PENDING "
            + "or i.state = ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.REVIEW_REQUIRED) "
            + "and exists (select x.id from LlmGradingInferenceEntity x where x.id = i.id) "
            + "order by i.nextActionAt, i.id")
    List<UUID> findDueAiPending(@Param("now") Instant now, Pageable page);

    /**
     * Finds the operations of the AI criteria of a run that are still pending.
     * @param runId original run
     * @return item operation identities, which are also the ledger identities
     */
    @Query("select i.id from GradingPlanRunItemEntity i where i.runId = :runId and i.state = "
            + "ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.AI_PENDING")
    List<UUID> findPendingAiOperations(@Param("runId") UUID runId);

    /**
     * Finds the AI criteria of an attempt that wait or sit in review, for the teacher's retry.
     * @param attemptId attempt identity
     * @return item operation identities of its original run that have a ledger row
     */
    @Query("select i.id from GradingPlanRunItemEntity i, GradingPlanRunEntity r where i.runId = r.id "
            + "and r.attemptId = :attemptId and r.kind = ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.Kind.ORIGINAL "
            + "and (i.state = ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.AI_PENDING "
            + "or i.state = ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.REVIEW_REQUIRED) "
            + "and exists (select x.id from LlmGradingInferenceEntity x where x.id = i.id)")
    List<UUID> findRetryableAiOperations(@Param("attemptId") String attemptId);

    /**
     * Reads the allocation instant of the run an item belongs to, which is when the work was delivered.
     * @param operation original operation
     * @return the delivery instant of its run
     */
    @Query("select r.createdAt from GradingPlanRunEntity r, GradingPlanRunItemEntity i "
            + "where i.id = :operation and i.runId = r.id")
    Optional<Instant> findDeliveredAt(@Param("operation") UUID operation);

    /**
     * Reads the processing state of one item without caching a stale managed entity.
     * @param operation original operation
     * @return the item state, empty when the operation is not a plan item
     */
    @Query("select i.state from GradingPlanRunItemEntity i where i.id = :operation")
    Optional<GradingPlanItemResult.State> findStateByOperationId(@Param("operation") UUID operation);
}
