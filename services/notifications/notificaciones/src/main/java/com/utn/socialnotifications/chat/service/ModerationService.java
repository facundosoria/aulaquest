package com.utn.socialnotifications.chat.service;

import com.utn.socialnotifications.chat.message.ModerationVerdict;
import com.utn.socialnotifications.chat.message.thread.ContextMessage;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationRequest;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationResponse;
import com.utn.socialnotifications.chat.moderation.dto.LocalModerationVerdict;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import com.utn.socialnotifications.chat.moderation.model.LlmSeverity;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.moderation.service.LlmModerationClient;
import com.utn.socialnotifications.chat.moderation.service.LocalModerationPipelineService;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.utn.socialnotifications.chat.moderation.dto.ModerationIncidentCreatedPayload;
import com.utn.socialnotifications.chat.moderation.service.ModerationOutboxService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Moderation orchestrator coordinating Capa 0, Capa 1 and Capa 2 LLM analysis.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public final class ModerationService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(
            ModerationService.class);

    /** Context position offset minus two. */
    private static final int POSITION_MINUS_TWO = -2;

    /** Context position offset minus one. */
    private static final int POSITION_MINUS_ONE = -1;

    /** Context position offset plus one. */
    private static final int POSITION_PLUS_ONE = 1;

    /** Maximum allowed characters for each context message text in LLM contract. */
    private static final int MAX_CONTEXT_TEXT_LENGTH = 512;

    /** Maximum entries to retain in the recent severity cache. */
    private static final int MAX_SEVERITY_CACHE_SIZE = 1000;

    /** Initial capacity for the recent severity cache. */
    private static final int INITIAL_SEVERITY_CACHE_CAPACITY = 100;

    /** Load factor for the recent severity cache. */
    private static final float SEVERITY_CACHE_LOAD_FACTOR = 0.75f;

    /** Local pipeline orchestrator for Capa 0 and Capa 1. */
    private final LocalModerationPipelineService pipelineService;

    /** Synchronous HTTP client for Capa 2 LLM moderation decisions. */
    private final LlmModerationClient llmClient;

    /** Repository for tracking moderation incidents. */
    private final ChatModerationIncidentRepository incidentRepository;

    /** Capa 0 cache service to index newly approved candidate hashes. */
    private final ApprovedMessageCacheService cacheService;

    /** Outbox service for enqueueing transactional moderation events. */
    private final ModerationOutboxService outboxService;

    /** Recent evaluated severities keyed by message ID. */
    private final Map<UUID, ModerationSeverity> recentSeverities =
            Collections.synchronizedMap(new LinkedHashMap<>(
                    INITIAL_SEVERITY_CACHE_CAPACITY, SEVERITY_CACHE_LOAD_FACTOR, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<UUID, ModerationSeverity> eldest) {
                    return size() > MAX_SEVERITY_CACHE_SIZE;
                }
            });

    /** Incident insert, held until the message row exists. */
    private final Map<UUID, Runnable> pendingIncidents =
            Collections.synchronizedMap(new LinkedHashMap<>(
                    INITIAL_SEVERITY_CACHE_CAPACITY, SEVERITY_CACHE_LOAD_FACTOR, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<UUID, Runnable> eldest) {
                    return size() > MAX_SEVERITY_CACHE_SIZE;
                }
            });

    /**
     * Constructs the moderation service with all required collaborators.
     *
     * @param pipeline local moderation pipeline.
     * @param client LLM moderation HTTP client.
     * @param incidentRepo incident repository.
     * @param appCacheService approved message cache service.
     * @param outboxSvc moderation outbox service.
     */
    @Autowired
    public ModerationService(final LocalModerationPipelineService pipeline,
                             final LlmModerationClient client,
                             final ChatModerationIncidentRepository incidentRepo,
                             final ApprovedMessageCacheService appCacheService,
                             final ModerationOutboxService outboxSvc) {
        this.pipelineService = Objects.requireNonNull(
                pipeline, "pipeline must not be null");
        this.llmClient = Objects.requireNonNull(
                client, "client must not be null");
        this.incidentRepository = Objects.requireNonNull(
                incidentRepo, "incidentRepo must not be null");
        this.cacheService = Objects.requireNonNull(
                appCacheService, "appCacheService must not be null");
        this.outboxService = outboxSvc;
    }

    /**
     * Overloaded constructor for backwards compatibility without outbox service.
     *
     * @param pipeline local moderation pipeline.
     * @param client LLM moderation HTTP client.
     * @param incidentRepo incident repository.
     * @param appCacheService approved message cache service.
     */
    public ModerationService(final LocalModerationPipelineService pipeline,
                             final LlmModerationClient client,
                             final ChatModerationIncidentRepository incidentRepo,
                             final ApprovedMessageCacheService appCacheService) {
        this(pipeline, client, incidentRepo, appCacheService, null);
    }

    /**
     * Moderates a message before it enters a chat channel.
     *
     * @param messageId unique message identifier used as idempotency key.
     * @param content raw text content written by the student.
     * @return PASS if message may enter room, BLOCKED otherwise.
     */
    public ModerationVerdict moderateMessage(final UUID messageId,
                                            final String content) {
        return moderateMessage(messageId, "", "", content, List.of());
    }

    /**
     * Moderates a message before it enters a chat channel, incorporating ThreadContext.
     *
     * @param messageId unique message identifier used as idempotency key.
     * @param content raw text content written by the student.
     * @param threadContext surrounding messages in the thread.
     * @return PASS if message may enter room, BLOCKED otherwise.
     */
    public ModerationVerdict moderateMessage(final UUID messageId,
                                            final String content,
                                            final ThreadContext threadContext) {
        final List<LlmModerationRequest.LlmContextItem> contextItems = extractContextItems(threadContext);
        return moderateMessage(messageId, "", "", content, contextItems);
    }

    /**
     * Moderates a message with course cohort, sender and ThreadContext.
     *
     * @param messageId unique message identifier.
     * @param courseCohortId course cohort identifier for platform partitioning.
     * @param senderId pseudonymous identifier of the sender.
     * @param content raw text content written by the student.
     * @param threadContext surrounding messages in the thread.
     * @return PASS if message may enter room, BLOCKED otherwise.
     */
    public ModerationVerdict moderateMessage(
            final UUID messageId,
            final String courseCohortId,
            final String senderId,
            final String content,
            final ThreadContext threadContext) {
        final List<LlmModerationRequest.LlmContextItem> contextItems = extractContextItems(threadContext);
        return moderateMessage(messageId, courseCohortId, senderId, content, contextItems);
    }

    /**
     * Moderates a message with full contextual window.
     *
     * @param messageId unique message identifier.
     * @param courseCohortId course cohort identifier for platform partitioning.
     * @param senderId pseudonymous identifier of the sender.
     * @param content raw text content written by the student.
     * @param context surrounding messages for contextual evaluation.
     * @return PASS if message may enter room, BLOCKED otherwise.
     */
    public ModerationVerdict moderateMessage(
            final UUID messageId,
            final String courseCohortId,
            final String senderId,
            final String content,
            final List<LlmModerationRequest.LlmContextItem> context) {
        if (messageId != null) {
            pendingIncidents.remove(messageId);
        }

        final LocalModerationVerdict localVerdict = pipelineService.evaluate(
                content);

        if (localVerdict.status() == LocalFilterStatus.CACHE_HIT
                || localVerdict.status() == LocalFilterStatus.ALLOWED) {
            return ModerationVerdict.PASS;
        }

        if (localVerdict.status() == LocalFilterStatus.BLOCKED_LOCAL) {
            recordLocalBlockIncident(messageId, localVerdict);
            return ModerationVerdict.BLOCKED;
        }

        return evaluateWithLlm(messageId, courseCohortId, senderId,
                content, context);
    }

    private List<LlmModerationRequest.LlmContextItem> extractContextItems(
            final ThreadContext threadContext) {
        final List<LlmModerationRequest.LlmContextItem> contextItems = new java.util.ArrayList<>();
        if (threadContext != null) {
            threadContext.minusTwo().ifPresent(m -> addContextItemIfValid(
                    contextItems, POSITION_MINUS_TWO, m));
            threadContext.minusOne().ifPresent(m -> addContextItemIfValid(
                    contextItems, POSITION_MINUS_ONE, m));
            threadContext.plusOne().ifPresent(m -> addContextItemIfValid(
                    contextItems, POSITION_PLUS_ONE, m));
        }
        return contextItems;
    }

    private void addContextItemIfValid(
            final List<LlmModerationRequest.LlmContextItem> items,
            final int position,
            final ContextMessage message) {
        if (message == null || message.authorId() == null
                || message.content() == null || message.content().isBlank()) {
            return;
        }
        final String text = message.content().length() > MAX_CONTEXT_TEXT_LENGTH
            ? message.content().substring(0, MAX_CONTEXT_TEXT_LENGTH)
            : message.content();
        items.add(new LlmModerationRequest.LlmContextItem(
                position,
                message.authorId().toString(),
                text));
    }

    private ModerationVerdict evaluateWithLlm(
            final UUID messageId,
            final String courseCohortId,
            final String senderId,
            final String content,
            final List<LlmModerationRequest.LlmContextItem> context) {

        final String safeCohortId = (courseCohortId != null && !courseCohortId.isBlank())
                ? courseCohortId : null;

        final String safeSenderId = (senderId != null && !senderId.isBlank())
                ? senderId
                : (messageId != null ? messageId.toString() : UUID.randomUUID().toString());

        final LlmModerationRequest request = new LlmModerationRequest(
                messageId != null ? messageId.toString() : UUID.randomUUID().toString(),
                safeCohortId,
                safeSenderId,
                content,
                context != null ? context : List.of()
        );

        final LlmModerationResponse response = llmClient.evaluate(request);

        if (response.severity() != null && messageId != null) {
            try {
                recentSeverities.put(messageId, ModerationSeverity.valueOf(response.severity().name()));
            } catch (final IllegalArgumentException ignored) {
                // Ignore unknown severity mapping
            }
        }

        if (response.decision() == LlmDecision.ALLOW) {
            // LLM ALLOW verdicts must not be cached in L1 to prevent
            // bypassing dictionary updates and ensure suspect messages
            // are always re-evaluated.
            return ModerationVerdict.PASS;
        }

        if (response.decision() == LlmDecision.BLOCK) {
            recordLlmBlockIncident(messageId, safeCohortId, senderId, response);
            return ModerationVerdict.BLOCKED;
        }

        LOGGER.info("Message {} marked as PENDING by LLM moderation.",
                messageId);
        return ModerationVerdict.DEFERRED;
    }

    private void recordLocalBlockIncident(
            final UUID messageId, final LocalModerationVerdict verdict) {
        if (messageId != null) {
            recentSeverities.put(messageId, ModerationSeverity.MEDIUM);
        }
        final String category = verdict.matchedCategory() != null
                ? verdict.matchedCategory().name() : "EXPLICIT";

        final ChatModerationIncident incident = ChatModerationIncident.builder()
                .withIncidentId(UUID.randomUUID())
                .withMessageId(messageId)
                .withStatus(IncidentStatus.PENDING)
                .withSeverity(ModerationSeverity.MEDIUM)
                .withCategory(category)
                .withRetentionHold(false)
                .withCreatedAt(Instant.now())
                .build();

        if (messageId != null) {
            pendingIncidents.put(messageId, () -> incidentRepository.save(incident));
        }
    }

    /**
     * Inserts the incident prepared for a specific message once its row exists.
     *
     * @param messageId unique message identifier.
     */
    public void persistPendingIncident(final UUID messageId) {
        if (messageId == null) {
            return;
        }
        final Runnable job = pendingIncidents.remove(messageId);
        if (job != null) {
            job.run();
        }
    }

    /**
     * Retrieves the severity of the most recently evaluated message.
     *
     * @param messageId unique identifier of the message.
     * @return the severity recorded, or null if none is found.
     */
    public ModerationSeverity getLastSeverity(final UUID messageId) {
        if (messageId == null) {
            return null;
        }
        final ModerationSeverity severity = recentSeverities.get(messageId);
        if (severity != null) {
            return severity;
        }
        return incidentRepository.findByMessageId(messageId)
                .map(ChatModerationIncident::getSeverity)
                .orElse(null);
    }

    private void recordLlmBlockIncident(
            final UUID messageId,
            final String courseCohortId,
            final String senderId,
            final LlmModerationResponse response) {
        final boolean isHigh = response.severity() == LlmSeverity.HIGH;
        final ModerationSeverity severity = isHigh
                ? ModerationSeverity.HIGH : ModerationSeverity.MEDIUM;
        if (messageId != null) {
            recentSeverities.put(messageId, severity);
        }
        final String category = response.category() != null
                ? response.category().name() : "OTHER";

        final ChatModerationIncident incident = ChatModerationIncident.builder()
                .withIncidentId(UUID.randomUUID())
                .withMessageId(messageId)
                .withDecisionId(response.decisionId())
                .withStatus(IncidentStatus.PENDING)
                .withSeverity(severity)
                .withCategory(category)
                .withRetentionHold(isHigh)
                .withCreatedAt(Instant.now())
                .build();

        if (messageId != null) {
            pendingIncidents.put(messageId, () -> {
                incidentRepository.save(incident);
                if (isHigh) {
                    handleHighSeverityAlert(incident, messageId, courseCohortId, senderId, category, response.decisionId());
                }
            });
        }
    }

    private void handleHighSeverityAlert(
            final ChatModerationIncident incident,
            final UUID messageId,
            final String courseCohortId,
            final String senderId,
            final String category,
            final UUID decisionId) {
        LOGGER.warn("HIGH severity incident detected for message {}. Alerting docente and admins.",
                messageId);

        if (outboxService != null) {
            final UUID courseUuid = parseUuidSafe(courseCohortId);
            final UUID senderUuid = parseUuidSafe(senderId);

            outboxService.enqueueIncidentCreated(new ModerationIncidentCreatedPayload(
                    incident.getIncidentId(), messageId, null,
                    courseUuid, senderUuid, ModerationSeverity.HIGH.name(), category, decisionId));
        }
    }

    private UUID parseUuidSafe(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Legacy evaluation helper checking if message should be blocked locally.
     *
     * @param body message body.
     * @return true if blocked by local lexical filter.
     */
    public boolean shouldBlock(final String body) {
        return pipelineService.evaluate(body).blocked();
    }

    /**
     * Legacy evaluation helper returning Phase 1 verdict.
     *
     * @param body message body.
     * @return local moderation verdict.
     */
    public LocalModerationVerdict evaluate(final String body) {
        return pipelineService.evaluate(body);
    }
}
