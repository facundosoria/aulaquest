package com.utn.socialnotifications.chat.message;

/**
 * The text filter refused the content, so the message is not stored.
 */
public final class ContentRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the content was refused. */
    private final ContentRejection rejection;

    /**
     * Creates the refusal.
     *
     * @param contentRejection why the content was refused.
     */
    public ContentRejectedException(final ContentRejection contentRejection) {
        super(contentRejection.name());
        this.rejection = contentRejection;
    }

    /**
     * Gets the reason.
     *
     * @return why the content was refused.
     */
    public ContentRejection reason() {
        return rejection;
    }
}
