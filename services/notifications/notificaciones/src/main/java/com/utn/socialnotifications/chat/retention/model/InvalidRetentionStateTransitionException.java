package com.utn.socialnotifications.chat.retention.model;

import java.util.UUID;

/**
 * Thrown when an invalid state transition is attempted in the channel retention lifecycle (HU 5/2, BR-03).
 */
@SuppressWarnings("PMD.CommentSize")
public class InvalidRetentionStateTransitionException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /**
     * Constructs a transition exception.
     *
     * @param channelId channel identifier.
     * @param from current status.
     * @param to attempted target status.
     */
    public InvalidRetentionStateTransitionException(final UUID channelId,
                                                    final RetentionStatus from,
                                                    final RetentionStatus to) {
        super(String.format("Invalid retention state transition for channel %s: cannot transition from %s to %s",
                channelId, from, to));
    }
}
