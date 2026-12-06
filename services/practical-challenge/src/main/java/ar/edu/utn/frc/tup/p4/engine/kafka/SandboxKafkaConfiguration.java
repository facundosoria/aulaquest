package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import tools.jackson.core.type.TypeReference;

import org.apache.kafka.common.TopicPartition;

import java.util.Map;

/**
 * Kafka wiring of the way back, registered only in {@code kafka} mode so the
 * synchronous mode needs no broker. The values are read into the envelope of
 * the bus with a fixed target type, ignoring the type headers of the
 * producer, since that producer belongs to another service and names its own
 * package; the trusted package is ours, set with {@code spring.json.trusted.packages}
 * (a deserializer takes its trusted packages from the properties or from setters, not both).
 * A record that fails is retried a few
 * times and then parked in the dead letter topic, and if even parking fails
 * the record is dropped with an error log: nothing may block the partition.
 */
@Slf4j
@Configuration
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@SuppressWarnings("PMD.CommentSize")
public class SandboxKafkaConfiguration {

    /**
     * Name of the listener container factory used by the result listener.
     */
    public static final String CONTAINER_FACTORY = "sandboxResultContainerFactory";

    /** Producer factory used by the dead-letter template. */
    public static final String DEAD_LETTER_PRODUCER_FACTORY = "sandboxDeadLetterProducerFactory";

    /**
     * Consumer of the completion notices, deserializing them into the bus envelope.
     * @param kafkaProperties the Spring Kafka properties (bootstrap servers, offsets)
     * @return the consumer factory
     */
    @Bean
    @SuppressWarnings("PMD.UseDiamondOperator")
    public ConsumerFactory<String, EventEnvelope<SandboxExecutionCompletedPayload>> sandboxResultConsumerFactory(
            KafkaProperties kafkaProperties) {
        JacksonJsonDeserializer<EventEnvelope<SandboxExecutionCompletedPayload>> json = new JacksonJsonDeserializer<>(
                new TypeReference<EventEnvelope<SandboxExecutionCompletedPayload>>() { }, false);
        return new DefaultKafkaConsumerFactory<>(kafkaProperties.buildConsumerProperties(),
                new StringDeserializer(), new ErrorHandlingDeserializer<>(json));
    }

    /**
     * Producer factory for parking records that could not be processed.
     * @param kafkaProperties the Spring Kafka properties (bootstrap servers)
     * @return producer factory configured for text keys and JSON or byte values
     */
    @Bean(value = DEAD_LETTER_PRODUCER_FACTORY, defaultCandidate = false)
    public DefaultKafkaProducerFactory<String, Object> sandboxDeadLetterProducerFactory(
            KafkaProperties kafkaProperties) {
        DelegatingByTypeSerializer values = new DelegatingByTypeSerializer(
                Map.of(byte[].class, new ByteArraySerializer(), Object.class, new JacksonJsonSerializer<>()), true);
        return new DefaultKafkaProducerFactory<>(kafkaProperties.buildProducerProperties(),
                new StringSerializer(), values);
    }

    /**
     * Template that parks records that could not be processed.
     * @param producerFactory the context-managed dead-letter producer factory
     * @return template for publishing dead-letter records
     */
    @Bean
    public KafkaTemplate<String, Object> sandboxDeadLetterTemplate(
            @Qualifier(DEAD_LETTER_PRODUCER_FACTORY)
            DefaultKafkaProducerFactory<String, Object> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }

    /**
     * Error handler of the result listener: retries, then parks the record.
     * A result that cannot be understood is not retried, because retrying it
     * cannot change the outcome.
     * @param properties the retry and dead letter settings
     * @param deadLetterTemplate where the records are parked
     * @return the error handler
     */
    @Bean
    public DefaultErrorHandler sandboxResultErrorHandler(EngineKafkaProperties properties,
            @Qualifier("sandboxDeadLetterTemplate") KafkaTemplate<String, Object> deadLetterTemplate) {
        DeadLetterPublishingRecoverer parking = new DeadLetterPublishingRecoverer(deadLetterTemplate,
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
        handler.addNotRetryableExceptions(InvalidSandboxResultException.class);
        return handler;
    }

    /**
     * Container factory of the result listener.
     * @param consumerFactory the consumer of the result events
     * @param errorHandler retries and parks the records that fail
     * @param tenantValidator validates tenant context before listener processing
     * @return the container factory
     */
    @Bean(CONTAINER_FACTORY)
    public ConcurrentKafkaListenerContainerFactory<String, EventEnvelope<SandboxExecutionCompletedPayload>>
            sandboxResultContainerFactory(
            ConsumerFactory<String, EventEnvelope<SandboxExecutionCompletedPayload>> consumerFactory,
            DefaultErrorHandler errorHandler, SandboxTenantValidator tenantValidator) {
        ConcurrentKafkaListenerContainerFactory<String, EventEnvelope<SandboxExecutionCompletedPayload>> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(errorHandler);
        factory.setRecordInterceptor((record, consumer) -> {
            tenantValidator.validate(record);
            return record;
        });
        return factory;
    }
}
