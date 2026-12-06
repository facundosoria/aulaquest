package com.utn.socialnotifications.chat.incident.service;

import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.incident.dto.ChatMessageReportedPayload;
import com.utn.socialnotifications.chat.incident.dto.ReportMessageRequest;
import com.utn.socialnotifications.chat.incident.exception.CannotReportOwnMessageException;
import com.utn.socialnotifications.chat.incident.exception.CannotReportStudentPairMessageException;
import com.utn.socialnotifications.chat.incident.exception.NotChannelMemberException;
import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentReason;
import com.utn.socialnotifications.chat.incident.model.ChatIncidentStatus;
import com.utn.socialnotifications.chat.incident.ratelimit.ReportRateLimiter;
import com.utn.socialnotifications.chat.incident.repository.ChatIncidentRepository;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.live.ChatMessageModeratedEvent;
import com.utn.socialnotifications.chat.message.MessageNotFoundException;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.message.thread.ThreadContextProvider;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.security.MissingUserIdentityException;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Use case orchestrating manual chat message reports by students (HU 5/3 - T03, RF-CHT-14).
 *
 * <p>Synchronously creates the incident and enqueues the {@code CHAT_MESSAGE_REPORTED} event.
 * AI-based moderation review is dispatched asynchronously via {@link IncidentAiReviewService}
 * after the transaction commits (HU-12 T03).</p>
 */
