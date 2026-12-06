package com.utn.socialnotifications.chat.message.thread;

/**
 * A reply that cannot be sent.
 */
public final class ReplyRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why it was refused. */
    private final ReplyRejection rejection;

    /**
     * Creates the refusal.
     *
     * @param replyRejection why it was refused.
     */
    public ReplyRejectedException(final ReplyRejection replyRejection) {
        super(replyRejection.name());
        this.rejection = replyRejection;
    }

    /**
     * Creates the refusal, keeping what caused it.
     *
     * @param replyRejection why it was refused.
     * @param cause what caused it.
     */
    public ReplyRejectedException(final ReplyRejection replyRejection, final Throwable cause) {
        super(replyRejection.name(), cause);
        this.rejection = replyRejection;
    }

    /**
     * Why it was refused.
     *
     * @return the reason.
     */
    public ReplyRejection reason() {
        return rejection;
    }
}
