package com.utn.socialnotifications.chat.pin;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One message pinned in a course group channel.
 */
@Entity
@Table(name = "chat_channel_pin")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension", "checkstyle:MissingJavadocMethod"})
public class ChatChannelPin {

    /** Row identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Channel the message belongs to. */
    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    /** Pinned message. */
    @Column(name = "message_id", nullable = false, updatable = false)
    private UUID messageId;

    /** Member who pinned it. */
    @Column(name = "pinned_by", nullable = false, updatable = false)
    private UUID pinnedBy;

    /** When it was pinned. */
    @Column(name = "pinned_at", nullable = false, updatable = false)
    private Instant pinnedAt;

    /** Required by JPA. */
    protected ChatChannelPin() {
        // Required by JPA.
    }

    /**
     * Creates a pin.
     *
     * @param pinId row identifier.
     * @param pinChannelId channel.
     * @param pinMessageId message.
     * @param pinPinnedBy member.
     * @param pinPinnedAt instant.
     */
    public ChatChannelPin(final UUID pinId, final UUID pinChannelId, final UUID pinMessageId,
                          final UUID pinPinnedBy, final Instant pinPinnedAt) {
        this.id = pinId;
        this.channelId = pinChannelId;
        this.messageId = pinMessageId;
        this.pinnedBy = pinPinnedBy;
        this.pinnedAt = pinPinnedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getChannelId() {
        return channelId;
    }

    public UUID getMessageId() {
        return messageId;
    }

    public UUID getPinnedBy() {
        return pinnedBy;
    }

    public Instant getPinnedAt() {
        return pinnedAt;
    }
}
