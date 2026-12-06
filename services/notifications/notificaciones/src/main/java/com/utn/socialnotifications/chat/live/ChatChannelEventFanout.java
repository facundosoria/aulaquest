package com.utn.socialnotifications.chat.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

/**
 * Delivers channel events announced by another replica to the sessions connected here.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatChannelEventFanout implements MessageListener {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatChannelEventFanout.class);

    /** Local broker. */
    private final ChatDelivery delivery;

    /** JSON mapper. */
    private final ObjectMapper mapper;

    /** This replica, whose own events are ignored. */
    private final ChatReplicaId replicaId;

    /**
     * Creates the listener.
     *
     * @param chatDelivery local broker.
     * @param objectMapper JSON mapper.
     * @param replica replica identity.
     */
    public ChatChannelEventFanout(final ChatDelivery chatDelivery, final ObjectMapper objectMapper,
                                  final ChatReplicaId replica) {
        this.delivery = chatDelivery;
        this.mapper = objectMapper;
        this.replicaId = replica;
    }

    @Override
    public void onMessage(final Message message, final byte[] pattern) {
        try {
            final ChatChannelEventEnvelope envelope = mapper.readValue(
                    new String(message.getBody(), StandardCharsets.UTF_8), ChatChannelEventEnvelope.class);
            if (envelope.schemaVersion() != ChatChannelEventPublisher.SCHEMA_VERSION
                    || replicaId.value().equals(envelope.nodeId())) {
                return;
            }
            delivery.broadcastChannelEvent(envelope.channelId(), envelope.event());
        } catch (RuntimeException | IOException ex) {
            LOGGER.warn("Could not deliver a channel event announced by another replica", ex);
        }
    }
}
