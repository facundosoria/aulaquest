package com.utn.socialnotifications.chat.live;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ReplyReference;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageCitationRepository;
import com.utn.socialnotifications.chat.dto.ChatCitation;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.io.IOException;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Makes a stored message reach the people connected to its channel, on this replica and on every
 * other one.
 *
 * <p>The in-memory broker only knows the sessions of the replica it runs in, so with two replicas
 * two members of the same channel would not see each other. This is the part that bridges them, and
 * it is the answer to decision D6: Redis Pub/Sub, not a sticky load balancer and not an external
 * broker.</p>
 *
 * <p><b>Fail-open.</b> Delivery to the sessions of this replica happens before anything is
 * published, and a Redis that is down or slow is swallowed: a send is never blocked, never fails and
 * never waits on this layer. That is the opposite of moderation, which is fail-closed, and it is why
 * the Redis timeout is 500 ms.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "checkstyle:ParameterNumber"})
public final class ChatFanout implements MessageListener {

    /** Prefix of the pub/sub channel of one chat channel. */
    public static final String CHANNEL_PREFIX = "chat:fanout:";

    /**
     * Pattern every replica subscribes to, instead of subscribing and unsubscribing per channel.
     * A replica therefore receives events of channels it has no sessions for and drops them, which
     * costs traffic proportional to every message times every replica. At this size that is cheaper
     * than keeping a subscription registry correct, including unsubscribing when the last session of
     * a channel leaves. When the traffic starts to matter, this becomes a per-channel subscription.
     */
    public static final String CHANNEL_PATTERN = CHANNEL_PREFIX + "*";

