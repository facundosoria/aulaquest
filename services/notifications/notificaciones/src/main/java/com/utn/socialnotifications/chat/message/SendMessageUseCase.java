package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.message.thread.ThreadStage;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatMessageCitation;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatMessageCitationRepository;
import com.utn.socialnotifications.chat.service.AgentMentionParser;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The only way a message enters a channel: access, authorization, text rules, moderation, store, fan-out.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.CouplingBetweenObjects"})
public class SendMessageUseCase {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(SendMessageUseCase.class);

    /** Length of the client identifier column. */
    public static final int MAX_CLIENT_ID_LENGTH = 80;

    /** Longest agent reply the send path accepts. */
    private static final int MAX_AGENT_REPLY_LENGTH = 2000;

    /** Longest citation document name accepted by the database. */
    private static final int MAX_CITATION_NAME_LENGTH = 500;

    /** Longest citation excerpt accepted by the database. */
    private static final int MAX_CITATION_EXCERPT_LENGTH = 300;

    /** Fallback identity of generated replies when Spring does not inject one. */
    private static final UUID DEFAULT_AGENT_AUTHOR_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000011");

    /** Rate limit, room rules and authorization. */
    private final SendPrecheck precheck;

    /** Text-only stage. */
    private final ContentGate contentGate;

    /** Stage 4: the parent of a reply and the context for moderation. */
    private final ThreadStage thread;

    /** Moderation seam. */
    private final ModerationPort moderation;

    /** Message storage. */
    private final MessageWriter writer;

    /** Hand-offs after storing. */
    private final List<MessageFanout> fanouts;

    /** Notification dependencies. */
    private final MessageNotifications notifications;

    /** The people a group message mentions (HU3/16). */
    private final MentionStage mentions;

    /** Clock for the creation time. */
    private final Clock clock;

    /** Whether {@code @agente} opens an invocation. */
    private final AgentInvocationLimiter invocationLimiter;

    /** Stable platform identity used by generated replies. */
    private final UUID agentAuthorId;

    /** Citation storage for generated answers; null when the table is not wired. */
    private final ChatMessageCitationRepository citationRepository;

    /**
     * Creates the use case with the seven send-path dependencies of develop.
     *
     * @param sendPrecheck rate limit, room rules and authorization.
     * @param gate text-only stage.
     * @param threadStage stage 4: the parent of a reply and the context for moderation.
     * @param moderationPort moderation seam.
     * @param messageWriter message storage.
     * @param messageNotifications notification dependencies, the mentions among them.
     * @param timeClock clock.
     */
    public SendMessageUseCase(final SendPrecheck sendPrecheck,
                              final ContentGate gate,
                              final ThreadStage threadStage,
                              final ModerationPort moderationPort,
                              final MessageWriter messageWriter,
                              final MessageNotifications messageNotifications,
                              final Clock timeClock) {
        this(sendPrecheck, gate, threadStage, moderationPort, messageWriter, messageNotifications, timeClock,
                null, DEFAULT_AGENT_AUTHOR_ID, null);
    }

    /**
     * Creates the use case with an explicit invocation limiter, for tests.
     *
     * @param sendPrecheck rate limit, room rules and authorization.
     * @param gate text-only stage.
     * @param threadStage stage 4: the parent of a reply and the context for moderation.
     * @param moderationPort moderation seam.
     * @param messageWriter message storage.
     * @param messageNotifications notification dependencies.
     * @param timeClock clock.
     * @param agentInvocationLimiter whether {@code @agente} opens an invocation.
     */
    public SendMessageUseCase(final SendPrecheck sendPrecheck,
                              final ContentGate gate,
                              final ThreadStage threadStage,
                              final ModerationPort moderationPort,
                              final MessageWriter messageWriter,
                              final MessageNotifications messageNotifications,
                              final Clock timeClock,
                              final AgentInvocationLimiter agentInvocationLimiter) {
        this(sendPrecheck, gate, threadStage, moderationPort, messageWriter, messageNotifications, timeClock,
                agentInvocationLimiter, DEFAULT_AGENT_AUTHOR_ID, null);
    }

