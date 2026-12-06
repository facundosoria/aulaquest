package ar.edu.utn.frc.tup.p4.events.kafka;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Durable queue; only the oldest pending event per aggregate is eligible, and it is sent only when its
 * wait after the last failure is over. A waiting row still blocks the newer events of its aggregate.
 */
@SuppressWarnings("PMD.CommentSize")
public interface PlatformEventOutboxRepository extends JpaRepository<PlatformEventOutboxEntity, Long> {

    /**
     * Tells whether a row of the key carries the fragment, published or not.
     * @param messageKey the business aggregate id used as the Kafka key
     * @param eventBodyFragment text the serialized envelope must contain, such as the event type
     * @return true when such a row exists
     */
    boolean existsByMessageKeyAndEventBodyContaining(String messageKey, String eventBodyFragment);

    /**
     * Reads a bounded batch without holding a transaction during network I/O.
     * @param now the instant the waits are compared with
     * @param page batch bound
     * @return oldest pending envelope per aggregate whose wait is over
     */
    @Query("select e from PlatformEventOutboxEntity e where e.publishedAt is null "
            + "and (e.nextAttemptAt is null or e.nextAttemptAt <= :now) and not exists "
            + "(select older.id from PlatformEventOutboxEntity older where older.messageKey = e.messageKey "
            + "and older.aggregateType = e.aggregateType and (older.organizationId = e.organizationId "
            + "or (older.organizationId is null and e.organizationId is null)) "
            + "and older.publishedAt is null and older.id < e.id) order by e.id")
    List<PlatformEventOutboxEntity> findPending(@Param("now") Instant now, Pageable page);

    /**
     * Records a broker acknowledgement in a short transaction.
     * @param id queue row
     * @param acknowledgedAt acknowledgement time
     */
    @Modifying
    @Transactional
    @Query("update PlatformEventOutboxEntity e set e.publishedAt = :acknowledgedAt "
            + "where e.id = :id and e.publishedAt is null")
    void markPublished(@Param("id") Long id, @Param("acknowledgedAt") Instant acknowledgedAt);

    /**
     * Records a failed delivery in a short transaction.
     * @param id queue row
     * @param failedAttempts failed attempts including this one
     * @param nextAttempt earliest time of the next attempt
     */
    @Modifying
    @Transactional
    @Query("update PlatformEventOutboxEntity e set e.attempts = :failedAttempts, e.nextAttemptAt = :nextAttempt "
            + "where e.id = :id and e.publishedAt is null")
    void markFailed(@Param("id") Long id, @Param("failedAttempts") int failedAttempts,
            @Param("nextAttempt") Instant nextAttempt);
}
