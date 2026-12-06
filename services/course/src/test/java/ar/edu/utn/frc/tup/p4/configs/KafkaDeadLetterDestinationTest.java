package ar.edu.utn.frc.tup.p4.configs;

import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Covers where a record that exhausted its retries is parked. */
class KafkaDeadLetterDestinationTest {

    @Test
    void namesTheDeadLetterTopicAfterTheSourceTopic() {
        TopicPartition destination = KafkaConfig.deadLetterDestination(
                "users.events", new KafkaIntegrationProperties());

        assertEquals("users.events.DLT", destination.topic());
    }

    @Test
    void leavesThePartitionToKafkaSoAShorterDeadLetterTopicStillAcceptsTheRecord() {
        TopicPartition destination = KafkaConfig.deadLetterDestination(
                "users.events", new KafkaIntegrationProperties());

        assertEquals(-1, destination.partition());
    }

    @Test
    void honorsTheConfiguredSuffix() {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setDeadLetterSuffix("-dlq");

        assertEquals("llm.events-dlq",
                KafkaConfig.deadLetterDestination("llm.events", properties).topic());
    }
}
