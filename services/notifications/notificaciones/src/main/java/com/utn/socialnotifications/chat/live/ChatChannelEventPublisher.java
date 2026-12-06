package com.utn.socialnotifications.chat.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Delivers a channel event to this replica's broker and announces it to the other replicas.
 *
 * <p>Redis is fail-open exactly like the message fan-out: the local delivery already happened, and a
 * Redis outage must never make a pin, poll, read receipt or typing frame fail the request.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatChannelEventPublisher {

    /** Prefix of the Redis channel that carries channel events. */
    public static final String CHANNEL_PREFIX = "chat:events:";

    /** Pattern every replica subscribes to. */
    public static final String CHANNEL_PATTERN = CHANNEL_PREFIX + "*";

    /** Payload version. */
    public static final int SCHEMA_VERSION = 1;

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatChannelEventPublisher.class);

    /** Local broker. */
    private final ChatDelivery delivery;

    /** Redis client. */
    private final StringRedisTemplate redis;

    /** JSON mapper. */
    private final ObjectMapper mapper;

    /** Replica identity. */
    private final ChatReplicaId replicaId;

    /** Skips Redis after a run of failures. */
    private final ChatRedisGuard guard;

    /** Events announced to the other replicas. */
    private final Counter published;

    /** Events that could not be announced. */
    private final Counter failed;

    /**
     * Creates the publisher.
     *
     * @param chatDelivery local broker.
     * @param redisTemplate Redis client.
     * @param objectMapper JSON mapper.
     * @param replica replica identity.
     * @param redisGuard Redis circuit breaker.
     * @param meters metric registry.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatChannelEventPublisher(final ChatDelivery chatDelivery,
                                     final StringRedisTemplate redisTemplate,
                                     final ObjectMapper objectMapper,
                                     final ChatReplicaId replica,
                                     final ChatRedisGuard redisGuard,
                                     final MeterRegistry meters) {
        this.delivery = chatDelivery;
        this.redis = redisTemplate;
        this.mapper = objectMapper;
        this.replicaId = replica;
        this.guard = redisGuard;
        this.published = meters.counter("chat.events.published");
        this.failed = meters.counter("chat.events.failed");
    }

    /**
     * Publishes after the current transaction commits. Outside a transaction it publishes at once.
     *
     * @param channelId channel.
     * @param event event payload.
     */
    public void publishAfterCommit(final UUID channelId, final Object event) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publishNow(channelId, event);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publishNow(channelId, event);
            }
        });
    }

    /**
     * Delivers locally and announces to the other replicas.
     *
     * @param channelId channel.
     * @param event event payload.
     */
    public void publishNow(final UUID channelId, final Object event) {
        delivery.broadcastChannelEvent(channelId, event);
        if (!guard.allow()) {
            failed.increment();
            return;
        }
        try {
            final ChatChannelEventEnvelope envelope = new ChatChannelEventEnvelope(
                    SCHEMA_VERSION, replicaId.value(), channelId, mapper.valueToTree(event));
            redis.convertAndSend(CHANNEL_PREFIX + channelId, mapper.writeValueAsString(envelope));
            guard.success();
            published.increment();
        } catch (RuntimeException | com.fasterxml.jackson.core.JsonProcessingException ex) {
            guard.failure();
            failed.increment();
            LOGGER.warn("Channel event fan-out unavailable; this replica already delivered it", ex);
        }
    }
}
