package com.utn.socialnotifications.notifications.dlt;

import java.time.Instant;
import java.util.UUID;

/**
 * Audit record of a message sent to a Dead Letter Topic (DLT).
 *
 * @param id unique identifier of the dead letter entry.
 * @param topic source Kafka topic.
 * @param partition partition index of the source record.
 * @param offset offset of the source record.
 * @param recordKey key of the Kafka message, or null.
 * @param payload body payload of the message.
 * @param exceptionType fully-qualified or simple class name of the failure exception.
 * @param errorMessage descriptive message of the failure.
 * @param failedAt timestamp when the failure occurred.
 * @param fatal true if the failure was a fatal poison pill; false if retries exhausted.
 * @param reprocessed true if this record has been replayed to Kafka.
 * @param reprocessedAt timestamp when replay succeeded, or null.
 */
public record DeadLetterEventRecord(
        UUID id,
        String topic,
        int partition,
        long offset,
        String recordKey,
        String payload,
        String exceptionType,
        String errorMessage,
        Instant failedAt,
        boolean fatal,
        boolean reprocessed,
        Instant reprocessedAt
) {
    /**
     * Returns a new copy of this record marked as reprocessed.
     *
     * @param when timestamp of reprocessing.
     * @return updated record.
     */
    public DeadLetterEventRecord markReprocessed(final Instant when) {
        return new DeadLetterEventRecord(
                id,
                topic,
                partition,
                offset,
                recordKey,
                payload,
                exceptionType,
                errorMessage,
                failedAt,
                fatal,
                true,
                when
        );
    }
}
