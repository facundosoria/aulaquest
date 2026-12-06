package com.utn.socialnotifications.notifications.channels.inapp;

/**
 * Thrown when the InAppTemplateEngine receives an event type
 * that has no registered template.
 */
public class UnknownEventTypeException extends RuntimeException {

    /** Serial version UID for serialization. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception for the given unknown event type.
     *
     * @param eventType the unrecognized event type string.
     */
    public UnknownEventTypeException(final String eventType) {
        super("No in-app template registered for event type: " + eventType);
    }
}
