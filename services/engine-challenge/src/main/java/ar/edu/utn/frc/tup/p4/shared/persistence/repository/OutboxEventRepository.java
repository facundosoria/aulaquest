package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence access for outbox events awaiting bus publication (G09-HU09).
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID>, ClosureOutboxInserts {

    /**
     * Pages the summaries of the outbox events of one organization an operator must look at,
     * without the serialized payload, which the administrative views never show: legacy
     * {@code FAILED} rows, {@code PENDING} rows still failing at or past the alert threshold,
     * and {@code PUBLISHING} rows whose claim outlived the publisher's stale-claim threshold
     * (what a stopped publisher leaves behind).
     *
     * @param organizationId organization whose events are listed
     * @param threshold failed sends from which a pending event is listed
     * @param staleBefore upper bound for a publishing claim still considered in flight
     * @param pageable pagination and sort over entity attributes
     * @return page of event summaries
     */
    @Query(value = """
            SELECT new ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventSummary(
                e.id, e.aggregateId, e.eventType, e.status, e.attemptCount, e.lastError,
                e.createdAt, e.publishAt, e.publishingStartedAt)
            FROM OutboxEventEntity e
            WHERE e.organizationId = :organizationId
              AND (e.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus.FAILED
                   OR (e.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus.PENDING
                       AND e.attemptCount >= :threshold)
                   OR (e.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus.PUBLISHING
                       AND e.publishingStartedAt < :staleBefore))
            """,
            countQuery = """
            SELECT COUNT(e) FROM OutboxEventEntity e
            WHERE e.organizationId = :organizationId
              AND (e.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus.FAILED
                   OR (e.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus.PENDING
                       AND e.attemptCount >= :threshold)
                   OR (e.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus.PUBLISHING
                       AND e.publishingStartedAt < :staleBefore))
            """)
    Page<OutboxEventSummary> findStuckSummaries(@Param("organizationId") UUID organizationId,
            @Param("threshold") int threshold, @Param("staleBefore") LocalDateTime staleBefore,
            Pageable pageable);

    /**
     * Counts the events a publisher can claim now: {@code PENDING} rows that are not deleted
     * and whose {@code publish_at}, when set, already passed.
     *
     * @param now current server time
     * @return publishable pending events across every organization
     */
    @Query("""
            SELECT COUNT(e) FROM OutboxEventEntity e
            WHERE e.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus.PENDING
              AND e.deletedAt IS NULL
              AND (e.publishAt IS NULL OR e.publishAt <= :now)
            """)
    long countPublishable(@Param("now") LocalDateTime now);

    /**
     * Returns the instant the oldest publishable event became due: its {@code publish_at},
     * or {@code created_at} when it was never scheduled.
     *
     * @param now current server time
     * @return oldest due instant of the publishable backlog, or null when nothing is publishable
     */
    @Query("""
            SELECT MIN(COALESCE(e.publishAt, e.createdAt)) FROM OutboxEventEntity e
            WHERE e.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus.PENDING
              AND e.deletedAt IS NULL
              AND (e.publishAt IS NULL OR e.publishAt <= :now)
            """)
    LocalDateTime findOldestPublishableDueAt(@Param("now") LocalDateTime now);

    /**
     * Counts the publishing claims that outlived the stale-claim threshold. The publisher
     * reclaims them, so a growing count means no publisher is running.
     *
     * @param staleBefore upper bound for a claim still considered in flight
     * @return stale {@code PUBLISHING} events across every organization
     */
    @Query("""
            SELECT COUNT(e) FROM OutboxEventEntity e
            WHERE e.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus.PUBLISHING
              AND e.deletedAt IS NULL
              AND e.publishingStartedAt < :staleBefore
            """)
    long countStalePublishingClaims(@Param("staleBefore") LocalDateTime staleBefore);

    /**
     * Finds outbox events associated with a specific aggregate identifier.
     *
     * @param aggregateId aggregate identifier
     * @return list of outbox events matching the aggregate identifier
     */
    List<OutboxEventEntity> findByAggregateId(UUID aggregateId);

    /** Finds retained closure publication evidence for a batch of attempts.
     * @param ids attempt identifiers
     * @param aggregateType closure aggregate type
     * @param eventTypes closure event types
     * @return publication status for matching non-deleted events
     */
    @Query("SELECT new ar.edu.utn.frc.tup.p4.shared.persistence.repository.ClosureEventPublication("
            + "e.aggregateId, e.eventType, e.status) FROM OutboxEventEntity e "
            + "WHERE e.aggregateId IN :ids AND e.aggregateType = :aggregateType "
            + "AND e.eventType IN :eventTypes AND e.deletedAt IS NULL")
    List<ClosureEventPublication> findClosurePublications(@Param("ids") List<UUID> ids,
            @Param("aggregateType") String aggregateType, @Param("eventTypes") List<String> eventTypes);

    /**
     * Finds the earliest event of one type recorded for an aggregate.
     *
     * <p>Reversals repeat the original {@code CHALLENGE_COMPLETED} payload, so the
     * first closure of an attempt is the one they mirror.
     *
     * @param aggregateId aggregate identifier
     * @param eventType event type constant
     * @return the original event of that type, when one was recorded
     */
    Optional<OutboxEventEntity> findFirstByAggregateIdAndEventTypeOrderByCreatedAtAsc(
            UUID aggregateId, String eventType);

    /**
     * Locks a batch of publishable outbox rows, skipping rows another publisher already holds.
     *
     * <p>Returns {@code PENDING} rows, {@code PUBLISHING} rows whose claim is stale
     * ({@code publishing_started_at} before {@code staleBefore}), oldest first. Rows with
     * {@code publish_at} in the future, including retries waiting out their backoff, are excluded.
     * It must run inside a transaction: the row locks last until that transaction ends, and
     * {@code SKIP LOCKED} lets concurrent publishers take disjoint rows.
     *
     * @param staleBefore upper bound for an expired publishing claim
     * @param now current server time for scheduled event evaluation
     * @param batchSize maximum number of rows to lock
     * @return locked events ordered by creation time ascending
     */
    @Query(value = """
            SELECT * FROM outbox_event
            WHERE deleted_at IS NULL
              AND (publish_at IS NULL OR publish_at <= :now)
              AND (
                   status = 'PENDING'
                OR (status = 'PUBLISHING' AND publishing_started_at < :staleBefore)
              )
            ORDER BY created_at ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEventEntity> lockClaimableSkippingLocked(
            @Param("staleBefore") LocalDateTime staleBefore,
            @Param("now") LocalDateTime now,
            @Param("batchSize") int batchSize);

    /**
     * Cancels any pending outbox event for an aggregate and event type.
     *
     * @param aggregateId aggregate identifier
     * @param eventType event type constant
     * @param pending current pending status
     * @param cancelled target cancelled status
     * @param now cancellation timestamp
     * @return number of cancelled events
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEventEntity e
            SET e.status = :cancelled,
                e.updatedAt = :now,
                e.deletedAt = :now
            WHERE e.aggregateId = :aggregateId
              AND e.eventType = :eventType
              AND e.status = :pending
              AND e.deletedAt IS NULL
            """)
    int cancelPendingByAggregateIdAndType(
            @Param("aggregateId") UUID aggregateId,
            @Param("eventType") String eventType,
            @Param("pending") OutboxEventStatus pending,
            @Param("cancelled") OutboxEventStatus cancelled,
            @Param("now") LocalDateTime now);

    /** Makes a pending scheduled event publishable immediately without changing its payload.
     * @param aggregateId aggregate identifier
     * @param eventType event type constant
     * @param pending current pending status
     * @param publishAt immediate publication timestamp
     * @return number of pending rows expedited
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEventEntity e
            SET e.publishAt = :publishAt,
                e.updatedAt = :publishAt
            WHERE e.aggregateId = :aggregateId
              AND e.eventType = :eventType
              AND e.status = :pending
              AND e.deletedAt IS NULL
            """)
    int expeditePendingByAggregateIdAndType(
            @Param("aggregateId") UUID aggregateId,
            @Param("eventType") String eventType,
            @Param("pending") OutboxEventStatus pending,
            @Param("publishAt") LocalDateTime publishAt);

    /**
     * Finds a batch of terminal outbox event identifiers eligible for purging.
     *
     * <p>Keeps closure identities for delayed financial responses and future rectifications,
     * as well as events referenced by financial records.
     *
     * @param organizationId organization whose events are purged, or null for every organization
     * @param statuses terminal publication statuses
     * @param threshold deletion cutoff timestamp
     * @param pageable page limit
     * @return candidate event identifiers
     */
    @Query("""
            SELECT e.id FROM OutboxEventEntity e
            WHERE (:organizationId IS NULL OR e.organizationId = :organizationId)
              AND e.status IN :statuses
              AND e.eventType NOT IN ('CHALLENGE_COMPLETED', 'CHALLENGE_ABORTED')
              AND COALESCE(e.updatedAt, e.createdAt) < :threshold
              AND NOT EXISTS (SELECT 1 FROM AttemptLiquidationConfirmationEntity c
                WHERE c.closureEventId = e.id)
              AND NOT EXISTS (SELECT 1 FROM AttemptLiquidationRejectionEntity r
                WHERE r.closureEventId = e.id)
              AND NOT EXISTS (SELECT 1 FROM AttemptReversalEntity v
                WHERE v.closureEventId = e.id)
              AND NOT EXISTS (SELECT 1 FROM AttemptReversalEntity v
                WHERE v.eventId = e.id)
              AND NOT EXISTS (SELECT 1 FROM AttemptResultPropagationEntity p
                WHERE p.closureEventId = e.id)
            ORDER BY COALESCE(e.updatedAt, e.createdAt) ASC
            """)
    List<UUID> findTerminalEventIdsForPurge(
            @Param("organizationId") UUID organizationId,
            @Param("statuses") List<OutboxEventStatus> statuses,
            @Param("threshold") LocalDateTime threshold,
            Pageable pageable);

    /**
     * Purges outbox events by their exact identifiers while atomically verifying they are
     * neither closure events nor referenced by financial records.
     *
     * @param ids event identifiers to delete
     * @param statuses terminal publication statuses; rows that left them since selection are kept
     * @return number of purged rows
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            DELETE FROM OutboxEventEntity e
            WHERE e.id IN :ids
              AND e.status IN :statuses
              AND e.eventType NOT IN ('CHALLENGE_COMPLETED', 'CHALLENGE_ABORTED')
              AND NOT EXISTS (SELECT 1 FROM AttemptLiquidationConfirmationEntity c
                WHERE c.closureEventId = e.id)
              AND NOT EXISTS (SELECT 1 FROM AttemptLiquidationRejectionEntity r
                WHERE r.closureEventId = e.id)
              AND NOT EXISTS (SELECT 1 FROM AttemptReversalEntity v
                WHERE v.closureEventId = e.id)
              AND NOT EXISTS (SELECT 1 FROM AttemptReversalEntity v
                WHERE v.eventId = e.id)
              AND NOT EXISTS (SELECT 1 FROM AttemptResultPropagationEntity p
                WHERE p.closureEventId = e.id)
            """)
    int deleteTerminalEventsByIds(
            @Param("ids") List<UUID> ids,
            @Param("statuses") List<OutboxEventStatus> statuses);

    /**
     * Loads one outbox row under a pessimistic write lock to settle its publication outcome.
     *
     * @param id event identifier
     * @return the locked row, when it still exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM OutboxEventEntity e WHERE e.id = :id")
    Optional<OutboxEventEntity> findByIdForUpdate(@Param("id") UUID id);

}
