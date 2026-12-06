package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeArchivedOutbox;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeResultsPublishedPayload;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Serializes manual node results publication events and records them in the outbox (#614).
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChallengeResultsPublishedOutbox {

    /** Outbox persistence logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeResultsPublishedOutbox.class);

    /** Outbox event persistence. */
    private final OutboxEventRepository outboxEvents;
    /** Jackson 3 mapper for persisted wire payloads. */
    private final ObjectMapper mapper;
    /** Application clock. */
    private final Clock clock;

    /**
     * Creates the transactional outbox adapter for manual results publication events.
     *
     * @param outboxRepository outbox persistence
     * @param jsonMapper payload serializer
     * @param timeSource application clock
     */
    public ChallengeResultsPublishedOutbox(
            OutboxEventRepository outboxRepository,
            ObjectMapper jsonMapper,
            Clock timeSource) {
        this.outboxEvents = outboxRepository;
        this.mapper = jsonMapper;
        this.clock = timeSource;
    }

    /**
     * Records a {@link ChallengeEventTypes#CHALLENGE_RESULTS_PUBLISHED} event in the outbox
     * within the current transaction.
     *
     * @param organizationId owning organization
     * @param payload event payload with scope, published attempt ids, actor, and timestamp
     */
    @Transactional
    public void recordResultsPublished(UUID organizationId, ChallengeResultsPublishedPayload payload) {
        Event<ChallengeResultsPublishedPayload> event = new Event<>(
                UUID.randomUUID(),
                ChallengeEventTypes.CHALLENGE_RESULTS_PUBLISHED,
                payload.publishedAt(),
                organizationId,
                payload);

        UUID actorId = payload.publishedBy() != null
                ? payload.publishedBy() : ChallengeArchivedOutbox.SYSTEM_USER_ID;

        OutboxEventEntity entity = OutboxEventEntity.builder()
                .id(event.eventId())
                .aggregateType(ChallengeArchivedOutbox.AGGREGATE_TYPE_CHALLENGE)
                .aggregateId(payload.challengeId())
                .organizationId(organizationId)
                .messageKey(payload.challengeId().toString())
                .eventType(ChallengeEventTypes.CHALLENGE_RESULTS_PUBLISHED)
                .payload(serialize(event))
                .status(OutboxEventStatus.PENDING)
                .createdBy(actorId)
                .createdAt(LocalDateTime.ofInstant(payload.publishedAt(), clock.getZone()))
                .attemptCount(0)
                .build();

        saveToOutbox(entity);
    }

    private void saveToOutbox(OutboxEventEntity entity) {
        try {
            outboxEvents.save(entity);
            LOGGER.info("OUTBOX_CHALLENGE_RESULTS_PUBLISHED_PERSISTED id={} challengeId={}",
                    entity.getId(), entity.getAggregateId());
        } catch (DataIntegrityViolationException exception) {
            LOGGER.warn("OUTBOX_CHALLENGE_RESULTS_PUBLISHED_DUPLICATE_IGNORED id={} challengeId={}",
                    entity.getId(), entity.getAggregateId(), exception);
        }
    }

    private String serialize(Object event) {
        try {
            return mapper.writeValueAsString(event);
        } catch (JacksonException exception) {
            LOGGER.error("Failed to serialize challenge results published outbox event to JSON: {}", event, exception);
            throw new IllegalStateException("Failed to serialize outbox event to JSON", exception);
        }
    }
}
