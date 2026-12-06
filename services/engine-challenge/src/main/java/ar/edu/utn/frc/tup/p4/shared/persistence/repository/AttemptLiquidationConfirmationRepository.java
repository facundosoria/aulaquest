package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import java.time.Instant;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Accounting confirmations recorded for Motor attempt closures. */
public interface AttemptLiquidationConfirmationRepository
        extends JpaRepository<AttemptLiquidationConfirmationEntity, UUID> {

    /** Returns confirmation history for one attempt, newest first.
     * @param attemptId Motor attempt identifier
     * @return recorded confirmation events
     */
    List<AttemptLiquidationConfirmationEntity> findByAttemptIdOrderByReceivedAtDesc(UUID attemptId);

    /** Returns confirmations for a batch of attempts with a single query.
     * @param attemptIds Motor attempt identifiers
     * @return recorded confirmation events, if any
     */
    List<AttemptLiquidationConfirmationEntity> findByAttemptIdIn(Collection<UUID> attemptIds);

    /** Returns confirmations for one exact Motor closure event, newest first.
     * @param closureEventId outbox event that closed the attempt
     * @return recorded confirmation events for that closure
     */
    List<AttemptLiquidationConfirmationEntity> findByClosureEventIdOrderByReceivedAtDesc(UUID closureEventId);

    /** Tells whether Accounting applied one exact Motor closure event.
     * @param closureEventId outbox event that closed the attempt
     * @return true when a confirmation row exists for that event
     */
    boolean existsByClosureEventId(UUID closureEventId);

    /** Records one outcome without aborting a concurrent duplicate transaction.
     * @param outcome validated Accounting outcome
     * @return one for an insert, zero for a duplicate event identity
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO attempt_liquidation_confirmation (event_id, closure_event_id, attempt_id, received_at,
                life_delta, life_reason, outcome_version, recorded_with_life_contract)
            VALUES (:#{#outcome.eventId}, :#{#outcome.closureEventId}, :#{#outcome.attemptId},
                :#{#outcome.receivedAt}, :#{#outcome.lifeDelta}, :#{#outcome.lifeReason},
                :#{#outcome.outcomeVersion}, :#{#outcome.recordedWithLifeContract})
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("outcome") AttemptLiquidationConfirmationEntity outcome);

    /** Checks for a closure confirmation received after the supplied instant.
     * @param closureEventId closure identity
     * @param after exclusive receipt threshold
     * @return whether a newer confirmation exists
     */
    boolean existsByClosureEventIdAndReceivedAtAfter(UUID closureEventId, Instant after);

    /** Attempts whose requested life debit Accounting confirmed as a loss.
     * Rejections, applied reversals and zero life deltas never count; a legacy
     * confirmation without a delta is read from the request.
     * @param attemptIds failed attempts to check
     * @return the attempts that lost a confirmed life
     */
    @Query("SELECT DISTINCT a.id FROM AttemptEntity a "
            + "JOIN AttemptLiquidationConfirmationEntity c ON c.attemptId = a.id "
            + "JOIN OutboxEventEntity e ON e.id = c.closureEventId "
            + "WHERE a.id IN :attemptIds AND a.lifeDebitRequested = true "
            + "AND e.aggregateId = a.id "
            + "AND e.eventType = 'CHALLENGE_COMPLETED' "
            + "AND (c.lifeDelta IS NULL OR c.lifeDelta < 0) "
            + "AND NOT EXISTS (SELECT 1 FROM AttemptReversalEntity v WHERE v.attemptId = a.id "
            + "AND v.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus.APPLIED)")
    List<UUID> findConfirmedLifeLosses(@Param("attemptIds") Collection<UUID> attemptIds);
}
