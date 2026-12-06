package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer.HeaderNames.HeadersToAdd;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/** HU112 - Retries event processing failures and sends exhausted records to their source topic's dead-letter topic. */
@Configuration(proxyBeanMethods = false)
public final class KafkaErrorHandlingConfig {

    /** Delay between listener retries in milliseconds. */
    private static final long RETRY_BACKOFF_MS = 2_000L;

    /** Number of listener retries before a record is dead-lettered. */
    private static final long RETRY_ATTEMPTS = 3L;

    /** Suffix used to derive each source topic's dead-letter topic. */
    private static final String DEAD_LETTER_SUFFIX = ".DLT";

    /**
     * Creates the Kafka error handler used by the listener container.
     *
     * @param template publisher used to send exhausted records to the dead-letter topic
     * @return the error handler with retry and dead-letter behavior
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(final KafkaTemplate<String, String> template) {
        final DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, exception) -> deadLetterDestination(record));
        // El bus es PLAINTEXT y sin ACL: la DLT no lleva stacktraces ni mensajes de excepcion; quedan en el log.
        recoverer.excludeHeader(HeadersToAdd.EX_STACKTRACE, HeadersToAdd.EX_MSG);
        final DefaultErrorHandler handler = new DefaultErrorHandler(recoverer,
                new FixedBackOff(RETRY_BACKOFF_MS, RETRY_ATTEMPTS));
        // Un evento propio ilegible no se arregla reintentando: va directo a la DLT.
        handler.addNotRetryableExceptions(InvalidEventException.class);
        return handler;
    }

    /**
     * Derives a dead-letter destination for a failed record.
     *
     * @param record the source record
     * @return the same partition of the source topic with the dead-letter suffix
     */
    static TopicPartition deadLetterDestination(final ConsumerRecord<?, ?> record) {
        return new TopicPartition(record.topic() + DEAD_LETTER_SUFFIX, record.partition());
    }
}
