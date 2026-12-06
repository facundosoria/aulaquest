package com.utn.socialnotifications.chat.teacher.broadcast;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationDeniedException;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.Person;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.MessageBlockedException;
import com.utn.socialnotifications.chat.message.ModerationPort;
import com.utn.socialnotifications.chat.message.ModerationVerdict;
import com.utn.socialnotifications.chat.message.SendDeniedException;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.message.ratelimit.BroadcastRateLimiterBypass;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Service orchestrating batch 1:1 message broadcasts from teachers to students (L5; Santoro requirement).
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class BroadcastBatchService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(BroadcastBatchService.class);

    /** Maximum allowed recipients in a single broadcast batch. */
    public static final int MAX_RECIPIENTS = 500;

    /** Maximum allowed characters for message content. */
    public static final int MAX_CONTENT_LENGTH = 2000;

    /**
     * Longest {@code batch_id} that still fits {@code batchId + ':' + studentUuid} in
     * {@link SendMessageUseCase#MAX_CLIENT_ID_LENGTH}.
     */
    public static final int MAX_BATCH_ID_LENGTH = SendMessageUseCase.MAX_CLIENT_ID_LENGTH - 1 - 36;

    /** Failure reason when moderation refused the text for this recipient. */
    public static final String FAILURE_MODERATION = "MODERATION_REJECTED";

    /** Failure reason when the send path does not allow this recipient. */
    public static final String FAILURE_NOT_ALLOWED = "NOT_ALLOWED";

    /** Failure reason when the delivery failed for any other cause; it carries no internal detail. */
    public static final String FAILURE_SEND = "SEND_FAILED";

    /** Conversation service for room management. */
    private final ConversationService conversationService;

    /** Send message use case for message delivery. */
    private final SendMessageUseCase sendMessageUseCase;

    /** Moderation port for content screening. */
    private final ModerationPort moderationPort;

    /** Fallback in-memory store used only when no durable store is wired (unit tests). */
    private final Map<String, BroadcastBatchResponse> memoryStore = new ConcurrentHashMap<>();

    /** Durable idempotency store shared across replicas. */
    private final BroadcastIdempotencyStore idempotencyStore;

    /**
     * Creates the broadcast batch service.
     *
     * @param conversations conversation opener and access control.
     * @param sendUseCase send message use case.
     * @param moderation moderation seam.
     */
    public BroadcastBatchService(final ConversationService conversations,
                                 final SendMessageUseCase sendUseCase,
                                 final ModerationPort moderation) {
        this(conversations, sendUseCase, moderation, null);
    }

    /**
     * Creates the broadcast batch service with a durable idempotency store.
     *
     * @param conversations conversation opener and access control.
     * @param sendUseCase send message use case.
     * @param moderation moderation seam.
     * @param durableStore durable idempotency store, or {@code null} to keep results in memory.
     */
    @Autowired
    public BroadcastBatchService(final ConversationService conversations,
                                 final SendMessageUseCase sendUseCase,
                                 final ModerationPort moderation,
                                 final BroadcastIdempotencyStore durableStore) {
        this.conversationService = conversations;
        this.sendMessageUseCase = sendUseCase;
        this.moderationPort = moderation;
        this.idempotencyStore = durableStore;
    }

    /**
     * Executes a broadcast batch from a teacher to multiple students.
     *
     * @param teacherId sending teacher identifier.
     * @param request batch payload with recipients and content.
     * @param organizationId organization that owns the conversations the batch opens.
     * @return broadcast execution report.
     */
    public BroadcastBatchResponse broadcast(final UUID teacherId, final BroadcastBatchRequest request,
                                            final UUID organizationId) {
        validateRequest(request);

        final String batchId = (request.batchId() != null && !request.batchId().isBlank())
                ? request.batchId()
                : UUID.randomUUID().toString();

        final Optional<BroadcastBatchResponse> existing = findCached(teacherId, batchId);
        if (existing.isPresent()) {
            LOGGER.info("Returning cached response for broadcast batch {} of teacher {}", batchId, teacherId);
            return existing.get();
        }

        // 1. Moderate content ONCE before iterating over recipients
        requireTextApproved(UUID.randomUUID(), request.messageContent());

        // 2. Iterate recipients with rate-limiter bypass
        final List<BroadcastRecipientResult> results = new ArrayList<>();
        int sentCount = 0;
        int failedCount = 0;

        for (final UUID studentId : request.recipientUserIds()) {
            try {
                final BroadcastRecipientResult result = BroadcastRateLimiterBypass.run(() -> {
                    // Open or reuse 1:1 direct channel
                    final ConversationResponse channel = conversationService.open(
                            new Person(teacherId, ParticipantRole.PROFESSOR),
                            new Person(studentId, ParticipantRole.STUDENT),
                            null,
                            organizationId);

                    final String clientMessageId = batchId + ":" + studentId;
                    final SendMessageCommand command = new SendMessageCommand(
                            channel.id(), teacherId, request.messageContent(), clientMessageId, null, null);

                    final ChatMessage sent = sendMessageUseCase.send(command);
                    return new BroadcastRecipientResult(
                            studentId, channel.id(), sent.getId(), BroadcastDeliveryStatus.SENT, null);
                });
                results.add(result);
                sentCount++;
            } catch (Exception ex) {
                LOGGER.warn("Failed to deliver broadcast batch {} to recipient {}", batchId, studentId, ex);
                // The caller learns why in a fixed code; the exception text stays in the log, where a
                // stack of the server never reaches the person who sent the batch.
                results.add(new BroadcastRecipientResult(
                        studentId, null, null, BroadcastDeliveryStatus.FAILED, failureReason(ex)));
                failedCount++;
            }
        }

        final BroadcastBatchResponse response = new BroadcastBatchResponse(
                batchId, request.recipientUserIds().size(), sentCount, failedCount, List.copyOf(results));

        remember(teacherId, batchId, response);
        return response;
    }

    /**
     * Safe reason a recipient did not get the message, with no internal detail.
     *
     * @param exception what stopped the delivery.
     * @return one of {@link #FAILURE_MODERATION}, {@link #FAILURE_NOT_ALLOWED} or {@link #FAILURE_SEND}.
     */
    private static String failureReason(final Exception exception) {
        if (exception instanceof MessageBlockedException) {
            return FAILURE_MODERATION;
        }
        if (exception instanceof SendDeniedException
                || exception instanceof ChannelAccessDeniedException
                || exception instanceof ConversationDeniedException
                || exception instanceof InvalidChatRequestException) {
            return FAILURE_NOT_ALLOWED;
        }
        return FAILURE_SEND;
    }

    /**
     * Moderates the text of a broadcast once. This is the single entry point shared by every
     * broadcast implementation, so the moderation port is still reached only through the allowed
     * classes.
     *
     * @param probeMessageId identifier used for the moderation request and its audit trail.
     * @param content text that will be sent to the recipients.
     * @throws BroadcastModerationRejectedException when the text is blocked or cannot be evaluated.
     */
    public void requireTextApproved(final UUID probeMessageId, final String content) {
        final ModerationVerdict verdict = moderationPort.moderate(probeMessageId, content, ThreadContext.empty());
        if (verdict == ModerationVerdict.BLOCKED) {
            LOGGER.warn("Broadcast {} rejected by moderation", probeMessageId);
            throw new BroadcastModerationRejectedException(
                    "Mensaje de difusión bloqueado por incumplir las normas.");
        }
        if (verdict == ModerationVerdict.DEFERRED) {
            LOGGER.warn("Broadcast {} deferred by moderation", probeMessageId);
            throw new BroadcastModerationRejectedException(
                    "El servicio de moderación no pudo evaluar el mensaje; intente nuevamente.");
        }
    }

    private Optional<BroadcastBatchResponse> findCached(final UUID teacherId, final String batchId) {
        if (idempotencyStore != null) {
            return idempotencyStore.find(teacherId, batchId);
        }
        return Optional.ofNullable(memoryStore.get(memoryKey(teacherId, batchId)));
    }

    private void remember(final UUID teacherId, final String batchId, final BroadcastBatchResponse response) {
        if (idempotencyStore != null) {
            idempotencyStore.save(teacherId, batchId, response);
            return;
        }
        memoryStore.put(memoryKey(teacherId, batchId), response);
    }

    private static String memoryKey(final UUID teacherId, final String batchId) {
        return teacherId + ":" + batchId;
    }

    private void validateRequest(final BroadcastBatchRequest request) {
        if (request == null) {
            throw InvalidChatRequestException.required("request");
        }
        if (request.recipientUserIds() == null || request.recipientUserIds().isEmpty()) {
            throw InvalidChatRequestException.required("recipient_user_ids");
        }
        if (request.recipientUserIds().size() > MAX_RECIPIENTS) {
            throw new InvalidChatRequestException("recipient_user_ids", NotificationsErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("max", MAX_RECIPIENTS), "Too many recipients in batch.");
        }
        if (request.messageContent() == null || request.messageContent().isBlank()) {
            throw InvalidChatRequestException.required("message_content");
        }
        if (request.messageContent().length() > MAX_CONTENT_LENGTH) {
            throw new InvalidChatRequestException("message_content", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", MAX_CONTENT_LENGTH), "Message content exceeds maximum length.");
        }
        if (request.batchId() != null && request.batchId().length() > MAX_BATCH_ID_LENGTH) {
            throw new InvalidChatRequestException("batch_id", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", MAX_BATCH_ID_LENGTH),
                    "Batch id exceeds the length that fits clientMessageId.");
        }
    }
}
