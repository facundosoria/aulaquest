package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Common Kafka consumer configuration.
 */
@EnableKafka
@Configuration(proxyBeanMethods = false)
public class KafkaConsumerConfig {

    /** Number of retries. */
    static final long RETRIES = 3L;

    /** Delay between retries (ms). */
    static final long RETRY_INTERVAL_MS = 1000L;

    /** Suffix of the dead letter topic. */
    static final String DLT_SUFFIX = ".DLT";

    /**
     * Consumer factory.
     *
     * @param bootstrapServers Kafka bootstrap servers
     * @param reconnectBackoffMs initial reconnect backoff in milliseconds
     * @param reconnectBackoffMaxMs maximum reconnect backoff in milliseconds
     * @return the consumer factory
     */
    @Bean
    public ConsumerFactory<String, String> consumerFactory(
            @Value("${spring.kafka.bootstrap-servers}") final String bootstrapServers,
            @Value("${app.kafka.consumer.reconnect-backoff-ms:50}") final long reconnectBackoffMs,
            @Value("${app.kafka.consumer.reconnect-backoff-max-ms:1000}") final long reconnectBackoffMaxMs) {
        final Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MS_CONFIG, reconnectBackoffMs);
        props.put(ConsumerConfig.RECONNECT_BACKOFF_MAX_MS_CONFIG, reconnectBackoffMaxMs);
        return new DefaultKafkaConsumerFactory<>(props);
    }

    /**
     * Listener container factory with the common dead letter error handler attached.
     *
     * @param consumerFactory consumer factory
     * @param errorHandler dead letter error handler
     * @return the listener container factory
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            final ConsumerFactory<String, String> consumerFactory,
            final DefaultErrorHandler errorHandler) {
        final ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(errorHandler);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        factory.setConcurrency(1);
        return factory;
    }

    /**
     * Error handler that republishes a record to {@code <topic>.DLT}.
     *
     * @param kafkaTemplate template used to publish the dead letter
     * @return the error handler
     */
    @Bean
    public DefaultErrorHandler errorHandler(final KafkaTemplate<String, String> kafkaTemplate) {
        final DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> new TopicPartition(
                        record.topic() + DLT_SUFFIX, -1));
        final DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                recoverer, new FixedBackOff(RETRY_INTERVAL_MS, RETRIES));
        errorHandler.addNotRetryableExceptions(IllegalArgumentException.class);
        return errorHandler;
    }
}
