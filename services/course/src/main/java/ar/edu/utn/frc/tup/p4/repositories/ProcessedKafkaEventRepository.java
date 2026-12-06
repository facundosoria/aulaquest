package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ProcessedKafkaEvent;
import ar.edu.utn.frc.tup.p4.entities.ProcessedKafkaEventId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.UUID;

/** Persistence for the Kafka Inbox. */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface ProcessedKafkaEventRepository extends JpaRepository<ProcessedKafkaEvent, ProcessedKafkaEventId> {

    /**
     * Claims an event while ignoring a redelivery.
     *
     * @param eventId event contract identifier
     * @param consumerName logical consumer that owns the inbox record
     * @param eventType event contract type
     * @param processedAt time at which this consumer accepted the event
     * @return one when this transaction owns the event, zero when it was already processed
     */
    @Modifying
    @Query(value = "MERGE INTO processed_kafka_events target "
            + "USING (VALUES (:eventId, :consumerName, :eventType, CAST(:processedAt AS timestamp with time zone))) "
            + "AS source(event_id, consumer_name, event_type, processed_at) "
            + "ON target.consumer_name = source.consumer_name AND target.event_id = source.event_id "
            + "WHEN NOT MATCHED THEN INSERT (event_id, consumer_name, event_type, processed_at) "
            + "VALUES (source.event_id, source.consumer_name, source.event_type, source.processed_at)", nativeQuery = true)
    int claim(@Param("eventId") UUID eventId, @Param("consumerName") String consumerName,
              @Param("eventType") String eventType, @Param("processedAt") Instant processedAt);
}
