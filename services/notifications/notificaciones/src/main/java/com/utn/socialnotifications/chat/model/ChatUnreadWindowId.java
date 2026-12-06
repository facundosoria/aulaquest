package com.utn.socialnotifications.chat.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of one unread grouping window.
 */
public final class ChatUnreadWindowId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Notification recipient. */
    private UUID recipient_id;

    /** Conversation identifier. */
    private UUID channel_id;

    /**
     * Required by JPA.
     */
    public ChatUnreadWindowId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param window_recipient_id notification recipient.
     * @param window_channel_id conversation identifier.
     */
    public ChatUnreadWindowId(final UUID window_recipient_id, final UUID window_channel_id) {
        this.recipient_id = window_recipient_id;
        this.channel_id = window_channel_id;
    }

    /**
     * Gets the recipient identifier.
     *
     * @return recipient identifier.
     */
    public UUID get_recipient_id() {
        return recipient_id;
    }

    /**
     * Gets the channel identifier.
     *
     * @return channel identifier.
     */
    public UUID get_channel_id() {
        return channel_id;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ChatUnreadWindowId that)) {
            return false;
        }
        return Objects.equals(recipient_id, that.recipient_id) && Objects.equals(channel_id, that.channel_id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(recipient_id, channel_id);
    }
}
