package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

/**
 * Kafka producer wiring for the Outbox publisher.
 */
@Configuration
public class KafkaProducerConfig {

    /**
     * Exposes the template as String key and String value.
     * The envelope travels already serialized, so no JSON mapping is needed.
     *
     * @param producerFactory the auto-configured producer factory.
     * @return the template used to publish the Outbox rows.
     */
    @Bean
    public KafkaTemplate<String, String> stringKafkaTemplate(
            ProducerFactory<String, String> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }
}
