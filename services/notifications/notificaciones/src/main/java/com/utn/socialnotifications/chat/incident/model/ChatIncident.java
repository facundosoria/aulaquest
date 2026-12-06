package com.utn.socialnotifications.chat.incident.model;

import com.utn.socialnotifications.chat.incident.exception.InvalidIncidentStateTransitionException;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * Exceptional retention incident created upon user report or moderation block (HU 5/3 - T01, RF-CHT-14, RSK-12).
 *
 * <p>State transitions follow strict domain rules (BR-01):
 * An incident is created in {@link ChatIncidentStatus#ABIERTO} and can only transition to
 * {@link ChatIncidentStatus#RESUELTO}. A resolved incident cannot be reopened under any circumstance.</p>
 */
@Entity
@Table(name = "chat_incident")
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment", "checkstyle:DesignForExtension"})
public class ChatIncident {

    /** Maximum column length for reason. */
    private static final int REASON_LENGTH = 30;

    /** Maximum column length for status. */
    private static final int STATUS_LENGTH = 20;

    /** Maximum column length for severity. */
    private static final int SEVERITY_LENGTH = 20;

    /** Maximum column length for report reason. */
    private static final int REPORT_REASON_LENGTH = 50;

    /** Maximum column length for report comment. */
    private static final int COMMENT_LENGTH = 500;

    /** Incident identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Associated course identifier. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Owning organization, derived by the database from the projected course. */
    @Column(name = "organization_id", insertable = false, updatable = false)
    @Generated(event = EventType.INSERT)
    private UUID organizationId;

    /** Associated chat channel identifier. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Identifier of the message that originated the incident. */
    @Column(name = "origin_message_id", nullable = false, updatable = false)
    private UUID originMessageId;

    /** Identifier of the reporting user, if created via user report. */
    @Column(name = "reporter_id", updatable = false)
    private UUID reporterId;

    /** Originating reason (USER_REPORT or MODERATION_BLOCK). */
    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = REASON_LENGTH, updatable = false)
    private ChatIncidentReason reason;

    /** Evaluated severity level (LOW, MEDIUM, HIGH). */
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", length = SEVERITY_LENGTH)
    private ModerationSeverity severity;

    /** Closed catalog reason when originated via user report. */
    @Enumerated(EnumType.STRING)
    @Column(name = "report_reason", length = REPORT_REASON_LENGTH, updatable = false)
    private ReportReason reportReason;

    /** Optional sensitive comment submitted by the reporter. */
    @Column(name = "report_comment", length = COMMENT_LENGTH, updatable = false)
    private String reportComment;

    /** Lifecycle status (ABIERTO or RESUELTO). */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private ChatIncidentStatus status;

    /** Creation / opening timestamp. */
    @Column(name = "opened_at", nullable = false, updatable = false)
    private Instant openedAt;

    /** Timestamp when the incident was marked resolved. */
    @Column(name = "resolved_at")
    private Instant resolvedAt;

    /** Identifier of the professor or administrator who resolved the incident. */
    @Column(name = "resolved_by")
    private UUID resolvedBy;

    /** Optional notes or reason recorded upon resolution. */
    @Column(name = "resolution_notes", length = COMMENT_LENGTH)
    private String resolutionNotes;

    /** Retained messages associated with this incident (origin + immediate context). */
    @OneToMany(mappedBy = "incident", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<ChatIncidentMessage> retainedMessages = new ArrayList<>();

    /**
     * Required by JPA.
     */
    protected ChatIncident() {
        // Required by JPA.
    }

    private ChatIncident(final Builder builder) {
        this.id = builder.id != null ? builder.id : UUID.randomUUID();
        this.courseId = Objects.requireNonNull(builder.courseId, "courseId must not be null");
        this.channelId = Objects.requireNonNull(builder.channelId, "channelId must not be null");
        this.originMessageId = Objects.requireNonNull(builder.originMessageId, "originMessageId must not be null");
        this.reporterId = builder.reporterId;
        this.reason = Objects.requireNonNull(builder.reason, "reason must not be null");
        this.severity = builder.severity;
        this.reportReason = builder.reportReason;
        this.reportComment = builder.reportComment;
        this.status = builder.status != null ? builder.status : ChatIncidentStatus.ABIERTO;
        this.openedAt = builder.openedAt != null ? builder.openedAt : Instant.now();
        this.resolvedAt = builder.resolvedAt;
        this.resolvedBy = builder.resolvedBy;
        this.resolutionNotes = builder.resolutionNotes;
    }

    /**
     * Creates a new builder instance.
     *
     * @return builder.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Resolves the incident with optional notes (BR-01, HU 5/3 - T05).
     *
     * @param userResolverId identifier of professor/admin resolving the incident.
     * @param notes optional resolution notes or decision reasoning.
     * @param resolutionTimestamp resolution timestamp (defaults to now if null).
     * @throws InvalidIncidentStateTransitionException if the incident is already resolved.
     */
    public void resolve(final UUID userResolverId, final String notes, final Instant resolutionTimestamp) {
        if (this.status == ChatIncidentStatus.RESUELTO) {
            throw new InvalidIncidentStateTransitionException(this.id, this.status, ChatIncidentStatus.RESUELTO);
        }
        this.status = ChatIncidentStatus.RESUELTO;
        this.resolvedBy = Objects.requireNonNull(userResolverId, "resolvedBy must not be null");
        this.resolutionNotes = notes;
        this.resolvedAt = resolutionTimestamp != null ? resolutionTimestamp : Instant.now();
    }

    /**
     * Resolves the incident (BR-01).
     *
     * @param userResolverId identifier of professor/admin resolving the incident.
     * @param resolutionTimestamp resolution timestamp (defaults to now if null).
     * @throws InvalidIncidentStateTransitionException if the incident is already resolved.
     */
    public void resolve(final UUID userResolverId, final Instant resolutionTimestamp) {
        resolve(userResolverId, null, resolutionTimestamp);
    }

    /**
     * Attempting to reopen a resolved incident is strictly forbidden (BR-01).
     *
     * @throws InvalidIncidentStateTransitionException always.
     */
    public void reopen() {
        throw new InvalidIncidentStateTransitionException(this.id, this.status, ChatIncidentStatus.ABIERTO);
    }

    /**
     * Attaches a message to this incident under the specified role (BR-03).
     *
     * @param messageId retained message identifier.
     * @param role role in incident (ORIGIN, PREVIOUS_CONTEXT, NEXT_CONTEXT).
     * @return created relation entity.
     */
    public ChatIncidentMessage addRetainedMessage(final UUID messageId, final IncidentMessageRole role) {
        Objects.requireNonNull(messageId, "messageId must not be null");
        Objects.requireNonNull(role, "role must not be null");
        for (ChatIncidentMessage existing : retainedMessages) {
            if (existing.getRole() == role) {
                throw new IllegalStateException("Incident already has a message with role " + role);
            }
        }
        final ChatIncidentMessage item = new ChatIncidentMessage(UUID.randomUUID(), this, messageId, role, Instant.now());
        retainedMessages.add(item);
        return item;
    }

    /**
     * Gets the incident identifier.
     *
     * @return id.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the associated course identifier.
     *
     * @return courseId.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the owning organization identifier.
     *
     * @return organization identifier.
     */
    public UUID getOrganizationId() {
        return organizationId;
    }

    /**
     * Gets the associated channel identifier.
     *
     * @return channelId.
     */
    public UUID getChannelId() {
        return channelId;
    }

    /**
     * Gets the origin message identifier.
     *
     * @return originMessageId.
     */
    public UUID getOriginMessageId() {
        return originMessageId;
    }

    /**
     * Gets the reporter identifier.
     *
     * @return reporterId, or null if moderation block.
     */
    public UUID getReporterId() {
        return reporterId;
    }

    /**
     * Gets the originating reason.
     *
     * @return reason.
     */
    public ChatIncidentReason getReason() {
        return reason;
    }

    /**
     * Gets the evaluated severity level.
     *
     * @return severity, or null if not classified.
     */
    public ModerationSeverity getSeverity() {
        return severity;
    }

    /**
     * Sets or updates the evaluated severity level from LLM moderation.
     *
     * @param evaluatedSeverity evaluated severity level.
     */
    public void setSeverity(final ModerationSeverity evaluatedSeverity) {
        this.severity = evaluatedSeverity;
    }

    /**
     * Gets the report reason from closed catalog.
     *
     * @return reportReason, or null if moderation block.
     */
    public ReportReason getReportReason() {
        return reportReason;
    }

    /**
     * Gets the optional reporter comment.
     *
     * @return reportComment, or null if none provided.
     */
    public String getReportComment() {
        return reportComment;
    }

    /**
     * Gets the current lifecycle status.
     *
     * @return status.
     */
    public ChatIncidentStatus getStatus() {
        return status;
    }

    /**
     * Gets the opening timestamp.
     *
     * @return openedAt.
     */
    public Instant getOpenedAt() {
        return openedAt;
    }

    /**
     * Gets the resolution timestamp.
     *
     * @return resolvedAt, or null if still open.
     */
    public Instant getResolvedAt() {
        return resolvedAt;
    }

    /**
     * Gets the resolver identifier.
     *
     * @return resolvedBy, or null if still open.
     */
    public UUID getResolvedBy() {
        return resolvedBy;
    }

    /**
     * Gets the resolution notes, if recorded.
     *
     * @return resolutionNotes, or null if none provided.
     */
    public String getResolutionNotes() {
        return resolutionNotes;
    }

    /**
     * Gets unmodifiable list of retained messages.
     *
     * @return retained messages list.
     */
    public List<ChatIncidentMessage> getRetainedMessages() {
        return Collections.unmodifiableList(retainedMessages);
    }

    @Override
    public final boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ChatIncident)) {
            return false;
        }
        final ChatIncident that = (ChatIncident) other;
        return Objects.equals(id, that.id);
    }

    @Override
    public final int hashCode() {
        return Objects.hash(id);
    }

    /**
     * Builder for {@link ChatIncident}.
     */
    public static class Builder {

        /** Incident ID. */
        private UUID id;

        /** Associated course ID. */
        private UUID courseId;

        /** Associated channel ID. */
        private UUID channelId;

        /** Message that originated the incident. */
        private UUID originMessageId;

        /** User who reported the message. */
        private UUID reporterId;

        /** Incident reason. */
        private ChatIncidentReason reason;

        /** Evaluated severity level. */
        private ModerationSeverity severity;

        /** Closed catalog reason when originated via user report. */
        private ReportReason reportReason;

        /** Optional sensitive comment submitted by the reporter. */
        private String reportComment;

        /** Incident status. */
        private ChatIncidentStatus status = ChatIncidentStatus.ABIERTO;

        /** Opening timestamp. */
        private Instant openedAt;

        /** Resolution timestamp. */
        private Instant resolvedAt;

        /** User who resolved the incident. */
        private UUID resolvedBy;

        /** Resolution notes. */
        private String resolutionNotes;

        /**
         * Sets the incident ID.
         *
         * @param incidentId identifier.
         * @return builder.
         */
        public Builder withId(final UUID incidentId) {
            this.id = incidentId;
            return this;
        }

        /**
         * Sets the course ID.
         *
         * @param course identifier.
         * @return builder.
         */
        public Builder withCourseId(final UUID course) {
            this.courseId = course;
            return this;
        }

        /**
         * Sets the channel ID.
         *
         * @param channel identifier.
         * @return builder.
         */
        public Builder withChannelId(final UUID channel) {
            this.channelId = channel;
            return this;
        }

        /**
         * Sets the origin message ID.
         *
         * @param origin message identifier.
         * @return builder.
         */
        public Builder withOriginMessageId(final UUID origin) {
            this.originMessageId = origin;
            return this;
        }

        /**
         * Sets the reporter ID.
         *
         * @param reporter user identifier.
         * @return builder.
         */
        public Builder withReporterId(final UUID reporter) {
            this.reporterId = reporter;
            return this;
        }

        /**
         * Sets the reason.
         *
         * @param incidentReason originating reason.
         * @return builder.
         */
        public Builder withReason(final ChatIncidentReason incidentReason) {
            this.reason = incidentReason;
            return this;
        }

        /**
         * Sets the severity level.
         *
         * @param moderationSeverity evaluated severity level.
         * @return builder.
         */
        public Builder withSeverity(final ModerationSeverity moderationSeverity) {
            this.severity = moderationSeverity;
            return this;
        }

        /**
         * Sets the report reason from closed catalog.
         *
         * @param catalogReason report reason.
         * @return builder.
         */
        public Builder withReportReason(final ReportReason catalogReason) {
            this.reportReason = catalogReason;
            return this;
        }

        /**
         * Sets the optional reporter comment.
         *
         * @param comment reporter comment.
         * @return builder.
         */
        public Builder withReportComment(final String comment) {
            this.reportComment = comment;
            return this;
        }

        /**
         * Sets the status.
         *
         * @param incidentStatus status.
         * @return builder.
         */
        public Builder withStatus(final ChatIncidentStatus incidentStatus) {
            this.status = incidentStatus;
            return this;
        }

        /**
         * Sets opening timestamp.
         *
         * @param opened instant.
         * @return builder.
         */
        public Builder withOpenedAt(final Instant opened) {
            this.openedAt = opened;
            return this;
        }

        /**
         * Sets resolution timestamp.
         *
         * @param resolved instant.
         * @return builder.
         */
        public Builder withResolvedAt(final Instant resolved) {
            this.resolvedAt = resolved;
            return this;
        }

        /**
         * Sets resolver identifier.
         *
         * @param resolver user identifier.
         * @return builder.
         */
        public Builder withResolvedBy(final UUID resolver) {
            this.resolvedBy = resolver;
            return this;
        }

        /**
         * Sets resolution notes.
         *
         * @param notes resolution notes.
         * @return builder.
         */
        public Builder withResolutionNotes(final String notes) {
            this.resolutionNotes = notes;
            return this;
        }

        /**
         * Builds the incident entity.
         *
         * @return incident.
         */
        public ChatIncident build() {
            return new ChatIncident(this);
        }
    }
}
