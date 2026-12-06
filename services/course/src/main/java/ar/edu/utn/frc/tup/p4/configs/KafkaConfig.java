package ar.edu.utn.frc.tup.p4.configs;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

/** Kafka client configuration. Broker lifecycle remains outside this service. */
@Configuration(proxyBeanMethods = false)
@EnableKafka
@EnableConfigurationProperties(KafkaIntegrationProperties.class)
public final class KafkaConfig {

    /** Partition value that makes Kafka pick the partition from the record key. */
    private static final int NO_PARTITION = -1;

    /**
     * Creates the producer factory. Keys and values are both strings: the
     * envelope is serialized by the publisher, not by Kafka.
     *
     * @param properties Kafka connection properties
     * @return configured producer factory
     */
    @Bean
    public ProducerFactory<String, String> kafkaProducerFactory(
            KafkaIntegrationProperties properties) {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                properties.getBootstrapServers());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        // El contrato prohibe JsonSerializer: con el, el timestamp del envelope
        // viaja como epoch y todo consumidor que espera ISO-8601 lo rechaza.
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        // send() bloquea esperando metadata del broker. Con el default de 60s, un
        // broker caido cuelga la request y el gateway devuelve 503 aunque la
        // operacion ya haya quedado guardada.
        config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, properties.getMaxBlockMs());
        // A relay can resend after a process crash; idempotence prevents duplicate records
        // caused by retriable producer-level failures within the same producer session.
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.RETRIES_CONFIG, Integer.MAX_VALUE);
        return new DefaultKafkaProducerFactory<>(config);
    }

    /**
     * Creates the template used by publishers to send events to Kafka.
     *
     * @param producerFactory configured producer factory
     * @return Kafka template for string keys and serialized event values
     */
    @Bean
    public KafkaTemplate<String, String> kafkaTemplate(
            ProducerFactory<String, String> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }

    /**
     * Creates the consumer factory used to receive event keys and JSON values
     * as strings for explicit contract deserialization.
     *
     * @param properties Kafka connection and consumer-group properties
     * @return configured consumer factory
     */
    @Bean
    public ConsumerFactory<String, String> kafkaConsumerFactory(
            KafkaIntegrationProperties properties) {
        Map<String, Object> config = new HashMap<>();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                properties.getBootstrapServers());
        config.put(ConsumerConfig.GROUP_ID_CONFIG, properties.getConsumerGroup());
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                properties.getAutoOffsetReset());
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        return new DefaultKafkaConsumerFactory<>(config);
    }

    /**
     * Creates the container factory used by Kafka listener methods.
     *
     * @param consumerFactory configured Kafka consumer factory
     * @param properties Kafka listener properties
     * @param errorHandler retry and dead letter policy
     * @return configured listener container factory
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String>
            kafkaListenerContainerFactory(
                    ConsumerFactory<String, String> consumerFactory,
                    KafkaIntegrationProperties properties,
                    DefaultErrorHandler errorHandler) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        // Nunca en el refresh: si el broker no resuelve, el consumer explota y se
        // cae la app entera. Los arranca KafkaListenerBootstrap, tolerando el fallo.
        factory.setAutoStartup(false);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }

    /**
     * Retries a failing record and, once the attempts run out, moves it to the
     * dead letter topic of its own source topic instead of blocking the
     * partition. Without this a poison message stops every later event.
     * @param template client used to publish to the dead letter topic
     * @param properties retry attempts and backoff
     * @return the error handler shared by every listener
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(
            KafkaTemplate<String, String> template,
            KafkaIntegrationProperties properties) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                template,
                (record, exception) -> deadLetterDestination(record.topic(), properties));
        return new DefaultErrorHandler(recoverer,
                new FixedBackOff(properties.getRetryBackoffMs(), properties.getRetryAttempts()));
    }

    /**
     * Names the dead letter topic of a source topic and leaves the partition to
     * Kafka. Copying the source partition would fail on a dead letter topic
     * with fewer partitions, and the failed record would be lost.
     * @param sourceTopic topic the failed record came from
     * @param properties holds the dead letter suffix
     * @return dead letter topic with no fixed partition
     */
    static TopicPartition deadLetterDestination(
            String sourceTopic, KafkaIntegrationProperties properties) {
        return new TopicPartition(sourceTopic + properties.getDeadLetterSuffix(), NO_PARTITION);
    }
}
