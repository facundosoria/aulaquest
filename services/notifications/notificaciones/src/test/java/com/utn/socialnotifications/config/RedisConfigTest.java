package com.utn.socialnotifications.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.utn.socialnotifications.notifications.stream.RedisNotificationFanout;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnectionFactory;

class RedisConfigTest {

    @Test
    void creates_string_template_and_fanout_container() {
        RedisConnectionFactory connectionFactory = mock(RedisConnectionFactory.class);
        RedisConfig config = new RedisConfig();

        assertThat(config.stringRedisTemplate(connectionFactory)).isNotNull();
        assertThat(config.redisMessageListenerContainer(connectionFactory, mock(RedisNotificationFanout.class))).isNotNull();
    }
}
