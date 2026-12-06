package com.utn.socialnotifications.chat.live;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.pin.PinnedChangedEvent;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.DefaultMessage;

class ChatChannelEventFanoutTest {

    private final ChatDelivery delivery = mock(ChatDelivery.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final ChatReplicaId replica = mock(ChatReplicaId.class);
    private final ChatChannelEventFanout fanout = new ChatChannelEventFanout(delivery, mapper, replica);

    @Test
    void deliversAnEventAnnouncedByAnotherReplica() throws Exception {
        final UUID channelId = UUID.randomUUID();
        when(replica.value()).thenReturn("node-b");
        final ChatChannelEventEnvelope envelope = new ChatChannelEventEnvelope(
                ChatChannelEventPublisher.SCHEMA_VERSION, "node-a", channelId,
                mapper.valueToTree(PinnedChangedEvent.of(channelId, List.of())));

        fanout.onMessage(message(envelope), null);

        verify(delivery).broadcastChannelEvent(eq(channelId), any());
    }

    @Test
    void ignoresItsOwnEcho() throws Exception {
        final UUID channelId = UUID.randomUUID();
        when(replica.value()).thenReturn("node-a");
        final ChatChannelEventEnvelope envelope = new ChatChannelEventEnvelope(
                ChatChannelEventPublisher.SCHEMA_VERSION, "node-a", channelId,
                mapper.valueToTree(PinnedChangedEvent.of(channelId, List.of())));

        fanout.onMessage(message(envelope), null);

        verify(delivery, never()).broadcastChannelEvent(any(), any());
    }

    private DefaultMessage message(final ChatChannelEventEnvelope envelope) throws Exception {
        return new DefaultMessage("chat:events:test".getBytes(StandardCharsets.UTF_8),
                mapper.writeValueAsString(envelope).getBytes(StandardCharsets.UTF_8));
    }
}
