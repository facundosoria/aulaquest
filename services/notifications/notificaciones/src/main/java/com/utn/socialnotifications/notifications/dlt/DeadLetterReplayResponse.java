package com.utn.socialnotifications.notifications.dlt;

import java.util.UUID;

/**
 * Result of replaying a dead letter event back to Kafka.
 *
 * @param eventId identifier of the replayed dead letter record.
 * @param topic target Kafka topic the payload was sent to.
 * @param success true if replay was dispatched successfully.
 * @param message status description or reason for failure.
 */
public record DeadLetterReplayResponse(
        UUID eventId,
        String topic,
        boolean success,
        String message
) {
}
