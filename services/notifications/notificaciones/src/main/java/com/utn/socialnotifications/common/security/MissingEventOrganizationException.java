package com.utn.socialnotifications.common.security;

/**
 * Raised for an event without {@code organization_id}. It fails the same way on every attempt, so the
 * Kafka error handler does not retry it and routes it to the dead-letter topic at once.
 */
public class MissingEventOrganizationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Creates the refusal. */
    public MissingEventOrganizationException() {
        super("Event has no organization_id");
    }
}
