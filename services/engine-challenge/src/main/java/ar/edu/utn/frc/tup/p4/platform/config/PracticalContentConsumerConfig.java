package ar.edu.utn.frc.tup.p4.platform.config;

import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.MissingEventOrganizationException;
import ar.edu.utn.frc.tup.p4.shared.error.RetryableContentEventException;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Properties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.kafka.autoconfigure.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.util.backoff.BackOff;

/** Configures consumption of Tema 05 events. */
@Configuration
@EnableKafka
@SuppressWarnings("PMD.CommentSize")
public class PracticalContentConsumerConfig {
    /** Logs parked records for operator follow-up. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PracticalContentConsumerConfig.class);

    /** Delay between attempts to process an incoming event. */
    private static final long RETRY_DELAY_MS = 1_000L;

    /** Number of retries before publishing to the dead-letter topic. */
    private static final long RETRY_ATTEMPTS = 3L;

    /** First wait before retrying a challenge event (common policy). */
    private static final long CHALLENGE_RETRY_INITIAL_MS = 5_000L;

    /** Growth factor between challenge event retries. */
    private static final double CHALLENGE_RETRY_MULTIPLIER = 2.0;

    /** Failed deliveries from which each failure is an alert; the record stays pending. */
    static final int ALERT_ATTEMPT = 10;

    /** Counter of failed deliveries at or past the alert attempt. */
    static final String ALERT_METRIC = "challenge.events.retry.alert";

    /** Counter of records parked in the dead-letter topic, tagged by reason. */
    private static final String PARKED_METRIC = "challenge.events.parked";

    /** Longest wait between challenge event retries. */
    private static final long CHALLENGE_RETRY_MAX_MS = 300_000L;

    /** Poll interval above the longest back-off, slept on the consumer. */
    private static final String CHALLENGE_MAX_POLL_INTERVAL_MS = "600000";

