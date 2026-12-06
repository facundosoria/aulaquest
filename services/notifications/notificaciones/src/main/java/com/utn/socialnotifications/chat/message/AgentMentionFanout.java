package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.dto.EventEnvelope;
import com.utn.socialnotifications.chat.live.AgentFeedback;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Emits the asynchronous agent request after moderation has allowed a mention.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class AgentMentionFanout implements MessageFanout {

    /** Event type in chat.events. */
    public static final String EVENT_TYPE = "CHAT_AGENT_MENTIONED";

    /** Producer identity of this service. */
    public static final String PRODUCER = "tema-11-chat";

    /** Longest mention text sent to llm-service. */
    private static final int MAX_TEXT = 4000;

    /** Longest previous line sent as context. */
    private static final int MAX_CONTEXT_TEXT = 1000;

    /** How many previous lines travel with the mention. */
    private static final int CONTEXT_SIZE = 10;

    /** Channels. */
    private final ChatChannelRepository channels;

    /** Messages, for the bounded context. */
    private final ChatMessageRepository messages;

    /** Outbox. */
    private final ChatOutboxWriter outbox;

    /** Private feedback to the author. */
    private final ChatDelivery delivery;

    /**
     * Writes the outbox row in its own new transaction. Fan-outs run inside {@code afterCommit}, where the
     * committed send transaction is still bound to the thread, so a plain save would join it and never
     * commit; only a {@code REQUIRES_NEW} template really starts and commits one (same reason
     * {@code ChatMessageEventPublisher} records the unread windows this way).
     */
    private final TransactionTemplate outboxTransaction;

    /**
     * Creates the fan-out.
     *
     * @param channelRepository channels.
     * @param messageRepository messages.
     * @param outboxWriter outbox.
     * @param chatDelivery private feedback.
     * @param transactionManager transaction manager for the durable outbox write.
     */
    public AgentMentionFanout(final ChatChannelRepository channelRepository,
                              final ChatMessageRepository messageRepository,
                              final ChatOutboxWriter outboxWriter,
                              final ChatDelivery chatDelivery,
                              final PlatformTransactionManager transactionManager) {
        this.channels = channelRepository;
        this.messages = messageRepository;
        this.outbox = outboxWriter;
        this.delivery = chatDelivery;
        this.outboxTransaction = new TransactionTemplate(transactionManager);
        this.outboxTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void delivered(final ChatMessage message) {
        if (message.getInvocationId() == null || message.getAuthorType() == AuthorType.AGENT
                || message.getModerationStatus() != ModerationStatus.ALLOWED) {
            return;
        }
        final ChatChannel channel = channels.findById(message.getChannelId()).orElse(null);
        if (channel == null || channel.getType() != ChannelType.COURSE_GROUP || channel.getCourseId() == null) {
            return;
        }
        final List<AgentMentionEventPayload.RecentAgentMessage> recent =
                messages.findRecentBefore(message.getChannelId(), message.getCreatedAt(),
                        message.getId(), Limit.of(CONTEXT_SIZE)).stream()
                        .map(previous -> new AgentMentionEventPayload.RecentAgentMessage(
                                AgentMentionPayloads.contractRole(previous.getAuthorRole()),
                                AgentMentionPayloads.truncate(previous.getContent(), MAX_CONTEXT_TEXT)))
                        .toList().reversed();
        final AgentMentionEventPayload payload = new AgentMentionEventPayload(
                message.getInvocationId(), channel.getCourseId(), "COURSE_CHANNEL",
                message.getChannelId().toString(), message.getId(), message.getAuthorId(),
                AgentMentionPayloads.contractRole(message.getAuthorRole()),
                AgentMentionPayloads.truncate(message.getContent(), MAX_TEXT),
                new AgentMentionEventPayload.Context(recent), message.getCreatedAt());
        final EventEnvelope<AgentMentionEventPayload> envelope =
                EventEnvelope.create(EVENT_TYPE, PRODUCER, channel.getOrganizationId(), payload);
        // Durable write in its own REQUIRES_NEW transaction: a plain save here (inside afterCommit) would
        // join the already-committed send transaction still bound to the thread and be silently dropped,
        // so the mention would never reach chat.events and the agent would never answer.
        outboxTransaction.executeWithoutResult(status ->
                outbox.enqueue(envelope.eventId(), EVENT_TYPE, "chat_agent_mention",
                        message.getInvocationId(), envelope));
        // On purpose after the enqueue: if the durable write above fails it propagates (the caller logs it
        // as a failed fan-out and the send is untouched) and we skip the pending signal, so the author is
        // never shown "the agent is preparing an answer" for a request that was never enqueued.
        delivery.notifyAgentFeedback(message.getAuthorId(),
                new AgentFeedback("AGENT_PENDING", message.getInvocationId(), message.getChannelId(),
                        message.getId(), null, null));
    }
}
