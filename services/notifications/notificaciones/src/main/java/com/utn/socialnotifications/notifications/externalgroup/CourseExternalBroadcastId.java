package com.utn.socialnotifications.notifications.externalgroup;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Key of one external-group broadcast: the bus event and this consumer.
 */
public class CourseExternalBroadcastId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Bus event identifier. */
    private UUID eventId;

    /** Consumer mark. Only the external-group listener writes this value. */
    private String consumer;

    /**
     * Required by JPA.
     */
    protected CourseExternalBroadcastId() {
        // Required by JPA.
    }

    /**
     * Creates a key.
     *
     * @param event event identifier.
     * @param consumerName consumer mark.
     */
    public CourseExternalBroadcastId(final UUID event, final String consumerName) {
        this.eventId = event;
        this.consumer = consumerName;
    }

    /**
     * Compares both parts of the key.
     *
     * @param other object to compare with.
     * @return true when the event and the consumer match.
     */
    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CourseExternalBroadcastId that)) {
            return false;
        }
        return Objects.equals(eventId, that.eventId) && Objects.equals(consumer, that.consumer);
    }

    /**
     * Hash of both parts of the key.
     *
     * @return hash code.
     */
    @Override
    public int hashCode() {
        return Objects.hash(eventId, consumer);
    }
}
