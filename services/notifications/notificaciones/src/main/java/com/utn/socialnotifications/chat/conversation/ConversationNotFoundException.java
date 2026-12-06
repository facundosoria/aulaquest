package com.utn.socialnotifications.chat.conversation;

/**
 * The room id is not a conversation row.
 */
public final class ConversationNotFoundException extends RuntimeException {

    /** Serialization id. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the miss.
     */
    public ConversationNotFoundException() {
        super("conversation not found");
    }
}
