package com.utn.socialnotifications.roadmap.health;

/**
 * Signals that the Roadmap health contract could not be consumed.
 */
public final class RoadmapHealthException extends RuntimeException {

    /**
     * Creates an exception with a message.
     *
     * @param message failure description.
     */
    public RoadmapHealthException(final String message) {
        super(message);
    }

    /**
     * Creates an exception with a message and cause.
     *
     * @param message failure description.
     * @param cause underlying failure.
     */
    public RoadmapHealthException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
