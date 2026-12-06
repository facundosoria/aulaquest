package com.utn.socialnotifications.chat.retention.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.dto.EventEnvelope;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionAnonymizationRequestedPayload;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionExtendedPayload;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionDecisionAuditRepository;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementation of {@link RetentionDecisionAuditService} ensuring immutable audit trail
 * and reliable outbox publication for administrative retention decisions (HU 5/2 - T07).
 */
@Service
@Transactional
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class RetentionDecisionAuditServiceImpl implements RetentionDecisionAuditService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RetentionDecisionAuditServiceImpl.class);

    /** Aggregate type for retention decisions in outbox table. */
    public static final String AGGREGATE_TYPE = "chat_channel_retention";

    /** Channel retention repository. */
    private final ChannelRetentionRepository channelRetentionRepository;

    /** Decision audit repository. */
    private final ChatChannelRetentionDecisionAuditRepository decisionAuditRepository;

    /** Transactional outbox event repository. */
    private final OutboxEventRepository outboxEventRepository;

    /** JSON object mapper. */
    private final ObjectMapper objectMapper;

    /** Destination topic name in message broker. */
    private final String topic;

    /**
     * Constructs the decision audit service.
     *
     * @param retentionRepo channel retention repository.
     * @param auditRepo decision audit repository.
     * @param outboxRepo outbox event repository.
     * @param mapper JSON mapper.
     * @param destinationTopic Kafka topic name for chat events.
     */
    @Autowired
    public RetentionDecisionAuditServiceImpl(
            final ChannelRetentionRepository retentionRepo,
            final ChatChannelRetentionDecisionAuditRepository auditRepo,
            final OutboxEventRepository outboxRepo,
            final ObjectMapper mapper,
            @Value("${app.kafka.topics.chat-events:chat.events}") final String destinationTopic) {
        this.channelRetentionRepository = Objects.requireNonNull(retentionRepo, "retentionRepo must not be null");
        this.decisionAuditRepository = Objects.requireNonNull(auditRepo, "auditRepo must not be null");
        this.outboxEventRepository = Objects.requireNonNull(outboxRepo, "outboxRepo must not be null");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
        this.topic = (destinationTopic == null || destinationTopic.isBlank())
                ? ChatRetentionEventProducer.DEFAULT_TOPIC : destinationTopic;
    }

    @Override
    public ChatChannelRetentionDecisionAudit recordExtensionDecision(
            final UUID channelId,
            final UUID adminUserId,
            final String reason,
            final String newPeriod,
            final Instant newExpiresAt) {
        Objects.requireNonNull(channelId, "channelId must not be null");
        Objects.requireNonNull(adminUserId, "adminUserId must not be null");

        final ChannelRetention retention = channelRetentionRepository.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);

        final RetentionStatus statusBefore = retention.getRetentionStatus();
        final Instant previousExpiresAt = retention.getRetentionExpiresAt();
        final Instant now = Instant.now();
        final UUID decisionId = UUID.randomUUID();

        retention.markExtended(newPeriod, newExpiresAt);
        retention.recordDecision(now, adminUserId);
        channelRetentionRepository.save(retention);

        final ChatChannelRetentionDecisionAudit audit = new ChatChannelRetentionDecisionAudit(
                decisionId,
                channelId,
                retention.getCourseId(),
                RetentionDecisionAction.EXTENDED,
                adminUserId,
                now,
                "chat_channel:" + channelId,
                reason,
                statusBefore,
                retention.getRetentionStatus(),
                retention.getRetentionExpiresAt(),
                retention.getRetentionPeriod()
        );
        decisionAuditRepository.save(audit);

        final ChatRetentionExtendedPayload payload = new ChatRetentionExtendedPayload(
                decisionId,
                channelId,
                retention.getCourseId(),
                retention.getChannelType(),
                previousExpiresAt,
                retention.getRetentionExpiresAt(),
                retention.getRetentionPeriod(),
                retention.getRetentionStatus(),
                now,
                adminUserId,
                reason
        );

        final EventEnvelope<ChatRetentionExtendedPayload> envelope = new EventEnvelope<>(
                decisionId,
                ChatRetentionEventProducer.EVENT_TYPE_EXTENDED,
                1,
                now,
                ChatRetentionEventProducer.PRODUCER,
                payload
        );

        saveOutboxEvent(decisionId, ChatRetentionEventProducer.EVENT_TYPE_EXTENDED, channelId, envelope, now);

        LOGGER.info("Admin {} extended retention for channel {} until {}; decisionId={}",
                adminUserId, channelId, retention.getRetentionExpiresAt(), decisionId);

        return audit;
    }

    @Override
    public ChatChannelRetentionDecisionAudit recordAnonymizationDecision(
            final UUID channelId,
            final UUID adminUserId,
            final String reason) {
        Objects.requireNonNull(channelId, "channelId must not be null");
        Objects.requireNonNull(adminUserId, "adminUserId must not be null");

        final ChannelRetention retention = channelRetentionRepository.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);

        final RetentionStatus statusBefore = retention.getRetentionStatus();
        final Instant now = Instant.now();
        final UUID decisionId = UUID.randomUUID();

        retention.markAnonymized();
        retention.recordDecision(now, adminUserId);
        channelRetentionRepository.save(retention);

        final ChatChannelRetentionDecisionAudit audit = new ChatChannelRetentionDecisionAudit(
                decisionId,
                channelId,
                retention.getCourseId(),
                RetentionDecisionAction.ANONYMIZATION_REQUESTED,
                adminUserId,
                now,
                "chat_channel:" + channelId,
                reason,
                statusBefore,
                retention.getRetentionStatus(),
                null,
                null
        );
        decisionAuditRepository.save(audit);

        final ChatRetentionAnonymizationRequestedPayload payload = new ChatRetentionAnonymizationRequestedPayload(
                decisionId,
                channelId,
                retention.getCourseId(),
                retention.getChannelType(),
                retention.getRetentionStatus(),
                now,
                adminUserId,
                reason
        );

        final EventEnvelope<ChatRetentionAnonymizationRequestedPayload> envelope = new EventEnvelope<>(
                decisionId,
                ChatRetentionEventProducer.EVENT_TYPE_ANONYMIZATION_REQUESTED,
                1,
                now,
                ChatRetentionEventProducer.PRODUCER,
                payload
        );

        saveOutboxEvent(decisionId, ChatRetentionEventProducer.EVENT_TYPE_ANONYMIZATION_REQUESTED,
                channelId, envelope, now);

        LOGGER.info("Admin {} requested anonymization for channel {}; decisionId={}",
                adminUserId, channelId, decisionId);

        return audit;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChatChannelRetentionDecisionAudit> getDecisionAuditTrail(final UUID channelId) {
        Objects.requireNonNull(channelId, "channelId must not be null");
        return decisionAuditRepository.findByChannelIdOrderByDecidedAtDesc(channelId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ChatChannelRetentionDecisionAudit> getDecisionAudit(final UUID decisionId) {
        Objects.requireNonNull(decisionId, "decisionId must not be null");
        return decisionAuditRepository.findByDecisionId(decisionId);
    }

    private void saveOutboxEvent(
            final UUID eventId,
            final String eventType,
            final UUID aggregateId,
            final Object envelope,
            final Instant timestamp) {
        final String json;
        try {
            json = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox retention event envelope", ex);
        }

        final OutboxEvent outboxEvent = new OutboxEvent(
                eventId,
                eventType,
                AGGREGATE_TYPE,
                aggregateId,
                topic,
                json,
                timestamp
        );
        outboxEvent.assignMessageKey(aggregateId.toString());
        outboxEventRepository.save(outboxEvent);
    }
}
