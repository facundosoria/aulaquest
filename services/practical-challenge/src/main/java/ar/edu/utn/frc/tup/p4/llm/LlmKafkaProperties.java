package ar.edu.utn.frc.tup.p4.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Typed configuration of the llm.events integration.
 *
 * @param enabled whether publishing and consuming are active
 * @param topic canonical LLM domain topic
 * @param groupId this service's stable consumer group
 * @param producer canonical producer id
 * @param outboxInterval outbox polling interval
 * @param sendTimeout maximum broker acknowledgement wait
 * @param outboxInitialBackoff first delay after an outbox delivery failure
 * @param outboxMaxBackoff maximum delay between outbox delivery attempts
 * @param outboxMaxAttempts failed attempts before parking an outbox row
 * @param deadLetterTopic topic for score records that exhaust consumer retries
 * @param consumerRetryBackoff delay between score consumer retries
 * @param consumerMaxAttempts total score processing attempts before dead-lettering
 */
@ConfigurationProperties(prefix = "app.llm.kafka")
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record LlmKafkaProperties(boolean enabled, String topic, String groupId, String producer,
                                 Duration outboxInterval, Duration sendTimeout,
                                 Duration outboxInitialBackoff, Duration outboxMaxBackoff,
                                 int outboxMaxAttempts, String deadLetterTopic,
                                 Duration consumerRetryBackoff, int consumerMaxAttempts) {

    /** Validates the wire-level configuration. */
    public LlmKafkaProperties {
        requireText(topic, "app.llm.kafka.topic");
        requireText(groupId, "app.llm.kafka.group-id");
        requireText(producer, "app.llm.kafka.producer");
        requirePositive(outboxInterval, "app.llm.kafka.outbox-interval");
        requirePositive(sendTimeout, "app.llm.kafka.send-timeout");
        requirePositive(outboxInitialBackoff, "app.llm.kafka.outbox-initial-backoff");
        requirePositive(outboxMaxBackoff, "app.llm.kafka.outbox-max-backoff");
        requirePositive(outboxMaxAttempts, "app.llm.kafka.outbox-max-attempts");
        requireText(deadLetterTopic, "app.llm.kafka.dead-letter-topic");
        requirePositive(consumerRetryBackoff, "app.llm.kafka.consumer-retry-backoff");
        requirePositive(consumerMaxAttempts, "app.llm.kafka.consumer-max-attempts");
        if (outboxMaxBackoff.compareTo(outboxInitialBackoff) < 0) {
            throw new IllegalArgumentException(
                    "app.llm.kafka.outbox-max-backoff cannot be shorter than the initial backoff");
        }
    }

    private static void requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " cannot be blank");
        }
    }

    private static void requirePositive(Duration value, String property) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }

    private static void requirePositive(int value, String property) {
        if (value <= 0) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }
}
