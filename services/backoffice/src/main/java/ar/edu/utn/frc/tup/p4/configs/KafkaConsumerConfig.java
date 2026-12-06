package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.reporting.consumers.IngestionFailureRecoverer;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureDiagnostics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Enables the KafkaListener processing for the Backoffice consumers and sets
 * what happens when a listener throws (contratos-kafka §8): the record is
 * redelivered a few times with a fixed pause, then it goes to the Dead Letter
 * Topic of its source topic and leaves a row in ingestion_failure for the
 * ingestion monitor, never a silent skip. Redelivering is safe because the
 * consumers deduplicate by event id.
 */
@Configuration
@EnableKafka
public class KafkaConsumerConfig {

    /** Prefix of the retry settings of the listeners. */
    static final String RETRY_PREFIX = "ingestion.listener.retry.";

    /** Pause between deliveries of a failing record (contratos-kafka §8). */
    static final long DEFAULT_INTERVAL_MS = 2000L;

    /** Redeliveries after the first one: 4 deliveries in all (contratos-kafka §8). */
    static final long DEFAULT_MAX_RETRIES = 3L;

    /** Longest reason kept in the DLT header. */
    static final int REASON_MAX_LENGTH = 200;

    // Spring Boot hands this bean to the default listener container factory.
    // The DLT goes first: if it fails, the exception reaches the container and
    // the record is delivered again instead of being recorded as recovered.
    /**
     * Error handler of every @KafkaListener.
     *
     * @param deadLetterPublisher publisher of the source topic's DLT
     * @param failureRecoverer records the dead-lettered records, counts deliveries
     * @param environment source of the ingestion.listener.retry.* settings
     * @return the error handler
     */
    @Bean
    public CommonErrorHandler kafkaErrorHandler(DeadLetterPublisher deadLetterPublisher,
                                                IngestionFailureRecoverer failureRecoverer,
                                                Environment environment) {
        FixedBackOff backOff = new FixedBackOff(
                environment.getProperty(RETRY_PREFIX + "interval-ms", Long.class, DEFAULT_INTERVAL_MS),
                environment.getProperty(RETRY_PREFIX + "max-retries", Long.class, DEFAULT_MAX_RETRIES));
        ConsumerRecordRecoverer toDeadLetterTopic = deadLetterRecoverer(deadLetterPublisher);
        DefaultErrorHandler handler = new DefaultErrorHandler((record, failure) -> {
            if (failureRecoverer.isTypeFiltered(record)) {
                // contratos-kafka 8.1: no raw copy to a DLT shared with other groups.
                failureRecoverer.accept(record, failure);
                return;
            }
            toDeadLetterTopic.accept(record, failure);
            failureRecoverer.recordDeadLettered(record, failure);
        }, backOff);
        handler.setRetryListeners(failureRecoverer);
        // The container logs a redelivery with the full exception, whose
        // message may quote the record; the recoverer logs it safely instead.
        handler.setLogLevel(KafkaException.Level.DEBUG);
        return handler;
    }

    /**
     * Sends the record that kept failing to the DLT of its topic. If that send
     * fails too, the exception makes the container retry the record instead
     * of losing it.
     *
     * @param deadLetterPublisher publisher of the source topic's DLT
     * @return the recoverer the error handler calls once the retries are over
     */
    static ConsumerRecordRecoverer deadLetterRecoverer(DeadLetterPublisher deadLetterPublisher) {
        return (ConsumerRecord<?, ?> record, Exception failure) -> {
            String value = record.value() == null ? null : record.value().toString();
            String key = record.key() == null ? null : record.key().toString();
            deadLetterPublisher.publish(record.topic(), key, value, reasonOf(failure));
        };
    }

    // The message of a persistence or Jackson exception can quote the row or
    // the value that failed (an email, a token): the header only carries the
    // safe diagnostic of the innermost cause, as ingestion_failure.detail.
    private static String reasonOf(Throwable failure) {
        String reason = "listener-failed: " + IngestionFailureDiagnostics.describe(rootCause(failure));
        return reason.length() > REASON_MAX_LENGTH ? reason.substring(0, REASON_MAX_LENGTH) : reason;
    }

    // The container wraps what the listener threw (in a
    // ListenerExecutionFailedException): the innermost cause tells what broke.
    private static Throwable rootCause(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null && !cause.getCause().equals(cause)) {
            cause = cause.getCause();
        }
        return cause;
    }
}
