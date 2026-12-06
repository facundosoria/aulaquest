package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeArchivedPayload;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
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
 * Serializes challenge lifecycle archival events and records them in the outbox.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChallengeArchivedOutbox {

    /** Aggregate type persisted for challenge events. */
    public static final String AGGREGATE_TYPE_CHALLENGE = "Challenge";
    /** Fallback audit actor when neither editor nor author identity is available. */
    public static final UUID SYSTEM_USER_ID = new UUID(0L, 0L);
    /** Outbox persistence logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeArchivedOutbox.class);

    /** Archival event persistence. */
    private final OutboxEventRepository outboxEvents;
    /** Jackson 3 mapper for persisted wire payloads. */
    private final ObjectMapper mapper;
    /** Application clock. */
    private final Clock clock;

    /**
     * Creates the transactional outbox adapter for challenge archival events.
     *
     * @param outboxRepository outbox persistence
     * @param jsonMapper payload serializer
     * @param timeSource application clock
     */
    public ChallengeArchivedOutbox(
            OutboxEventRepository outboxRepository,
            ObjectMapper jsonMapper,
            Clock timeSource) {
        this.outboxEvents = outboxRepository;
        this.mapper = jsonMapper;
        this.clock = timeSource;
    }

    /**
     * Records an event when a draft or published challenge is archived.
     *
     * @param challenge archived challenge
     * @param previousStatus status before the transition
     * @param editor user who performed the transition (optional)
     */
    @Transactional
    public void recordOnArchive(
            ChallengeEntity challenge,
            ChallengeStatus previousStatus,
            CurrentUser editor) {
        if (previousStatus != ChallengeStatus.PUBLISHED && previousStatus != ChallengeStatus.DRAFT) {
            return;
        }
        UUID performedByUserId = editor != null ? editor.id() : null;
        recordChallengeArchived(challenge, performedByUserId);
    }

    /**
     * Records a challenge archived event in the outbox within the current transaction.
     *
     * @param challenge archived challenge
     * @param performedByUserId user who performed the archival (optional)
     */
    @Transactional
    public void recordChallengeArchived(ChallengeEntity challenge, UUID performedByUserId) {
        LocalDateTime archivedDateTime = challenge.getArchivedAt() != null
                ? challenge.getArchivedAt()
                : LocalDateTime.now(clock);
        Instant archivedAt = archivedDateTime.atZone(clock.getZone()).toInstant();

        ChallengeArchivedPayload payload = new ChallengeArchivedPayload(
                challenge.getId(),
                archivedAt,
                performedByUserId);

        Event<ChallengeArchivedPayload> event = new Event<>(
                UUID.randomUUID(),
                ChallengeEventTypes.CHALLENGE_ARCHIVED,
                archivedAt,
                challenge.getOrganizationId(),
                payload);

        UUID actorId = performedByUserId != null
                ? performedByUserId
                : (challenge.getAuthorId() != null ? challenge.getAuthorId() : SYSTEM_USER_ID);

        OutboxEventEntity entity = OutboxEventEntity.builder()
                .id(event.eventId())
                .aggregateType(AGGREGATE_TYPE_CHALLENGE)
                .aggregateId(challenge.getId())
                .organizationId(challenge.getOrganizationId())
                .messageKey(challenge.getId().toString())
                .eventType(ChallengeEventTypes.CHALLENGE_ARCHIVED)
                .payload(serialize(event))
                .status(OutboxEventStatus.PENDING)
                .createdBy(actorId)
                .createdAt(LocalDateTime.now(clock))
                .attemptCount(0)
                .build();

        saveToOutbox(entity);
    }

    private void saveToOutbox(OutboxEventEntity entity) {
        try {
            outboxEvents.save(entity);
            LOGGER.info("OUTBOX_CHALLENGE_ARCHIVED_PERSISTED id={} challengeId={}",
                    entity.getId(), entity.getAggregateId());
        } catch (DataIntegrityViolationException exception) {
            LOGGER.warn("OUTBOX_CHALLENGE_ARCHIVED_DUPLICATE_IGNORED id={} challengeId={}",
                    entity.getId(), entity.getAggregateId(), exception);
        }
    }

    private String serialize(Object event) {
        try {
            return mapper.writeValueAsString(event);
        } catch (JacksonException exception) {
            LOGGER.error("Failed to serialize challenge archived outbox event to JSON: {}", event, exception);
            throw new IllegalStateException("Failed to serialize outbox event to JSON", exception);
        }
    }
}
