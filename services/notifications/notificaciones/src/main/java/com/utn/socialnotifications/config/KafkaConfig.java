package com.utn.socialnotifications.config;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import com.utn.socialnotifications.notifications.dlt.DeadLetterAuditService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Global Kafka configuration: producer, consumer, retries and DLT.
 */
@Configuration(proxyBeanMethods = false)
@EnableKafka
@Profile("kafka")
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class KafkaConfig {

    /**
     * Consumer group for this service.
     */
    public static final String GROUP_ID = "social-notifications-group";

    /** Retry interval in milliseconds. */
    private static final long RETRY_INTERVAL_MS = 2000L;

    /** Retry attempts after the first failure. */
    private static final long RETRY_ATTEMPTS = 3L;

    /** First wait before retrying a course-group post. */
    private static final long GROUP_BACKOFF_INITIAL_MS = 1000L;

    /** Each following wait doubles, up to the cap. */
    private static final double GROUP_BACKOFF_MULTIPLIER = 2.0D;

    /** Longest single wait for a course-group post. */
    private static final long GROUP_BACKOFF_MAX_INTERVAL_MS = 16_000L;

    /** Stops after 1s, 2s, 4s, 8s and 16s. The next wait would pass this. */
    private static final long GROUP_BACKOFF_MAX_ELAPSED_MS = 31_000L;

    /**
     * Creates the Kafka producer factory.
     *
     * @param bootstrapServers Kafka bootstrap servers.
     * @param maxBlockMs how long a send may wait for the topic metadata on the calling thread.
     * @param requestTimeoutMs how long the producer waits for the answer of the broker to one request.
     * @param deliveryTimeoutMs upper bound to report success or failure of a send, not lower than the request timeout.
     * @return producer factory for String keys and values.
     */
    @Bean
    public ProducerFactory<String, String> producerFactory(
            @Value("${spring.kafka.bootstrap-servers}") final String bootstrapServers,
            @Value("${app.kafka.producer.max-block-ms:2000}") final long maxBlockMs,
            @Value("${app.kafka.producer.request-timeout-ms:5000}") final int requestTimeoutMs,
            @Value("${app.kafka.producer.delivery-timeout-ms:10000}") final int deliveryTimeoutMs) {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        // A send waits for the topic metadata on the thread that calls it, 60 s by default. A request that
        // publishes inline must not hang for a minute because a topic is missing or the broker is down.
        config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, maxBlockMs);
        config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, requestTimeoutMs);
        config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, deliveryTimeoutMs);
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        return new DefaultKafkaProducerFactory<>(config);
    }

    /**
     * Creates the Kafka template.
     *
     * @param producerFactory producer factory.
     * @return Kafka template for String keys and values.
     */
    @Bean
    public KafkaTemplate<String, String> kafkaTemplate(final ProducerFactory<String, String> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }

    /**
     * Creates the Kafka consumer factory.
     *
     * @param bootstrapServers Kafka bootstrap servers.
     * @return consumer factory for String keys and values.
     */
    @Bean
    public ConsumerFactory<String, String> consumerFactory(
            @Value("${spring.kafka.bootstrap-servers}") final String bootstrapServers) {
        Map<String, Object> config = new HashMap<>();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ConsumerConfig.GROUP_ID_CONFIG, GROUP_ID);
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        return new DefaultKafkaConsumerFactory<>(config);
    }

    /**
     * Sends exhausted failures to the matching dead letter topic.
     *
     * @param kafkaTemplate Kafka template.
     * @param dltResolver dead letter topic resolver.
     * @param auditService optional DLT audit service.
     * @return error handler with three retries every two seconds.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(final KafkaTemplate<String, String> kafkaTemplate,
                                                 final DeadLetterTopicResolver dltResolver,
                                                 @Autowired(required = false) final DeadLetterAuditService auditService) {
        DefaultErrorHandler handler = new DefaultErrorHandler(deadLetterRecoverer(kafkaTemplate, dltResolver, auditService),
                new FixedBackOff(RETRY_INTERVAL_MS, RETRY_ATTEMPTS));
        configureFatalExceptions(handler);
        return handler;
    }

    private static DefaultErrorHandler externalGroupKafkaErrorHandler(final KafkaTemplate<String, String> kafkaTemplate,
                                                                      final DeadLetterTopicResolver dltResolver,
                                                                      final DeadLetterAuditService auditService) {
        ExponentialBackOff backOff = new ExponentialBackOff(GROUP_BACKOFF_INITIAL_MS, GROUP_BACKOFF_MULTIPLIER);
        backOff.setMaxInterval(GROUP_BACKOFF_MAX_INTERVAL_MS);
        backOff.setMaxElapsedTime(GROUP_BACKOFF_MAX_ELAPSED_MS);
        DefaultErrorHandler handler = new DefaultErrorHandler(deadLetterRecoverer(kafkaTemplate, dltResolver, auditService), backOff);
        configureFatalExceptions(handler);
        return handler;
    }

    // Failures that end the same way on every attempt (a malformed
    // payload, an event without organization_id) go straight to the
    // dead-letter topic: retrying only blocks the partition. The audit
    // reads the same list, so they are also recorded as fatal.
    @SuppressWarnings("unchecked")
    private static void configureFatalExceptions(final DefaultErrorHandler handler) {
        handler.addNotRetryableExceptions(DeadLetterAuditService.FATAL_EXCEPTIONS.toArray(new Class[0]));
    }

    private static DeadLetterPublishingRecoverer deadLetterRecoverer(final KafkaTemplate<String, String> kafkaTemplate,
                                                                     final DeadLetterTopicResolver dltResolver,
                                                                     final DeadLetterAuditService auditService) {
        return new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> {
                    String dltTopic = dltResolver.resolveFor(record.topic());
                    if (auditService != null) {
                        auditService.record(
                                record.topic(),
                                record.partition(),
                                record.offset(),
                                record.key() != null ? record.key().toString() : null,
                                record.value() != null ? record.value().toString() : null,
                                exception,
                                DeadLetterAuditService.isFatalException(exception)
                        );
                    }
                    return new TopicPartition(dltTopic, record.partition());
                }
        );
    }

    /**
     * Creates the listener container factory with manual acknowledgements.
     *
     * @param consumerFactory consumer factory.
     * @param errorHandler DLT error handler.
     * @return listener container factory.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            final ConsumerFactory<String, String> consumerFactory,
            final DefaultErrorHandler errorHandler) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }

    /**
     * Listener factory for course-group posts. Same manual ack as the shared factory, with the
     * growing wait of {@link #externalGroupKafkaErrorHandler}.
     *
     * @param consumerFactory consumer factory.
     * @param kafkaTemplate Kafka template.
     * @param dltResolver dead letter topic resolver.
     * @param auditService optional DLT audit service.
     * @return listener container factory.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> externalGroupListenerContainerFactory(
            final ConsumerFactory<String, String> consumerFactory,
            final KafkaTemplate<String, String> kafkaTemplate,
            final DeadLetterTopicResolver dltResolver,
            @Autowired(required = false) final DeadLetterAuditService auditService) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL);
        factory.setCommonErrorHandler(externalGroupKafkaErrorHandler(kafkaTemplate, dltResolver, auditService));
        return factory;
    }
}
