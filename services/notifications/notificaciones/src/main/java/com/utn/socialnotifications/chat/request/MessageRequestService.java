package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.block.ChatUserBlockRepository;
import com.utn.socialnotifications.chat.conversation.ConversationDeniedException;
import com.utn.socialnotifications.chat.conversation.DenyReason;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.message.DenialReason;
import com.utn.socialnotifications.chat.message.MessageBlockedException;
import com.utn.socialnotifications.chat.message.SendDeniedException;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.service.ChatBellNotifier;
import com.utn.socialnotifications.common.security.OrganizationContext;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Writing to a person through the global chat, and the message requests that guard the first contact.
 *
 * <p>Two people have one DIRECT room. The first time somebody writes, the room is created with only
 * them in it, their message goes through the normal send path (moderation included) and a request
 * waits for the recipient: in the inbox when they share an active course, in spam otherwise. The
 * recipient joins the room when they accept it, or when they write back. Declining tells the
 * requester through the bell, and they may only ask again once the cooldown is over.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class MessageRequestService {

    /** Message requests. */
    private final MessageRequestRepository requests;

    /** DIRECT rooms. */
    private final DirectRooms rooms;

    /** Who can be written to, names, roles and folders. */
    private final RequestAudience audience;

    /** The only way a message enters a room. */
    private final SendMessageUseCase sender;

    /** Bell. */
    private final ChatBellNotifier bell;

    /** Clock. */
    private final Clock clock;

    /** Organization of the caller, validated by the gateway. */
    private final OrganizationContext organizations;

    /** Days to wait before a declined requester may ask again. */
    private static final int DEFAULT_DECLINE_DAYS = 7;

    /** Default decline cooldown when configuration is absent. */
    private static final Duration DEFAULT_DECLINE_COOLDOWN = Duration.ofDays(DEFAULT_DECLINE_DAYS);

    /** How long a declined request keeps the requester from asking again. */
    private Duration declineCooldown = DEFAULT_DECLINE_COOLDOWN;

    /** Directed peer blocks. A blocked sender cannot open or continue a request. */
    private final ChatUserBlockRepository blocks;

    /**
     * Creates the service.
     *
     * @param requestRepository message requests.
     * @param directRooms DIRECT rooms.
     * @param requestAudience who can be written to, names, roles and folders.
     * @param sendMessageUseCase send path.
     * @param bellNotifier bell.
     * @param serviceClock clock.
     * @param blockRepository directed peer blocks.
     * @param organizationContext organization of the caller.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public MessageRequestService(final MessageRequestRepository requestRepository, final DirectRooms directRooms,
                                 final RequestAudience requestAudience, final SendMessageUseCase sendMessageUseCase,
                                 final ChatBellNotifier bellNotifier, final Clock serviceClock,
                                 final ChatUserBlockRepository blockRepository,
                                 final OrganizationContext organizationContext) {
        this.requests = requestRepository;
        this.rooms = directRooms;
        this.audience = requestAudience;
        this.sender = sendMessageUseCase;
        this.bell = bellNotifier;
        this.clock = serviceClock;
        this.blocks = blockRepository;
        this.organizations = organizationContext;
    }

    /**
     * Sets the decline cooldown from configuration.
     *
     * @param cooldown configured cooldown, or {@code null} to keep the default week.
     */
    @Value("${app.chat.message-requests.decline-cooldown:P7D}")
    void setDeclineCooldown(final Duration cooldown) {
        if (cooldown != null) {
            this.declineCooldown = cooldown;
        }
    }

    /**
     * Writes to a person: the first message of a new request, a message in an accepted room, or the
     * reply that accepts the request the other person sent.
     *
     * @param actorId person writing.
     * @param actorRole their role, as the gateway reports it.
     * @param recipientId person written to.
     * @param content message text.
     * @param clientMessageId identifier the client generated, or null.
     * @return the room, its request and the stored message.
     * @throws ConversationDeniedException when writing to oneself.
     * @throws com.utn.socialnotifications.chat.directory.UserNotFoundException when the recipient is not
     *         an active student or professor.
     * @throws RequestPendingException when the actor's own request is still waiting.
     * @throws RequestDeclinedException when the actor's own request was declined and the cooldown is not over.
     * @throws MessageBlockedException when moderation blocks the text; the request waits for another one.
     */
    @Transactional(noRollbackFor = MessageBlockedException.class)
    public MessageRequestOutcome write(final UUID actorId, final ParticipantRole actorRole, final UUID recipientId,
                                       final String content, final String clientMessageId) {
        if (actorId.equals(recipientId)) {
            throw new ConversationDeniedException(DenyReason.SAME_ACTOR);
        }
        if (blocks.existsActiveBetween(actorId, recipientId)) {
            throw new SendDeniedException(DenialReason.PEER_BLOCKED);
        }
        final UUID organizationId = organizations.currentOrganizationId();
        audience.requireListed(recipientId);
        final Optional<ChatChannel> existing = rooms.find(actorId, recipientId);
        if (existing.isEmpty()) {
            final ChatChannel channel = rooms.create(actorId, recipientId, organizationId);
            rooms.join(channel.getId(), actorId, actorRole);
            final MessageRequest request = requests.save(new MessageRequest(UUID.randomUUID(), channel.getId(),
                    actorId, recipientId, audience.folderOf(actorId, recipientId), clock.instant()));
            return sendFirst(request, organizationId, content, clientMessageId);
        }
        final UUID channelId = existing.get().getId();
        final MessageRequest request = requests.findByChannelId(channelId)
                .orElseThrow(() -> new IllegalStateException("DIRECT room without a request: " + channelId));
        if (request.getStatus() == MessageRequestStatus.ACCEPTED) {
            return hasText(content)
                    ? send(request, actorId, content, clientMessageId)
                    : MessageRequestOutcome.of(request, null);
        }
        if (request.getRequesterId().equals(actorId)) {
            return askAgain(request, organizationId, content, clientMessageId);
        }
        // The other person asked first: writing back is accepting.
        rooms.join(channelId, actorId, actorRole);
        request.accept(clock.instant());
        return hasText(content)
                ? send(request, actorId, content, clientMessageId)
                : MessageRequestOutcome.of(request, null);
    }

    /**
     * Accepts a request: the recipient joins the room and both may write. Accepting one that was
     * declined is allowed, since it is the recipient's own decision; accepting twice changes nothing.
     *
     * @param recipientId caller, who must be the recipient.
     * @param requestId request identifier.
     * @return the room and its request.
     * @throws MessageRequestNotFoundException when no such request is addressed to the caller.
     */
    @Transactional
    public MessageRequestOutcome accept(final UUID recipientId, final UUID requestId) {
        final MessageRequest request = addressedTo(recipientId, requestId);
        if (request.getStatus() != MessageRequestStatus.ACCEPTED) {
            rooms.join(request.getChannelId(), recipientId, audience.roleOf(recipientId));
            request.accept(clock.instant());
        }
        return MessageRequestOutcome.of(request, null);
    }

    /**
     * Declines a request and tells the requester once it committed; declining twice changes nothing and
     * tells nobody again.
     *
     * @param recipientId caller, who must be the recipient.
     * @param requestId request identifier.
     * @throws MessageRequestNotFoundException when no such request is addressed to the caller.
     * @throws MessageRequestDecidedException when it was already accepted.
     */
    @Transactional
    public void decline(final UUID recipientId, final UUID requestId) {
        final MessageRequest request = addressedTo(recipientId, requestId);
        if (request.getStatus() == MessageRequestStatus.ACCEPTED) {
            throw new MessageRequestDecidedException();
        }
        if (request.getStatus() == MessageRequestStatus.PENDING) {
            request.decline(clock.instant());
            declinedAfterCommit(organizations.currentOrganizationId(), request.getRequesterId(),
                    audience.nameOf(recipientId));
        }
    }

    private MessageRequestOutcome askAgain(final MessageRequest request, final UUID organizationId,
                                           final String content, final String clientMessageId) {
        if (request.awaitsFirstMessageFrom(request.getRequesterId())) {
            // The first message was blocked by moderation: the request is still waiting for one.
            return sendFirst(request, organizationId, content, clientMessageId);
        }
        if (request.cooledDown(clock.instant(), declineCooldown)) {
            request.renew(audience.folderOf(request.getRequesterId(), request.getRecipientId()), clock.instant());
            return sendFirst(request, organizationId, content, clientMessageId);
        }
        throw request.getStatus() == MessageRequestStatus.DECLINED
                ? new RequestDeclinedException() : new RequestPendingException();
    }

    private MessageRequestOutcome sendFirst(final MessageRequest request, final UUID organizationId,
                                            final String content, final String clientMessageId) {
        if (!hasText(content)) {
            notifyRequest(request, organizationId);
            return MessageRequestOutcome.of(request, null);
        }
        final ChatMessage message = submit(request.getChannelId(), request.getRequesterId(), content, clientMessageId);
        request.attachFirstMessage(message.getId());
        requests.save(request);
        if (message.getModerationStatus() == ModerationStatus.ALLOWED) {
            notifyRequest(request, organizationId);
        }
        return MessageRequestOutcome.of(request, message.getId());
    }

    private MessageRequestOutcome send(final MessageRequest request, final UUID actorId, final String content,
                                       final String clientMessageId) {
        if (!hasText(content)) {
            return MessageRequestOutcome.of(request, null);
        }
        final ChatMessage message = submit(request.getChannelId(), actorId, content, clientMessageId);
        return MessageRequestOutcome.of(request, message.getId());
    }

    private ChatMessage submit(final UUID channelId, final UUID senderId, final String content,
                               final String clientMessageId) {
        return sender.submit(new SendMessageCommand(channelId, senderId, content, clientMessageId)).message();
    }

    private void notifyRequest(final MessageRequest request, final UUID organizationId) {
        if (request.getFolder() != MessageRequestFolder.INBOX || request.getNotifiedAt() != null) {
            return;
        }
        final Instant now = clock.instant();
        if (requests.markNotified(request.getId(), now) != 1) {
            return;
        }
        request.markNotified(now);
        ringAfterCommit(organizationId, request.getRecipientId(), audience.nameOf(request.getRequesterId()),
                audience.sharedCourseNames(request.getRequesterId(), request.getRecipientId()));
    }

    private static boolean hasText(final String content) {
        return content != null && !content.isBlank();
    }

    /**
     * Rings the recipient once the request is committed, so a request that rolls back never rings.
     *
     * @param organizationId organization the bell row belongs to.
     * @param recipientId person asked to accept.
     * @param requesterName requester's name, or null.
     * @param sharedCourseNames visible names of the courses they share.
     */
    private void ringAfterCommit(final UUID organizationId, final UUID recipientId, final String requesterName,
                                 final List<String> sharedCourseNames) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            bell.notifyMessageRequest(organizationId, recipientId, requesterName, sharedCourseNames);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                bell.notifyMessageRequest(organizationId, recipientId, requesterName, sharedCourseNames);
            }
        });
    }

    /**
     * Tells the requester about the decline once it is committed, so a rollback never tells.
     *
     * @param organizationId organization the bell row belongs to.
     * @param requesterId person whose request was declined.
     * @param recipientName name of the person who declined, or null.
     */
    private void declinedAfterCommit(final UUID organizationId, final UUID requesterId, final String recipientName) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            bell.notifyMessageRequestDeclined(organizationId, requesterId, recipientName);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                bell.notifyMessageRequestDeclined(organizationId, requesterId, recipientName);
            }
        });
    }

    private MessageRequest addressedTo(final UUID recipientId, final UUID requestId) {
        return requests.findById(requestId)
                .filter(request -> request.getRecipientId().equals(recipientId))
                .orElseThrow(MessageRequestNotFoundException::new);
    }
}
