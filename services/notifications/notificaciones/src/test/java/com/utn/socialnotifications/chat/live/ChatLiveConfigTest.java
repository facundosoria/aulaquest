package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnectionFactory;

class ChatLiveConfigTest {

    @Test
    void creates_chat_fanout_listener_container() {
        ChatLiveConfig config = new ChatLiveConfig();

        var container = config.chatFanoutListenerContainer(mock(RedisConnectionFactory.class), mock(ChatFanout.class),
                mock(ChatChannelEventFanout.class));

        assertThat(container).isNotNull();
    }
}
