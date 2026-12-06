package com.utn.socialnotifications.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Administration topic provisioning. Partition count and replica factor match
 * the shared event-bus convention (event-bus/init-topics.sh).
 */
@Configuration(proxyBeanMethods = false)
@Profile("kafka")
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class AdministrationKafkaConfig {

    /** Topic partitions, aligned with the shared event bus convention. */
    private static final int PARTITIONS = 3;

    /** Topic replicas for the single-node event bus. */
    private static final int REPLICAS = 1;

    /**
     * Creates the administration events topic.
     *
     * @param topics configured topic names.
     * @return the topic definition.
     */
    @Bean
    public NewTopic administrationEventsTopic(final KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.getAdministrationEvents())
                .partitions(PARTITIONS)
                .replicas(REPLICAS)
                .build();
    }

    /**
     * Creates the dead-letter topic for administration events.
     *
     * @param topics configured topic names.
     * @return the topic definition.
     */
    @Bean
    public NewTopic administrationEventsDltTopic(final KafkaTopicsProperties topics) {
        return TopicBuilder.name(topics.getAdministrationEventsDlt())
                .partitions(PARTITIONS)
                .replicas(REPLICAS)
                .build();
    }
}
