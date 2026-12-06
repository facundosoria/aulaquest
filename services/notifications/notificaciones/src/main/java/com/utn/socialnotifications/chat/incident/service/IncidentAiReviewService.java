package com.utn.socialnotifications.chat.incident.service;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.live.ChatMessageModeratedEvent;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.message.thread.ThreadContextProvider;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationRequest;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationRequest.LlmContextItem;
import com.utn.socialnotifications.chat.moderation.dto.LlmModerationResponse;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.service.LlmModerationClient;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Executes asynchronous AI moderation review for reported messages (HU-12 T03, T06).
 *
 * <p>Called after a {@link ReportMessageUseCase} transaction commits. Evaluates the message via LLM,
 * then either blocks it (MEDIUM/HIGH severity) or closes open incidents as "sin incumplimiento" (ALLOW).</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.LawOfDemeter", "checkstyle:DesignForExtension"})
public class IncidentAiReviewService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(IncidentAiReviewService.class);

    /** Sentinel UUID used as resolver when the AI closes incidents automatically. */
    public static final UUID SYSTEM_AI_RESOLVER = UUID.fromString("00000000-0000-0000-0000-000000000001");

    /** Resolution notes when AI finds no violation. */
    static final String NOTES_NO_VIOLATION = "IA: sin incumplimiento detectado";

    /** Maximum allowed characters for context text passed to LLM. */
    private static final int MAX_CONTEXT_LENGTH = 512;

    /** Position offset for two messages before reference. */
    private static final int CONTEXT_POSITION_MINUS_TWO = -2;

    /** Position offset for message immediately before reference. */
    private static final int CONTEXT_POSITION_MINUS_ONE = -1;

    /** Position offset for message immediately after reference. */
    private static final int CONTEXT_POSITION_PLUS_ONE = 1;

    /** Aggregate type constant shared with ReportMessageUseCase. */
    private static final String AGGREGATE_CHAT_INCIDENT = ReportMessageUseCase.AGGREGATE_CHAT_INCIDENT;

    /** Chat message repository. */
    private final ChatMessageRepository messageRepository;

    /** Chat incident repository. */
    private final ChatIncidentRepository incidentRepository;

    /** Thread context provider for surrounding messages. */
    private final ThreadContextProvider contextProvider;

    /** LLM moderation client. */
    private final LlmModerationClient llmModerationClient;

    /** WebSocket delivery broker for real-time room broadcasts. */
    private final ChatDelivery chatDelivery;

    /** Outbox writer for publishing high-severity alerts. */
    private final ChatOutboxWriter outboxWriter;

    /**
     * Constructs the service with all dependencies.
     *
     * @param msgRepo chat message repository.
     * @param incRepo chat incident repository.
     * @param ctxProvider thread context provider.
     * @param llmClient LLM moderation client.
     * @param delivery WebSocket delivery broker.
     * @param outbox outbox writer.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public IncidentAiReviewService(
            final ChatMessageRepository msgRepo,
            final ChatIncidentRepository incRepo,
            final ThreadContextProvider ctxProvider,
            final LlmModerationClient llmClient,
            @Autowired(required = false) final ChatDelivery delivery,
            @Autowired(required = false) final ChatOutboxWriter outbox) {
        this.messageRepository = msgRepo;
        this.incidentRepository = incRepo;
        this.contextProvider = ctxProvider;
        this.llmModerationClient = llmClient;
        this.chatDelivery = delivery;
        this.outboxWriter = outbox;
    }

    /**
     * Asynchronously evaluates the reported message and resolves open incidents (HU-12 T03, T06).
     *
     * <p>Must be called after the reporting transaction commits so the incident row is visible.</p>
     *
     * @param messageId  identifier of the reported message.
     * @param channelId  identifier of its channel.
     * @param courseId   course identifier for outbox routing.
     */
    @Async
    @Transactional
    public void reviewAsync(final UUID messageId, final UUID channelId, final UUID courseId) {
        if (llmModerationClient == null) {
            LOGGER.warn("LLM client not configured; skipping async review for message {}", messageId);
            return;
        }

        final ChatMessage message = messageRepository.findById(messageId).orElse(null);
        if (message == null) {
            LOGGER.warn("Message {} not found during async AI review; skipping", messageId);
            return;
        }

        LlmModerationResponse response = callLlm(message, channelId, courseId);
        if (response == null) {
            LOGGER.warn("LLM returned no response for message {}; leaving incidents open", messageId);
            return;
        }

        // PENDING means no provider could judge the message (LLM down, token or timeout failure):
        // it is not a clean verdict, so the message stays in review and the report stays open.
        if (response.decision() != LlmDecision.ALLOW && response.decision() != LlmDecision.BLOCK) {
            LOGGER.warn("LLM gave no verdict ({}) for message {}; leaving it in review and incidents open",
                    response.decision(), messageId);
            return;
        }

        ModerationSeverity severity = null;
        String categoryName = null;
        if (response.severity() != null) {
            severity = ModerationSeverity.valueOf(response.severity().name());
        }
        if (response.category() != null) {
            categoryName = response.category().name();
        }

        if (response.decision() == LlmDecision.BLOCK) {
            applyBlock(message, channelId, courseId,
                    severity != null ? severity : ModerationSeverity.MEDIUM, categoryName);
        } else {
            applyAllow(message, channelId);
            closeOpenIncidents(messageId, NOTES_NO_VIOLATION, null);
        }
    }

    private LlmModerationResponse callLlm(
            final ChatMessage message, final UUID channelId, final UUID courseId) {
        try {
            final ThreadContext context = contextProvider.contextFor(
                    channelId, message.getParentMessageId(), message.getCreatedAt());
            final List<LlmContextItem> items = buildContextItems(context);
            final LlmModerationRequest request = new LlmModerationRequest(
                    message.getId().toString(),
                    courseId != null ? courseId.toString() : null,
                    message.getAuthorId().toString(),
                    message.getContent(),
                    items
            );
            return llmModerationClient.evaluate(request);
        } catch (final RuntimeException ex) {
            LOGGER.warn("LLM evaluation failed for message {}: {}", message.getId(), ex.getMessage());
            return null;
        }
    }

    private void applyBlock(
            final ChatMessage message,
            final UUID channelId,
            final UUID courseId,
            final ModerationSeverity severity,
            final String categoryName) {
        if (message.getPublishedAt() == null) {
            message.markPublished(message.getCreatedAt());
        }
        message.applyModeration(ModerationStatus.BLOCKED);
        messageRepository.save(message);

        if (chatDelivery != null) {
            chatDelivery.broadcastModerated(channelId,
                    ChatMessageModeratedEvent.blocked(message.getId(), channelId));
        }

        final String notes = "IA: contenido bloqueado — severidad " + severity.name();
        closeOpenIncidents(message.getId(), notes, severity);

        if (severity == ModerationSeverity.HIGH && outboxWriter != null) {
            enqueueHighSeverityAlert(message.getId(), channelId, courseId, categoryName);
        }
    }

    private void applyAllow(final ChatMessage message, final UUID channelId) {
        message.applyModeration(ModerationStatus.ALLOWED);
        if (message.getPublishedAt() == null) {
            message.markPublished(message.getCreatedAt());
        }
        messageRepository.save(message);
        if (chatDelivery != null) {
            chatDelivery.broadcastModerated(channelId,
                    ChatMessageModeratedEvent.released(message.getId(), channelId, message.getContent()));
        }
    }

    private void closeOpenIncidents(
            final UUID messageId, final String notes, final ModerationSeverity severity) {
        final Instant now = Instant.now();
        final List<ChatIncident> open = incidentRepository.findByOriginMessageIdAndReasonAndStatus(
                messageId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO);
        for (final ChatIncident incident : open) {
            if (severity != null) {
                incident.setSeverity(severity);
            }
            incident.resolve(SYSTEM_AI_RESOLVER, notes, now);
        }
        if (!open.isEmpty()) {
            incidentRepository.saveAll(open);
        }
    }

    private void enqueueHighSeverityAlert(
            final UUID messageId,
            final UUID channelId,
            final UUID courseId,
            final String categoryName) {
        final Map<String, Object> highAlertPayload = Map.of(
                "message_id", messageId.toString(),
                "channel_id", channelId.toString(),
                "course_id", courseId.toString(),
                "severity", "HIGH",
                "category", categoryName != null ? categoryName : "REPORTED"
        );
        final Map<String, Object> envelope = Map.of(
                "eventId", UUID.randomUUID().toString(),
                "eventType", ReportMessageUseCase.EVENT_TYPE_MODERATION_INCIDENT_CREATED,
                "producer", "tema-11-chat",
                "timestamp", Instant.now().toString(),
                "payload", highAlertPayload
        );
        outboxWriter.enqueue(UUID.randomUUID(),
                ReportMessageUseCase.EVENT_TYPE_MODERATION_INCIDENT_CREATED,
                AGGREGATE_CHAT_INCIDENT, messageId, envelope);
    }

    private List<LlmContextItem> buildContextItems(final ThreadContext context) {
        if (context == null || context.isEmpty()) {
            return List.of();
        }
        final List<LlmContextItem> items = new ArrayList<>();
        context.minusTwo().ifPresent(msg -> {
            if (msg.authorId() != null && msg.content() != null) {
                items.add(new LlmContextItem(
                        CONTEXT_POSITION_MINUS_TWO,
                        msg.authorId().toString(),
                        truncate(msg.content())));
            }
        });
        context.minusOne().ifPresent(msg -> {
            if (msg.authorId() != null && msg.content() != null) {
                items.add(new LlmContextItem(
                        CONTEXT_POSITION_MINUS_ONE,
                        msg.authorId().toString(),
                        truncate(msg.content())));
            }
        });
        context.plusOne().ifPresent(msg -> {
            if (msg.authorId() != null && msg.content() != null) {
                items.add(new LlmContextItem(
                        CONTEXT_POSITION_PLUS_ONE,
                        msg.authorId().toString(),
                        truncate(msg.content())));
            }
        });
        return items;
    }

    private static String truncate(final String text) {
        if (text == null) {
            return "";
        }
        return text.length() > MAX_CONTEXT_LENGTH ? text.substring(0, MAX_CONTEXT_LENGTH) : text;
    }
}
