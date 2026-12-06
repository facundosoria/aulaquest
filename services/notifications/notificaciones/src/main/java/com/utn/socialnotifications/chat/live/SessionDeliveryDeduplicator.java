package com.utn.socialnotifications.chat.live;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

/**
 * Drops a live message that this session was already given.
 *
 * <p>The broker copies one broadcast onto every local session. The mark is
 * {@code chat:dedup:{sessionId}:{messageId}} and lasts a minute. Redis being down delivers the
 * frame anyway: losing a duplicate is never worth losing the message.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class SessionDeliveryDeduplicator implements ChannelInterceptor {

    /** Key prefix of a session-and-message mark. */
    static final String KEY_PREFIX = "chat:dedup:";

    /** How long a delivery is remembered. */
    private static final Duration TTL = Duration.ofSeconds(60);

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(SessionDeliveryDeduplicator.class);

    /** Marks. */
    private final StringRedisTemplate redis;

    /** Frames dropped because this session already had them. */
    private final Counter dropped;

    /** Skips Redis after a run of failures. */
    private final ChatRedisGuard guard;

    /**
     * Creates the deduplicator.
     *
     * @param redisTemplate delivery marks.
     * @param meters metric registry.
     * @param redisGuard skips Redis after a run of failures.
     */
    public SessionDeliveryDeduplicator(final StringRedisTemplate redisTemplate, final MeterRegistry meters,
                                       final ChatRedisGuard redisGuard) {
        this.redis = redisTemplate;
        this.dropped = meters.counter("chat.delivery.dedup.dropped");
        this.guard = redisGuard;
    }

    /**
     * Lets the first copy of a message through to a session and drops the rest.
     *
     * @param message outbound frame.
     * @param channel outbound channel.
     * @return the frame, or null when this session already received that message.
     */
    @Override
    public Message<?> preSend(final Message<?> message, final MessageChannel channel) {
        SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.wrap(message);
        if (accessor.getMessageType() != SimpMessageType.MESSAGE) {
            return message;
        }
        if (!(message.getPayload() instanceof ChatLiveMessage live)) {
            return message;
        }
        if (shouldDeliver(accessor.getSessionId(), live.messageId())) {
            return message;
        }
        return null;
    }

    /**
     * Claims the delivery for this session.
     *
     * @param sessionId websocket session.
     * @param messageId message about to be pushed.
     * @return true when this call is the one that may send.
     */
    boolean shouldDeliver(final String sessionId, final UUID messageId) {
        if (sessionId == null || messageId == null || !guard.allow()) {
            return true;
        }
        try {
            Boolean first = redis.opsForValue().setIfAbsent(KEY_PREFIX + sessionId + ":" + messageId, "1", TTL);
            guard.success();
            if (!Boolean.FALSE.equals(first)) {
                return true;
            }
            dropped.increment();
            return false;
        } catch (DataAccessException ex) {
            guard.failure();
            LOGGER.warn("Delivery dedup skipped for session {}", sessionId, ex);
            return true;
        }
    }
}
