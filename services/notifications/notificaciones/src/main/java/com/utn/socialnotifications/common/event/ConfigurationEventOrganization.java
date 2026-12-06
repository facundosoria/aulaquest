package com.utn.socialnotifications.common.event;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the organization scope of a {@code GLOBAL_CONFIGURATION_CHANGED} envelope.
 *
 * <p>An envelope with {@code organization_id} changed the value of that organization only; an envelope
 * without it (absent, null or blank) changed the platform default, which every organization without an
 * override reads.</p>
 */
public final class ConfigurationEventOrganization {

    /** Envelope field that carries the organization of a tenant change. */
    public static final String FIELD = "organization_id";

    private ConfigurationEventOrganization() {
    }

    /**
     * Extracts the organization of the envelope.
     *
     * @param envelope parsed event envelope.
     * @return the organization, or empty for a platform-level change.
     * @throws IllegalArgumentException when the field is present but is not a UUID.
     */
    public static Optional<UUID> of(final JsonNode envelope) {
        final JsonNode node = envelope.path(FIELD);
        if (node.isMissingNode() || node.isNull() || node.asText("").isBlank()) {
            return Optional.empty();
        }
        return Optional.of(UUID.fromString(node.asText().trim()));
    }
}
