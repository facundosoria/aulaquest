package com.utn.socialnotifications.chat.conversation;

/**
 * The actor declared in the body is not the authenticated caller.
 */
public final class ActorMismatchException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Reason code returned to the client. */
    public static final String REASON = "ACTOR_MISMATCH";

    /**
     * Creates the refusal.
     */
    public ActorMismatchException() {
        super(REASON);
    }
}
