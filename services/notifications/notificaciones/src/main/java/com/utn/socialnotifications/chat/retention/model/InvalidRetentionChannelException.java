package com.utn.socialnotifications.chat.retention.model;

import com.utn.socialnotifications.chat.model.RetentionClass;
import java.util.UUID;

/**
 * Thrown when attempting to register retention on a non-ACADEMIC channel (HU 5/2, BR-02).
 */
@SuppressWarnings("PMD.CommentSize")
public class InvalidRetentionChannelException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception.
     *
     * @param channelId channel identifier.
     * @param retentionClass actual retention class provided.
     */
    public InvalidRetentionChannelException(final UUID channelId, final RetentionClass retentionClass) {
        super(String.format(
                "Cannot register retention for channel %s: only ACADEMIC channels are permitted, but found %s",
                channelId, retentionClass));
    }
}
