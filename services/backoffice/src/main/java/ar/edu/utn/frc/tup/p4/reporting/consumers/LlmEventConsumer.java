package ar.edu.utn.frc.tup.p4.reporting.consumers;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;

// llm.events is the single topic of the LLM domain (Skill Hub
// llm-service-kafka-contract v15): it also carries ATTEMPT_CLOSED from
// practice-service, with the whole student transcript, and MESSAGE_UNBLOCKED
// for the chat. The contract asks consumers to keep only the scores.
/**
 * Consumer of {@code llm.events} (T07), 08-T1. Off unless
 * {@code ingestion.sources.t07.enabled=true}, which the prod profile
 * turns on by default (contract tpi-llm#280, closed). Stores the raw
 * envelope of the scores only.
 */
@Component
@ConditionalOnProperty(name = "ingestion.sources.t07.enabled", havingValue = "true")
@RequiredArgsConstructor
public class LlmEventConsumer {

    /** Source team code recorded in the ingestion counters (LLM evaluation). */
    static final String SOURCE_TEAM = "T07";

    /** Logical consumer name recorded in the idempotency registry. */
    static final String CONSUMER_NAME = "llm-events-consumer";

    /** Event types the Backoffice stores; any other one is ignored. */
    static final Set<String> SCORE_EVENT_TYPES = Set.of("SCORE_CALCULATED", "SCORE_DEFERRED");

    /** Shared envelope-only ingestion. */
    private final RawEnvelopeIngestor rawEnvelopeIngestor;

    /** Handler for T07 provider credential audit events on {@code llm.events}. */
    private final LlmCredentialAuditIngestionHandler credentialAuditIngestionHandler;

    /** Transaction of the score ingestion; the credential handler opens its own. */
    private final TransactionTemplate transactionTemplate;

    // Not transactional on purpose: a credential event resolves the actor
    // name (directory I/O) before its own write transaction, so no database
    // connection is held while the directory answers.
    /**
     * Handles a raw Kafka record from {@code llm.events}.
     *
     * @param record Kafka record (key = attemptId or credentialId)
     */
    @KafkaListener(
            topics = "${ingestion.topics.llm-events}",
            groupId = "${ingestion.consumer.group-id}")
    public void onLlmEvent(ConsumerRecord<String, String> record) {
        if (credentialAuditIngestionHandler.handleIfCredentialAudit(record)) {
            return;
        }
        transactionTemplate.executeWithoutResult(status ->
                rawEnvelopeIngestor.ingest(record, SOURCE_TEAM, CONSUMER_NAME, SCORE_EVENT_TYPES));
    }
}