@Service
@Transactional
@SuppressWarnings({"PMD.CommentSize", "PMD.LawOfDemeter", "PMD.AvoidDuplicateLiterals", "checkstyle:DesignForExtension"})
public class ReportMessageUseCase {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ReportMessageUseCase.class);

    /** Outbox event type for message reports. */
    public static final String EVENT_TYPE_MESSAGE_REPORTED = "CHAT_MESSAGE_REPORTED";

    /** Outbox event type for moderation incident created. */
    public static final String EVENT_TYPE_MODERATION_INCIDENT_CREATED = "MODERATION_INCIDENT_CREATED";

    /** Aggregate type for incident. */
    public static final String AGGREGATE_CHAT_INCIDENT = "ChatIncident";

    /** Chat message repository. */
    private final ChatMessageRepository messageRepository;

    /** Chat channel repository. */
    private final ChatChannelRepository channelRepository;

    /** Chat channel membership repository. */
    private final ChatChannelMemberRepository memberRepository;

    /** Chat incident repository. */
    private final ChatIncidentRepository incidentRepository;

    /** Incident retention service. */
    private final IncidentRetentionService retentionService;

    /** Thread context provider for surrounding messages. */
    private final ThreadContextProvider contextProvider;

    /** Rate limiter for reports. */
    private final ReportRateLimiter rateLimiter;

    /** Outbox writer for publishing events to teachers and admins. */
    private final ChatOutboxWriter outboxWriter;

    /** Async AI review service; null when not configured. */
    private final IncidentAiReviewService incidentAiReviewService;

    /** Live room broadcast; null when the broker is not wired. */
    private final ChatDelivery chatDelivery;

    /**
     * Constructs the use case without async AI review.
     *
     * @param msgRepo chat message repository.
     * @param chRepo chat channel repository.
     * @param memRepo channel member repository.
     * @param incRepo incident repository.
     * @param retService incident retention service.
     * @param ctxProvider thread context provider.
     * @param reportLimiter rate limiter for reports.
     * @param outbox chat outbox writer.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ReportMessageUseCase(
            final ChatMessageRepository msgRepo,
            final ChatChannelRepository chRepo,
            final ChatChannelMemberRepository memRepo,
            final ChatIncidentRepository incRepo,
            final IncidentRetentionService retService,
            final ThreadContextProvider ctxProvider,
            final ReportRateLimiter reportLimiter,
            final ChatOutboxWriter outbox) {
        this(msgRepo, chRepo, memRepo, incRepo, retService, ctxProvider, reportLimiter, outbox, null, null);
    }

    /**
     * Constructs the use case with async AI review and no live broadcast.
     *
     * @param msgRepo chat message repository.
     * @param chRepo chat channel repository.
     * @param memRepo channel member repository.
     * @param incRepo incident repository.
     * @param retService incident retention service.
     * @param ctxProvider thread context provider.
     * @param reportLimiter rate limiter for reports.
     * @param outbox chat outbox writer.
     * @param aiReviewService async AI review service.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ReportMessageUseCase(
            final ChatMessageRepository msgRepo,
            final ChatChannelRepository chRepo,
            final ChatChannelMemberRepository memRepo,
            final ChatIncidentRepository incRepo,
            final IncidentRetentionService retService,
            final ThreadContextProvider ctxProvider,
            final ReportRateLimiter reportLimiter,
            final ChatOutboxWriter outbox,
            final IncidentAiReviewService aiReviewService) {
        this(msgRepo, chRepo, memRepo, incRepo, retService, ctxProvider, reportLimiter, outbox, aiReviewService, null);
    }

    /**
     * Constructs the use case with all dependencies.
     *
     * @param msgRepo chat message repository.
     * @param chRepo chat channel repository.
     * @param memRepo channel member repository.
     * @param incRepo incident repository.
     * @param retService incident retention service.
     * @param ctxProvider thread context provider.
     * @param reportLimiter rate limiter for reports.
     * @param outbox chat outbox writer.
     * @param aiReviewService async AI review service.
     * @param delivery live room broadcast.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ReportMessageUseCase(
            final ChatMessageRepository msgRepo,
            final ChatChannelRepository chRepo,
            final ChatChannelMemberRepository memRepo,
            final ChatIncidentRepository incRepo,
            final IncidentRetentionService retService,
            final ThreadContextProvider ctxProvider,
            final ReportRateLimiter reportLimiter,
            final ChatOutboxWriter outbox,
            @Autowired(required = false) final IncidentAiReviewService aiReviewService,
            @Autowired(required = false) final ChatDelivery delivery) {
        this.messageRepository = Objects.requireNonNull(msgRepo, "messageRepository must not be null");
        this.channelRepository = Objects.requireNonNull(chRepo, "channelRepository must not be null");
        this.memberRepository = Objects.requireNonNull(memRepo, "memberRepository must not be null");
        this.incidentRepository = Objects.requireNonNull(incRepo, "incidentRepository must not be null");
        this.retentionService = Objects.requireNonNull(retService, "retentionService must not be null");
        this.contextProvider = Objects.requireNonNull(ctxProvider, "contextProvider must not be null");
        this.rateLimiter = Objects.requireNonNull(reportLimiter, "rateLimiter must not be null");
        this.outboxWriter = outbox;
        this.incidentAiReviewService = aiReviewService;
        this.chatDelivery = delivery;
    }

    /**
     * Reports a message: creates an incident, fires the reported event, and schedules async AI review.
     *
     * <p>The AI review runs after this transaction commits (HU-12 T03). A second report on the same
     * message re-uses the open incident (same reporter) or adds a new one without re-triggering
     * AI (BR-02).</p>
     *
     * @param messageId identifier of the reported message.
     * @param reporterId identifier of the caller reporting the message.
     * @param request report payload containing closed catalog reason and optional comment.
     * @return opened or existing ChatIncident.
     */
    public ChatIncident report(
            final UUID messageId,
            final UUID reporterId,
            final ReportMessageRequest request) {
        validateCaller(reporterId, request);

        final ChatMessage message = messageRepository.findById(messageId)
                .orElseThrow(() -> MessageNotFoundException.of(messageId));

        validateChannelMembership(reporterId, message);

        final Optional<ChatIncident> openReport = incidentRepository
                .findByOriginMessageIdAndReporterIdAndReasonAndStatus(
                        messageId, reporterId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.ABIERTO);
        if (openReport.isPresent()) {
            LOGGER.info("Report by user {} on message {} already exists (incident={}). Reusing existing incident.",
                    reporterId, messageId, openReport.get().getId());
            return openReport.get();
        }

        final ChatChannel channel = channelRepository.findById(message.getChannelId())
                .orElseThrow(() -> new IllegalStateException("Channel not found for message " + message.getChannelId()));

        if (!reportsAllowed(channel.getRoomKind())) {
            throw new CannotReportStudentPairMessageException(
                    "Reports are not allowed in this conversation");
        }
        if (message.getModerationStatus() == ModerationStatus.BLOCKED
                || incidentRepository.existsByOriginMessageIdAndReasonAndStatus(
                        messageId, ChatIncidentReason.USER_REPORT, ChatIncidentStatus.RESUELTO)) {
            throw new CannotReportStudentPairMessageException(
                    "This message can no longer be reported");
        }

        holdForReview(message);

        final UUID courseId = channel.getCourseId() != null ? channel.getCourseId() : channel.getId();

        // BR-02: if any USER_REPORT already exists for this message, AI review was already scheduled.
        final boolean aiAlreadyScheduled = incidentRepository.existsByOriginMessageIdAndReason(
                messageId, ChatIncidentReason.USER_REPORT);

        final ThreadContext context = contextProvider.contextFor(
                message.getChannelId(), message.getParentMessageId(), message.getCreatedAt());

        final ChatIncident incident = retentionService.retainOnUserReport(
                message, courseId, reporterId, request.reason(), request.comment(), context);

        if (!aiAlreadyScheduled && incidentAiReviewService != null) {
            scheduleAiReview(message.getId(), channel.getId(), courseId);
        }

        enqueueReportedEvent(incident, message, channel.getId(), courseId, request);

        return incident;
    }

    /**
     * Puts a published message in review so the room sees the placeholder until the LLM answers.
     *
     * @param message reported message.
     */
    private void holdForReview(final ChatMessage message) {
        if (message.getPublishedAt() == null) {
            message.markPublished(message.getCreatedAt());
        }
        if (message.getModerationStatus() == ModerationStatus.PENDING) {
            return;
        }
        message.applyModeration(ModerationStatus.PENDING);
        messageRepository.save(message);
        if (chatDelivery != null) {
            chatDelivery.broadcastModerated(message.getChannelId(),
                    ChatMessageModeratedEvent.inReview(message.getId(), message.getChannelId()));
        }
    }

    /**
     * Reports are allowed in the course group and in the student-teacher room, both of which belong to a
     * course. Student pairs, requested directs, social groups, staff and support rooms cannot be reported.
     *
     * @param kind room kind.
     * @return true when a member may report.
     */
    private static boolean reportsAllowed(final RoomKind kind) {
        return kind == RoomKind.GROUP || kind == RoomKind.STUDENT_TEACHER;
    }

    /**
     * Validates caller identity and acquires rate limiter quota.
     *
     * @param reporterId caller identifier.
     * @param request report request.
     */
    private void validateCaller(final UUID reporterId, final ReportMessageRequest request) {
        if (reporterId == null) {
            throw new MissingUserIdentityException("X-User-Id header is required");
        }
        Objects.requireNonNull(request, "request must not be null");
        rateLimiter.acquire(reporterId);
    }

    /**
     * Validates that reporter does not own the message and is an active channel member.
     *
     * @param reporterId caller identifier.
     * @param message target chat message.
     */
    private void validateChannelMembership(final UUID reporterId, final ChatMessage message) {
        if (reporterId.equals(message.getAuthorId())) {
            throw new CannotReportOwnMessageException("Users cannot report their own messages");
        }
        if (!memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(message.getChannelId(), reporterId)) {
            throw new NotChannelMemberException("User is not an active member of this channel");
        }
    }

    /**
     * Schedules async AI review to run after the current transaction commits (HU-12 T03).
     *
     * @param messageId message identifier.
     * @param channelId channel identifier.
     * @param courseId course identifier.
     */
    private void scheduleAiReview(final UUID messageId, final UUID channelId, final UUID courseId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    incidentAiReviewService.reviewAsync(messageId, channelId, courseId);
                }
            });
        } else {
            // Fallback when called outside an active transaction (e.g. unit tests).
            incidentAiReviewService.reviewAsync(messageId, channelId, courseId);
        }
    }

    /**
     * Enqueues the CHAT_MESSAGE_REPORTED outbox event.
     *
     * @param incident opened chat incident.
     * @param message target chat message.
     * @param channelId chat channel identifier.
     * @param courseId course identifier.
     * @param request report request.
     */
    private void enqueueReportedEvent(
            final ChatIncident incident,
            final ChatMessage message,
            final UUID channelId,
            final UUID courseId,
            final ReportMessageRequest request) {
        if (outboxWriter == null) {
            return;
        }
        final ChatMessageReportedPayload payload = new ChatMessageReportedPayload(
                incident.getId(),
                message.getId(),
                channelId,
                courseId,
                request.reason().name(),
                incident.getOpenedAt(),
                null,
                null
        );
        outboxWriter.enqueue(UUID.randomUUID(), EVENT_TYPE_MESSAGE_REPORTED,
                AGGREGATE_CHAT_INCIDENT, incident.getId(), payload);
    }
}