    /** Version of the payload this build publishes and understands. */
    public static final int SCHEMA_VERSION = 1;

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatFanout.class);

    /** Redis client. */
    private final StringRedisTemplate redisTemplate;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Push into the broker of this replica. */
    private final ChatDelivery delivery;

    /** Messages, read when another replica announces one. */
    private final ChatMessageRepository messageRepository;

    /** Citations attached to generated answers; null when the table is not wired. */
    private final ChatMessageCitationRepository citationRepository;

    /** Identifier of this replica, to recognise its own echo. */
    private final String nodeId;

    /** Messages this replica announced to the others. Its rate is the messages per minute. */
    private final Counter published;

    /** Messages this replica delivered because another one announced them. */
    private final Counter received;

    /** Announcements that could not be published, which is to say a Redis that is not answering. */
    private final Counter failed;

    /** Time from publish to delivery on another replica. No channel or user label. */
    private final Timer latency;

    /** Skips Redis after a run of failures. */
    private final ChatRedisGuard guard;

    /**
     * Creates the fan-out.
     *
     * @param redis Redis client.
     * @param mapper JSON mapper.
     * @param deliveries push into the broker of this replica.
     * @param messages message repository.
     * @param applicationName seed of this replica's identifier.
     * @param meters metric registry.
     * @param redisGuard skips Redis after a run of failures.
     */
    public ChatFanout(final StringRedisTemplate redis,
                      final ObjectMapper mapper,
                      final ChatDelivery deliveries,
                      final ChatMessageRepository messages,
                      @Value("${spring.application.name:chat}") final String applicationName,
                      final MeterRegistry meters,
                      final ChatRedisGuard redisGuard) {
        this(redis, mapper, deliveries, messages, applicationName, meters, redisGuard, null);
    }

    /**
     * Creates the fan-out with citation storage.
     *
     * @param redis Redis client.
     * @param mapper JSON mapper.
     * @param deliveries push into the broker of this replica.
     * @param messages message repository.
     * @param applicationName seed of this replica's identifier.
     * @param meters metric registry.
     * @param redisGuard skips Redis after a run of failures.
     * @param citations citation repository, or null when not wired.
     */
    @org.springframework.beans.factory.annotation.Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatFanout(final StringRedisTemplate redis,
                      final ObjectMapper mapper,
                      final ChatDelivery deliveries,
                      final ChatMessageRepository messages,
                      @Value("${spring.application.name:chat}") final String applicationName,
                      final MeterRegistry meters,
                      final ChatRedisGuard redisGuard,
                      @org.springframework.beans.factory.annotation.Autowired(required = false)
                      final ChatMessageCitationRepository citations) {
        this.redisTemplate = redis;
        this.objectMapper = mapper;
        this.delivery = deliveries;
        this.messageRepository = messages;
        this.citationRepository = citations;
        this.nodeId = applicationName + "-" + UUID.randomUUID();
        this.published = meters.counter("chat.fanout.published");
        this.received = meters.counter("chat.fanout.received");
        this.failed = meters.counter("chat.fanout.failed");
        this.latency = meters.timer("chat.fanout.latency");
        this.guard = redisGuard;
    }

    /**
     * Delivers a committed message here and announces it to the other replicas.
     *
     * <p>{@code fallbackExecution} is on so that a caller outside a transaction still delivers:
     * without it, a future send that is not transactional would stop reaching anybody and nothing
     * would say so.</p>
     *
     * @param stored the message that was stored.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMessageStored(final ChatMessageStored stored) {
        // After the commit, so the mentions stored with the message are there to read (HU3/16).
        delivery.broadcast(stored.channelId(), new ChatLiveMessage(stored.messageId(), stored.channelId(),
                stored.authorId(), stored.body(), stored.createdAt(),
                messageRepository.findMentionedUserIds(stored.messageId()), replyTo(stored), stored.authorRole(),
                stored.authorType(), citations(stored.messageId()), stored.broadcast()));
        delivery.announceActivity(stored.channelId(), stored.messageId(), stored.authorId(), stored.createdAt());
        if (!guard.allow()) {
            failed.increment();
            return;
        }

        try {
            final ObjectNode body = objectMapper.valueToTree(new ChatFanoutEnvelope(
                    SCHEMA_VERSION, nodeId, stored.channelId(), stored.messageId()));
            body.put("publishedAtEpochMilli", System.currentTimeMillis());
            redisTemplate.convertAndSend(CHANNEL_PREFIX + stored.channelId(), objectMapper.writeValueAsString(body));
            guard.success();
            published.increment();
        } catch (RuntimeException | JsonProcessingException ex) {
            guard.failure();
            failed.increment();
            LOGGER.warn("Chat fan-out unavailable; this replica already delivered the message", ex);
        }
    }

    // No @Transactional needed: ChatMessage has no lazy associations; findById runs in its own
    // repository transaction, and all fields accessed via payload() are eagerly-loaded columns.
    @Override
    public void onMessage(final Message message, final byte[] pattern) {
        try {
            final JsonNode node = objectMapper.readTree(new String(message.getBody(), StandardCharsets.UTF_8));
            final ChatFanoutEnvelope envelope = objectMapper.treeToValue(node, ChatFanoutEnvelope.class);
            if (envelope.schemaVersion() != SCHEMA_VERSION || nodeId.equals(envelope.nodeId())) {
                return;
            }
            recordLatency(node);
            messageRepository.findById(envelope.messageId())
                    .filter(stored -> !stored.isHiddenFromRoom())
                    .ifPresent(stored -> {
                        delivery.broadcast(stored.getChannelId(), payload(stored));
                        delivery.announceActivity(stored.getChannelId(), stored.getId(), stored.getAuthorId(),
                                stored.getCreatedAt());
                        received.increment();
                    });
        } catch (RuntimeException | IOException ex) {
            LOGGER.warn("Could not deliver a message announced by another replica", ex);
        }
    }

    /**
     * Records how long the announcement took to arrive, when it carries a stamp.
     *
     * @param node published payload.
     */
    private void recordLatency(final JsonNode node) {
        JsonNode stamp = node.get("publishedAtEpochMilli");
        if (stamp == null) {
            stamp = node.get("published_at_epoch_milli");
        }
        if (stamp == null || !stamp.canConvertToLong()) {
            return;
        }
        final long elapsed = System.currentTimeMillis() - stamp.asLong();
        if (elapsed >= 0) {
            latency.record(Duration.ofMillis(elapsed));
        }
    }

    /**
     * Builds what a client receives out of a stored message.
     *
     * @param stored stored message.
     * @return payload for the subscribers of the channel.
     */
    private ChatLiveMessage payload(final ChatMessage stored) {
        return new ChatLiveMessage(stored.getId(), stored.getChannelId(), stored.getAuthorId(),
                stored.visibleContent(), stored.getCreatedAt(), messageRepository.findMentionedUserIds(stored.getId()),
                ReplyReference.resolve(stored, messageRepository::findById), stored.getAuthorRole(),
                stored.getAuthorType(), citations(stored.getId()), stored.isBroadcast());
    }

    private java.util.List<ChatCitation> citations(final UUID messageId) {
        if (citationRepository == null) {
            return java.util.List.of();
        }
        return citationRepository.findByMessageIdOrderByPositionAsc(messageId).stream()
                .map(citation -> new ChatCitation(citation.getDocumentId(), citation.getDocumentName(),
                        citation.getPageNumber(), citation.getChunkIndex(), citation.getExcerpt()))
                .toList();
    }

    private ReplyReference replyTo(final ChatMessageStored stored) {
        if (stored.parentMessageId() == null) {
            return null;
        }
        return ReplyReference.of(stored.parentMessageId(), stored.replyType(), stored.channelId(),
                messageRepository.findById(stored.parentMessageId()).orElse(null));
    }
}
