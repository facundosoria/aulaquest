package com.utn.socialnotifications.notifications.model;

/**
 * Publication status of an outbox event.
 */
public enum OutboxStatus {

    /**
     * Event is stored and pending publication to the message broker.
     */
    PENDING,

    /**
     * Event has been successfully published to the message broker.
     */
    PUBLISHED,

    /**
     * Event publication failed after exceeding max retry attempts.
     */
    FAILED
}
