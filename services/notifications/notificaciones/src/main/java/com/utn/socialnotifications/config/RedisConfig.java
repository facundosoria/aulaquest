package com.utn.socialnotifications.config;

import com.utn.socialnotifications.notifications.stream.RedisNotificationFanout;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Redis configuration for the caching layer.
 *
 * <p>Only a {@link StringRedisTemplate} is exposed: every value cached by this service (unread
 * counters) is a plain numeric string, so the simpler string-based template is preferred over a
 * generic {@code RedisTemplate} with object serializers.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public final class RedisConfig {

    /**
     * Creates the string-based Redis template used by the notification cache.
     *
     * @param connectionFactory connection factory auto-configured from
     *                          {@code spring.data.redis.*} properties.
     * @return string Redis template.
     */
    @Bean
    public StringRedisTemplate stringRedisTemplate(final RedisConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    /**
     * Creates the Redis listener container used for cross-node notification fanout.
     *
     * @param connectionFactory Redis connection factory.
     * @param fanout notification fanout listener.
     * @return Redis listener container.
     */
    @Bean
    @ConditionalOnProperty(name = "notifications.realtime.redis-fanout.enabled", havingValue = "true")
    public RedisMessageListenerContainer redisMessageListenerContainer(final RedisConnectionFactory connectionFactory,
                                                                       final RedisNotificationFanout fanout) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(fanout, new ChannelTopic(RedisNotificationFanout.TOPIC));
        return container;
    }
}
