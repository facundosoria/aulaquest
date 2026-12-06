package com.utn.socialnotifications.notifications.dlt;

import com.fasterxml.jackson.core.JacksonException;
import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.kafka.common.errors.SerializationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.stereotype.Service;

/**
 * Service for tracking, auditing, and reprocessing events diverted to Dead Letter Topics (DLT).
 */
@Service
public class DeadLetterAuditService {

    /**
     * Failures that end the same way on every attempt. The Kafka error
     * handler does not retry them and the audit records them as fatal;
     * both read this one list, so they cannot disagree.
     */
    public static final List<Class<? extends Exception>> FATAL_EXCEPTIONS = List.of(
            DeserializationException.class,
            MessageConversionException.class,
            JacksonException.class,
            SerializationException.class,
            IllegalArgumentException.class,
            MissingEventOrganizationException.class);

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(DeadLetterAuditService.class);

    /** Max number of dead letter records to keep in memory buffer. */
    private static final int MAX_BUFFER_CAPACITY = 500;

    /** In-memory store of dead letter records. */
    private final Map<UUID, DeadLetterEventRecord> records = new ConcurrentHashMap<>();

    /** Optional Kafka template for replaying events back to their source topics. */
    private final KafkaTemplate<String, String> kafkaTemplate;

    /**
     * Creates the audit service.
     *
     * @param template optional Kafka template for event replay.
     */
    public DeadLetterAuditService(@Autowired(required = false) final KafkaTemplate<String, String> template) {
        this.kafkaTemplate = template;
    }

    /**
     * Records a failed message sent to a Dead Letter Topic.
     *
     * @param topic source Kafka topic.
     * @param partition partition index.
     * @param offset message offset.
     * @param key message key.
     * @param payload message body.
     * @param exception root or wrapper exception that caused failure.
     * @param fatal true if classified as an unrecoverable poison pill.
     * @return created audit record.
     */
    public DeadLetterEventRecord record(final String topic,
                                        final int partition,
                                        final long offset,
                                        final String key,
                                        final String payload,
                                        final Throwable exception,
                                        final boolean fatal) {
        pruneIfNecessary();
        UUID id = UUID.randomUUID();
        String exType = exception != null ? exception.getClass().getSimpleName() : "UnknownException";
        String exMsg = exception != null && exception.getMessage() != null
                ? exception.getMessage() : "No error message provided";

        DeadLetterEventRecord entry = new DeadLetterEventRecord(
                id,
                topic,
                partition,
                offset,
                key,
                payload,
                exType,
                exMsg,
                Instant.now(),
                fatal,
                false,
                null
        );
        records.put(id, entry);
        LOGGER.warn("Recorded DLT event id={} for topic={} fatal={} reason={}", id, topic, fatal, exMsg);
        return entry;
    }

    /**
     * Lists recorded dead letter events with optional filtering.
     *
     * @param topic optional topic filter.
     * @param fatal optional fatal status filter.
     * @param reprocessed optional reprocessed status filter.
     * @return filtered list sorted by failedAt descending.
     */
    public List<DeadLetterEventRecord> listEvents(final String topic,
                                                  final Boolean fatal,
                                                  final Boolean reprocessed) {
        return records.values().stream()
                .filter(r -> topic == null || topic.equalsIgnoreCase(r.topic()))
                .filter(r -> fatal == null || r.fatal() == fatal)
                .filter(r -> reprocessed == null || r.reprocessed() == reprocessed)
                .sorted(Comparator.comparing(DeadLetterEventRecord::failedAt).reversed())
                .toList();
    }

    /**
     * Finds a single dead letter record by identifier.
     *
     * @param id record identifier.
     * @return record if found, or empty.
     */
    public Optional<DeadLetterEventRecord> getEvent(final UUID id) {
        return Optional.ofNullable(records.get(id));
    }

    /**
     * Replays a dead letter event back to its source topic.
     *
     * @param id record identifier.
     * @return replay response describing the result.
     */
    public DeadLetterReplayResponse replay(final UUID id) {
        DeadLetterEventRecord record = records.get(id);
        if (record == null) {
            return new DeadLetterReplayResponse(id, null, false, "Record not found");
        }
        if (record.reprocessed()) {
            return new DeadLetterReplayResponse(id, record.topic(), true, "Already reprocessed");
        }
        try {
            if (kafkaTemplate != null) {
                if (record.recordKey() != null) {
                    kafkaTemplate.send(record.topic(), record.recordKey(), record.payload());
                } else {
                    kafkaTemplate.send(record.topic(), record.payload());
                }
            } else {
                LOGGER.info("KafkaTemplate unavailable (dev/test profile); replay marked without network dispatch for id={}", id);
            }
            DeadLetterEventRecord updated = record.markReprocessed(Instant.now());
            records.put(id, updated);
            LOGGER.info("Successfully reprocessed DLT event id={} to topic={}", id, record.topic());
            return new DeadLetterReplayResponse(id, record.topic(), true, "Dispatched to Kafka topic");
        } catch (Exception ex) {
            LOGGER.error("Failed to replay DLT event id={}: {}", id, ex.getMessage(), ex);
            return new DeadLetterReplayResponse(id, record.topic(), false, "Replay failed: " + ex.getMessage());
        }
    }

    /**
     * Replays all unreprocessed dead letter events matching an optional topic.
     *
     * @param topic optional topic filter.
     * @return list of replay responses.
     */
    public List<DeadLetterReplayResponse> replayAll(final String topic) {
        List<DeadLetterEventRecord> pending = listEvents(topic, null, false);
        List<DeadLetterReplayResponse> responses = new ArrayList<>();
        for (DeadLetterEventRecord entry : pending) {
            responses.add(replay(entry.id()));
        }
        return responses;
    }

    /**
     * Returns an aggregated summary of all recorded dead letters.
     *
     * @return summary response.
     */
    public DeadLetterSummaryResponse getSummary() {
        long total = records.size();
        long fatalCount = records.values().stream().filter(DeadLetterEventRecord::fatal).count();
        long transientCount = total - fatalCount;
        long reprocessedCount = records.values().stream().filter(DeadLetterEventRecord::reprocessed).count();
        return new DeadLetterSummaryResponse(total, fatalCount, transientCount, reprocessedCount);
    }

    /**
     * Determines whether an exception is an unrecoverable poison pill,
     * looking through the causes the listener container wraps it in.
     *
     * @param throwable candidate exception.
     * @return true if non-retryable fatal error; false if transient.
     */
    public static boolean isFatalException(final Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (isFatalType(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean isFatalType(final Throwable candidate) {
        for (final Class<? extends Exception> fatal : FATAL_EXCEPTIONS) {
            if (fatal.isInstance(candidate)) {
                return true;
            }
        }
        return false;
    }

    private void pruneIfNecessary() {
        if (records.size() >= MAX_BUFFER_CAPACITY) {
            records.values().stream()
                    .min(Comparator.comparing(DeadLetterEventRecord::failedAt))
                    .ifPresent(oldest -> records.remove(oldest.id()));
        }
    }
}
