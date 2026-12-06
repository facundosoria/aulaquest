package com.utn.socialnotifications.chat.model;

/** Publication state of a chat outbox row. */
public enum ChatOutboxStatus {
    /** Waiting to be sent. */
    PENDING,

    /** Sent and acknowledged by Kafka. */
    PUBLISHED,

    /** Retry budget exhausted. */
    FAILED
}
