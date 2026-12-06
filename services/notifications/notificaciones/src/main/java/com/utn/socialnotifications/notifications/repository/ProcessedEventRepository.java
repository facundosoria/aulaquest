package com.utn.socialnotifications.notifications.repository;

import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.query.Param;

/**
 * Repository for processed event identifiers.
 */
public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, UUID> {

    /**
     * Inserts a processed-event row only when {@code eventId} is not already present.
     * Uses {@code ON CONFLICT DO NOTHING} so the operation is atomic and never raises
     * a constraint error — even under concurrent duplicate deliveries.
     *
     * @param eventId       event to claim.
     * @param processedAt   timestamp of the claim.
     * @param consumerGroup consumer group claiming the event.
     * @return 1 if the row was inserted (event was new), 0 if it already existed.
     */
    @Modifying
    @Query(value = """
            INSERT INTO processed_events (event_id, processed_at, consumer_group)
            VALUES (:eventId, :processedAt, :consumerGroup)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("eventId") UUID eventId,
            @Param("processedAt") Instant processedAt,
            @Param("consumerGroup") String consumerGroup
    );
}
