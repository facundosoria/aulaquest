package com.utn.tpi.roadmap.events;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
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
 * Consumidor Kafka según contratos-kafka v3 (§7 y §8): texto JSON plano con
 * {@code StringDeserializer} (sin deserializadores propietarios), ack manual,
 * 3 reintentos con intervalo fijo de 2000 ms y derivación a la DLT del
 * dominio origen ({@code <topico>.DLT}) cuando se agotan. {@link NonRetryableEventException}
 * (envelope malformado, {@code eventVersion} inválido, negocio no reintentable)
 * va directo a la DLT sin reintentos. El resto (BD caída, timeout) reintenta
 * antes de darse por vencido. Expone las factorías del consumidor para texto.
 */
@Configuration
@EnableKafka
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class KafkaConsumerConfig {

    /** Interval between retries under the Kafka contract. */
    private static final long RETRY_INTERVAL_MS = 2_000L;

    /** In-memory retry count before sending a message to the DLT. */
    private static final long MAX_RETRIES = 3L;

    /** Suffix used for the source topic's dead-letter topic. */
    private static final String DLT_SUFFIX = ".DLT";

    /** Negative partition: the producer picks it from the record key. */
    private static final int ANY_PARTITION = -1;

    /**
     * Provides the policy that resolves the organization of each event.
     * @return the organization policy
     */
    @Bean
    public OrganizationEventPolicy organizationEventPolicy() {
        return new OrganizationEventPolicy();
    }

    /**
     * Validates event organization metadata and binds it for listener work.
     * @param policy event organization policy
     * @return Kafka record interceptor
     */
    @Bean
    public OrganizationEventRecordInterceptor organizationEventRecordInterceptor(OrganizationEventPolicy policy) {
        return new OrganizationEventRecordInterceptor(policy);
    }

    /**
     * Clasifica los errores del listener: lo no reintentable va a la DLT del
     * dominio origen sin reintentos; lo demás reintenta 3 veces cada 2 s.
     * @param kafkaTemplate para publicar en las DLT
     * @return el manejador de errores del contenedor de listeners
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> deadLetterPartition(record));
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff());
        handler.addNotRetryableExceptions(NonRetryableEventException.class);
        return handler;
    }

    /**
     * Factoría del consumidor para texto plano (contratos-kafka v3, §7):
     * grupo, offset y deserializadores salen de {@code spring.kafka.*}, sin
     * constantes de código.
     * @param properties propiedades ya bindeadas por Boot
     * @return la factoría del consumidor
     */
    @Bean
    public ConsumerFactory<String, String> kafkaConsumerFactory(KafkaProperties properties) {
        return new DefaultKafkaConsumerFactory<>(properties.buildConsumerProperties());
    }

    /**
     * Contenedores de los listeners con ack manual (contratos-kafka v3, §7),
     * el manejo de errores de este mismo config y la concurrencia de
     * propiedades.
     * @param kafkaConsumerFactory factoría de texto plano
     * @param kafkaErrorHandler reintentos y DLT
     * @param properties propiedades ya bindeadas por Boot
     * @param organizationEventRecordInterceptor validates and binds the event organization
     * @return la factoría de contenedores
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> kafkaConsumerFactory,
            DefaultErrorHandler kafkaErrorHandler, KafkaProperties properties,
            OrganizationEventRecordInterceptor organizationEventRecordInterceptor) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(kafkaConsumerFactory);
        factory.setCommonErrorHandler(kafkaErrorHandler);
        factory.setRecordInterceptor(organizationEventRecordInterceptor);
        ContainerProperties.AckMode ackMode = properties.getListener().getAckMode();
        factory.getContainerProperties().setAckMode(ackMode != null ? ackMode : ContainerProperties.AckMode.MANUAL);
        Integer concurrency = properties.getListener().getConcurrency();
        if (concurrency != null) {
            factory.setConcurrency(concurrency);
        }
        return factory;
    }

    /**
     * Destino de la DLT para un registro: el topic origen más el sufijo
     * (contratos-kafka v3, §3). La partición la elige Kafka por la key: copiar
     * la de origen fallaría si la DLT tuviera menos particiones que el topic.
     * @param record registro que agota los reintentos
     * @return la DLT del dominio origen, sin partición fija
     */
    static TopicPartition deadLetterPartition(ConsumerRecord<?, ?> record) {
        return new TopicPartition(record.topic() + DLT_SUFFIX, ANY_PARTITION);
    }

    /**
     * Backoff fijo de 2000 ms con 3 reintentos (contratos-kafka v3, §8).
     * @return el backoff del error handler
     */
    static FixedBackOff backOff() {
        return new FixedBackOff(RETRY_INTERVAL_MS, MAX_RETRIES);
    }
}