    /** Retains the existing fail-closed policy for unrelated Kafka listeners.
     * @param configurer Boot's listener settings
     * @param consumerFactory configured Kafka consumer factory
     * @return default listener factory
     */
    @Bean
    ConcurrentKafkaListenerContainerFactory<Object, Object> kafkaListenerContainerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory<Object, Object> consumerFactory) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, consumerFactory);
        factory.setCommonErrorHandler(new DefaultErrorHandler((ConsumerRecord<?, ?> record, Exception failure) -> {
            throw new IllegalStateException("Practical event could not be processed", failure);
        }, new FixedBackOff(RETRY_DELAY_MS, RETRY_ATTEMPTS)));
        return factory;
    }

    /** Retries transient failures without limit; parks persistent ones.
     * @param configurer Boot's listener settings
     * @param consumerFactory configured Kafka consumer factory
     * @param template Kafka producer for the original string key and value
     * @param meters meter registry for the retry alert and parked records
     * @param contentRetries redeliveries of a failing content event before it is parked
     * @return challenge listener factory
     */
    @Bean
    ConcurrentKafkaListenerContainerFactory<Object, Object> practicalContentListenerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory<Object, Object> consumerFactory, KafkaTemplate<String, String> template,
            MeterRegistry meters,
            @Value("${app.kafka.consumer.content-retry.max-attempts:10}") long contentRetries) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, consumerFactory);
        Properties consumerOverrides = new Properties();
        consumerOverrides.setProperty(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, CHALLENGE_MAX_POLL_INTERVAL_MS);
        factory.getContainerProperties().setKafkaConsumerProperties(consumerOverrides);
        // Partition -1 delegates partition assignment to the Kafka producer so
        // sending does not fail when DLT has fewer partitions than the source.
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, failure) -> new TopicPartition(record.topic() + ".DLT", -1));
        recoverer.setFailIfSendResultIsError(true);
        DefaultErrorHandler handler = new DefaultErrorHandler((record, failure) -> {
            recoverer.accept(record, failure);
            String reason = parkedReason(failure);
            meters.counter(PARKED_METRIC, "reason", reason).increment();
            LOGGER.error("CHALLENGE_EVENT_PARKED topic={} partition={} offset={} destination={}.DLT reason={}",
                    record.topic(), record.partition(), record.offset(), record.topic(), reason, failure);
        }, challengeRetryBackOff());
        handler.setBackOffFunction((record, failure) -> {
            if (hasCause(failure, MissingEventOrganizationException.class)) {
                return new FixedBackOff(RETRY_DELAY_MS, RETRY_ATTEMPTS);
            }
            return hasCause(failure, RetryableContentEventException.class)
                    ? contentRetryBackOff(contentRetries)
                    : retryBackOff(failure);
        });
        // A constraint violation can be an insert race: it gets the bounded retries before the DLT.
        handler.addNotRetryableExceptions(UnprocessableChallengeEventException.class, IllegalArgumentException.class);
        handler.setRetryListeners((record, failure, attempt) -> alertOnRetry(meters, record, failure, attempt));
        factory.setCommonErrorHandler(handler);
        return factory;
    }

    /** Configures Accounting event retries and dead-lettering.
     * @param configurer Boot listener settings
     * @param consumerFactory Kafka consumer factory
     * @param template Kafka producer
     * @return Accounting listener factory
     */
    @Bean
    ConcurrentKafkaListenerContainerFactory<Object, Object> accountingEventListenerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory<Object, Object> consumerFactory, KafkaTemplate<String, String> template) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, consumerFactory);
        Properties consumerOverrides = new Properties();
        consumerOverrides.setProperty(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, CHALLENGE_MAX_POLL_INTERVAL_MS);
        factory.getContainerProperties().setKafkaConsumerProperties(consumerOverrides);
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, failure) -> new TopicPartition(record.topic() + ".DLT", -1));
        recoverer.setFailIfSendResultIsError(true);
        DefaultErrorHandler handler = new DefaultErrorHandler((record, failure) -> {
            recoverer.accept(record, failure);
            LOGGER.error("ACCOUNTING_EVENT_PARKED topic={} partition={} offset={} destination={}.DLT",
                    record.topic(), record.partition(), record.offset(), record.topic(), failure);
        }, new FixedBackOff(RETRY_DELAY_MS, RETRY_ATTEMPTS));
        // A constraint violation can be an insert race: it gets the bounded retries before the DLT.
        handler.addNotRetryableExceptions(UnprocessableChallengeEventException.class, IllegalArgumentException.class);
        handler.setBackOffFunction((record, failure) -> retryBackOff(failure));
        factory.setCommonErrorHandler(handler);
        return factory;
    }

    /** Logs an ERROR and counts the failure from the tenth delivery on.
     * @param meters meter registry
     * @param record record that failed
     * @param failure processing failure
     * @param attempt failed delivery attempts so far
     */
    static void alertOnRetry(MeterRegistry meters, ConsumerRecord<?, ?> record, Exception failure, int attempt) {
        if (attempt < ALERT_ATTEMPT) {
            return;
        }
        meters.counter(ALERT_METRIC).increment();
        LOGGER.error("CHALLENGE_EVENT_RETRY_ALERT topic={} partition={} offset={} attempt={}",
                record.topic(), record.partition(), record.offset(), attempt, failure);
    }

    /** Classifies a parked record for the bounded {@code reason} tag.
     * @param failure processing failure
     * @return missing-organization, retries-exhausted or unprocessable
     */
    private static String parkedReason(Throwable failure) {
        if (hasCause(failure, MissingEventOrganizationException.class)) {
            return "missing-organization";
        }
        return hasCause(failure, RetryableContentEventException.class) ? "retries-exhausted" : "unprocessable";
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        Throwable current = failure;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /** Keeps outages retryable; parks persistent data or state failures.
     * @param failure delivery failure and its causes
     * @return retry policy
     */
    static BackOff retryBackOff(Throwable failure) {
        if (hasCause(failure, MissingEventOrganizationException.class)) {
            return new FixedBackOff(RETRY_DELAY_MS, RETRY_ATTEMPTS);
        }
        Throwable cause = failure;
        while (cause != null) {
            // Courses outages (with or without a cause, e.g. during the provider cooldown) wait for Courses.
            if (cause instanceof TransientDataAccessException || cause instanceof DataAccessResourceFailureException
                    || cause instanceof ResourceAccessException || cause instanceof HttpServerErrorException
                    || cause instanceof CourseServiceUnavailableException) {
                return challengeRetryBackOff();
            }
            cause = cause.getCause();
        }
        return new FixedBackOff(RETRY_DELAY_MS, RETRY_ATTEMPTS);
    }

    /** Common policy: 5 s doubling up to 5 min, with no attempt limit.
     * @return unbounded exponential back-off
     */
    private static ExponentialBackOff challengeRetryBackOff() {
        ExponentialBackOff backOff = new ExponentialBackOff(CHALLENGE_RETRY_INITIAL_MS, CHALLENGE_RETRY_MULTIPLIER);
        backOff.setMaxInterval(CHALLENGE_RETRY_MAX_MS);
        return backOff;
    }

    /** Content events: the common policy, stopped after the given redeliveries. The default ten
     * redeliveries wait about 25 minutes in all and include the first retry alerts.
     * @param retries redeliveries before the record is parked
     * @return bounded exponential back-off
     */
    private static ExponentialBackOff contentRetryBackOff(long retries) {
        ExponentialBackOff backOff = challengeRetryBackOff();
        backOff.setMaxAttempts(retries);
        return backOff;
    }
}
