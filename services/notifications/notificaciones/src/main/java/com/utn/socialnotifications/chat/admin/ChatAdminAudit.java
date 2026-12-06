package com.utn.socialnotifications.chat.admin;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One trace of an administrative support action (HU3/5, T06): the ADMIN who acted, the user contacted,
 * the support channel, the motive and the origin.
 *
 * <p>It is append-only: nothing updates or deletes these rows.</p>
 */
@Entity
@Table(name = "chat_admin_audit")
@SuppressWarnings("PMD.CommentSize")
public class ChatAdminAudit {

    /** Reason column length, the same cap as the channel. */
    private static final int REASON_LENGTH = 100;

    /** IP column length. */
    private static final int IP_LENGTH = 64;

    /** Audit identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** ADMIN who acted. */
    @Column(name = "admin_user_id", nullable = false, updatable = false)
    private UUID adminUserId;

    /** User the ADMIN contacted. */
    @Column(name = "recipient_user_id", nullable = false, updatable = false)
    private UUID recipientUserId;

    /** Support channel the action happened in. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Motive of contact declared when the channel was opened. */
    @Column(name = "reason", length = REASON_LENGTH, updatable = false)
    private String reason;

    /** When the action happened. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Origin of the request, or null when it cannot be resolved (a WebSocket send). */
    @Column(name = "ip", length = IP_LENGTH, updatable = false)
    private String ip;

    /**
     * Required by JPA.
     */
    protected ChatAdminAudit() {
        // Required by JPA.
    }

    /**
     * Creates an audit row.
     *
     * @param auditId audit identifier.
     * @param admin who acted.
     * @param recipient user contacted.
     * @param channel support channel.
     * @param motive motive of contact, possibly null.
     * @param when when it happened.
     * @param origin origin of the request, possibly null.
     */
    public ChatAdminAudit(final UUID auditId, final UUID admin, final UUID recipient, final UUID channel,
                          final String motive, final Instant when, final String origin) {
        this.id = auditId;
        this.adminUserId = admin;
        this.recipientUserId = recipient;
        this.channelId = channel;
        this.reason = motive;
        this.createdAt = when;
        this.ip = origin;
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
     * Gets the ADMIN who acted.
     *
     * @return admin identifier.
     */
    public UUID getAdminUserId() {
        return adminUserId;
    }

    /**
     * Gets the user contacted.
     *
     * @return recipient identifier.
     */
    public UUID getRecipientUserId() {
        return recipientUserId;
    }

    /**
     * Gets the support channel.
     *
     * @return channel identifier.
     */
    public UUID getChannelId() {
        return channelId;
    }

    /**
     * Gets the motive of contact.
     *
     * @return reason, possibly null.
     */
    public String getReason() {
        return reason;
    }

    /**
     * Gets when the action happened.
     *
     * @return creation timestamp.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Gets the origin of the request.
     *
     * @return IP, or null when it could not be resolved.
     */
    public String getIp() {
        return ip;
    }
}
