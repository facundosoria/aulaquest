package com.utn.socialnotifications.chat.moderation.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.moderation.dto.ModerationDecisionReversedPayload;
import com.utn.socialnotifications.chat.moderation.dto.ModerationIncidentCreatedPayload;
import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.model.OutboxStatus;
import com.utn.socialnotifications.chat.moderation.repository.ModerationOutboxRepository;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for enqueueing moderation events transactionally into the outbox.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class ModerationOutboxService {

    /** Event type for reversed moderation decisions. */
    public static final String EVENT_TYPE_REVERSED = "MODERATION_DECISION_REVERSED";

    /** Event type for newly created moderation incidents. */
    public static final String EVENT_TYPE_INCIDENT_CREATED = "MODERATION_INCIDENT_CREATED";

    /** Aggregate type for chat messages. */
    public static final String AGGREGATE_CHAT_MESSAGE = "ChatMessage";

    /** Producer identifier matching the contract. */
    public static final String PRODUCER_CHAT = "tema-11-chat";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(
            ModerationOutboxService.class);

    /** Repository for saving outbox events. */
    private final ModerationOutboxRepository outboxRepository;

    /** Jackson object mapper for event serialization. */
    private final ObjectMapper objectMapper;

    /**
     * Constructs the outbox service.
     *
     * @param repo outbox repository.
     * @param mapper Jackson object mapper.
     */
    public ModerationOutboxService(final ModerationOutboxRepository repo,
                                   final ObjectMapper mapper) {
        this.outboxRepository = Objects.requireNonNull(repo);
        this.objectMapper = Objects.requireNonNull(mapper).copy().findAndRegisterModules();
    }

    /**
     * Enqueues a MODERATION_DECISION_REVERSED event into the outbox.
     *
     * @param messageId chat message identifier.
     * @param decisionId opaque decision identifier received from the LLM.
     * @return the saved outbox entity.
     */
    @Transactional
    public ModerationOutboxEvent enqueueDecisionReversed(
            final UUID messageId, final UUID decisionId) {
        final ModerationDecisionReversedPayload payload =
                new ModerationDecisionReversedPayload(
                        messageId, decisionId, Instant.now());

        return enqueueEvent(AGGREGATE_CHAT_MESSAGE, messageId.toString(),
                EVENT_TYPE_REVERSED, payload);
    }

    /**
     * Enqueues a MODERATION_INCIDENT_CREATED event into the outbox.
     *
     * @param incidentId incident identifier.
     * @param messageId chat message identifier.
     * @param channelId chat channel identifier.
     * @param courseId course identifier.
     * @param senderId author identifier.
     * @param severity assigned severity level.
     * @param category detected category.
     * @return the saved outbox entity.
     */
    @Transactional
    public ModerationOutboxEvent enqueueIncidentCreated(
            final UUID incidentId,
            final UUID messageId,
            final UUID channelId,
            final UUID courseId,
            final UUID senderId,
            final String severity,
            final String category) {
        return enqueueIncidentCreated(new ModerationIncidentCreatedPayload(
                incidentId, messageId, channelId, courseId, senderId, severity, category, null));
    }

    /**
     * Enqueues a MODERATION_INCIDENT_CREATED event with a payload into the outbox.
     *
     * @param payload incident created payload.
     * @return the saved outbox entity.
     */
    @Transactional
    public ModerationOutboxEvent enqueueIncidentCreated(
            final ModerationIncidentCreatedPayload payload) {
        return enqueueEvent(AGGREGATE_CHAT_MESSAGE, payload.messageId().toString(),
                EVENT_TYPE_INCIDENT_CREATED, payload);
    }

    /**
     * Enqueues an arbitrary moderation event wrapped in an EventEnvelope.
     *
     * @param aggregateType aggregate type.
     * @param aggregateId aggregate identifier.
     * @param eventType SCREAMING_SNAKE event type.
     * @param payload event payload.
     * @return persisted outbox event.
     */
    @Transactional
    public ModerationOutboxEvent enqueueEvent(final String aggregateType,
                                              final String aggregateId,
                                              final String eventType,
                                              final Object payload) {
        final EventEnvelope<Object> envelope = EventEnvelope.create(
                eventType, PRODUCER_CHAT, payload);

        try {
            final String serializedEnvelope = objectMapper.writeValueAsString(
                    envelope);

            final ModerationOutboxEvent event = ModerationOutboxEvent.builder()
                    .eventId(envelope.eventId())
                    .aggregateType(aggregateType)
                    .aggregateId(aggregateId)
                    .eventType(eventType)
                    .payload(serializedEnvelope)
                    .status(OutboxStatus.PENDING)
                    .retryCount(0)
                    .createdAt(OffsetDateTime.now())
                    .nextAttemptAt(Instant.now())
                    .build();

            final ModerationOutboxEvent saved = outboxRepository.save(event);
            LOGGER.debug("Enqueued outbox event {} for aggregate {}",
                    saved.getEventId(), aggregateId);
            return saved;
        } catch (final JsonProcessingException ex) {
            LOGGER.error("Failed to serialize outbox event payload for {}: {}",
                    aggregateId, ex.getMessage(), ex);
            throw new IllegalArgumentException(
                    "Cannot serialize outbox payload", ex);
        }
    }
}
