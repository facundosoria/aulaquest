package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.events.OutboxEventRequestDto;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import ar.edu.utn.frc.tup.p4.administration.repositories.OutboxMessageRepository;
import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes any domain event of the Backoffice into the Transactional Outbox.
 * It builds the six-field platform envelope once, inside the business
 * transaction; the outbox publisher only forwards the stored row.
 */
@Service
@RequiredArgsConstructor
public class DomainEventOutboxImpl implements DomainEventOutbox {

    /** Version of the event contract agreed with T11. */
    public static final int EVENT_VERSION = 1;

    /** Canonical producer name agreed with T11 (tema-XX-service-name). */
    public static final String PRODUCER = "tema-12-backoffice-service";

    /** Outbox rows repository. */
    private final OutboxMessageRepository outboxMessageRepository;

    /** JSON mapper used to serialize the envelope. */
    private final ObjectMapper objectMapper;

    /**
     * Stores the event as a PENDING outbox row with the trace of the request.
     * A blank topic is stored as null, so the default topic is used.
     * @param event the event to store
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(OutboxEventRequestDto event) {
        validate(event);

        OutboxMessage message = new OutboxMessage();
        message.setAggregateType(event.getAggregateType());
        message.setAggregateId(event.getAggregateId());
        message.setParamKey(event.getPartitionKey());
        message.setEventType(event.getEventType());
        message.setPayload(buildEnvelope(event));
        message.setStatus(OutboxStatus.PENDING);
        message.setCreatedAt(OffsetDateTime.now());
        message.setRequestId(MDC.get(GatewayAuthenticationFilter.MDC_REQUEST_ID));
        message.setTraceparent(MDC.get(GatewayAuthenticationFilter.MDC_TRACEPARENT));
        message.setTopic(StringUtils.hasText(event.getTopic()) ? event.getTopic() : null);
        message.setOrganizationId(event.getOrganizationId());

        outboxMessageRepository.save(message);
    }

    /**
     * Rejects events that could not be routed nor identified by consumers.
     * @param event the event to check
     */
    private void validate(OutboxEventRequestDto event) {
        if (event == null) {
            throw new IllegalArgumentException("The outbox event must not be null");
        }
        requireText(event.getAggregateType(), "aggregateType");
        requireText(event.getAggregateId(), "aggregateId");
        requireText(event.getPartitionKey(), "partitionKey");
        requireText(event.getEventType(), "eventType");
        if (event.getPayload() == null) {
            throw new IllegalArgumentException("The outbox event payload must not be null");
        }
    }

    /**
     * Fails when a mandatory text field is missing.
     * @param value value to check
     * @param field name of the field, used in the error message
     */
    private void requireText(String value, String field) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException("The outbox event " + field + " must not be blank");
        }
    }

    /**
     * Builds the six-field platform envelope and serializes it as JSON.
     * @param event the event to wrap
     * @return the serialized envelope
     */
    private String buildEnvelope(OutboxEventRequestDto event) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event_id", UUID.randomUUID().toString());
        envelope.put("event_type", event.getEventType());
        envelope.put("event_version", EVENT_VERSION);
        envelope.put("timestamp", Instant.now().toString());
        envelope.put("producer", PRODUCER);
        if (event.getOrganizationId() != null) {
            envelope.put("organization_id", event.getOrganizationId());
        }
        envelope.put("payload", event.getPayload());
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException serializationFailure) {
            throw new IllegalStateException(
                    "The " + event.getEventType() + " event could not be serialized",
                    serializationFailure);
        }
    }
}
