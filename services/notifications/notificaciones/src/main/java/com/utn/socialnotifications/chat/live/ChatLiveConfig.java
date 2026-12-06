package com.utn.socialnotifications.chat.live;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * Subscribes this replica to the fan-out of every chat channel.
 *
 * <p>On by default and off in the tests that have no Redis: the container retries a connection it
 * cannot open, which is what a deployment wants and only noise in a unit test.</p>
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public final class ChatLiveConfig {

    /**
     * Creates the subscription of this replica.
     *
     * @param connectionFactory Redis connection factory.
     * @param fanout listener that delivers what other replicas announce.
     * @param eventFanout listener that delivers channel events from other replicas.
     * @return the listener container.
     */
    @Bean
    @ConditionalOnProperty(name = "app.chat.live.fanout.enabled", matchIfMissing = true)
    public RedisMessageListenerContainer chatFanoutListenerContainer(
            final RedisConnectionFactory connectionFactory, final ChatFanout fanout,
            final ChatChannelEventFanout eventFanout) {
        final RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(fanout, new PatternTopic(ChatFanout.CHANNEL_PATTERN));
        container.addMessageListener(eventFanout, new PatternTopic(ChatChannelEventPublisher.CHANNEL_PATTERN));
        return container;
    }
}
