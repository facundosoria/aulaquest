package com.utn.socialnotifications.chat.message;

/**
 * A rule of the authorization chain refused the sender.
 */
public final class SendDeniedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the message was refused. */
    private final DenialReason denial;

    /**
     * Creates the refusal.
     *
     * @param denialReason why the message was refused.
     */
    public SendDeniedException(final DenialReason denialReason) {
        super(denialReason.name());
        this.denial = denialReason;
    }

    /**
     * Gets the reason.
     *
     * @return why the message was refused.
     */
    public DenialReason reason() {
        return denial;
    }
}
