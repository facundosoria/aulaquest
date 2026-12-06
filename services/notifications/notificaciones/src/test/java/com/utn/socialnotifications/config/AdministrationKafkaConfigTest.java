package com.utn.socialnotifications.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;

/** The administration topics this service declares. */
class AdministrationKafkaConfigTest {

    private final AdministrationKafkaConfig config = new AdministrationKafkaConfig();

    @Test
    void declaresTheAdministrationTopicAndItsDeadLetterTopicWithThreePartitions() {
        final KafkaTopicsProperties topics = new KafkaTopicsProperties();

        final NewTopic events = config.administrationEventsTopic(topics);
        final NewTopic dlt = config.administrationEventsDltTopic(topics);

        assertThat(events.name()).isEqualTo("administration.events");
        assertThat(dlt.name()).isEqualTo("administration.events.DLT");
        assertThat(events.numPartitions()).isEqualTo(3);
        assertThat(dlt.numPartitions()).isEqualTo(3);
        assertThat(events.replicationFactor()).isEqualTo((short) 1);
    }

    @Test
    void followsTheConfiguredNames() {
        final KafkaTopicsProperties topics = new KafkaTopicsProperties();
        topics.setAdministrationEvents("admin.v2");
        topics.setAdministrationEventsDlt("admin.v2.DLT");

        assertThat(config.administrationEventsTopic(topics).name()).isEqualTo("admin.v2");
        assertThat(config.administrationEventsDltTopic(topics).name()).isEqualTo("admin.v2.DLT");
    }
}
