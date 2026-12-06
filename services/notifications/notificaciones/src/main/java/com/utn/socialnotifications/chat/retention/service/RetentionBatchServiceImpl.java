package com.utn.socialnotifications.chat.retention.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.dto.EventEnvelope;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.retention.dto.AnonymizationTrackingResponse;
import com.utn.socialnotifications.chat.retention.dto.AnonymizeRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.ExtendRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.RetentionBatchResponse;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionAnonymizationRequestedPayload;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionEventProducer;
import com.utn.socialnotifications.chat.retention.event.ChatRetentionExtendedPayload;
import com.utn.socialnotifications.chat.retention.exception.AnonymizationConfirmationRequiredException;
import com.utn.socialnotifications.chat.retention.exception.InvalidRetentionDateException;
import com.utn.socialnotifications.chat.retention.exception.RetentionBatchAlreadyResolvedException;
import com.utn.socialnotifications.chat.retention.exception.RetentionBatchNotFoundException;
import com.utn.socialnotifications.chat.retention.exception.RetentionReasonRequiredException;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import com.utn.socialnotifications.chat.retention.model.RetentionBatch;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionDecisionAuditRepository;
import com.utn.socialnotifications.chat.retention.repository.RetentionBatchRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementation of {@link RetentionBatchService} (HU 5/5 - T01, T02, T03, RF-NFR-10).
 *
 * <p>Provides paginated querying of retention batches with strict stability, default sorting by
 * expiration age (oldest first), message counting, and batch extension with immutable audit and outbox.</p>
 *
 * <p><strong>Sync-on-Read Semantics:</strong> Read requests for {@code PENDIENTE_DE_DECISION} synchronize
 * newly expired academic channels and AI messages. To protect against performance degradation under high load,
 * sync scans are rate-limited via a cooldown window ({@link #SYNC_COOLDOWN}), avoiding redundant DB scans.</p>
 */
@Service
@Transactional
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveImports", "checkstyle:DesignForExtension", "checkstyle:ParameterNumber"})
public class RetentionBatchServiceImpl implements RetentionBatchService {

    /** Default page size. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** Maximum allowed page size. */
    public static final int MAX_PAGE_SIZE = 100;

    /** Maximum allowed length for extension reason. */
    public static final int MAX_REASON_LENGTH = 1000;

    /** Minimum cooldown interval between full database scans during sync-on-read (30 seconds). */
    public static final Duration SYNC_COOLDOWN = Duration.ofSeconds(30);

    /** Timestamp of the last full synchronization scan. */
    private final AtomicReference<Instant> lastSyncAt = new AtomicReference<>(Instant.EPOCH);

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RetentionBatchServiceImpl.class);

    /** Retention batch repository. */
    private final RetentionBatchRepository batchRepository;

    /** Chat message repository. */
    private final ChatMessageRepository messageRepository;

    /** Channel retention repository. */
    private final ChannelRetentionRepository channelRetentionRepository;

    /** Chat channel repository. */
    private final ChatChannelRepository chatChannelRepository;

    /** Retention decision audit service. */
    private final RetentionDecisionAuditService retentionDecisionAuditService;

    /** Decision audit repository. */
    private final ChatChannelRetentionDecisionAuditRepository decisionAuditRepository;

    /** Outbox event repository. */
    private final OutboxEventRepository outboxEventRepository;

    /** JSON object mapper. */
    private final ObjectMapper objectMapper;

    /** Destination topic name in message broker. */
    private final String topic;

    /**
     * Primary constructor with all required dependencies.
     *
     * @param bRepo batch repository.
     * @param mRepo message repository.
     * @param cRepo channel retention repository.
     * @param chRepo chat channel repository.
     * @param auditService retention decision audit service.
     * @param decisionAuditRepo decision audit repository.
     * @param outboxRepo outbox event repository.
     * @param mapper JSON mapper.
     * @param destinationTopic destination Kafka topic for chat events.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public RetentionBatchServiceImpl(
            final RetentionBatchRepository bRepo,
            final ChatMessageRepository mRepo,
            final ChannelRetentionRepository cRepo,
            final ChatChannelRepository chRepo,
            final RetentionDecisionAuditService auditService,
            final ChatChannelRetentionDecisionAuditRepository decisionAuditRepo,
            final OutboxEventRepository outboxRepo,
            final ObjectMapper mapper,
            @Value("${app.kafka.topics.chat-events:chat.events}") final String destinationTopic) {
        this.batchRepository = Objects.requireNonNull(bRepo, "bRepo must not be null");
        this.messageRepository = Objects.requireNonNull(mRepo, "mRepo must not be null");
        this.channelRetentionRepository = Objects.requireNonNull(cRepo, "cRepo must not be null");
        this.chatChannelRepository = chRepo;
        this.retentionDecisionAuditService = auditService;
        this.decisionAuditRepository = decisionAuditRepo;
        this.outboxEventRepository = outboxRepo;
        this.objectMapper = mapper != null ? mapper : new ObjectMapper().registerModule(new JavaTimeModule());
        this.topic = (destinationTopic == null || destinationTopic.isBlank())
                ? ChatRetentionEventProducer.DEFAULT_TOPIC : destinationTopic;
    }

    /**
     * Minimal constructor for legacy unit tests.
     *
     * @param bRepo batch repository.
     * @param mRepo message repository.
     * @param cRepo channel retention repository.
     */
    public RetentionBatchServiceImpl(
            final RetentionBatchRepository bRepo,
            final ChatMessageRepository mRepo,
            final ChannelRetentionRepository cRepo) {
        this(bRepo, mRepo, cRepo, null, null, null, null, null, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Page<RetentionBatchResponse> getBatches(
            final UUID courseId,
            final RetentionStatus state,
            final Pageable pageable) {
        return getBatches(null, courseId, state, pageable);
    }

    /** {@inheritDoc} */
    @Override
    public Page<RetentionBatchResponse> getBatches(
            final UUID organizationId,
            final UUID courseId,
            final RetentionStatus state,
            final Pageable pageable) {
        final RetentionStatus effectiveState = (state != null) ? state : RetentionStatus.PENDIENTE_DE_DECISION;
        final Instant now = Instant.now();

        if (effectiveState == RetentionStatus.PENDIENTE_DE_DECISION) {
            syncPendingBatchesIfDue(now);
        }

        final int size = Math.min(Math.max(1, pageable != null ? pageable.getPageSize() : DEFAULT_PAGE_SIZE), MAX_PAGE_SIZE);
        final int pageNumber = Math.max(0, pageable != null ? pageable.getPageNumber() : 0);
        final Pageable sanitizedPageable = PageRequest.of(
                pageNumber,
                size,
                Sort.by(Sort.Direction.ASC, "retentionUntil").and(Sort.by(Sort.Direction.ASC, "id"))
        );

        final Page<RetentionBatch> page;
        if (organizationId == null) {
            page = (courseId != null)
                    ? batchRepository.findByCourseIdAndState(courseId, effectiveState, sanitizedPageable)
                    : batchRepository.findByState(effectiveState, sanitizedPageable);
        } else {
            page = (courseId != null)
                    ? batchRepository.findByOrganizationIdAndCourseIdAndState(
                            organizationId, courseId, effectiveState, sanitizedPageable)
                    : batchRepository.findByOrganizationIdAndState(organizationId, effectiveState, sanitizedPageable);
        }

        final List<RetentionBatchResponse> responses = new ArrayList<>();
        for (final RetentionBatch batch : page.getContent()) {
            final long count = calculateMessageCount(batch);
            responses.add(RetentionBatchResponse.of(batch, count, now));
        }

        return new PageImpl<>(responses, sanitizedPageable, page.getTotalElements());
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> organizationOf(final UUID batchId) {
        return batchRepository.findById(batchId).map(RetentionBatch::getOrganizationId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public RetentionBatchResponse extendBatch(
            final UUID batchId,
            final UUID adminUserId,
            final ExtendRetentionBatchRequest request) {
        Objects.requireNonNull(batchId, "batchId must not be null");
        if (request == null) {
            throw new RetentionReasonRequiredException();
        }

        // BR-02: La extensión exige motivo; sin él se rechaza con 422.
        final String reason = request.reason();
        if (reason == null || reason.isBlank()) {
            throw new RetentionReasonRequiredException();
        }
        if (reason.length() > MAX_REASON_LENGTH) {
            throw new InvalidChatRequestException("reason", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", MAX_REASON_LENGTH), "reason exceeds maximum length of 1000 characters");
        }

        // Expiration date validation: new_retention_until must be in the future.
        final Instant newRetentionUntil = request.newRetentionUntil();
        if (newRetentionUntil == null) {
            throw new InvalidRetentionDateException("new_retention_until is required");
        }
        final Instant now = Instant.now();
        if (!newRetentionUntil.isAfter(now)) {
            throw new InvalidRetentionDateException("new_retention_until must be a future timestamp");
        }

        final RetentionBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new RetentionBatchNotFoundException(batchId));

        // BR-01 & BR-03:
        // BR-03: La operación es idempotente ante reintentos del mismo pedido.
        // BR-01: Un lote ya resuelto no admite una segunda resolución (409 Conflict).
        if (batch.getState() != RetentionStatus.PENDIENTE_DE_DECISION) {
            if (batch.getState() == RetentionStatus.VIGENTE
                    && Objects.equals(batch.getRetentionUntil(), newRetentionUntil)) {
                LOGGER.info("Idempotent retry for batch {} already extended to {}", batchId, newRetentionUntil);
                final long messageCount = calculateMessageCount(batch);
                return RetentionBatchResponse.of(batch, messageCount, now);
            }
            throw new RetentionBatchAlreadyResolvedException(batchId, batch.getState());
        }

        final Instant previousExpiresAt = batch.getRetentionUntil();

        // 1. Update the batch entity
        batch.markExtended(newRetentionUntil, adminUserId, reason, now);
        batchRepository.save(batch);

        // 2. Update composing channels and messages within this transaction
        if (batch.getRetentionClass() == RetentionClass.ACADEMIC) {
            final List<ChannelRetention> channels = channelRetentionRepository.findByCourseId(batch.getCourseId());
            for (final ChannelRetention channel : channels) {
                if (retentionDecisionAuditService != null) {
                    retentionDecisionAuditService.recordExtensionDecision(
                            channel.getChannelId(),
                            adminUserId,
                            reason,
                            "EXTENSION",
                            newRetentionUntil
                    );
                } else {
                    channel.markExtended("EXTENSION", newRetentionUntil);
                    channel.recordDecision(now, adminUserId);
                    channelRetentionRepository.save(channel);
                }
            }
            if (channels.isEmpty()) {
                recordBatchAuditAndOutbox(batch, adminUserId, reason, previousExpiresAt, newRetentionUntil, now);
            }
        } else {
            // RetentionClass.AI
            messageRepository.updateAiMessagesRetentionUntilByCourseId(batch.getCourseId(), newRetentionUntil);
            recordBatchAuditAndOutbox(batch, adminUserId, reason, previousExpiresAt, newRetentionUntil, now);
        }

        final long messageCount = calculateMessageCount(batch);
        LOGGER.info("Admin {} successfully extended batch {} until {}", adminUserId, batchId, newRetentionUntil);
        return RetentionBatchResponse.of(batch, messageCount, now);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public AnonymizationTrackingResponse requestAnonymization(
            final UUID batchId,
            final UUID adminUserId,
            final AnonymizeRetentionBatchRequest request) {
        Objects.requireNonNull(batchId, "batchId must not be null");
        Objects.requireNonNull(adminUserId, "adminUserId must not be null");

        if (request == null) {
            throw new AnonymizationConfirmationRequiredException(batchId);
        }

        final String confirmation = request.effectiveConfirmation();
        if (confirmation == null || !confirmation.equalsIgnoreCase(batchId.toString())) {
            throw new AnonymizationConfirmationRequiredException(batchId);
        }

        final String reason = request.effectiveReason();
        if (reason == null || reason.isBlank()) {
            throw new RetentionReasonRequiredException();
        }

        final RetentionBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new RetentionBatchNotFoundException(batchId));

        final Instant now = Instant.now();

        // Idempotency: if already in ANONIMIZACION_EN_CURSO with same action, return 202 idempotently
        if (batch.getState() == RetentionStatus.ANONIMIZACION_EN_CURSO
                && batch.getDecision() == RetentionDecisionAction.ANONYMIZATION_REQUESTED) {
            LOGGER.info("Idempotent retry for batch {} already in ANONIMIZACION_EN_CURSO", batchId);
            final UUID existingTrackingId = UUID.nameUUIDFromBytes(
                    ("anonymization-job:" + batchId).getBytes(StandardCharsets.UTF_8));
            return AnonymizationTrackingResponse.of(batch, existingTrackingId, "Anonymization already in progress");
        }

        // BR-03: Batch must be in PENDIENTE_DE_DECISION
        if (batch.getState() != RetentionStatus.PENDIENTE_DE_DECISION) {
            throw new RetentionBatchAlreadyResolvedException(batchId, batch.getState());
        }

        // 1. Transition batch to ANONIMIZACION_EN_CURSO
        batch.markAnonymizationRequested(adminUserId, reason, now);
        batchRepository.save(batch);

        final UUID trackingId = UUID.randomUUID();

        // 2. Record audit and enqueue outbox event for HU 5/6 execution
        recordBatchAnonymizationAuditAndOutbox(batch, adminUserId, reason, trackingId, now);

        LOGGER.info("Admin {} requested anonymization for batch {}; trackingId={}", adminUserId, batchId, trackingId);
        return AnonymizationTrackingResponse.of(batch, trackingId,
                "Anonymization job successfully queued for execution in HU 5/6");
    }

    /**
     * Records immutable audit trail and enqueues outbox event for batch anonymization request.
     *
     * @param batch target retention batch.
     * @param adminUserId administrator identifier.
     * @param reason justification reason.
     * @param trackingId unique job tracking identifier.
     * @param now current instant.
     */
    private void recordBatchAnonymizationAuditAndOutbox(
            final RetentionBatch batch,
            final UUID adminUserId,
            final String reason,
            final UUID trackingId,
            final Instant now) {
        UUID targetChannelId = null;

        if (chatChannelRepository != null) {
            final List<ChatChannel> channels = chatChannelRepository.findByCourseId(batch.getCourseId());
            if (!channels.isEmpty()) {
                targetChannelId = channels.get(0).getId();
            }
        }

        if (targetChannelId != null && decisionAuditRepository != null) {
            final ChatChannelRetentionDecisionAudit audit = new ChatChannelRetentionDecisionAudit(
                    trackingId,
                    targetChannelId,
                    batch.getCourseId(),
                    RetentionDecisionAction.ANONYMIZATION_REQUESTED,
                    adminUserId,
                    now,
                    "chat_batch:" + batch.getId(),
                    reason,
                    RetentionStatus.PENDIENTE_DE_DECISION,
                    RetentionStatus.ANONIMIZACION_EN_CURSO,
                    null,
                    "ANONYMIZATION_REQUESTED"
            );
            decisionAuditRepository.save(audit);
        }

        final UUID eventChannelId = (targetChannelId != null) ? targetChannelId : batch.getId();
        ChannelRetentionType retType = null;
        if (batch.getChannelType() != null) {
            try {
                retType = ChannelRetentionType.valueOf(batch.getChannelType());
            } catch (IllegalArgumentException ignored) {
                retType = null;
            }
        }

        final ChatRetentionAnonymizationRequestedPayload payload = new ChatRetentionAnonymizationRequestedPayload(
                trackingId,
                eventChannelId,
                batch.getCourseId(),
                retType,
                RetentionStatus.ANONIMIZACION_EN_CURSO,
                now,
                adminUserId,
                reason
        );

        final EventEnvelope<ChatRetentionAnonymizationRequestedPayload> envelope = new EventEnvelope<>(
                trackingId,
                ChatRetentionEventProducer.EVENT_TYPE_ANONYMIZATION_REQUESTED,
                1,
                now,
                ChatRetentionEventProducer.PRODUCER,
                payload
        );

        saveOutboxEvent(trackingId, ChatRetentionEventProducer.EVENT_TYPE_ANONYMIZATION_REQUESTED,
                eventChannelId, envelope, now);
    }

    /**
     * Records immutable audit trail and enqueues outbox event for batch extension.
     *
     * @param batch extended retention batch.
     * @param adminUserId administrator identifier.
     * @param reason justification reason.
     * @param previousExpiresAt previous expiration instant.
     * @param newRetentionUntil updated expiration instant.
     * @param now current instant.
     */
    private void recordBatchAuditAndOutbox(
            final RetentionBatch batch,
            final UUID adminUserId,
            final String reason,
            final Instant previousExpiresAt,
            final Instant newRetentionUntil,
            final Instant now) {
        final UUID decisionId = UUID.randomUUID();
        UUID targetChannelId = null;

        if (chatChannelRepository != null) {
            final List<ChatChannel> channels = chatChannelRepository.findByCourseId(batch.getCourseId());
            if (!channels.isEmpty()) {
                targetChannelId = channels.get(0).getId();
            }
        }

        if (targetChannelId != null && decisionAuditRepository != null) {
            final ChatChannelRetentionDecisionAudit audit = new ChatChannelRetentionDecisionAudit(
                    decisionId,
                    targetChannelId,
                    batch.getCourseId(),
                    RetentionDecisionAction.EXTENDED,
                    adminUserId,
                    now,
                    "chat_batch:" + batch.getId(),
                    reason,
                    RetentionStatus.PENDIENTE_DE_DECISION,
                    RetentionStatus.VIGENTE,
                    newRetentionUntil,
                    "EXTENSION"
            );
            decisionAuditRepository.save(audit);
        }

        final UUID eventChannelId = (targetChannelId != null) ? targetChannelId : batch.getId();
        ChannelRetentionType retType = null;
        if (batch.getChannelType() != null) {
            try {
                retType = ChannelRetentionType.valueOf(batch.getChannelType());
            } catch (IllegalArgumentException ignored) {
                retType = null;
            }
        }

        final ChatRetentionExtendedPayload payload = new ChatRetentionExtendedPayload(
                decisionId,
                eventChannelId,
                batch.getCourseId(),
                retType,
                previousExpiresAt,
                newRetentionUntil,
                "EXTENSION",
                RetentionStatus.VIGENTE,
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

        saveOutboxEvent(decisionId, ChatRetentionEventProducer.EVENT_TYPE_EXTENDED, eventChannelId, envelope, now);
    }

    /**
     * Saves an event envelope in transactional outbox table.
     *
     * @param eventId unique event identifier.
     * @param eventType type descriptor.
     * @param aggregateId correlation entity identifier.
     * @param envelope message envelope.
     * @param timestamp event timestamp.
     */
    private void saveOutboxEvent(
            final UUID eventId,
            final String eventType,
            final UUID aggregateId,
            final Object envelope,
            final Instant timestamp) {
        if (outboxEventRepository == null) {
            return;
        }

        final String json;
        try {
            json = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox retention event envelope", ex);
        }

        final OutboxEvent outboxEvent = new OutboxEvent(
                eventId,
                eventType,
                RetentionDecisionAuditServiceImpl.AGGREGATE_TYPE,
                aggregateId,
                topic,
                json,
                timestamp
        );
        outboxEvent.assignMessageKey(aggregateId.toString());
        outboxEventRepository.save(outboxEvent);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void syncPendingBatches() {
        final Instant now = Instant.now();
        lastSyncAt.set(now);
        syncPendingBatchesFromChannels(now);
        syncPendingBatchesFromAiMessages(now);
    }

    /**
     * Evaluates cooldown threshold and executes synchronization scan if due.
     *
     * @param now current instant.
     */
    private void syncPendingBatchesIfDue(final Instant now) {
        final Instant last = lastSyncAt.get();
        if (now.isBefore(last.plus(SYNC_COOLDOWN))) {
            return;
        }
        if (lastSyncAt.compareAndSet(last, now)) {
            syncPendingBatchesFromChannels(now);
            syncPendingBatchesFromAiMessages(now);
        }
    }

    /**
     * Synchronizes academic channels currently in PENDIENTE_DE_DECISION into batch rows.
     *
     * @param now current instant.
     */
    private void syncPendingBatchesFromChannels(final Instant now) {
        final List<ChannelRetention> pendingChannels =
                channelRetentionRepository.findByRetentionStatus(RetentionStatus.PENDIENTE_DE_DECISION);
        if (pendingChannels.isEmpty()) {
            return;
        }

        final Map<UUID, List<ChannelRetention>> byCourse = pendingChannels.stream()
                .collect(Collectors.groupingBy(ChannelRetention::getCourseId));

        for (final Map.Entry<UUID, List<ChannelRetention>> entry : byCourse.entrySet()) {
            final UUID courseId = entry.getKey();
            final List<ChannelRetention> channels = entry.getValue();
            final Instant earliestUntil = channels.stream()
                    .map(ChannelRetention::getRetentionExpiresAt)
                    .filter(Objects::nonNull)
                    .min(Instant::compareTo)
                    .orElse(now);
            final String channelType = channels.get(0).getChannelType() != null
                    ? channels.get(0).getChannelType().name() : "ACADEMIC";

            final RetentionBatch batch = batchRepository.findByCourseIdAndRetentionClass(courseId, RetentionClass.ACADEMIC)
                    .orElseGet(() -> new RetentionBatch(
                            courseId,
                            RetentionClass.ACADEMIC,
                            channelType,
                            earliestUntil,
                            RetentionStatus.PENDIENTE_DE_DECISION,
                            earliestUntil,
                            now
                    ));

            if (batch.getState() == RetentionStatus.ANONIMIZACION_EN_CURSO
                    || batch.getState() == RetentionStatus.ANONIMIZADO) {
                continue;
            }

            if (batch.getState() != RetentionStatus.PENDIENTE_DE_DECISION) {
                batch.markPendingDecision(earliestUntil);
            }
            batchRepository.save(batch);
        }
    }

    /**
     * Synchronizes expired AI interactions into batch rows.
     *
     * @param now current instant.
     */
    private void syncPendingBatchesFromAiMessages(final Instant now) {
        final List<ChatMessage> expiredAiMessages =
                messageRepository.findExpiredAiMessages(now, PageRequest.of(0, MAX_PAGE_SIZE));
        if (expiredAiMessages.isEmpty()) {
            return;
        }

        for (final ChatMessage msg : expiredAiMessages) {
            if (msg.getChannelId() == null) {
                continue;
            }
            final UUID courseId = channelRetentionRepository.findById(msg.getChannelId())
                    .map(ChannelRetention::getCourseId)
                    .orElse(null);
            if (courseId == null) {
                continue;
            }

            final Instant until = msg.getRetentionUntil() != null ? msg.getRetentionUntil() : now;
            final RetentionBatch batch = batchRepository.findByCourseIdAndRetentionClass(courseId, RetentionClass.AI)
                    .orElseGet(() -> new RetentionBatch(
                            courseId,
                            RetentionClass.AI,
                            "AI",
                            until,
                            RetentionStatus.PENDIENTE_DE_DECISION,
                            until,
                            now
                    ));

            if (batch.getState() == RetentionStatus.ANONIMIZACION_EN_CURSO
                    || batch.getState() == RetentionStatus.ANONIMIZADO) {
                continue;
            }

            if (batch.getState() != RetentionStatus.PENDIENTE_DE_DECISION) {
                batch.markPendingDecision(until);
            }
            batchRepository.save(batch);
        }
    }

    /**
     * Calculates the message count for a given batch without loading message contents (BR-03).
     *
     * @param batch retention batch.
     * @return count of retained messages in batch.
     */
    private long calculateMessageCount(final RetentionBatch batch) {
        if (batch.getRetentionClass() == RetentionClass.AI) {
            return messageRepository.countAiMessagesByCourseId(batch.getCourseId());
        }
        return messageRepository.countAcademicMessagesByCourseId(batch.getCourseId());
    }
}
