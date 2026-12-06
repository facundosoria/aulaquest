package com.utn.socialnotifications.chat.moderation.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Records a pending moderation hold that expired without a verdict.
 */
@Entity
@Table(name = "chat_moderation_expiry")
public class ChatModerationExpiry {

    /** Message whose pending publication expired. */
    @Id
    @Column(name = "message_id", nullable = false, updatable = false)
    private UUID messageId;

    /** When the hold was discarded. */
    @Column(name = "expired_at", nullable = false, updatable = false)
    private Instant expiredAt;

    /**
     * Required by JPA.
     */
    protected ChatModerationExpiry() {
        // Required by JPA.
    }

    /**
     * Creates an expiry record.
     *
     * @param expiryMessageId expired message identifier.
     * @param expiryTimestamp expiry timestamp.
     */
    public ChatModerationExpiry(final UUID expiryMessageId, final Instant expiryTimestamp) {
        this.messageId = expiryMessageId;
        this.expiredAt = expiryTimestamp;
    }

    /**
     * Gets the expired message identifier.
     *
     * @return message identifier.
     */
    public UUID getMessageId() {
        return messageId;
    }

    /**
     * Gets when the hold expired.
     *
     * @return expiry timestamp.
     */
    public Instant getExpiredAt() {
        return expiredAt;
    }
}
