package com.utn.socialnotifications.notifications.externalgroup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One external-group send. The bell's processed_events row does not count as this.
 */
@Entity
@Table(name = "course_external_broadcast")
@IdClass(CourseExternalBroadcastId.class)
public class CourseExternalBroadcast {

    /** Consumer stored when every requested channel has settled. */
    public static final String CONSUMER = "external-group-broadcast";

    /** Consumer stored when Telegram accepted this event, or the bot was removed. */
    public static final String TELEGRAM = "external-group-telegram";

    /** Consumer stored when Discord accepted this event. */
    public static final String DISCORD = "external-group-discord";

    /** Consumer column length. */
    public static final int CONSUMER_LENGTH = 64;

    /** Bus event that was posted. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Consumer mark. */
    @Id
    @Column(name = "consumer", nullable = false, updatable = false, length = CONSUMER_LENGTH)
    private String consumer;

    /** Moment the post was accepted. */
    @Column(name = "published_at", nullable = false)
    private Instant publishedAt;

    /**
     * Required by JPA.
     */
    protected CourseExternalBroadcast() {
        // Required by JPA.
    }

    /**
     * Records that this consumer posted the event.
     *
     * @param event bus event identifier.
     * @param when moment the post finished.
     */
    public CourseExternalBroadcast(final UUID event, final Instant when) {
        this(event, CONSUMER, when);
    }

    /**
     * Records that one channel posted the event.
     *
     * @param event bus event identifier.
     * @param consumerName channel mark.
     * @param when moment the post finished.
     */
    public CourseExternalBroadcast(final UUID event, final String consumerName, final Instant when) {
        this.eventId = event;
        this.consumer = consumerName;
        this.publishedAt = when;
    }
}
