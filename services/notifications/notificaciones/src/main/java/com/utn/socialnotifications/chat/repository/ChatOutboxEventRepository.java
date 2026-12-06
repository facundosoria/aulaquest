package com.utn.socialnotifications.chat.repository;

import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.model.ChatOutboxStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Chat outbox rows. */
@SuppressWarnings("PMD.CommentSize")
public interface ChatOutboxEventRepository extends JpaRepository<ChatOutboxEvent, UUID> {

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
            SELECT * FROM chat_outbox_event
            WHERE status = 'PENDING' AND next_attempt_at <= :now
            ORDER BY next_attempt_at ASC, created_at ASC
            LIMIT :batch
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<ChatOutboxEvent> claimPending(@Param("now") Instant now, @Param("batch") int batch);

    /**
     * Finds a bounded page of published rows that outlived the retention window, oldest first.
     *
     * <p>The retention job deletes by id in bounded chunks instead of issuing one unbounded
     * {@code DELETE}: this returns the page, the job deletes it and asks again, so the statement
     * never grows with the backlog and the same query works on H2 and PostgreSQL.</p>
     *
     * @param cutoff rows published strictly before this instant are eligible.
     * @param batch maximum ids to return.
     * @return up to {@code batch} outbox ids, oldest publication first.
     */
    @Query(value = """
            SELECT outbox_id FROM chat_outbox_event
            WHERE status = 'PUBLISHED' AND published_at < :cutoff
            ORDER BY published_at ASC
            LIMIT :batch
            """, nativeQuery = true)
    List<UUID> findPublishedIdsBefore(@Param("cutoff") Instant cutoff, @Param("batch") int batch);

    /**
     * Finds a bounded page of failed rows that outlived the retention window, oldest first.
     *
     * <p>The age is read from {@code next_attempt_at}, the instant of the last attempt: the table
     * has no failure timestamp, and every row carries this one because the constructor always sets
     * it and {@code recordFailure} leaves it untouched on the exhausted attempt that flips the row
     * to {@code FAILED}.</p>
     *
     * @param cutoff rows whose last attempt is strictly before this instant are eligible.
     * @param batch maximum ids to return.
     * @return up to {@code batch} outbox ids, oldest attempt first.
     */
    @Query(value = """
            SELECT outbox_id FROM chat_outbox_event
            WHERE status = 'FAILED' AND next_attempt_at < :cutoff
            ORDER BY next_attempt_at ASC
            LIMIT :batch
            """, nativeQuery = true)
    List<UUID> findFailedIdsBefore(@Param("cutoff") Instant cutoff, @Param("batch") int batch);

    /**
     * Counts the rows in a status, used to report the pending backlog.
     *
     * @param status status to count.
     * @return how many rows have that status.
     */
    long countByStatus(ChatOutboxStatus status);
}
