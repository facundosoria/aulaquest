package com.utn.socialnotifications.notifications.channels.mail.config;

import com.utn.socialnotifications.config.KafkaTopicsProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Mailing topic provisioning. The partition count matches the event bus
 * convention so app-side creation is consistent with event-bus/init-topics.sh.
 */
@Configuration(proxyBeanMethods = false)
@Profile("kafka")
public class MailingKafkaConfig {

    /** Topic partitions, aligned with the shared event bus convention. */
    private static final int PARTITIONS = 3;

    /** Topic replicas for the single-node event bus. */
    private static final int REPLICAS = 1;

    @Bean
    public NewTopic mailRetryShortTopic(final KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.getMailEventsRetryShort()).partitions(PARTITIONS).replicas(REPLICAS).build();
    }

    @Bean
    public NewTopic mailRetryStandardTopic(final KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.getMailEventsRetryStandard()).partitions(PARTITIONS).replicas(REPLICAS).build();
    }

    @Bean
    public NewTopic mailRetryQuotaTopic(final KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.getMailEventsRetryQuota()).partitions(PARTITIONS).replicas(REPLICAS).build();
    }

    @Bean
    public NewTopic mailDltTopic(final KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.getMailEventsDlt()).partitions(PARTITIONS).replicas(REPLICAS).build();
    }
}