    /**
     * Creates the use case with the agent invocation wiring.
     *
     * @param sendPrecheck rate limit, room rules and authorization.
     * @param gate text-only stage.
     * @param threadStage stage 4: the parent of a reply and the context for moderation.
     * @param moderationPort moderation seam.
     * @param messageWriter message storage.
     * @param messageNotifications notification dependencies.
     * @param timeClock clock.
     * @param agentInvocationLimiter whether {@code @agente} opens an invocation.
     * @param configuredAgentAuthorId platform identity of generated replies.
     * @param citations citation storage, optional.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public SendMessageUseCase(final SendPrecheck sendPrecheck,
                              final ContentGate gate,
                              final ThreadStage threadStage,
                              final ModerationPort moderationPort,
                              final MessageWriter messageWriter,
                              final MessageNotifications messageNotifications,
                              final Clock timeClock,
                              @Autowired(required = false) final AgentInvocationLimiter agentInvocationLimiter,
                              @Value("${app.chat.agent.author-id:00000000-0000-0000-0000-000000000011}")
                              final UUID configuredAgentAuthorId,
                              @Autowired(required = false) final ChatMessageCitationRepository citations) {
        this.precheck = sendPrecheck;
        this.contentGate = gate;
        this.thread = threadStage;
        this.moderation = moderationPort;
        this.writer = messageWriter;
        this.fanouts = messageNotifications.fanouts();
        this.notifications = messageNotifications;
        this.mentions = messageNotifications.mentions();
        this.clock = timeClock;
        this.invocationLimiter = agentInvocationLimiter != null
                ? agentInvocationLimiter : new DefaultAgentInvocationLimiter();
        this.agentAuthorId = configuredAgentAuthorId != null ? configuredAgentAuthorId : DEFAULT_AGENT_AUTHOR_ID;
        this.citationRepository = citations;
    }

    /**
     * Persists an already moderated agent answer and runs the normal publication fan-outs.
     *
     * @param channelId destination channel.
     * @param parentMessageId original mention.
     * @param invocationId correlation identifier.
     * @param content moderated answer.
     * @return persisted answer.
     */
    @Transactional
    public ChatMessage postAgentReply(final UUID channelId, final UUID parentMessageId,
                                      final UUID invocationId, final String content) {
        return postAgentReply(channelId, parentMessageId, invocationId, content, List.of(), agentAuthorId);
    }

    /**
     * Persists citations before publishing the live answer.
     *
     * @param channelId destination channel.
     * @param parentMessageId original mention.
     * @param invocationId correlation identifier.
     * @param content moderated answer.
     * @param citations RAG citations, possibly empty.
     * @return persisted answer.
     */
    @Transactional
    public ChatMessage postAgentReply(final UUID channelId, final UUID parentMessageId,
                                      final UUID invocationId, final String content,
                                      final List<AgentMentionResolvedPayload.AgentCitation> citations) {
        return postAgentReply(channelId, parentMessageId, invocationId, content, citations, agentAuthorId);
    }

