package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.IntegrationOutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Persistence used by the outbox relay. */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface IntegrationOutboxEventRepository extends JpaRepository<IntegrationOutboxEvent, UUID> {

    /**
     * Claims dispatchable records without waiting for another relay node. The caller updates
     * their lease before committing the transaction that owns these row locks.
     * @param now current relay time used to select expired leases
     * @param batchSize maximum number of records to lock
     * @return records locked for dispatch by this relay invocation
     */
    @Query(value = """
            SELECT * FROM integration_outbox_event
            WHERE published_at IS NULL
              AND available_at <= :now
              AND (locked_until IS NULL OR locked_until < :now)
            ORDER BY created_at
            FOR UPDATE SKIP LOCKED
            LIMIT :batchSize
            """, nativeQuery = true)
    List<IntegrationOutboxEvent> lockDispatchable(@Param("now") Instant now,
                                                   @Param("batchSize") int batchSize);

    /**
     * Marks a record published only for the relay instance that holds its lease.
     * @param id outbox row identifier
     * @param lockToken token of the relay lease
     * @param publishedAt broker acknowledgement time
     * @return number of rows updated, either zero or one
     */
    @Modifying
    @Query("""
            UPDATE IntegrationOutboxEvent event
            SET event.publishedAt = :publishedAt, event.lockedUntil = NULL, event.lockToken = NULL
            WHERE event.id = :id AND event.lockToken = :lockToken AND event.publishedAt IS NULL
            """)
    int markPublished(@Param("id") UUID id, @Param("lockToken") UUID lockToken,
                      @Param("publishedAt") Instant publishedAt);

    /**
     * Releases a failed lease and makes the record eligible after its retry delay.
     * @param id outbox row identifier
     * @param lockToken token of the relay lease
     * @param availableAt next eligible relay time
     * @return number of rows updated, either zero or one
     */
    @Modifying
    @Query("""
            UPDATE IntegrationOutboxEvent event
            SET event.attempts = event.attempts + 1, event.availableAt = :availableAt,
                event.lockedUntil = NULL, event.lockToken = NULL
            WHERE event.id = :id AND event.lockToken = :lockToken AND event.publishedAt IS NULL
            """)
    int reschedule(@Param("id") UUID id, @Param("lockToken") UUID lockToken,
                   @Param("availableAt") Instant availableAt);
}
