package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengePublishedPayload;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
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
 * Serializes challenge publication events and records them in the outbox.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChallengePublishedOutbox {

    /** Outbox persistence logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengePublishedOutbox.class);

    /** Publication event persistence. */
    private final OutboxEventRepository outboxEvents;
    /** Jackson 3 mapper for persisted wire payloads. */
    private final ObjectMapper mapper;
    /** Application clock. */
    private final Clock clock;

    /**
     * Creates the transactional outbox adapter for challenge publication events.
     *
     * @param outboxRepository outbox persistence
     * @param jsonMapper payload serializer
     * @param timeSource application clock
     */
    public ChallengePublishedOutbox(
            OutboxEventRepository outboxRepository,
            ObjectMapper jsonMapper,
            Clock timeSource) {
        this.outboxEvents = outboxRepository;
        this.mapper = jsonMapper;
        this.clock = timeSource;
    }

    /**
     * Deterministic event identity: a challenge is published once, so its event id never changes.
     *
     * @param challengeId published challenge
     * @return name-based UUID of {@code challengeId:published}
     */
    public static UUID eventId(UUID challengeId) {
        return UUID.nameUUIDFromBytes((challengeId + ":published").getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Records a challenge published event in the outbox within the current transaction.
     *
     * @param challenge challenge that just moved from draft to published
     * @param performedByUserId user who published it (optional, absent for automatic publication)
     */
    @Transactional
    public void recordChallengePublished(ChallengeEntity challenge, UUID performedByUserId) {
        LocalDateTime now = LocalDateTime.now(clock);
        Instant publishedAt = now.atZone(clock.getZone()).toInstant();

        ChallengePublishedPayload payload = new ChallengePublishedPayload(
                challenge.getId(),
                challenge.getOrganizationId(),
                publishedAt);

        Event<ChallengePublishedPayload> event = new Event<>(
                eventId(challenge.getId()),
                ChallengeEventTypes.CHALLENGE_PUBLISHED,
                publishedAt,
                challenge.getOrganizationId(),
                payload);

        UUID actorId = performedByUserId != null
                ? performedByUserId
                : (challenge.getAuthorId() != null
                        ? challenge.getAuthorId() : ChallengeArchivedOutbox.SYSTEM_USER_ID);

        OutboxEventEntity entity = OutboxEventEntity.builder()
                .id(event.eventId())
                .aggregateType(ChallengeArchivedOutbox.AGGREGATE_TYPE_CHALLENGE)
                .aggregateId(challenge.getId())
                .organizationId(challenge.getOrganizationId())
                .messageKey(challenge.getId().toString())
                .eventType(ChallengeEventTypes.CHALLENGE_PUBLISHED)
                .payload(serialize(event))
                .status(OutboxEventStatus.PENDING)
                .createdBy(actorId)
                .createdAt(now)
                .attemptCount(0)
                .build();

        saveToOutbox(entity);
    }

    private void saveToOutbox(OutboxEventEntity entity) {
        try {
            outboxEvents.save(entity);
            LOGGER.info("OUTBOX_CHALLENGE_PUBLISHED_PERSISTED id={} challengeId={}",
                    entity.getId(), entity.getAggregateId());
        } catch (DataIntegrityViolationException exception) {
            LOGGER.warn("OUTBOX_CHALLENGE_PUBLISHED_DUPLICATE_IGNORED id={} challengeId={}",
                    entity.getId(), entity.getAggregateId(), exception);
        }
    }

    private String serialize(Object event) {
        try {
            return mapper.writeValueAsString(event);
        } catch (JacksonException exception) {
            LOGGER.error("Failed to serialize challenge published outbox event to JSON: {}", event, exception);
            throw new IllegalStateException("Failed to serialize outbox event to JSON", exception);
        }
    }
}
