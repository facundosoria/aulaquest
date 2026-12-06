package ar.edu.utn.frc.tup.p4.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonPointer;
import tools.jackson.databind.JsonNode;

import java.util.Optional;
import java.util.UUID;

/**
 * HU112 - Checks the organization asserted by a consumed event before it can act on a local row.
 *
 * <p>The envelope field {@code organization_id} and Kafka header, when present, must be valid UUIDs and agree.
 * Events without an organization are rejected so the listener retries and dead-letters them. Events belonging to
 * another organization are ignored before idempotency is claimed.</p>
 */
@Slf4j
@Component
public class EventOrganizationCheck {

    /** The envelope field with the organization of the event. */
    static final String ORGANIZATION_FIELD = "organization_id";

    /** Parsed envelope path for the organization field. */
    private final JsonPointer organizationPointer;

    /** Compiles the field path once so each event can be checked without reparsing it. */
    public EventOrganizationCheck() {
        organizationPointer = JsonPointer.compile("/" + ORGANIZATION_FIELD);
    }

    /**
     * Requires a valid organization asserted in the envelope or Kafka header.
     *
     * @param envelope           the parsed envelope
     * @param headerOrganization the {@code organization_id} Kafka header, or {@code null}
     * @return the organization asserted by the event
     * @throws IllegalArgumentException if the organization is missing, malformed, or inconsistent
     */
    public UUID requireOrganization(final JsonNode envelope, final String headerOrganization) {
        final JsonNode field = envelope.at(organizationPointer);
        final Optional<UUID> inEnvelope = field.isString() ? uuid(field.asText()) : Optional.empty();
        final Optional<UUID> inHeader = headerOrganization == null ? Optional.empty() : uuid(headerOrganization);
        final boolean malformedEnvelope = !field.isMissingNode() && !field.isNull() && inEnvelope.isEmpty();
        if (malformedEnvelope || headerOrganization != null && inHeader.isEmpty()) {
            throw new IllegalArgumentException("Event organization_id is invalid");
        }
        if (inEnvelope.isPresent() && inHeader.isPresent() && !inEnvelope.equals(inHeader)) {
            throw new IllegalArgumentException("Event organization_id differs between envelope and header");
        }
        return inEnvelope.or(() -> inHeader)
                .orElseThrow(() -> new IllegalArgumentException("Event organization_id is required"));
    }

    /**
     * Whether the event belongs to the organization of a local row.
     *
     * @param eventOrganization the organization asserted by the event
     * @param rowOrganization   the organization of the local row the event acts on
     * @param eventId           for the log
     * @return {@code true} if the event and row belong to the same organization
     */
    public boolean allows(final UUID eventOrganization, final UUID rowOrganization, final UUID eventId) {
        if (!eventOrganization.equals(rowOrganization)) {
            log.warn("[HU112] Event belongs to another organization; ignoring it | eventId={}", eventId);
            return false;
        }
        return true;
    }

    private static Optional<UUID> uuid(final String value) {
        try {
            final UUID organization = UUID.fromString(value);
            return organization.toString().equalsIgnoreCase(value)
                    ? Optional.of(organization) : Optional.empty();
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
