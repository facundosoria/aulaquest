package ar.edu.utn.frc.tup.p4.community.integration.kafka.config;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

/**
 * Kafka producer configuration.
 */
@SuppressWarnings("PMD.CommentSize")
@Configuration(proxyBeanMethods = false)
public class KafkaProducerConfig {

    /**
     * Producer factory. {@code max.block.ms} matters because {@code OutboxRelay.publishPending()}
     * runs inside a {@code @Transactional} holding rows locked with {@code FOR UPDATE SKIP LOCKED}
     * and {@code kafkaTemplate.send()} blocks on topic metadata (e.g. a missing topic) BEFORE
     * returning the future, so the relay's {@code future.get(timeout)} does not cover that wait.
     * Without a bound (Kafka default: 60 s) a batch of N events keeps the transaction open for
     * about N minutes.
     *
     * @param bootstrapServers Kafka bootstrap servers
     * @param maxBlockMs max time {@code send()} blocks waiting for metadata
     * @param requestTimeoutMs max time to wait for a broker response to a request
     * @param deliveryTimeoutMs upper bound for reporting success or failure of a send (must be
     *     greater than or equal to linger.ms + request.timeout.ms)
     * @return the producer factory
     */
    @Bean
    public ProducerFactory<String, String> producerFactory(
            @Value("${spring.kafka.bootstrap-servers}") final String bootstrapServers,
            @Value("${app.kafka.producer.max-block-ms:5000}") final int maxBlockMs,
            @Value("${app.kafka.producer.request-timeout-ms:5000}") final int requestTimeoutMs,
            @Value("${app.kafka.producer.delivery-timeout-ms:10000}") final int deliveryTimeoutMs) {
        final Map<String, Object> configProps = new HashMap<>();
        configProps.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        configProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        configProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        configProps.put(ProducerConfig.ACKS_CONFIG, "all");
        configProps.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, maxBlockMs);
        configProps.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, requestTimeoutMs);
        configProps.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, deliveryTimeoutMs);
        return new DefaultKafkaProducerFactory<>(configProps);
    }

    /**
     * Kafka template used by the outbox relay and by the dead letter recoverer.
     *
     * @param producerFactory producer factory
     * @return the Kafka template
     */
    @Bean
    public KafkaTemplate<String, String> kafkaTemplate(final ProducerFactory<String, String> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }
}
