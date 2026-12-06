package com.utn.socialnotifications.chat.channel;

/**
 * Raised when the history is asked around a message that is not a visible line of that channel
 * (HU3/16): it does not exist, belongs to another channel, or moderation kept it out of the room.
 *
 * <p>Mapped to 404, so a caller cannot tell a message of another channel from one that does not
 * exist.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public class ChannelMessageNotFoundException extends RuntimeException {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     */
    public ChannelMessageNotFoundException() {
        super("the message is not a line of the channel");
    }
}