    /**
     * Persists an agent answer under an explicit author and runs the normal publication fan-outs.
     *
     * @param channelId destination channel.
     * @param parentMessageId original mention, or null for a standalone answer.
     * @param invocationId correlation identifier.
     * @param content moderated answer.
     * @param citations RAG citations, possibly empty.
     * @param authorId platform identity the answer is written under.
     * @return persisted answer.
     */
    @Transactional
    public ChatMessage postAgentReply(final UUID channelId, final UUID parentMessageId,
                                      final UUID invocationId, final String content,
                                      final List<AgentMentionResolvedPayload.AgentCitation> citations,
                                      final UUID authorId) {
        if (content == null || content.isBlank() || content.length() > MAX_AGENT_REPLY_LENGTH) {
            throw new ContentRejectedException(ContentRejection.TOO_LONG);
        }
        final UUID replyAuthorId = authorId != null ? authorId : agentAuthorId;
        requireOpenChannel(channelId, replyAuthorId);
        ChatMessage parent = null;
        if (parentMessageId != null) {
            parent = writer.findById(parentMessageId)
                    .filter(message -> channelId.equals(message.getChannelId()))
                    .filter(message -> message.getModerationStatus() == ModerationStatus.ALLOWED)
                    .orElseThrow(() -> new SendDeniedException(DenialReason.NOT_ALLOWED));
        }
        final Instant now = clock.instant();
        final ChatMessage.Builder builder = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(channelId)
                .agentAuthor(replyAuthorId)
                .content(content)
                .moderationStatus(ModerationStatus.ALLOWED)
                .retentionClass(RetentionClass.AI)
                .invocationId(invocationId)
                .createdAt(now)
                .publishedAt(now);
        if (parent != null) {
            builder.replyTo(parentMessageId, ReplyType.THREAD_REPLY);
        } else {
            builder.replyTo(null, ReplyType.DIRECT);
        }
        final ChatMessage stored = writer.saveAgentAndFlush(builder.build());
        persistCitations(stored.getId(), citations);
        notifications.eventPublisher().publish(stored);
        handOff(stored, fanout -> fanout.delivered(stored));
        return stored;
    }

    private void requireOpenChannel(final UUID channelId, final UUID readerId) {
        final ConversationResponse room = precheck.access(channelId, readerId);
        if (room.access() == RoomAccess.HIDDEN) {
            throw new SendDeniedException(DenialReason.ROOM_ARCHIVED);
        }
        if (room.access() == RoomAccess.CLOSED) {
            throw new SendDeniedException(DenialReason.ROOM_CLOSED);
        }
    }

    private void persistCitations(final UUID messageId,
                                  final List<AgentMentionResolvedPayload.AgentCitation> citations) {
        if (citationRepository == null || citations == null || citations.isEmpty()) {
            return;
        }
        int position = 0;
        for (final AgentMentionResolvedPayload.AgentCitation citation : citations) {
            if (citation == null || blank(citation.documentName()) || blank(citation.excerpt())) {
                continue;
            }
            citationRepository.save(new ChatMessageCitation(messageId, position++,
                    citation.documentId(), limit(citation.documentName().trim(), MAX_CITATION_NAME_LENGTH),
                    nonNegative(citation.pageNumber()), nonNegative(citation.chunkIndex()),
                    limit(citation.excerpt(), MAX_CITATION_EXCERPT_LENGTH)));
        }
    }

    private static boolean blank(final String value) {
        return value == null || value.isBlank();
    }

