package com.utn.socialnotifications.chat.conversation;

/**
 * The pair is not allowed to open or reopen that room.
 */
public final class ConversationDeniedException extends RuntimeException {

    /** Serialization id. */
    private static final long serialVersionUID = 1L;

    /** Why the room was refused. */
    private final DenyReason denial;

    /**
     * Creates the refusal.
     *
     * @param denyReason why the room was refused.
     */
    public ConversationDeniedException(final DenyReason denyReason) {
        super(denyReason.name());
        this.denial = denyReason;
    }

    /**
     * Gets the refusal.
     *
     * @return denial reason.
     */
    public DenyReason reason() {
        return denial;
    }
}
