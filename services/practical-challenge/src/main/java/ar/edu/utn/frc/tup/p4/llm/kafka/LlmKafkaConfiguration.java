package ar.edu.utn.frc.tup.p4.llm.kafka;

import ar.edu.utn.frc.tup.p4.llm.LlmKafkaProperties;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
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
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

/** Kafka clients dedicated to the plain-JSON llm.events contract. */
@Configuration
@ConditionalOnProperty(prefix = "app.llm.kafka", name = "enabled", havingValue = "true")
public class LlmKafkaConfiguration {

    /** LLM producer template bean name. */
    public static final String TEMPLATE_BEAN = "llmKafkaTemplate";
    /** LLM producer factory bean name. */
    public static final String PRODUCER_FACTORY_BEAN = "llmKafkaProducerFactory";
    /** LLM listener factory bean name. */
    public static final String LISTENER_FACTORY_BEAN = "llmKafkaListenerContainerFactory";

    /**
     * Creates a managed String/String producer factory without Java type headers.
     * @param kafkaProperties shared broker connection properties
     * @return LLM producer factory
     */
    @Bean(value = PRODUCER_FACTORY_BEAN, defaultCandidate = false)
    DefaultKafkaProducerFactory<String, String> llmKafkaProducerFactory(KafkaProperties kafkaProperties) {
        Map<String, Object> values = new HashMap<>(kafkaProperties.buildProducerProperties());
        values.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        values.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        values.put(ProducerConfig.ACKS_CONFIG, "all");
        return new DefaultKafkaProducerFactory<>(values);
    }

    /**
     * Creates the LLM Kafka template from its context-managed factory.
     * @param producerFactory the context-managed LLM producer factory
     * @return LLM Kafka template
     */
    @Bean(TEMPLATE_BEAN)
    KafkaTemplate<String, String> llmKafkaTemplate(
            @Qualifier(PRODUCER_FACTORY_BEAN) DefaultKafkaProducerFactory<String, String> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }

    /**
     * Creates the manual-ack String consumer used for mixed event types.
     * @param kafkaProperties shared broker connection properties
     * @param llmKafkaTemplate producer used to recover exhausted records
     * @param llmProperties retry and dead-letter settings
     * @return listener container factory
     */
    @Bean(LISTENER_FACTORY_BEAN)
    ConcurrentKafkaListenerContainerFactory<String, String> llmKafkaListenerContainerFactory(
            KafkaProperties kafkaProperties,
            @Qualifier(TEMPLATE_BEAN) KafkaTemplate<String, String> llmKafkaTemplate,
            LlmKafkaProperties llmProperties) {
        Map<String, Object> values = new HashMap<>(kafkaProperties.buildConsumerProperties());
        values.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        values.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        values.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        ConsumerFactory<String, String> consumerFactory = new DefaultKafkaConsumerFactory<>(values);
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                llmKafkaTemplate, (record, failure) ->
                        new TopicPartition(llmProperties.deadLetterTopic(), record.partition()));
        factory.setCommonErrorHandler(new DefaultErrorHandler(recoverer,
                new FixedBackOff(llmProperties.consumerRetryBackoff().toMillis(),
                        llmProperties.consumerMaxAttempts() - 1L)));
        return factory;
    }
}
