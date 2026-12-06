package com.utn.socialnotifications.notifications.repository;

import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.model.OutboxStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence repository for transactional outbox events.
 */
@SuppressWarnings("PMD.CommentSize")
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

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
            SELECT * FROM outbox_event
            WHERE status = 'PENDING' AND next_attempt_at <= :now
            ORDER BY next_attempt_at ASC, created_at ASC
            LIMIT :batch
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> claimPending(@Param("now") Instant now, @Param("batch") int batch);

    /**
     * Finds every outbox event in a status, oldest first.
     *
     * <p>Unbounded and without a lock: it is for inspecting the table, never for a poller. The
     * relay claims through {@link #claimPending(Instant, int)}.</p>
     *
     * @param status outbox status to search for.
     * @return list of matching outbox events.
     */
    List<OutboxEvent> findByStatusOrderByCreatedAtAsc(OutboxStatus status);
}
