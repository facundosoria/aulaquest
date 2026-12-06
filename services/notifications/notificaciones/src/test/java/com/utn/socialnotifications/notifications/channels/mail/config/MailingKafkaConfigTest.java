package com.utn.socialnotifications.notifications.channels.mail.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.utn.socialnotifications.config.KafkaTopicsProperties;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;

class MailingKafkaConfigTest {

    private final MailingKafkaConfig config = new MailingKafkaConfig();
    private final KafkaTopicsProperties topics = new KafkaTopicsProperties();

    @Test
    void provisionsShortRetryTopic() {
        assertTopic(config.mailRetryShortTopic(topics), "mail.events.retry.short");
    }

    @Test
    void provisionsStandardRetryTopic() {
        assertTopic(config.mailRetryStandardTopic(topics), "mail.events.retry.standard");
    }

    @Test
    void provisionsQuotaRetryTopic() {
        assertTopic(config.mailRetryQuotaTopic(topics), "mail.events.retry.quota");
    }

    @Test
    void provisionsDltTopic() {
        assertTopic(config.mailDltTopic(topics), "mail.events.dlt");
    }

    private void assertTopic(final NewTopic topic, final String expectedName) {
        assertEquals(expectedName, topic.name());
        assertEquals(3, topic.numPartitions());
        assertEquals(1, topic.replicationFactor());
    }
}