    private static String limit(final String value, final int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static Integer nonNegative(final Integer value) {
        return value == null || value < 0 ? null : value;
    }

    /**
     * Sends one message. A message that fails an authorization or text rule is never stored. A
     * message that moderation blocks is stored as blocked, so it can be appealed, and then refused.
     *
     * @param command who sends what to which channel.
     * @return the stored message.
     * @throws SendDeniedException when the sender may not write.
     * @throws ContentRejectedException when the text is blank, too long or not plain text.
     * @throws MessageBlockedException when moderation blocks the text.
     */
    @Transactional(noRollbackFor = MessageBlockedException.class)
    public ChatMessage send(final SendMessageCommand command) {
        return submit(command).message();
    }

    /**
     * Sends one message and says whether it was a retry. When moderation does not decide in time the
     * message is stored as pending (fail-closed) and returned, not refused: it is not delivered until it
     * is evaluated. A client that sends the same
     * {@code clientMessageId} again gets the message it already sent: nothing is moderated, stored or
     * announced a second time, and a message that was blocked is refused again with the same id. The
     * retry is looked for only after the sender is authorized, so nobody can probe for other people's
     * identifiers.
     *
     * @param command who sends what to which channel.
     * @return the stored message and whether it was already there.
     * @throws SendDeniedException when the sender may not write.
     * @throws ContentRejectedException when the text or the client identifier is not acceptable.
     * @throws MessageBlockedException when moderation blocks the text, now or on the first attempt.
     */
    @Transactional(noRollbackFor = MessageBlockedException.class)
    public SendOutcome submit(final SendMessageCommand command) {
        ReplyType replyType = ThreadStage.shapeOf(command.parentMessageId(), command.replyType());
        ConversationResponse room = precheck.require(command.channelId(), command.senderId());
        ChannelType channelType = ChannelType.from(room.kind());
        String clientId = clientIdOf(command);
        if (clientId != null) {
            Optional<ChatMessage> earlier = writer.findReplay(command.channelId(), command.senderId(), clientId);
            if (earlier.isPresent()) {
                return replay(earlier.get());
            }
        }
        contentGate.require(command.channelId(), command.senderId(), command.content());
        List<UUID> mentioned = mentions.resolve(room, command);
        Instant now = clock.instant();
        ThreadContext context = thread.require(command.channelId(), command.parentMessageId(), replyType, now);
        UUID messageId = UUID.randomUUID();
        boolean shouldModerate = shouldModerate(room.kind());
        ModerationStatus status;
        if (shouldModerate) {
            ModerationVerdict verdict = moderate(messageId, room.courseId(), command, context);
            status = statusOf(verdict);
        } else {
            status = ModerationStatus.ALLOWED;
        }
        UUID invocationId = null;
        RetentionClass retentionOverride = null;
        if (AgentMentionParser.mentionsAgent(command.content()) && channelType == ChannelType.COURSE_GROUP
                && invocationLimiter.allowInvocation(command.channelId(), command.senderId())) {
            invocationId = UUID.randomUUID();
            retentionOverride = RetentionClass.AI;
        } else if (AgentMentionParser.mentionsAgent(command.content()) && channelType == ChannelType.COURSE_GROUP) {
            LOGGER.info("Agent invocation rejected by limit for user {} in channel {}",
                    command.senderId(), command.channelId());
        }
        ChatMessage stored = writer.write(new NewMessage(messageId, command.channelId(), command.senderId(),
                command.content(), status, now, clientId, command.parentMessageId(), replyType,
                invocationId, retentionOverride, command.broadcastId()));
        if (stored.getAuthorRole() != AuthorRole.AGENT) {
            mentions.record(stored.getId(), mentioned);
        }
        if (shouldModerate) {
            moderation.persistPendingIncident(stored.getId());
            if (status == ModerationStatus.BLOCKED) {
                notifications.metrics().recordSuppressedByModeration(channelType, status);
                notifications.eventPublisher().publishBlocked(stored);
                handOff(stored, fanout -> fanout.blocked(stored));
                final UUID clientUuid = parseUuidSafely(clientId);
                throw new MessageBlockedException(stored.getId(), stored.getChannelId(), clientUuid);
            }
            if (status == ModerationStatus.PENDING) {
                notifications.metrics().recordSuppressedByModeration(channelType, status);
            }
        }
        if (!stored.isHiddenFromRoom()) {
            notifications.eventPublisher().publish(stored);
            handOff(stored, fanout -> fanout.delivered(stored));
        }
        return new SendOutcome(stored, false);
    }

    /**
     * Course groups and student-teacher rooms go through the dictionary (and the LLM on a suspect
     * hold). Student-student rooms, friend groups and staff/admin 1:1 are free.
     *
     * @param kind room kind.
     * @return true when the send path must moderate.
     */
    static boolean shouldModerate(final RoomKind kind) {
        return kind == RoomKind.GROUP || kind == RoomKind.STUDENT_TEACHER;
    }

    private ModerationVerdict moderate(final UUID messageId, final UUID courseId, final SendMessageCommand command,
                                       final ThreadContext context) {
        ModerationVerdict verdict = moderation.moderate(
                messageId, courseId, command.senderId(), command.content(), context);
        if (verdict != null) {
            return verdict;
        }
        return moderation.moderate(messageId, command.content(), context);
    }

    private static ModerationStatus statusOf(final ModerationVerdict verdict) {
        return switch (verdict) {
            case PASS -> ModerationStatus.ALLOWED;
            case BLOCKED -> ModerationStatus.BLOCKED;
            case DEFERRED -> ModerationStatus.PENDING;
        };
    }

    private static SendOutcome replay(final ChatMessage earlier) {
        if (earlier.getModerationStatus() == ModerationStatus.BLOCKED) {
            final UUID clientUuid = parseUuidSafely(earlier.getClientMessageId());
            throw new MessageBlockedException(earlier.getId(), earlier.getChannelId(), clientUuid);
        }
        return new SendOutcome(earlier, true);
    }

    /**
     * Applies an async moderation allow verdict to a pending message and publishes its events. A message
     * that is no longer pending is returned untouched.
     *
     * @param messageId message identifier.
     * @return the updated message, if it exists.
     */
    @Transactional
    public Optional<ChatMessage> applyDeferredAllowed(final UUID messageId) {
        Optional<ChatMessage> found = writer.findById(messageId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        ChatMessage message = found.get();
        if (message.getModerationStatus() != ModerationStatus.PENDING) {
            return Optional.of(message);
        }
        message.applyModeration(ModerationStatus.ALLOWED);
        message.markPublished(clock.instant());
        writer.saveAndFlush(message);
        notifications.eventPublisher().publish(message);
        handOff(message, fanout -> fanout.delivered(message));
        return Optional.of(message);
    }

    /**
     * Applies an async moderation block verdict to a pending message and announces the block.
     * A message that is no longer pending is returned untouched.
     *
     * @param messageId message identifier.
     * @param retained whether the message must be retained.
     * @return the updated message, if it exists.
     */
    @Transactional
    public Optional<ChatMessage> applyDeferredBlocked(final UUID messageId, final boolean retained) {
        Optional<ChatMessage> found = writer.findById(messageId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        ChatMessage message = found.get();
        if (message.getModerationStatus() != ModerationStatus.PENDING) {
            return Optional.of(message);
        }
        message.applyModeration(ModerationStatus.BLOCKED);
        if (retained) {
            message.applyRetention(true);
        }
        writer.saveAndFlush(message);
        notifications.eventPublisher().publishBlocked(message);
        handOff(message, fanout -> fanout.blocked(message));
        return Optional.of(message);
    }

    /**
     * Fails closed an expired async moderation message and announces the block.
     * A message that is no longer pending is returned untouched.
     *
     * @param messageId message identifier.
     * @return the updated message, if it exists.
     */
    @Transactional
    public Optional<ChatMessage> expireDeferred(final UUID messageId) {
        Optional<ChatMessage> found = writer.findById(messageId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        ChatMessage message = found.get();
        if (message.getModerationStatus() != ModerationStatus.PENDING) {
            return Optional.of(message);
        }
        message.applyModeration(ModerationStatus.BLOCKED);
        writer.saveAndFlush(message);
        notifications.eventPublisher().publishBlocked(message);
        handOff(message, fanout -> fanout.blocked(message));
        return Optional.of(message);
    }

    private static String clientIdOf(final SendMessageCommand command) {
        String clientId = command.clientMessageId();
        if (clientId == null || clientId.isBlank()) {
            return null;
        }
        if (clientId.length() > MAX_CLIENT_ID_LENGTH) {
            throw new ContentRejectedException(ContentRejection.INVALID_CLIENT_ID);
        }
        return clientId;
    }

    private static UUID parseUuidSafely(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Hands the stored message to every fan-out once the transaction committed.
     *
     * @param stored the stored message.
     * @param call what to tell each fan-out.
     */
    private void handOff(final ChatMessage stored, final Consumer<MessageFanout> call) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    tellTheFanouts(stored, call);
                }
            });
        } else {
            tellTheFanouts(stored, call);
        }
    }

    private void tellTheFanouts(final ChatMessage stored, final Consumer<MessageFanout> call) {
        for (MessageFanout fanout : fanouts) {
            try {
                call.accept(fanout);
            } catch (RuntimeException ex) {
                LOGGER.warn("Fan-out {} failed for message {}", fanout.getClass().getSimpleName(),
                        stored.getId(), ex);
            }
        }
    }
}
