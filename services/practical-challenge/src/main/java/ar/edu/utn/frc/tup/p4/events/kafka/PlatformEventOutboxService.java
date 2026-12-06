package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;

import lombok.RequiredArgsConstructor;

import org.springframework.kafka.support.JacksonMapperUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

/**
 * Persists platform events in the transaction that produced the fact, so a
 * broker outage or a crash after the commit delays the delivery instead of
 * losing the event. The three events of this service
 * ({@code PRACTICAL_CONTENT_PERSISTED}, {@code ATTEMPT_FINALIZED} and
 * {@code CHALLENGE_CORRECTED}) share this queue, the wire format and the
 * dispatcher.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PlatformEventOutboxService {

    /**
     * Version of the payload shape of every event this service publishes.
     * All three were introduced on the platform bus with this shape, so this
     * is their first (and, so far, only) version.
     */
    private static final int EVENT_VERSION = 1;

    /** Pending delivery queue. */
    private final PlatformEventOutboxRepository repository;
    /** Platform event names and destination. */
    private final PlatformEventBusProperties properties;

    /**
     * Wire mapper of every platform event: plain JSON text whose keys are
     * declared on the envelope and payload classes ({@code snake_case}, except
     * {@link RetestFinishedPayload}, whose camelCase keys are its consumer's contract),
     * decimals in plain notation (a quality never travels as {@code 1E+2}).
     * Current bodies are sent verbatim after the organization check. This mapper
     * defines the wire format; {@code contratos-kafka} version 13 forbids
     * serializers that inject private class names in the message headers,
     * and plain string serialization cannot.
     * @return the platform event wire mapper
     */
    static JsonMapper wireMapper() {
        return JacksonMapperUtils.enhancedJsonMapper().rebuild()
                .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN).build();
    }

    /**
     * Stores one platform event for the dispatcher, inside the caller's
     * transaction: a rollback drops the event together with the state change
     * it describes. A serialization failure (not expected for these payloads)
     * rolls the transaction back so the caller can retry the whole fact.
     * @param eventType the event type name
     * @param messageKey the business aggregate id used as the Kafka key
     * @param aggregateType the type of the local aggregate
     * @param organizationId the owning organization; {@code null} only for global catalogue events
     * @param payload the event payload
     */
    @Transactional
    public void enqueue(String eventType, String messageKey, PlatformEventAggregateType aggregateType,
            UUID organizationId, Object payload) {
        if (organizationId == null && aggregateType != PlatformEventAggregateType.CATALOG) {
            throw new IllegalStateException("Cannot enqueue a platform event without an organization");
        }
        Instant now = Instant.now();
        EventEnvelope<Object> envelope = new EventEnvelope<>(UUID.randomUUID(), eventType, EVENT_VERSION, now,
                properties.getProducer(), payload, organizationId);
        String body;
        try {
            body = wireMapper().writeValueAsString(envelope);
        } catch (JacksonException failure) {
            throw new IllegalStateException("Could not serialize " + eventType, failure);
        }
        repository.save(PlatformEventOutboxEntity.builder().messageKey(messageKey)
                .aggregateType(aggregateType).organizationId(organizationId)
                .topic(properties.getTopic()).eventBody(body).createdAt(now).build());
    }
    /**
     * Tells whether an event of the type was ever enqueued for the key.
     * @param eventType the event type name
     * @param messageKey the business aggregate id used as the Kafka key
     * @return true when the outbox holds such an event, published or not
     */
    @Transactional(readOnly = true)
    public boolean hasEvent(String eventType, String messageKey) {
        return repository.existsByMessageKeyAndEventBodyContaining(messageKey, eventType);
    }
}
