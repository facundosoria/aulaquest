package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Accounting rejections recorded for Motor attempt closures. */
public interface AttemptLiquidationRejectionRepository
        extends JpaRepository<AttemptLiquidationRejectionEntity, UUID> {

    /** Returns rejection history for one attempt, newest first.
     * @param attemptId Motor attempt identifier
     * @return recorded rejection events
     */
    List<AttemptLiquidationRejectionEntity> findByAttemptIdOrderByReceivedAtDesc(UUID attemptId);

    /** Returns rejections for a batch of attempts with a single query.
     * @param attemptIds Motor attempt identifiers
     * @return recorded rejection events, if any
     */
    List<AttemptLiquidationRejectionEntity> findByAttemptIdIn(Collection<UUID> attemptIds);

    /** Counts the rejections of one closure event that carry a given reason.
     * @param closureEventId Motor closure outbox event
     * @param reason Accounting rejection reason
     * @return matching rejection rows
     */
    long countByClosureEventIdAndReason(UUID closureEventId, String reason);

    /** Records one outcome without aborting a concurrent duplicate transaction.
     * @param outcome validated Accounting outcome
     * @return one for an insert, zero for a duplicate event identity
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO attempt_liquidation_rejection (event_id, closure_event_id, attempt_id, received_at, reason, invalid_fields)
            VALUES (:#{#outcome.eventId}, :#{#outcome.closureEventId}, :#{#outcome.attemptId},
                :#{#outcome.receivedAt}, :#{#outcome.reason}, :#{#outcome.invalidFields})
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("outcome") AttemptLiquidationRejectionEntity outcome);

}
