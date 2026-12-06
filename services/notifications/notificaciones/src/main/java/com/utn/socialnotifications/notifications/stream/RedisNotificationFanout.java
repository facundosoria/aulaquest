package com.utn.socialnotifications.notifications.stream;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.websocket.NotificationWebSocketPublisher;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Fail-open Redis Pub/Sub fanout for notification events across nodes.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class RedisNotificationFanout implements MessageListener {

    /** Redis topic for notification fanout. */
    public static final String TOPIC = "notifications:stream-events";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RedisNotificationFanout.class);

    /** Local node id used to ignore echo messages. */
    private final String nodeId;

    /** Redis string template. */
    private final StringRedisTemplate redisTemplate;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Local SSE registry. */
    private final NotificationStreamRegistry streamRegistry;

    /** Local WebSocket publisher. */
    private final NotificationWebSocketPublisher webSocketPublisher;

    /**
     * Creates the Redis fanout bridge.
     *
     * @param template Redis template.
     * @param mapper JSON mapper.
     * @param registry local SSE registry.
     * @param publisher local WebSocket publisher.
     * @param appName node id seed.
     */
    public RedisNotificationFanout(final StringRedisTemplate template,
                                   final ObjectMapper mapper,
                                   final NotificationStreamRegistry registry,
                                   final NotificationWebSocketPublisher publisher,
                                   @Value("${spring.application.name:notifications}") final String appName) {
        this.redisTemplate = template;
        this.objectMapper = mapper;
        this.streamRegistry = registry;
        this.webSocketPublisher = publisher;
        this.nodeId = appName + "-" + UUID.randomUUID();
    }

    /**
     * Publishes one event to remote nodes under the recipient's organization key.
     *
     * @param organizationId event organization.
     * @param userId recipient user id.
     * @param event notification event.
     */
    public void publish(final UUID organizationId, final UUID userId, final NotificationStreamEvent event) {
        try {
            redisTemplate.convertAndSend(TOPIC, objectMapper.writeValueAsString(
                    new RedisNotificationEnvelope(nodeId, organizationId, userId, event)));
        } catch (RuntimeException | JsonProcessingException ex) {
            LOGGER.debug("Redis notification fanout unavailable; local delivery already completed", ex);
        }
    }

    @Override
    public void onMessage(final Message message, final byte[] pattern) {
        try {
            final String body = new String(message.getBody(), StandardCharsets.UTF_8);
            final RedisNotificationEnvelope envelope = objectMapper.readValue(body, RedisNotificationEnvelope.class);
            if (nodeId.equals(envelope.nodeId())) {
                return;
            }
            if (envelope.organizationId() == null) {
                LOGGER.warn("Dropping Redis notification event without organization");
                return;
            }
            streamRegistry.sendEvent(envelope.organizationId(), envelope.userId(), envelope.event());
            webSocketPublisher.send(envelope.userId(), envelope.event());
        } catch (Exception ex) {
            LOGGER.debug("Could not replay Redis notification event", ex);
        }
    }
}
