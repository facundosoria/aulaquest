package com.utn.socialnotifications.chat.model;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * Composite key of a mention: one row per message and person mentioned.
 */
public final class ChatMessageMentionId implements Serializable {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /** Message identifier. */
    private UUID messageId;

    /** Person mentioned. */
    private UUID mentionedUserId;

    /**
     * Required by JPA.
     */
    public ChatMessageMentionId() {
        // Required by JPA.
    }

    /**
     * Creates the key.
     *
     * @param mentionMessageId message identifier.
     * @param mentionUserId person mentioned.
     */
    public ChatMessageMentionId(final UUID mentionMessageId, final UUID mentionUserId) {
        this.messageId = mentionMessageId;
        this.mentionedUserId = mentionUserId;
    }

    /**
     * Gets the message identifier.
     *
     * @return message identifier.
     */
    public UUID getMessageId() {
        return messageId;
    }

    /**
     * Gets the person mentioned.
     *
     * @return person mentioned.
     */
    public UUID getMentionedUserId() {
        return mentionedUserId;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ChatMessageMentionId that)) {
            return false;
        }
        return Objects.equals(messageId, that.messageId) && Objects.equals(mentionedUserId, that.mentionedUserId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(messageId, mentionedUserId);
    }
}
