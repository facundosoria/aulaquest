package com.utn.socialnotifications.chat.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * A member of the channel that a group message mentions (HU3/16).
 *
 * <p>Stored with the message, because a message held by moderation is only announced when it is
 * allowed, long after the request that named the people is gone.</p>
 */
@Entity
@Table(name = "chat_message_mention")
@IdClass(ChatMessageMentionId.class)
@SuppressWarnings("PMD.CommentSize")
public class ChatMessageMention {

    /** Message identifier. */
    @Id
    @Column(name = "message_id", nullable = false, updatable = false)
    private UUID messageId;

    /** Person mentioned. */
    @Id
    @Column(name = "mentioned_user_id", nullable = false, updatable = false)
    private UUID mentionedUserId;

    /**
     * Required by JPA.
     */
    protected ChatMessageMention() {
        // Required by JPA.
    }

    /**
     * Creates a mention.
     *
     * @param mentionMessageId message identifier.
     * @param mentionUserId person mentioned.
     */
    public ChatMessageMention(final UUID mentionMessageId, final UUID mentionUserId) {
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
}
