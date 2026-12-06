package com.utn.socialnotifications.chat.live;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.pin.PinnedChangedEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

class ChatChannelEventPublisherTest {

    private final ChatDelivery delivery = mock(ChatDelivery.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final ChatReplicaId replica = mock(ChatReplicaId.class);
    private final ChatRedisGuard guard = mock(ChatRedisGuard.class);
    private final ChatChannelEventPublisher publisher = new ChatChannelEventPublisher(delivery, redis,
            mapper, replica, guard, new SimpleMeterRegistry());

    @Test
    void deliversLocallyAndAnnouncesToTheOtherReplicas() {
        final UUID channelId = UUID.randomUUID();
        when(replica.value()).thenReturn("node-a");
        when(guard.allow()).thenReturn(true);

        publisher.publishNow(channelId, PinnedChangedEvent.of(channelId, List.of()));

        verify(delivery).broadcastChannelEvent(eq(channelId), any());
        verify(redis).convertAndSend(eq("chat:events:" + channelId), any(String.class));
    }

    @Test
    void stillDeliversLocallyWhenRedisIsSkipped() {
        final UUID channelId = UUID.randomUUID();
        when(guard.allow()).thenReturn(false);

        publisher.publishNow(channelId, PinnedChangedEvent.of(channelId, List.of()));

        verify(delivery).broadcastChannelEvent(eq(channelId), any());
        verify(redis, never()).convertAndSend(any(String.class), any(String.class));
    }
}
