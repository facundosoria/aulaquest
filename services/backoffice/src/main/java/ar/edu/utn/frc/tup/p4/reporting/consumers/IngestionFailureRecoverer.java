package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureDiagnostics;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureReport;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.kafka.support.KafkaUtils;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

// Also a RetryListener, to know how many deliveries a record had: a
// non-retryable exception gives up on the first one.
/**
 * Last step of the Kafka error handler (ingestion monitor, V155): a reporting
 * record whose retries ran out leaves a PROCESSING_ERROR row in
 * ingestion_failure instead of only a log line. KafkaConsumerConfig calls it
 * once the record is on its DLT.
 */
@Slf4j
@Component
public class IngestionFailureRecoverer implements ConsumerRecordRecoverer, RetryListener {

    /** Records whose attempts are kept at once; the oldest goes first. */
    static final int MAX_TRACKED_RECORDS = 1_000;

    /** Envelope shape, to resolve the organization of the failed record. */
    private static final TypeReference<EventEnvelope<JsonNode>> ENVELOPE_TYPE = new TypeReference<>() { };

    /** Which source a topic belongs to. */
    private final IngestionSourceCatalog catalog;

    /** Writes the failure row. */
    private final IngestionRecorder ingestionRecorder;

    /** Reads the envelope fields of the failed record, when it has them. */
    private final ObjectMapper objectMapper;

    /** Resolves the organization of the failed record, as its consumer did. */
    private final KafkaOrganizationResolver organizationResolver;

    /** Group of the reporting ingestion consumers. */
    private final String ingestionGroupId;

    // A record that failed once and then succeeded never reaches accept(), so
    // its entry would stay forever: the bound keeps the map small.
    /** Failed deliveries so far, by topic-partition@offset. */
    private final Map<String, Integer> attempts = Collections.synchronizedMap(
            new LinkedHashMap<>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
                    return size() > MAX_TRACKED_RECORDS;
                }
            });

    /**
     * Creates the recoverer.
     * @param sourceCatalog which source a topic belongs to
     * @param recorder writes the failure row
     * @param mapper reads the envelope fields of the failed record
     * @param resolver resolves the organization of the failed record
     * @param groupId value of {@code ingestion.consumer.group-id}
     */
    public IngestionFailureRecoverer(IngestionSourceCatalog sourceCatalog, IngestionRecorder recorder,
            ObjectMapper mapper, KafkaOrganizationResolver resolver,
            @Value("${ingestion.consumer.group-id}") String groupId) {
        this.catalog = sourceCatalog;
        this.ingestionRecorder = recorder;
        this.objectMapper = mapper;
        this.organizationResolver = resolver;
        this.ingestionGroupId = groupId;
    }

    /**
     * Remembers the delivery that just failed.
     *
     * @param record the record
     * @param ex what it threw
     * @param deliveryAttempt number of the delivery, from 1
     */
    @Override
    public void failedDelivery(ConsumerRecord<?, ?> record, Exception ex, int deliveryAttempt) {
        attempts.put(keyOf(record), deliveryAttempt);
        log.warn("Delivery {} of {} record partition={} offset={} failed: {}", deliveryAttempt,
                record.topic(), record.partition(), record.offset(),
                IngestionFailureDiagnostics.describe(rootCause(ex)));
    }

    // The failure is logged in any case, as the default recoverer did. A
    // record of another group (parameter catalog, outbox) or of a topic no
    // reporting consumer reads is only logged. If the row cannot be written
    // (the database is what failed), the record is still skipped: blocking
    // the partition would stop every later event of the source.
    /**
     * Logs the skipped record and records it as a processing failure.
     *
     * @param record the record whose retries ran out
     * @param exception the last exception it threw
     */
    @Override
    public void accept(ConsumerRecord<?, ?> record, Exception exception) {
        record(record, exception, false);
    }

    /**
     * Logs the record its retries sent to the DLT and records it as a
     * processing failure, marked as dead-lettered.
     *
     * @param record the record whose retries ran out, already on its DLT
     * @param exception the last exception it threw
     */
    public void recordDeadLettered(ConsumerRecord<?, ?> record, Exception exception) {
        record(record, exception, true);
    }

    /**
     * Tells whether the record belongs to a source filtered by event type,
     * whose records must not be copied to the DLT of a shared topic.
     *
     * @param record the failed record
     * @return true for T07 and T05 records, false for any other record
     */
    public boolean isTypeFiltered(ConsumerRecord<?, ?> record) {
        String producer = text(envelopeOf(record.value()), "producer");
        return catalog.sourceOf(record.topic(), producer)
                .map(IngestionSource::typeFiltered)
                .orElse(false);
    }

    private void record(ConsumerRecord<?, ?> record, Exception exception, boolean deadLettered) {
        int deliveries = Optional.ofNullable(attempts.remove(keyOf(record))).orElse(1);
        Throwable cause = rootCause(exception);
        log.error("{} {} record partition={} offset={} after {} deliveries: {}",
                deadLettered ? "Dead-lettered" : "Skipped", record.topic(), record.partition(),
                record.offset(), deliveries, IngestionFailureDiagnostics.describe(cause));
        if (!ingestionGroupId.equals(KafkaUtils.getConsumerGroupId())) {
            return;
        }
        JsonNode envelope = envelopeOf(record.value());
        String producer = text(envelope, "producer");
        Optional<IngestionSource> source = catalog.sourceOf(record.topic(), producer);
        if (source.isEmpty()) {
            return;
        }
        IngestionFailureReport report = new IngestionFailureReport(source.get().sourceTeam(),
                source.get().consumer(), record.topic(), record.partition(), record.offset(),
                record.key() == null ? null : record.key().toString(), text(envelope, "event_id"),
                text(envelope, "event_type"), producer, organizationOf(record),
                IngestionFailureReason.PROCESSING_ERROR, IngestionFailureDiagnostics.describe(cause), deadLettered,
                deliveries);
        try {
            ingestionRecorder.recordFailure(report);
        } catch (RuntimeException e) {
            log.error("Could not record the failure of {} partition={} offset={}: {}",
                    record.topic(), record.partition(), record.offset(), IngestionFailureDiagnostics.describe(e));
        }
    }

    private static String keyOf(ConsumerRecord<?, ?> record) {
        return record.topic() + "-" + record.partition() + "@" + record.offset();
    }

    // The container wraps what the listener threw (in a
    // ListenerExecutionFailedException): the innermost cause tells what broke.
    private static Throwable rootCause(Throwable exception) {
        Throwable cause = exception;
        while (cause.getCause() != null && !cause.getCause().equals(cause)) {
            cause = cause.getCause();
        }
        return cause;
    }

    // Same resolution as the consumer: a record without a trusted, active
    // organization (or that cannot be read again) is kept without one, so
    // only the platform sees it.
    private UUID organizationOf(ConsumerRecord<?, ?> record) {
        if (!(record.value() instanceof String json)) {
            return null;
        }
        try {
            return organizationResolver.resolve(objectMapper.readValue(json, ENVELOPE_TYPE), record);
        } catch (JsonProcessingException | RuntimeException e) {
            return null;
        }
    }

    private JsonNode envelopeOf(Object value) {
        if (!(value instanceof String json)) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static String text(JsonNode envelope, String field) {
        if (envelope == null) {
            return null;
        }
        JsonNode node = envelope.get(field);
        return node == null || node.isNull() || !node.isValueNode() ? null : node.asText();
    }
}
