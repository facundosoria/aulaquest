package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesEventProjection;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

// LIFE_CREDITED and LIFE_DEBITED also feed the current lives of the teacher
// panel (V51) in the same transaction. Every event is stored raw as before,
// except an unusable LIFE_*: it only goes to the DLT, with its eventId free.
/**
 * Consumer of {@code accounting.events} (T08), S7 7.5. Off unless
 * {@code ingestion.sources.t08.enabled=true}, which the prod profile
 * turns on by default (contract AGREED v1). Stores the raw envelope and,
 * for the lives events, keeps the balance of each student.
 */
@Component
@ConditionalOnProperty(name = "ingestion.sources.t08.enabled", havingValue = "true")
@RequiredArgsConstructor
public class EconomyTransactionConsumer {

    /** Source team code recorded in the ingestion counters (bank). */
    static final String SOURCE_TEAM = "T08";

    /** Logical consumer name recorded in the idempotency registry. */
    static final String CONSUMER_NAME = "economy-transactions-consumer";

    /** Shared envelope-only ingestion. */
    private final RawEnvelopeIngestor rawEnvelopeIngestor;

    /** Current lives of the students, from the lives events. */
    private final StudentLivesEventProjection studentLivesEventProjection;

    /**
     * Handles a raw Kafka record from {@code accounting.events}.
     *
     * @param record the Kafka record (value = envelope)
     */
    @KafkaListener(
            topics = "${ingestion.topics.accounting-events}",
            groupId = "${ingestion.consumer.group-id}")
    @Transactional
    public void onEconomyTransaction(ConsumerRecord<String, String> record) {
        rawEnvelopeIngestor.ingest(record, SOURCE_TEAM, CONSUMER_NAME, studentLivesEventProjection);
    }
}
