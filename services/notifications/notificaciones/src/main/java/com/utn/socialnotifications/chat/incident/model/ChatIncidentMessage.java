package com.utn.socialnotifications.chat.incident.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Associates a message (origin or conversational context) with a protective chat incident (HU 5/3 - T01, BR-02, BR-03).
 */
@Entity
@Table(name = "chat_incident_message")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class ChatIncidentMessage {

    /** Maximum role column length. */
    private static final int ROLE_LENGTH = 30;

    /** Unique relationship record identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Associated chat incident holding this message. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "incident_id", nullable = false, updatable = false)
    private ChatIncident incident;

    /** Retained chat message identifier. */
    @Column(name = "message_id", nullable = false, updatable = false)
    private UUID messageId;

    /** Role of this message within the incident (ORIGIN, PREVIOUS_CONTEXT, NEXT_CONTEXT). */
    @Enumerated(EnumType.STRING)
    @Column(name = "role_in_incident", nullable = false, length = ROLE_LENGTH, updatable = false)
    private IncidentMessageRole role;

    /** Timestamp when the message was attached to the incident. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Default constructor required by JPA.
     */
    protected ChatIncidentMessage() {
        // Required by JPA
    }

    /**
     * Constructs a chat incident message record.
     *
     * @param targetId identifier.
     * @param targetIncident parent incident.
     * @param targetMessageId retained message identifier.
     * @param targetRole role in the incident.
     * @param targetCreatedAt creation timestamp.
     */
    public ChatIncidentMessage(final UUID targetId,
                               final ChatIncident targetIncident,
                               final UUID targetMessageId,
                               final IncidentMessageRole targetRole,
                               final Instant targetCreatedAt) {
        this.id = targetId != null ? targetId : UUID.randomUUID();
        this.incident = Objects.requireNonNull(targetIncident, "incident must not be null");
        this.messageId = Objects.requireNonNull(targetMessageId, "messageId must not be null");
        this.role = Objects.requireNonNull(targetRole, "role must not be null");
        this.createdAt = targetCreatedAt != null ? targetCreatedAt : Instant.now();
    }

    /**
     * Gets the record identifier.
     *
     * @return id.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the parent incident.
     *
     * @return incident.
     */
    public ChatIncident getIncident() {
        return incident;
    }

    /**
     * Gets the retained message identifier.
     *
     * @return messageId.
     */
    public UUID getMessageId() {
        return messageId;
    }

    /**
     * Gets the role of the message within the incident.
     *
     * @return role.
     */
    public IncidentMessageRole getRole() {
        return role;
    }

    /**
     * Gets the creation timestamp.
     *
     * @return createdAt.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public final boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ChatIncidentMessage)) {
            return false;
        }
        final ChatIncidentMessage that = (ChatIncidentMessage) other;
        return Objects.equals(id, that.id);
    }

    @Override
    public final int hashCode() {
        return Objects.hash(id);
    }
}
