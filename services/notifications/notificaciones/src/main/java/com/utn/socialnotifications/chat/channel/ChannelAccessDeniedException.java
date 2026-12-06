package com.utn.socialnotifications.chat.channel;

/**
 * Raised when a caller who is not a member asks for a course channel or its history.
 *
 * <p>Mapped to 403, distinct from the 409 the conversation endpoints use, because the story fixes
 * that code for a non-member (HU3/1, T06).</p>
 */
@SuppressWarnings("PMD.CommentSize")
public class ChannelAccessDeniedException extends RuntimeException {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     */
    public ChannelAccessDeniedException() {
        super("the caller is not a member of the channel");
    }
}
