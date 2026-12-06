package ar.edu.utn.frc.tup.p4.llm;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Startup validation of the llm.events Kafka configuration. */
class LlmKafkaPropertiesTest {

    @Test
    void acceptsAValidConfiguration() {
        assertDoesNotThrow(() -> valid());
    }

    @Test
    void rejectsBlankTextFields() {
        assertThrows(IllegalArgumentException.class, () -> config("  ", "group", "producer", "dlq"));
        assertThrows(IllegalArgumentException.class, () -> config("topic", null, "producer", "dlq"));
        assertThrows(IllegalArgumentException.class, () -> config("topic", "group", "  ", "dlq"));
        assertThrows(IllegalArgumentException.class, () -> config("topic", "group", "producer", "  "));
    }

    @Test
    void rejectsNonPositiveDurationsAndCounts() {
        assertThrows(IllegalArgumentException.class, () -> withIntervals(Duration.ZERO, Duration.ofSeconds(1),
                Duration.ofSeconds(5), 5));
        assertThrows(IllegalArgumentException.class, () -> withIntervals(Duration.ofSeconds(1),
                Duration.ofSeconds(-1), Duration.ofSeconds(5), 5));
        assertThrows(IllegalArgumentException.class, () -> withIntervals(Duration.ofSeconds(1),
                Duration.ofSeconds(1), Duration.ofSeconds(5), 0));
    }

    @Test
    void rejectsAMaxBackoffShorterThanTheInitialBackoff() {
        assertThrows(IllegalArgumentException.class, () -> withIntervals(Duration.ofSeconds(1),
                Duration.ofSeconds(5), Duration.ofSeconds(1), 5));
    }

    @Test
    void reportsWhichTextPropertyIsBlank() {
        assertEquals("app.llm.kafka.topic cannot be blank", messageOf(() -> config("  ", "group", "producer", "dlq")));
        assertEquals("app.llm.kafka.topic cannot be blank", messageOf(() -> config(null, "group", "producer", "dlq")));
        assertEquals("app.llm.kafka.group-id cannot be blank",
                messageOf(() -> config("topic", null, "producer", "dlq")));
        assertEquals("app.llm.kafka.producer cannot be blank",
                messageOf(() -> config("topic", "group", null, "dlq")));
        assertEquals("app.llm.kafka.dead-letter-topic cannot be blank",
                messageOf(() -> config("topic", "group", "producer", "  ")));
    }

    @Test
    void reportsWhichDurationIsNullOrNotPositive() {
        assertEquals("app.llm.kafka.outbox-interval must be positive",
                messageOf(() -> withIntervals(null, Duration.ofSeconds(5), Duration.ofSeconds(5), 5)));
        assertEquals("app.llm.kafka.outbox-initial-backoff must be positive",
                messageOf(() -> withIntervals(Duration.ofSeconds(1), Duration.ofSeconds(-1),
                        Duration.ofSeconds(5), 5)));
        assertEquals("app.llm.kafka.outbox-max-backoff must be positive",
                messageOf(() -> withIntervals(Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ZERO, 5)));
    }

    @Test
    void reportsWhichCountIsNotPositive() {
        assertEquals("app.llm.kafka.outbox-max-attempts must be positive",
                messageOf(() -> withIntervals(Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(5), 0)));
        assertEquals("app.llm.kafka.consumer-max-attempts must be positive",
                messageOf(() -> new LlmKafkaProperties(true, "topic", "group", "producer",
                        Duration.ofSeconds(30), Duration.ofSeconds(5), Duration.ofSeconds(1), Duration.ofSeconds(5),
                        5, "dlq", Duration.ofMillis(200), -1)));
    }

    @Test
    void reportsWhyTheMaxBackoffCannotBeShorterThanTheInitialOne() {
        assertEquals("app.llm.kafka.outbox-max-backoff cannot be shorter than the initial backoff",
                messageOf(() -> withIntervals(Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(1), 5)));
    }

    private String messageOf(Runnable rejection) {
        return assertThrows(IllegalArgumentException.class, rejection::run).getMessage();
    }

    private LlmKafkaProperties valid() {
        return config("topic", "group", "producer", "dlq");
    }

    private LlmKafkaProperties config(String topic, String groupId, String producer, String deadLetterTopic) {
        return new LlmKafkaProperties(true, topic, groupId, producer,
                Duration.ofSeconds(30), Duration.ofSeconds(5),
                Duration.ofSeconds(1), Duration.ofSeconds(5),
                5, deadLetterTopic, Duration.ofMillis(200), 3);
    }

    private LlmKafkaProperties withIntervals(Duration outboxInterval, Duration initialBackoff,
            Duration maxBackoff, int maxAttempts) {
        return new LlmKafkaProperties(true, "topic", "group", "producer",
                outboxInterval, Duration.ofSeconds(5),
                initialBackoff, maxBackoff,
                maxAttempts, "dlq", Duration.ofMillis(200), 3);
    }
}
