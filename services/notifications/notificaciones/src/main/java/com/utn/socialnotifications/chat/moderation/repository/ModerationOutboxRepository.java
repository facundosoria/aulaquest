package com.utn.socialnotifications.chat.moderation.repository;

import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.model.OutboxStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Repository interface for managing {@link ModerationOutboxEvent} entities.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface ModerationOutboxRepository extends JpaRepository<ModerationOutboxEvent, UUID> {

    /**
     * Claims the rows due for publication, oldest first, locking them against other replicas.
     *
     * <p>{@code FOR UPDATE SKIP LOCKED} makes each row belong to one claim only: a concurrent
     * replica skips the rows this transaction already holds instead of blocking, and after the claim
     * commits the lease in {@code next_attempt_at} keeps them out of reach until it expires.</p>
     *
     * @param now due cutoff.
     * @param batch maximum rows to claim.
     * @return pending rows due now, oldest first, locked for this transaction.
     */
    @Query(value = """
            SELECT * FROM chat_moderation_outbox
            WHERE status = 'PENDING' AND next_attempt_at <= :now
            ORDER BY next_attempt_at ASC, created_at ASC
            LIMIT :batch
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<ModerationOutboxEvent> claimPending(@Param("now") Instant now, @Param("batch") int batch);

    /**
     * Finds outbox events matching status ordered by creation timestamp.
     *
     * @param status status of events (e.g. PENDING).
     * @param pageable pagination limit for batching.
     * @return list of outbox events matching the status.
     */
    List<ModerationOutboxEvent> findByStatusOrderByCreatedAtAsc(OutboxStatus status, Pageable pageable);

    /**
     * Finds outbox events matching status ordered by creation timestamp.
     *
     * @param status status of events (e.g. PENDING).
     * @return list of outbox events matching the status.
     */
    List<ModerationOutboxEvent> findByStatusOrderByCreatedAtAsc(OutboxStatus status);
}
