package com.utn.socialnotifications.chat.moderation.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * Moderation incident record linked to a blocked chat message (HU 4/5 - T03).
 */
@Entity
@Table(name = "chat_moderation_incident")
@SuppressWarnings("PMD.CommentSize")
public class ChatModerationIncident {

    /** Maximum category name length. */
    private static final int CATEGORY_LENGTH = 100;

    /** Incident identifier. */
    @Id
    @Column(name = "incident_id", nullable = false, updatable = false)
    private UUID incidentId;

    /** Message that triggered the moderation filter. */
    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    /** Current incident lifecycle status. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private IncidentStatus status;

    /** Severity evaluated by the filter, in the vocabulary of the G03 contract. */
    @Enumerated(EnumType.STRING)
    @Column(name = "severity")
    private ModerationSeverity severity;

    /** Category detected by filter. */
    @Column(name = "category", length = CATEGORY_LENGTH)
    private String category;

    /** Protective retention hold preventing physical purge (RF-CHT-14). */
    @Column(name = "retention_hold", nullable = false)
    private boolean retentionHold;

    /** Creation timestamp in UTC. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Last update timestamp in UTC. */
    @Column(name = "updated_at")
    private Instant updatedAt;

    /**
     * Organization of the message's channel. Never written by the application: the database derives
     * it from the message when the incident is inserted (V101), so no writer can file an incident
     * under another organization.
     */
    @Column(name = "organization_id", insertable = false, updatable = false)
    @Generated(event = EventType.INSERT)
    private UUID organizationId;

    /** Course of the message's channel, derived by the database like {@link #organizationId}; null outside a course. */
    @Column(name = "course_id", insertable = false, updatable = false)
    @Generated(event = EventType.INSERT)
    private UUID courseId;

    /** Decision identifier received from LLM moderation service. */
    @Column(name = "decision_id")
    private UUID decisionId;

    /**
     * Required by JPA.
     */
    protected ChatModerationIncident() {
        // Required by JPA.
    }

    private ChatModerationIncident(final Builder builder) {
        this.incidentId = builder.incidentId;
        this.messageId = builder.messageId;
        this.status = builder.status;
        this.severity = builder.severity;
        this.category = builder.category;
        this.retentionHold = builder.retentionHold;
        this.createdAt = builder.createdAt;
        this.updatedAt = builder.updatedAt;
        this.decisionId = builder.decisionId;
    }

    /**
     * Creates a new builder instance.
     *
     * @return builder instance.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Gets the incident identifier.
     *
     * @return incident UUID.
     */
    public UUID getIncidentId() {
        return incidentId;
    }

    /**
     * Gets the linked message identifier.
     *
     * @return message UUID.
     */
    public UUID getMessageId() {
        return messageId;
    }

    /**
     * Gets the incident status.
     *
     * @return incident status.
     */
    public IncidentStatus getStatus() {
        return status;
    }

    /**
     * Updates the incident status.
     *
     * @param newStatus next status.
     */
    public void setStatus(final IncidentStatus newStatus) {
        this.status = newStatus;
    }

    /**
     * Gets the severity level.
     *
     * @return severity.
     */
    public ModerationSeverity getSeverity() {
        return severity;
    }

    /**
     * Updates the severity level.
     *
     * @param newSeverity next severity.
     */
    public void setSeverity(final ModerationSeverity newSeverity) {
        this.severity = newSeverity;
    }

    /**
     * Gets the incident category.
     *
     * @return category string.
     */
    public String getCategory() {
        return category;
    }

    /**
     * Updates the incident category.
     *
     * @param newCategory next category string.
     */
    public void setCategory(final String newCategory) {
        this.category = newCategory;
    }

    /**
     * Checks if retention hold is active.
     *
     * @return true if retention hold is active.
     */
    public boolean isRetentionHold() {
        return retentionHold;
    }

    /**
     * Sets retention hold status.
     *
     * @param hold true to retain against physical purges.
     */
    public void setRetentionHold(final boolean hold) {
        this.retentionHold = hold;
    }

    /**
     * Gets creation timestamp.
     *
     * @return creation instant.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Gets last update timestamp.
     *
     * @return update instant.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Sets update timestamp.
     *
     * @param updated instant.
     */
    public void setUpdatedAt(final Instant updated) {
        this.updatedAt = updated;
    }

    /**
     * Gets the organization of the message's channel.
     *
     * @return organization identifier.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets the course of the message's channel.
     *
     * @return course identifier, or null when the channel is outside any course.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the decision identifier.
     *
     * @return decision UUID.
     */
    public UUID getDecisionId() {
        return decisionId;
    }

    /**
     * Sets the decision identifier.
     *
     * @param decision decision UUID.
     */
    public void setDecisionId(final UUID decision) {
        this.decisionId = decision;
    }

    /**
     * Builder for {@link ChatModerationIncident}.
     */
    public static class Builder {

        /** Incident ID. */
        private UUID incidentId;

        /** Message ID. */
        private UUID messageId;

        /** Status. */
        private IncidentStatus status = IncidentStatus.PENDING;

        /** Severity. */
        private ModerationSeverity severity = ModerationSeverity.MEDIUM;

        /** Category. */
        private String category;

        /** Retention hold. */
        private boolean retentionHold = true;

        /** Created at. */
        private Instant createdAt;

        /** Updated at. */
        private Instant updatedAt;

        /** Decision ID. */
        private UUID decisionId;

        /**
         * Sets incident ID.
         *
         * @param incident identifier.
         * @return builder.
         */
        public Builder withIncidentId(final UUID incident) {
            this.incidentId = incident;
            return this;
        }

        /**
         * Sets message ID.
         *
         * @param message identifier.
         * @return builder.
         */
        public Builder withMessageId(final UUID message) {
            this.messageId = message;
            return this;
        }

        /**
         * Sets status.
         *
         * @param incidentStatus status.
         * @return builder.
         */
        public Builder withStatus(final IncidentStatus incidentStatus) {
            this.status = incidentStatus;
            return this;
        }

        /**
         * Sets severity.
         *
         * @param sev severity level.
         * @return builder.
         */
        public Builder withSeverity(final ModerationSeverity sev) {
            this.severity = sev;
            return this;
        }

        /**
         * Sets category.
         *
         * @param cat category.
         * @return builder.
         */
        public Builder withCategory(final String cat) {
            this.category = cat;
            return this;
        }

        /**
         * Sets retention hold flag.
         *
         * @param hold retention hold.
         * @return builder.
         */
        public Builder withRetentionHold(final boolean hold) {
            this.retentionHold = hold;
            return this;
        }

        /**
         * Sets created at timestamp.
         *
         * @param created creation instant.
         * @return builder.
         */
        public Builder withCreatedAt(final Instant created) {
            this.createdAt = created;
            return this;
        }

        /**
         * Sets updated at timestamp.
         *
         * @param updated update instant.
         * @return builder.
         */
        public Builder withUpdatedAt(final Instant updated) {
            this.updatedAt = updated;
            return this;
        }

        /**
         * Sets decision ID.
         *
         * @param decision decision identifier.
         * @return builder.
         */
        public Builder withDecisionId(final UUID decision) {
            this.decisionId = decision;
            return this;
        }

        /**
         * Builds the entity.
         *
         * @return incident instance.
         */
        public ChatModerationIncident build() {
            return new ChatModerationIncident(this);
        }
    }
}
