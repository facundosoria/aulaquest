package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Repository interface for managing transactional-outbox rows (US-138 T07,
 * transactional-outbox spec).
 */
@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {

    /**
     * Finds a bounded batch of rows the relay still has to deliver, oldest
     * first (KD6): not processed and not in the failure state (US-5219 T06).
     * A row that used up its attempts has {@code failed = true} and is never
     * returned, so it cannot occupy the batch. The batch size is
     * caller-supplied via {@link Limit} instead of a fixed {@code Top<N>}
     * method name, mirroring {@code OrderRepository#findLapsedGrantedHolds}'s
     * configurable-batch convention in this codebase.
     *
     * @param limit maximum number of rows to return in this batch
     * @return the oldest deliverable rows, up to {@code limit}
     */
    List<OutboxEventEntity> findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc(Limit limit);

    /**
     * Next page of deliverable rows after the cursor
     * {@code (createdAt, id)}, in the same order as
     * {@link #findByProcessedFalseAndFailedFalseOrderByCreatedAtAscIdAsc}.
     * The relay pages with it so rows waiting out their backoff cannot
     * fill the batch and starve newer rows.
     *
     * @param createdAt creation instant of the last row already seen
     * @param id identifier of the last row already seen
     * @param limit maximum number of rows to return
     * @return the deliverable rows after the cursor, oldest first
     */
    @Query("""
        SELECT e FROM OutboxEventEntity e
        WHERE e.processed = false AND e.failed = false
          AND (e.createdAt > :createdAt OR (e.createdAt = :createdAt AND e.id > :id))
        ORDER BY e.createdAt ASC, e.id ASC""")
    List<OutboxEventEntity> findPendingAfter(@Param("createdAt") Instant createdAt, @Param("id") UUID id,
            Limit limit);

    /**
     * Finds the outbox rows of one order with the given event type
     * (US-6268 T03), so callers do not scan the whole table.
     *
     * @param aggregateId internal order identifier
     * @param eventType event or command type
     * @return the matching rows
     */
    List<OutboxEventEntity> findByAggregateIdAndEventType(Long aggregateId, String eventType);

    /**
     * Finds the outbox rows of one aggregate of the given type with the given
     * event type (US-9475 T05). The type matters when ids of different
     * aggregates may collide, e.g. an order and a goal contribution.
     *
     * @param aggregateType discriminator stored in {@code aggregate_type}
     * @param aggregateId identifier stored in {@code aggregate_id}
     * @param eventType event or command type
     * @return the matching rows
     */
    List<OutboxEventEntity> findByAggregateTypeAndAggregateIdAndEventType(
            String aggregateType, Long aggregateId, String eventType);

    /**
     * Counts the rows the relay still has to deliver (US-5219 T07):
     * not processed and not in the failure state.
     *
     * @return the number of pending rows
     */
    long countByProcessedFalseAndFailedFalse();

    /**
     * Failed rows still waiting for an operator, grouped by aggregate type:
     * {@code failed = TRUE AND processed = FALSE}, so a retired row (processed
     * by the runbook's retire SQL) stops counting.
     * Both flags are JPQL literals: a bind parameter would defeat the
     * implication of the partial index {@code idx_outbox_events_failed} (V53).
     *
     * @return one entry per aggregate type that has failed rows
     */
    @Query("""
        SELECT e.aggregateType AS aggregateType, COUNT(e) AS failed, MIN(e.createdAt) AS oldestCreatedAt
        FROM OutboxEventEntity e
        WHERE e.failed = TRUE AND e.processed = FALSE
        GROUP BY e.aggregateType""")
    List<FailedOutboxSummary> summarizeFailedRows();

    /**
     * Projection of {@link #summarizeFailedRows()}.
     */
    interface FailedOutboxSummary {

        /**
         * Aggregate type of the failed rows.
         *
         * @return the {@code aggregate_type} value
         */
        String getAggregateType();

        /**
         * Number of failed, unretired rows of the aggregate type.
         *
         * @return the row count
         */
        long getFailed();

        /**
         * Creation instant of the oldest of those rows.
         *
         * @return the minimum {@code created_at}
         */
        Instant getOldestCreatedAt();
    }
}
