package com.utn.socialnotifications.chat.retention.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Access audit trace recorded each time a retained channel message history is consulted (HU 5/2 - T06, BR-03).
 */
@Entity
@Table(name = "chat_channel_retention_access_audit")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class ChatChannelRetentionAccessAudit {

    /** Maximum column length for roles. */
    private static final int ROLES_MAX_LENGTH = 255;

    /** Unique audit identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Retained channel identifier whose history was accessed. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** User who accessed the history. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Roles held by the user at access time. */
    @Column(name = "user_roles", length = ROLES_MAX_LENGTH, updatable = false)
    private String userRoles;

    /** Timestamp when the access occurred. */
    @Column(name = "accessed_at", nullable = false, updatable = false)
    private Instant accessedAt;

    /**
     * Default constructor for JPA.
     */
    protected ChatChannelRetentionAccessAudit() {
        // JPA requirement
    }

    /**
     * Creates an access audit record.
     *
     * @param auditId unique identifier.
     * @param targetChannelId channel accessed.
     * @param targetUserId user accessing.
     * @param targetRoles roles held by user.
     * @param timestamp access timestamp.
     */
    public ChatChannelRetentionAccessAudit(final UUID auditId,
                                          final UUID targetChannelId,
                                          final UUID targetUserId,
                                          final String targetRoles,
                                          final Instant timestamp) {
        this.id = Objects.requireNonNull(auditId, "auditId must not be null");
        this.channelId = Objects.requireNonNull(targetChannelId, "channelId must not be null");
        this.userId = Objects.requireNonNull(targetUserId, "userId must not be null");
        this.userRoles = targetRoles;
        this.accessedAt = Objects.requireNonNull(timestamp, "timestamp must not be null");
    }

    /**
     * Gets the audit identifier.
     *
     * @return audit identifier.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the channel identifier.
     *
     * @return channel identifier.
     */
    public UUID getChannelId() {
        return channelId;
    }

    /**
     * Gets the user identifier.
     *
     * @return user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the user roles.
     *
     * @return user roles.
     */
    public String getUserRoles() {
        return userRoles;
    }

    /**
     * Gets the access timestamp.
     *
     * @return access timestamp.
     */
    public Instant getAccessedAt() {
        return accessedAt;
    }
}
