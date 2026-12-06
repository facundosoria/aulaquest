package com.utn.socialnotifications.chat.moderation.model;

/**
 * Status of an outbox event lifecycle.
 */
public enum OutboxStatus {
    /** Event is pending to be sent to Kafka. */
    PENDING,
    /** Event was successfully published to Kafka. */
    PROCESSED,
    /** Event failed after reaching max retries. */
    FAILED
}
