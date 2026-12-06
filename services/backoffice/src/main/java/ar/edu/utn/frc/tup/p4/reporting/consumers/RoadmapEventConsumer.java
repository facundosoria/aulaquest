package ar.edu.utn.frc.tup.p4.reporting.consumers;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumer of the Roadmap (T10) events, S7 7.5. Off unless
 * {@code ingestion.sources.t10.enabled=true}, the default of the prod profile.
 * The contract is roadmap-events-v1 of tpi-roadmap (#360): NODE_COMPLETED,
 * NODE_UNLOCKED, BADGE_AWARDED and ROADMAP_MANDATORY_AVAILABILITY_CHANGED on
 * {@code ingestion.topics.roadmap-events}. {@code sandbox.events} belongs to
 * the Sandbox theme (T06) and must not be read here.
 */
@Component
@ConditionalOnProperty(name = "ingestion.sources.t10.enabled", havingValue = "true")
@RequiredArgsConstructor
public class RoadmapEventConsumer {

    /** Source team code recorded in the ingestion counters (roadmap). */
    static final String SOURCE_TEAM = "T10";

    /** Logical consumer name recorded in the idempotency registry. */
    static final String CONSUMER_NAME = "roadmap-events-consumer";

    /** Shared envelope-only ingestion. */
    private final RawEnvelopeIngestor rawEnvelopeIngestor;

    /**
     * Handles a raw Kafka record from the Roadmap topic.
     *
     * @param record the Kafka record (value = envelope)
     */
    @KafkaListener(
            topics = "${ingestion.topics.roadmap-events}",
            groupId = "${ingestion.consumer.group-id}")
    @Transactional
    public void onRoadmapEvent(ConsumerRecord<String, String> record) {
        rawEnvelopeIngestor.ingest(record, SOURCE_TEAM, CONSUMER_NAME);
    }
}
