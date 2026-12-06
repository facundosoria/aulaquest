package ar.edu.utn.frc.tup.p4.parameters;

import lombok.extern.slf4j.Slf4j;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

/**
 * Kafka clients of the way in for the dynamic parameters: a plain-JSON consumer with its own group and a
 * template that parks the records that cannot be processed. Registered only when
 * {@code app.parameters.kafka.enabled=true}. A record that fails is retried a few times and then parked; if
 * even parking fails it is dropped with an error log, because nothing may block the partition.
 */
@Slf4j
@Configuration
@ConditionalOnProperty(prefix = "app.parameters.kafka", name = "enabled", havingValue = "true")
@SuppressWarnings("PMD.CommentSize")
public class ParameterKafkaConfiguration {

    /** Name of the listener container factory used by {@link ParameterEventListener}. */
    public static final String LISTENER_FACTORY_BEAN = "parameterKafkaListenerContainerFactory";

    /** Name of the template that parks the records. */
    public static final String DEAD_LETTER_TEMPLATE_BEAN = "parameterDeadLetterTemplate";

    /** Producer factory used by the parameter dead-letter template. */
    public static final String DEAD_LETTER_PRODUCER_FACTORY_BEAN = "parameterDeadLetterProducerFactory";

    /**
     * Producer factory for parking parameter records as plain text.
     * @param kafkaProperties the Spring Kafka properties (bootstrap servers)
     * @return producer factory for the dead-letter template
     */
    @Bean(value = DEAD_LETTER_PRODUCER_FACTORY_BEAN, defaultCandidate = false)
    public DefaultKafkaProducerFactory<String, String> parameterDeadLetterProducerFactory(
            KafkaProperties kafkaProperties) {
        return new DefaultKafkaProducerFactory<>(kafkaProperties.buildProducerProperties(),
                new StringSerializer(), new StringSerializer());
    }

    /**
     * Template that writes the parked records as plain text.
     * @param producerFactory the context-managed parameter producer factory
     * @return the dead-letter template
     */
    @Bean(DEAD_LETTER_TEMPLATE_BEAN)
    public KafkaTemplate<String, String> parameterDeadLetterTemplate(
            @Qualifier(DEAD_LETTER_PRODUCER_FACTORY_BEAN)
            DefaultKafkaProducerFactory<String, String> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }

    /**
     * Container factory of the parameter listener: String/String records, retries and then parking.
     * Handling a record is idempotent (a version not greater than the cached one is dropped), so the offsets
     * are committed by the container after each batch.
     * @param kafkaProperties the Spring Kafka properties (bootstrap servers, offsets)
     * @param properties retry and dead letter settings
     * @param parameterDeadLetterTemplate where the failed records are parked
     * @return the container factory
     */
    @Bean(LISTENER_FACTORY_BEAN)
    public ConcurrentKafkaListenerContainerFactory<String, String> parameterKafkaListenerContainerFactory(
            KafkaProperties kafkaProperties, ParameterKafkaProperties properties,
            @Qualifier(DEAD_LETTER_TEMPLATE_BEAN) KafkaTemplate<String, String> parameterDeadLetterTemplate) {
        Map<String, Object> values = new HashMap<>(kafkaProperties.buildConsumerProperties());
        values.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        values.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        DeadLetterPublishingRecoverer parking = new DeadLetterPublishingRecoverer(parameterDeadLetterTemplate,
                (record, failure) -> new TopicPartition(properties.getDeadLetterTopic(), -1));
        ConsumerRecordRecoverer neverBlocking = (record, failure) -> {
            try {
                parking.accept(record, failure);
            } catch (RuntimeException parkingFailure) {
                log.error("Record of {}-{}@{} dropped: it failed ({}) and could not be parked",
                        record.topic(), record.partition(), record.offset(), failure.getMessage(), parkingFailure);
            }
        };
        DefaultErrorHandler handler = new DefaultErrorHandler(neverBlocking,
                new FixedBackOff(properties.getRetryIntervalMs(), properties.getRetries()));
        handler.addNotRetryableExceptions(InvalidParameterEventException.class);
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(values));
        factory.setCommonErrorHandler(handler);
        return factory;
    }
}
