package com.utn.socialnotifications.chat.repository;

import com.utn.socialnotifications.chat.model.RetentionClass;
import java.util.UUID;

/**
 * What the course purge needs to know about a message to plan its deletes: who it is, which message it
 * answers and how it is classified. A projection, so a channel is planned without loading entities.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChatMessagePurgeRef {

    /**
     * Message identifier.
     *
     * @return the id.
     */
    UUID getId();

    /**
     * Message this one answers, if any.
     *
     * @return the parent id, or {@code null} for a root message.
     */
    UUID getParentMessageId();

    /**
     * Retention classification.
     *
     * @return the retention class.
     */
    RetentionClass getRetentionClass();
}
