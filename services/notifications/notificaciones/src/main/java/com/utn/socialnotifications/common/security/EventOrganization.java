package com.utn.socialnotifications.common.security;

import java.util.UUID;

/** Reads the organization an inbound event belongs to; there is no default for events without one. */
public final class EventOrganization {

    private EventOrganization() {
    }

    /**
     * Requires the {@code organization_id} of an event envelope.
     *
     * @param eventOrganizationId {@code organization_id} of the envelope, possibly null.
     * @return the event organization.
     * @throws MissingEventOrganizationException when the envelope carries none; the event goes straight
     *     to the dead-letter topic, without retries.
     */
    public static UUID require(final UUID eventOrganizationId) {
        if (eventOrganizationId == null) {
            throw new MissingEventOrganizationException();
        }
        return eventOrganizationId;
    }
}
