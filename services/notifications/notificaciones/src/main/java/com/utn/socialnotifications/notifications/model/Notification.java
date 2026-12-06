package com.utn.socialnotifications.notifications.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * In-app notification shown in the frontend bell, scoped to a single recipient.
 */
@Entity
@Table(name = "notifications")
@SuppressWarnings("PMD.CommentSize")
public class Notification {

    /** Event type maximum length. */
    private static final int EVENT_TYPE_LENGTH = 120;

    /** Title maximum length. */
    private static final int TITLE_LENGTH = 160;

    /** Body maximum length. */
    private static final int BODY_LENGTH = 500;

    /** Notification identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Source event identifier. */
    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    /** Event type. */
    @Column(name = "event_type", nullable = false, length = EVENT_TYPE_LENGTH)
    private String eventType;

    /** User this notification belongs to. */
    @Column(name = "recipient_id", nullable = false)
    private UUID recipientId;

    /** Organization owning both the event and this recipient. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Short notification headline. */
    @Column(name = "title", nullable = false, length = TITLE_LENGTH)
    private String title;

    /** Notification body. */
    @Column(name = "body", nullable = false, length = BODY_LENGTH)
    private String body;

    /** Raw payload variables, kept for the templating engine. */
    @Column(name = "metadata", columnDefinition = "TEXT")
    private String metadata;

    /** True when the user already opened it. */
    @Column(name = "read", nullable = false)
    private boolean read;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * Required by JPA.
     */
    protected Notification() {
        // Required by JPA.
    }

    /**
     * Creates a notification scoped to the source event's organization.
     *
     * @param notificationId notification identifier.
     * @param sourceEventId source event identifier.
     * @param sourceEventType event type.
     * @param notificationOwner recipient account and owning organization.
     * @param content rendered title, body and metadata.
     * @param notificationRead read flag.
     * @param createdTimestamp creation timestamp.
     */
    private Notification(final UUID notificationId,
                         final UUID sourceEventId,
                         final String sourceEventType,
                         final NotificationOwner notificationOwner,
                         final NotificationContent content,
                         final boolean notificationRead,
                         final Instant createdTimestamp) {
        this.id = notificationId;
        this.eventId = sourceEventId;
        this.eventType = sourceEventType;
        NotificationOwner owner = Objects.requireNonNull(notificationOwner, "notificationOwner is required");
        this.recipientId = owner.userId();
        this.organizationId = Objects.requireNonNull(owner.organizationId(), "organizationId is required");
        this.title = content.title();
        this.body = content.body();
        this.metadata = content.metadata();
        this.read = notificationRead;
        this.createdAt = createdTimestamp;
    }

    /**
     * Builds an unread notification for the event's effective organization.
     *
     * @param envelope consumed event.
     * @param recipientId resolved recipient.
     * @param organizationId effective organization from the event policy.
     * @param objectMapper JSON mapper for the notification body and metadata.
     * @return notification.
     */
    public static Notification from(final EventEnvelope<?> envelope, final UUID recipientId,
                                    final UUID organizationId, final ObjectMapper objectMapper) {
        NotificationContent content = new NotificationContent(
                envelope.eventType(),
                bodyFromPayload(envelope.payload(), objectMapper),
                metadataFromPayload(envelope.payload(), objectMapper));
        return from(envelope, recipientId, organizationId, content);
    }

    /**
     * Builds a template-rendered notification for the effective event organization.
     *
     * @param envelope consumed event.
     * @param recipientId resolved recipient.
     * @param organizationId effective organization from the event policy.
     * @param title rendered title.
     * @param body rendered body.
     * @param objectMapper mapper for event metadata.
     * @return notification.
     */
    public static Notification rendered(final EventEnvelope<?> envelope, final UUID recipientId,
                                        final UUID organizationId, final String title, final String body,
                                        final ObjectMapper objectMapper) {
        NotificationContent content = new NotificationContent(
                truncate(title, TITLE_LENGTH),
                truncate(body, BODY_LENGTH),
                metadataFromPayload(envelope.payload(), objectMapper));
        return from(envelope, recipientId, organizationId, content);
    }

    /**
     * Creates an unread notification owned by an organization, for listeners that derive the
     * organization themselves instead of reading it from an {@link EventEnvelope}.
     *
     * @param sourceEventId source event identifier.
     * @param sourceEventType event type.
     * @param owner recipient account and owning organization.
     * @param content rendered title, body and metadata.
     * @return the notification.
     */
    public static Notification forOwner(final UUID sourceEventId, final String sourceEventType,
                                        final NotificationOwner owner, final NotificationContent content) {
        return forOwner(UUID.randomUUID(), sourceEventId, sourceEventType, owner, content, Instant.now());
    }

    /**
     * Creates an unread notification with a known identifier, owned by an organization.
     *
     * @param notificationId notification identifier.
     * @param sourceEventId source event identifier.
     * @param sourceEventType event type.
     * @param owner recipient account and owning organization.
     * @param content rendered title, body and metadata.
     * @param createdTimestamp creation timestamp.
     * @return the notification.
     */
    public static Notification forOwner(final UUID notificationId, final UUID sourceEventId,
                                        final String sourceEventType, final NotificationOwner owner,
                                        final NotificationContent content, final Instant createdTimestamp) {
        return new Notification(notificationId, sourceEventId, sourceEventType, owner, content, false,
                createdTimestamp);
    }

    private static Notification from(final EventEnvelope<?> envelope, final UUID recipientId,
                                     final UUID organizationId,
                                     final NotificationContent content) {
        return new Notification(
                UUID.randomUUID(),
                envelope.eventId(),
                envelope.eventType(),
                new NotificationOwner(recipientId, organizationId),
                content,
                false,
                Instant.now()
        );
    }

    private static String bodyFromPayload(final Object payload, final ObjectMapper objectMapper) {
        return truncate(jsonFromPayload(payload, objectMapper), BODY_LENGTH);
    }

    private static String truncate(final String text, final int maxLength) {
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    private static String metadataFromPayload(final Object payload, final ObjectMapper objectMapper) {
        if (payload == null) {
            return null;
        }
        return jsonFromPayload(payload, objectMapper);
    }

    private static String jsonFromPayload(final Object payload, final ObjectMapper objectMapper) {
        if (payload == null) {
            return "";
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            return payload.toString();
        }
    }

    /**
     * Marks the notification as read.
     */
    public void markRead() {
        this.read = true;
    }

    /**
     * Gets the notification identifier.
     *
     * @return notification identifier.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the source event identifier.
     *
     * @return event identifier.
     */
    public UUID getEventId() {
        return eventId;
    }

    /**
     * Gets the event type.
     *
     * @return event type.
     */
    public String getEventType() {
        return eventType;
    }

    /**
     * Gets the recipient identifier.
     *
     * @return recipient identifier.
     */
    public UUID getRecipientId() {
        return recipientId;
    }

    /**
     * Gets the owning organization.
     *
     * @return organization identifier.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets the title.
     *
     * @return title.
     */
    public String getTitle() {
        return title;
    }

    /**
     * Gets the body.
     *
     * @return body.
     */
    public String getBody() {
        return body;
    }

    /**
     * Gets the raw payload metadata.
     *
     * @return metadata JSON, or null when the event had no payload.
     */
    public String getMetadata() {
        return metadata;
    }

    /**
     * Returns whether the notification was read.
     *
     * @return true when read.
     */
    public boolean isRead() {
        return read;
    }

    /**
     * Gets the creation timestamp.
     *
     * @return creation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
