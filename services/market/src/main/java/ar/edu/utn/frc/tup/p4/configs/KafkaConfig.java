package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.kafka.autoconfigure.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.BackOffHandler;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Kafka-only consumer/producer wiring for the purchase saga (US-138 T07,
 * design KD8). Registered only under the {@code kafka} transport: the
 * {@code mock} transport opens no Kafka connection at all (KD1). Consumer
 * group, offset reset and manual commit, plus producer acks/idempotence,
 * are set via {@code spring.kafka.*} properties in {@code prod} and in
 * {@code dev} with {@code kafka} (KD8); this class owns the shared bounded
 * retry / DLQ error handler every saga listener container uses and, for
 * {@code accounting.events} only, a dedicated container factory with an
 * exponential backoff for transient database failures.
 */
@Configuration
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
public class KafkaConfig {

    /**
     * Fixed delay, in milliseconds, between consumer retry attempts (KD8).
     */
    private static final long RETRY_BACKOFF_MILLIS = 1000L;

    /**
     * Number of consumer retry attempts before a message is dead-lettered
     * (KD8: two retries, three total attempts).
     */
    private static final long RETRY_ATTEMPTS = 2L;

    /**
     * Dead-letter recoverer shared by both error handlers: publishes to
     * {@code <topic>.DLT} (e.g. {@code accounting.events.DLT}) and counts
     * every record it published in {@code market.kafka.dead_letters}.
     *
     * @param kafkaTemplate producer used to publish dead-lettered records
     * @param deadLetterMetrics counter wrapper
     * @return the recoverer
     */
    @Bean
    public ConsumerRecordRecoverer deadLetterRecoverer(KafkaTemplate<String, String> kafkaTemplate,
            KafkaDeadLetterMetrics deadLetterMetrics) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, exception) -> new TopicPartition(record.topic() + ".DLT", -1));
        return deadLetterMetrics.wrap(recoverer);
    }

    /**
     * Shared error handler for every saga and platform listener container
     * (KD8, US-9476 T02): publishes to {@code <topic>.DLT} after
     * {@link #RETRY_ATTEMPTS} retries spaced {@link #RETRY_BACKOFF_MILLIS}
     * apart (e.g. {@code courses.events.DLT}).
     * {@link MalformedEventException} is registered non-retryable, so a
     * parse/validation failure goes straight to the DLT.
     *
     * <p>Spring Boot's {@code ConcurrentKafkaListenerContainerFactoryConfigurer}
     * applies a {@link CommonErrorHandler} bean to the auto-configured
     * factory only when it is UNIQUE: this must stay the only one, so the
     * dedicated handler below is built privately and never registered.</p>
     *
     * @param recoverer the dead-letter recoverer
     * @return the configured error handler
     */
    @Bean
    public CommonErrorHandler kafkaListenerErrorHandler(ConsumerRecordRecoverer recoverer) {
        return sharedErrorHandler(recoverer, null);
    }

    /**
     * Container factory of the {@code accounting.events} listener. Same
     * settings as Boot's default factory (the configurer applies
     * {@code spring.kafka.listener.*}: ack mode, observation, ...), but its
     * own error handler when
     * {@code market.messaging.accounting-events-retry.enabled} is on; off,
     * it uses the shared handler.
     *
     * @param configurer Boot's configurer of listener container factories
     * @param consumerFactory Boot's consumer factory
     * @param recoverer the dead-letter recoverer
     * @param sharedHandler the shared error handler
     * @param properties messaging settings
     * @return the dedicated factory
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<Object, Object> accountingEventsListenerContainerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory<Object, Object> consumerFactory, ConsumerRecordRecoverer recoverer,
            CommonErrorHandler sharedHandler, MessagingProperties properties) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, consumerFactory);
        MessagingProperties.AccountingEventsRetry retry = properties.getAccountingEventsRetry();
        factory.setCommonErrorHandler(retry.isEnabled() ? accountingEventsErrorHandler(recoverer, retry, null)
                : sharedHandler);
        return factory;
    }

    /**
     * Error handler of {@code accounting.events}: the shared policy (2 retries
     * 1 s apart, then the DLT, {@link MalformedEventException} and the
     * default-fatal exceptions not retried) with an exponential backoff for
     * transient database failures only. Not a bean: see
     * {@link #kafkaListenerErrorHandler}.
     *
     * <p>{@code resetStateOnExceptionChange} is off: the tracker would
     * otherwise restart the backoff whenever the root cause class changes, so
     * alternating transient causes would never reach the DLT. The backoff is
     * therefore chosen at a record's first failure and kept: a first
     * non-transient failure keeps 2 x 1 s, a first transient one keeps the
     * exponential schedule (127 s by default). Each attempt sleeps one
     * interval, seeks and returns to {@code poll()}, far below
     * {@code max.poll.interval.ms}.</p>
     *
     * @param recoverer the dead-letter recoverer
     * @param retry the exponential schedule
     * @param backOffHandler how to wait between attempts, or {@code null} for
     *     the default (sleep); a seam for the tests
     * @return the handler
     */
    DefaultErrorHandler accountingEventsErrorHandler(ConsumerRecordRecoverer recoverer,
            MessagingProperties.AccountingEventsRetry retry, BackOffHandler backOffHandler) {
        DefaultErrorHandler handler = sharedErrorHandler(recoverer, backOffHandler);
        handler.setBackOffFunction((record, failure) -> AccountingEventsBackOff.select(failure, retry));
        handler.setResetStateOnExceptionChange(false);
        return handler;
    }

    /**
     * The shared policy: 2 retries 1 s apart, then the recoverer;
     * {@link MalformedEventException} is not retried.
     *
     * @param recoverer the dead-letter recoverer
     * @param backOffHandler how to wait between attempts, or {@code null} for
     *     the default (sleep); a seam for the tests
     * @return the handler
     */
    DefaultErrorHandler sharedErrorHandler(ConsumerRecordRecoverer recoverer, BackOffHandler backOffHandler) {
        FixedBackOff fixed = new FixedBackOff(RETRY_BACKOFF_MILLIS, RETRY_ATTEMPTS);
        DefaultErrorHandler errorHandler = backOffHandler == null ? new DefaultErrorHandler(recoverer, fixed)
                : new DefaultErrorHandler(recoverer, fixed, backOffHandler);
        errorHandler.addNotRetryableExceptions(MalformedEventException.class);
        return errorHandler;
    }
}
