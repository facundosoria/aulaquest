package com.utn.socialnotifications.chat.broadcast;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationDeniedException;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.Person;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.MessageBlockedException;
import com.utn.socialnotifications.chat.message.SendDeniedException;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.message.crypto.MessageCipher;
import com.utn.socialnotifications.chat.message.ratelimit.BroadcastRateLimiterBypass;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.request.RequestAudience;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.teacher.broadcast.BroadcastBatchService;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Diffusion campaigns: one audience that can receive several private texts over time.
 *
 * <p>Each text is moderated once and stored encrypted. Every recipient gets the normal private
 * message path, so notifications, unread counters and live delivery keep working exactly as they do
 * for a manually written message. The campaign audience is the set of recipients of its first
 * message and is reused by every later send.</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CouplingBetweenObjects",
        "PMD.GodClass", "PMD.CognitiveComplexity"})
public class ChatBroadcastService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatBroadcastService.class);

    /** Largest campaign a caller may create. */
    static final int MAX_RECIPIENTS = 500;

    /** Largest campaign name. */
    static final int MAX_NAME_LENGTH = 120;

    /** Largest message body. */
    static final int MAX_BODY_LENGTH = 2000;

    /** Largest history page. */
    static final int MAX_PAGE_SIZE = 50;

    /** Largest accepted idempotency key. */
    static final int MAX_REQUEST_ID_LENGTH = 120;

    /** Safe failure reason stored when the target is no longer eligible. */
    static final String FAILURE_NOT_ELIGIBLE = "NOT_ELIGIBLE";

    /** Safe failure reason stored when moderation refuses the text. */
    static final String FAILURE_MODERATION = "MODERATION_REJECTED";

    /** Safe failure reason stored when the send path refuses the target. */
    static final String FAILURE_NOT_ALLOWED = "NOT_ALLOWED";

    /** Fallback failure reason, with no internal detail. */
    static final String FAILURE_SEND = "SEND_FAILED";

    /** Validation parameter that carries the maximum. */
    private static final String MAX_FIELD = "max";

    /** Campaigns. */
    private final ChatBroadcastRepository campaigns;

    /** Messages of every campaign. */
    private final ChatBroadcastMessageRepository messages;

    /** Campaign recipients. */
    private final ChatBroadcastRecipientRepository recipients;

    /** Course states. */
    private final CourseProjectionRepository courses;

    /** Course memberships. */
    private final CourseMembershipProjectionRepository memberships;

    /** Recipient directory roles. */
    private final RequestAudience audience;

    /** Conversation opener. */
    private final ConversationService conversations;

    /** Normal send path. */
    private final SendMessageUseCase sendMessages;

    /** Broadcast moderation gate. */
    private final BroadcastBatchService moderationGate;

    /** Content cipher. */
    private final MessageCipher cipher;

    /** Clock. */
    private final Clock clock;

    /** Atomic campaign/message writer, or null in unit tests. */
    private ChatBroadcastStore store;

    /**
     * Wires the atomic writer without breaking the existing constructor.
     *
     * @param broadcastStore campaign/message store.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setStore(final ChatBroadcastStore broadcastStore) {
        this.store = broadcastStore;
    }

    /**
     * Creates the service.
     *
     * @param campaignRepository campaigns.
     * @param messageRepository campaign messages.
     * @param recipientRepository recipients.
     * @param courseRepository course states.
     * @param membershipRepository course memberships.
     * @param requestAudience recipient roles.
     * @param conversationService conversation opener.
     * @param sendMessageUseCase send path.
     * @param broadcastModerationGate shared broadcast moderation gate.
     * @param messageCipher content cipher.
     * @param serviceClock clock.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatBroadcastService(final ChatBroadcastRepository campaignRepository,
                                final ChatBroadcastMessageRepository messageRepository,
                                final ChatBroadcastRecipientRepository recipientRepository,
                                final CourseProjectionRepository courseRepository,
                                final CourseMembershipProjectionRepository membershipRepository,
                                final RequestAudience requestAudience,
                                final ConversationService conversationService,
                                final SendMessageUseCase sendMessageUseCase,
                                final BroadcastBatchService broadcastModerationGate,
                                final MessageCipher messageCipher,
                                final Clock serviceClock) {
        this.campaigns = campaignRepository;
        this.messages = messageRepository;
        this.recipients = recipientRepository;
        this.courses = courseRepository;
        this.memberships = membershipRepository;
        this.audience = requestAudience;
        this.conversations = conversationService;
        this.sendMessages = sendMessageUseCase;
        this.moderationGate = broadcastModerationGate;
        this.cipher = messageCipher;
        this.clock = serviceClock;
    }

    /**
     * Creates a campaign and sends its first message.
     *
     * @param senderId caller.
     * @param senderRole caller's role in the chat.
     * @param organizationId organization that owns the conversations.
     * @param request campaign payload.
     * @return the campaign and its first message.
     */
    public BroadcastResponse broadcast(final UUID senderId, final ParticipantRole senderRole,
                                       final UUID organizationId,
                                       final CreateBroadcastRequest request) {
        return broadcast(senderId, senderRole, organizationId, request, null);
    }

    /**
     * Creates a campaign and sends its first message, with an optional idempotency key.
     *
     * @param senderId caller.
     * @param senderRole caller's role in the chat.
     * @param organizationId organization that owns the conversations.
     * @param request campaign payload.
     * @param idempotencyKey optional client idempotency key.
     * @return the campaign and its first message.
     */
    public BroadcastResponse broadcast(final UUID senderId, final ParticipantRole senderRole,
                                       final UUID organizationId,
                                       final CreateBroadcastRequest request, final String idempotencyKey) {
        final String requestId = scopedRequestId("create", normalizeRequestId(idempotencyKey));
        if (requestId != null) {
            final ChatBroadcast existing = campaigns.findBySenderIdAndRequestId(senderId, requestId)
                    .orElse(null);
            if (existing != null) {
                return replayCreate(existing);
            }
        }
        validateCreate(senderId, senderRole, organizationId, request);
        final List<BroadcastRecipientRequest> targets = deduplicate(request.recipients());
        final Instant now = clock.instant();
        final UUID campaignId = UUID.randomUUID();
        final UUID messageId = UUID.randomUUID();
        final String body = request.body();
        moderateOnce(messageId, body);
        final ChatBroadcast campaign = new ChatBroadcast(campaignId, senderId,
                request.name().trim(), now, requestId);
        final ChatBroadcastMessage message = new ChatBroadcastMessage(messageId,
                campaignId, cipher.encrypt(body, ChatBroadcast.contentContext(campaignId)),
                now, targets.size(), requestId);
        try {
            if (store != null) {
                store.create(campaign, message);
            } else {
                campaigns.save(campaign);
                messages.save(message);
            }
        } catch (DataIntegrityViolationException collision) {
            // Two requests with the same key at once: the other one stored its campaign first.
            throw requestInProgressOrSame(collision, requestId != null
                    && campaigns.findBySenderIdAndRequestId(senderId, requestId).isPresent());
        }
        final DeliveryResult delivery = deliver(senderId, senderRole, organizationId, campaignId,
                messageId, body, targets);
        message.updateCounts(delivery.sent(), delivery.failed());
        saveMessage(message);
        return new BroadcastResponse(campaign.getId(), campaign.getName(), campaign.getCreatedAt(),
                targets.size(), courseNames(targets), response(message, body, delivery));
    }

    /**
     * Sends a new text to the existing audience of a campaign.
     *
     * @param senderId caller.
     * @param senderRole caller's role in the chat.
     * @param organizationId organization that owns the conversations.
     * @param broadcastId campaign identifier.
     * @param request message payload.
     * @return the stored message and its per-recipient results.
     */
    public BroadcastMessageResponse appendMessage(final UUID senderId, final ParticipantRole senderRole,
                                       final UUID organizationId,
                                                  final UUID broadcastId,
                                                  final AppendBroadcastMessageRequest request) {
        return appendMessage(senderId, senderRole, organizationId, broadcastId, request, null);
    }

    /**
     * Sends a new text to the existing audience of a campaign, with an optional idempotency key.
     *
     * @param senderId caller.
     * @param senderRole caller's role in the chat.
     * @param organizationId organization that owns the conversations.
     * @param broadcastId campaign identifier.
     * @param request message payload.
     * @param idempotencyKey optional client idempotency key.
     * @return the stored message and its per-recipient results.
     */
    public BroadcastMessageResponse appendMessage(final UUID senderId, final ParticipantRole senderRole,
                                       final UUID organizationId,
                                                  final UUID broadcastId,
                                                  final AppendBroadcastMessageRequest request,
                                                  final String idempotencyKey) {
        final String requestId = scopedRequestId("append", normalizeRequestId(idempotencyKey));
        final ChatBroadcast campaign = ownedCampaign(senderId, broadcastId);
        if (requestId != null) {
            final ChatBroadcastMessage existing = messages
                    .findByBroadcastIdAndRequestId(campaign.getId(), requestId).orElse(null);
            if (existing != null) {
                return replayMessage(campaign, existing);
            }
        }
        validateBody(request == null ? null : request.body());
        final List<BroadcastRecipientRequest> targets = audienceOf(campaign.getId());
        if (targets.isEmpty()) {
            throw new BroadcastNotFoundException();
        }
        final Instant now = clock.instant();
        final UUID messageId = UUID.randomUUID();
        final String body = request.body();
        moderateOnce(messageId, body);
        final ChatBroadcastMessage message = new ChatBroadcastMessage(messageId,
                campaign.getId(),
                cipher.encrypt(body, ChatBroadcast.contentContext(campaign.getId())),
                now, targets.size(), requestId);
        try {
            saveMessage(message);
        } catch (DataIntegrityViolationException collision) {
            // Two requests with the same key at once: the other one stored its message first.
            throw requestInProgressOrSame(collision, requestId != null
                    && messages.findByBroadcastIdAndRequestId(campaign.getId(), requestId).isPresent());
        }
        final DeliveryResult delivery = deliver(senderId, senderRole, organizationId, campaign.getId(),
                messageId, body, targets);
        message.updateCounts(delivery.sent(), delivery.failed());
        saveMessage(message);
        return response(message, body, delivery);
    }

    /**
     * Lists the caller's campaigns, newest first.
     *
     * @param senderId caller.
     * @param page zero-based page index.
     * @param size page size.
     * @return one page of history rows.
     */
    public BroadcastPage history(final UUID senderId, final int page, final int size) {
        final int cappedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        final Page<ChatBroadcast> found = campaigns.findBySenderIdOrderByCreatedAtDesc(senderId,
                PageRequest.of(Math.max(0, page), cappedSize));
        final List<UUID> ids = found.getContent().stream().map(ChatBroadcast::getId).toList();
        final Map<UUID, List<ChatBroadcastMessage>> messagesByCampaign = new LinkedHashMap<>();
        final Map<UUID, List<ChatBroadcastRecipient>> recipientsByCampaign = new LinkedHashMap<>();
        if (!ids.isEmpty()) {
            for (ChatBroadcastMessage message : messages.findByBroadcastIdInOrderBySentAtDescIdDesc(ids)) {
                messagesByCampaign.computeIfAbsent(message.getBroadcastId(),
                        ignored -> new ArrayList<>()).add(message);
            }
            for (ChatBroadcastRecipient recipient : recipients.findByBroadcastIdIn(ids)) {
                recipientsByCampaign.computeIfAbsent(recipient.getBroadcastId(),
                        ignored -> new ArrayList<>()).add(recipient);
            }
        }
        final List<BroadcastSummary> rows = found.getContent().stream()
                .map(campaign -> summary(campaign,
                        messagesByCampaign.getOrDefault(campaign.getId(), List.of()),
                        recipientsByCampaign.getOrDefault(campaign.getId(), List.of())))
                .toList();
        return new BroadcastPage(rows, found.getNumber(), found.getSize(), found.getTotalElements(),
                found.getTotalPages());
    }

    /**
     * Reads one campaign and the audience to reuse for its next message.
     *
     * @param senderId caller.
     * @param broadcastId campaign identifier.
     * @return campaign header and audience.
     */
    public BroadcastDetail detail(final UUID senderId, final UUID broadcastId) {
        final ChatBroadcast campaign = ownedCampaign(senderId, broadcastId);
        final List<BroadcastRecipientRequest> targets = audienceOf(campaign.getId());
        final long messageCount = messages.countByBroadcastId(campaign.getId());
        final List<BroadcastAudienceResponse> audienceRows = targets.stream()
                .map(target -> new BroadcastAudienceResponse(target.userId(), target.courseId()))
                .toList();
        return new BroadcastDetail(campaign.getId(), campaign.getName(), campaign.getCreatedAt(),
                targets.size(), courseNames(targets), messageCount, audienceRows);
    }

    /**
     * Reads the messages of one campaign, newest first.
     *
     * @param senderId caller.
     * @param broadcastId campaign identifier.
     * @param page zero-based page index.
     * @param size page size.
     * @return one page of messages.
     */
    public BroadcastMessagePage messagePage(final UUID senderId, final UUID broadcastId,
                                            final int page, final int size) {
        final ChatBroadcast campaign = ownedCampaign(senderId, broadcastId);
        final int cappedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        final Page<ChatBroadcastMessage> found = messages
                .findByBroadcastIdOrderBySentAtDescIdDesc(campaign.getId(),
                        PageRequest.of(Math.max(0, page), cappedSize));
        final List<BroadcastMessageSummary> rows = found.getContent().stream()
                .map(message -> messageSummary(message,
                        cipher.decrypt(message.getStoredBody(),
                                ChatBroadcast.contentContext(campaign.getId()))))
                .toList();
        return new BroadcastMessagePage(rows, found.getNumber(), found.getSize(),
                found.getTotalElements(), found.getTotalPages());
    }

    /**
     * Deletes a campaign and its history. Messages already delivered to the chats stay there.
     *
     * @param senderId caller.
     * @param broadcastId campaign identifier.
     */
    public void delete(final UUID senderId, final UUID broadcastId) {
        campaigns.delete(ownedCampaign(senderId, broadcastId));
    }

    /**
     * Tells a rejected insert caused by a request that is still being sent from any other integrity
     * failure, which stays what it is.
     *
     * @param collision rejected insert.
     * @param keyAlreadyStored whether a row with this request's idempotency key exists.
     * @return the refusal to throw: a conflict when the key is stored, the original failure otherwise.
     */
    private static RuntimeException requestInProgressOrSame(final DataIntegrityViolationException collision,
                                                            final boolean keyAlreadyStored) {
        return keyAlreadyStored ? new BroadcastRequestInProgressException(collision) : collision;
    }

    private BroadcastResponse replayCreate(final ChatBroadcast campaign) {
        final ChatBroadcastMessage message = messages
                .findFirstByBroadcastIdOrderBySentAtAscIdAsc(campaign.getId())
                .orElseThrow(BroadcastNotFoundException::new);
        final List<ChatBroadcastRecipient> rows = recipients
                .findByBroadcastMessageIdOrderByUserIdAsc(message.getId());
        final List<BroadcastRecipientRequest> targets = rows.stream()
                .map(row -> new BroadcastRecipientRequest(row.getUserId(), row.getCourseId()))
                .toList();
        final String body = cipher.decrypt(message.getStoredBody(),
                ChatBroadcast.contentContext(campaign.getId()));
        return new BroadcastResponse(campaign.getId(), campaign.getName(), campaign.getCreatedAt(),
                message.getRecipientCount(), courseNames(targets),
                response(message, body, deliveryOf(rows, message)));
    }

    private BroadcastMessageResponse replayMessage(final ChatBroadcast campaign,
                                                   final ChatBroadcastMessage message) {
        final List<ChatBroadcastRecipient> rows = recipients
                .findByBroadcastMessageIdOrderByUserIdAsc(message.getId());
        final String body = cipher.decrypt(message.getStoredBody(),
                ChatBroadcast.contentContext(campaign.getId()));
        return response(message, body, deliveryOf(rows, message));
    }

    private static DeliveryResult deliveryOf(final List<ChatBroadcastRecipient> rows,
                                             final ChatBroadcastMessage message) {
        return new DeliveryResult(rows.stream().map(BroadcastRecipientResponse::of).toList(),
                message.getSentCount(), message.getFailedCount());
    }

    private static String scopedRequestId(final String operation, final String requestId) {
        return requestId == null ? null : operation + ":" + requestId;
    }

    private static String normalizeRequestId(final String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        final String trimmed = idempotencyKey.trim();
        if (trimmed.length() > MAX_REQUEST_ID_LENGTH) {
            throw new InvalidChatRequestException("idempotency_key",
                    NotificationsErrorCode.VALIDATION_TOO_LONG, Map.of(MAX_FIELD, MAX_REQUEST_ID_LENGTH),
                    "Idempotency key exceeds maximum length.");
        }
        return trimmed;
    }

    private void saveMessage(final ChatBroadcastMessage message) {
        if (store != null) {
            store.save(message);
        } else {
            messages.save(message);
        }
    }

    private DeliveryResult deliver(final UUID senderId, final ParticipantRole senderRole,
                                       final UUID organizationId,
                                   final UUID campaignId, final UUID messageId, final String body,
                                   final List<BroadcastRecipientRequest> targets) {
        final List<BroadcastRecipientResponse> results = new ArrayList<>();
        int sent = 0;
        int failed = 0;
        for (BroadcastRecipientRequest target : targets) {
            final ChatBroadcastRecipient row = new ChatBroadcastRecipient(UUID.randomUUID(), campaignId,
                    messageId, target.userId(), target.courseId());
            final String ineligible = ineligibleReason(senderId, senderRole, organizationId, target);
            if (ineligible != null) {
                row.failed(ineligible);
                failed++;
            } else {
                try {
                    final ChatMessage message = sendTo(senderId, senderRole, organizationId, campaignId,
                            messageId, body, target);
                    row.sent(message.getChannelId(), message.getId());
                    sent++;
                } catch (RuntimeException ex) {
                    row.failed(failureReason(ex));
                    failed++;
                    LOGGER.warn("Broadcast {} message {} could not reach {} in course {}",
                            campaignId, messageId, target.userId(), target.courseId(), ex);
                }
            }
            recipients.save(row);
            results.add(BroadcastRecipientResponse.of(row));
        }
        return new DeliveryResult(List.copyOf(results), sent, failed);
    }

    private String ineligibleReason(final UUID senderId, final ParticipantRole senderRole,
                                    final UUID organizationId, final BroadcastRecipientRequest target) {
        final CourseProjection course = courses.findById(target.courseId()).orElse(null);
        if (course == null || course.getStatus() != CourseStatus.ACTIVE
                || !course.getOrganizationId().equals(organizationId)) {
            return FAILURE_NOT_ELIGIBLE;
        }
        final boolean recipientActive = memberships.findByCourseIdAndUserId(target.courseId(), target.userId())
                .map(membership -> membership.isActive())
                .orElse(false);
        if (!recipientActive) {
            return FAILURE_NOT_ELIGIBLE;
        }
        if (senderRole != ParticipantRole.ADMIN) {
            final boolean senderActive = memberships.findByCourseIdAndUserId(target.courseId(), senderId)
                    .map(membership -> membership.isActive())
                    .orElse(false);
            if (!senderActive) {
                return FAILURE_NOT_ELIGIBLE;
            }
        }
        return null;
    }

    private static String failureReason(final RuntimeException exception) {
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

    private ChatMessage sendTo(final UUID senderId, final ParticipantRole senderRole,
                                       final UUID organizationId, final UUID campaignId,
                               final UUID campaignMessageId, final String body,
                               final BroadcastRecipientRequest target) {
        return BroadcastRateLimiterBypass.run(() -> {
            final ConversationResponse room = conversations.open(
                    new Person(senderId, senderRole),
                    new Person(target.userId(), audience.roleOf(target.userId())),
                    null,
                    organizationId);
            final String clientId = campaignMessageId + ":" + target.userId();
            return sendMessages.send(new SendMessageCommand(room.id(), senderId, body,
                    clientId, null, null, List.of(), campaignId));
        });
    }

    private void moderateOnce(final UUID messageId, final String body) {
        moderationGate.requireTextApproved(messageId, body);
    }

    private BroadcastSummary summary(final ChatBroadcast campaign,
                                     final List<ChatBroadcastMessage> campaignMessages,
                                     final List<ChatBroadcastRecipient> campaignRecipients) {
        final ChatBroadcastMessage firstMessage = campaignMessages.isEmpty()
                ? null : campaignMessages.get(campaignMessages.size() - 1);
        final List<BroadcastRecipientRequest> audienceTargets = firstMessage == null
                ? List.of() : audienceFrom(campaignRecipients, firstMessage.getId());
        final BroadcastMessageSummary last = campaignMessages.isEmpty() ? null
                : messageSummary(campaignMessages.get(0), cipher.decrypt(
                        campaignMessages.get(0).getStoredBody(),
                        ChatBroadcast.contentContext(campaign.getId())));
        return new BroadcastSummary(campaign.getId(), campaign.getName(), campaign.getCreatedAt(),
                audienceTargets.size(), courseNames(audienceTargets), campaignMessages.size(), last);
    }

    private BroadcastMessageResponse response(final ChatBroadcastMessage message, final String body,
                                               final DeliveryResult delivery) {
        return new BroadcastMessageResponse(message.getBroadcastId(), message.getId(), body,
                message.getSentAt(), message.getRecipientCount(), delivery.sent(), delivery.failed(),
                delivery.results());
    }

    private BroadcastMessageSummary messageSummary(final ChatBroadcastMessage message,
                                                   final String body) {
        return new BroadcastMessageSummary(message.getId(), body, message.getSentAt(),
                message.getRecipientCount(), message.getSentCount(), message.getFailedCount());
    }

    private List<BroadcastRecipientRequest> audienceOf(final UUID campaignId) {
        final ChatBroadcastMessage first = messages.findFirstByBroadcastIdOrderBySentAtAscIdAsc(campaignId)
                .orElseThrow(BroadcastNotFoundException::new);
        return deduplicate(recipients.findByBroadcastMessageIdOrderByUserIdAsc(first.getId()).stream()
                .map(recipient -> new BroadcastRecipientRequest(recipient.getUserId(),
                        recipient.getCourseId()))
                .toList());
    }

    private static List<BroadcastRecipientRequest> audienceFrom(
            final List<ChatBroadcastRecipient> campaignRecipients, final UUID firstMessageId) {
        return deduplicate(campaignRecipients.stream()
                .filter(recipient -> firstMessageId.equals(recipient.getBroadcastMessageId()))
                .map(recipient -> new BroadcastRecipientRequest(recipient.getUserId(),
                        recipient.getCourseId()))
                .toList());
    }

    private ChatBroadcast ownedCampaign(final UUID senderId, final UUID broadcastId) {
        return campaigns.findById(broadcastId)
                .filter(campaign -> campaign.getSenderId().equals(senderId))
                .orElseThrow(BroadcastNotFoundException::new);
    }

    private List<String> courseNames(final List<BroadcastRecipientRequest> targets) {
        final Set<UUID> ids = new LinkedHashSet<>();
        for (BroadcastRecipientRequest target : targets) {
            ids.add(target.courseId());
        }
        final Map<UUID, String> names = new LinkedHashMap<>();
        for (CourseProjection course : courses.findAllById(ids)) {
            String name = course.getDisplayName();
            if (name == null || name.isBlank()) {
                name = course.getCohortName();
            }
            names.put(course.getCourseId(), name == null || name.isBlank()
                    ? course.getCourseId().toString() : name);
        }
        final List<String> result = new ArrayList<>();
        for (UUID id : ids) {
            if (names.containsKey(id) && !result.contains(names.get(id))) {
                result.add(names.get(id));
            }
        }
        return List.copyOf(result);
    }

    private void validateCreate(final UUID senderId, final ParticipantRole senderRole,
                                final UUID organizationId, final CreateBroadcastRequest request) {
        if (senderId == null) {
            throw InvalidChatRequestException.required("sender");
        }
        if (request == null) {
            throw InvalidChatRequestException.required("request");
        }
        if (request.name() == null || request.name().isBlank()) {
            throw InvalidChatRequestException.required("name");
        }
        if (request.name().trim().length() > MAX_NAME_LENGTH) {
            throw new InvalidChatRequestException("name", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX_FIELD, MAX_NAME_LENGTH), "Campaign name exceeds maximum length.");
        }
        validateBody(request.body());
        if (request.recipients().isEmpty()) {
            throw InvalidChatRequestException.required("recipients");
        }
        if (request.recipients().size() > MAX_RECIPIENTS) {
            throw new InvalidChatRequestException("recipients", NotificationsErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of(MAX_FIELD, MAX_RECIPIENTS), "Too many recipients.");
        }
        for (BroadcastRecipientRequest target : request.recipients()) {
            if (target == null || target.userId() == null) {
                throw InvalidChatRequestException.required("recipients.user_id");
            }
            if (target.courseId() == null) {
                throw InvalidChatRequestException.required("recipients.course_id");
            }
            if (target.userId().equals(senderId)) {
                throw InvalidChatRequestException.invalid("recipients.user_id");
            }
            requireActiveCourse(target.courseId(), organizationId);
            requireActiveMember(target.courseId(), target.userId());
        }
        if (senderRole != ParticipantRole.ADMIN) {
            for (BroadcastRecipientRequest target : request.recipients()) {
                requireActiveMember(target.courseId(), senderId);
            }
        }
    }

    private static void validateBody(final String body) {
        if (body == null || body.isBlank()) {
            throw InvalidChatRequestException.required("body");
        }
        if (body.length() > MAX_BODY_LENGTH) {
            throw new InvalidChatRequestException("body", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of(MAX_FIELD, MAX_BODY_LENGTH), "Campaign body exceeds maximum length.");
        }
    }

    private void requireActiveCourse(final UUID courseId, final UUID organizationId) {
        final CourseProjection course = courses.findById(courseId)
                .orElseThrow(() -> InvalidChatRequestException.invalid("recipients.course_id"));
        if (course.getStatus() != CourseStatus.ACTIVE || !course.getOrganizationId().equals(organizationId)) {
            throw InvalidChatRequestException.invalid("recipients.course_id");
        }
    }

    private void requireActiveMember(final UUID courseId, final UUID userId) {
        final boolean member = memberships.findByCourseIdAndUserId(courseId, userId)
                .map(membership -> membership.isActive())
                .orElse(false);
        if (!member) {
            throw InvalidChatRequestException.invalid("recipients.user_id");
        }
    }

    private static List<BroadcastRecipientRequest> deduplicate(
            final List<BroadcastRecipientRequest> requested) {
        final Map<String, BroadcastRecipientRequest> unique = new LinkedHashMap<>();
        for (BroadcastRecipientRequest target : requested) {
            if (target != null && target.userId() != null && target.courseId() != null) {
                unique.putIfAbsent(target.userId() + ":" + target.courseId(), target);
            }
        }
        return List.copyOf(unique.values());
    }

    private record DeliveryResult(List<BroadcastRecipientResponse> results, int sent, int failed) {
    }
}
