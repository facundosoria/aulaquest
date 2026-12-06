package com.utn.socialnotifications.shared.kafka;

import java.time.Instant;
import java.util.UUID;

/**
 * Normalized event-bus envelope.
 *
 * @param eventId event identifier.
 * @param eventType event type.
 * @param eventVersion contract version.
 * @param timestamp event timestamp.
 * @param producer producer service.
 * @param organizationId organization that owns the event; a consumer rejects an event without it.
 * @param payload payload reader.
 */
@SuppressWarnings("PMD.CommentSize")
public record ContractEnvelope(
        UUID eventId,
        String eventType,
        Integer eventVersion,
        Instant timestamp,
        String producer,
        UUID organizationId,
        ContractPayload payload
) {

    /** Retains the historical constructor for envelopes without organization context. */
    public ContractEnvelope(final UUID legacyEventId, final String legacyEventType, final Integer legacyEventVersion,
                            final Instant legacyTimestamp, final String legacyProducer,
                            final ContractPayload legacyPayload) {
        this(legacyEventId, legacyEventType, legacyEventVersion, legacyTimestamp, legacyProducer, null, legacyPayload);
    }
}
