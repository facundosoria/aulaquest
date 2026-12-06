package com.utn.tpi.roadmap.events;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.backoff.FixedBackOff;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * contratos-kafka v3 (§7 y §8): el contexto levanta la factoría del
 * consumidor para texto plano (grupo propio, earliest, sin auto-commit,
 * {@code StringDeserializer}, ack manual), con reintentos fijos y DLT por
 * dominio origen.
 */
@SpringBootTest(properties = {"app.kafka.enabled=true",
        "spring.kafka.consumer.group-id=tema-10-roadmap-service-group",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.kafka.listener.auto-startup=false"})
class KafkaConsumerConfigTest {

    /** Productor simulado: sin broker, el catálogo no debe bloquear el arranque. */
    @MockitoBean
    private KafkaTemplate<Object, Object> kafkaTemplate;

    /** Factoría del consumidor de texto plano. */
    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    /** Contenedores de los listeners. */
    @Autowired
    private ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory;

    /** Propiedades bindeadas por Boot. */
    @Autowired
    private KafkaProperties kafkaProperties;

    /**
     * La factoría mapea grupo, offset y deserializadores de texto plano.
     */
    @Test
    void consumerFactoryMapsProperties() {
        Map<String, Object> configs = ((DefaultKafkaConsumerFactory<String, String>) consumerFactory)
                .getConfigurationProperties();

        assertEquals("tema-10-roadmap-service-group", configs.get(ConsumerConfig.GROUP_ID_CONFIG));
        assertEquals("earliest", configs.get(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG));
        assertEquals(StringDeserializer.class, configs.get(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG));
        assertEquals(StringDeserializer.class, configs.get(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG));
        assertEquals(Boolean.FALSE, kafkaProperties.getConsumer().getEnableAutoCommit());
    }

    /**
     * La factoría de contenedores confirma en modo manual.
     */
    @Test
    void containerFactoryUsesManualAck() {
        assertNotNull(kafkaListenerContainerFactory);
        assertNotNull(kafkaListenerContainerFactory.getConsumerFactory());
        assertEquals(ContainerProperties.AckMode.MANUAL,
                kafkaListenerContainerFactory.getContainerProperties().getAckMode());
    }

    /**
     * Tres reintentos cada 2000 ms antes de la DLT (contratos-kafka v3, §8).
     */
    @Test
    void backOffRetriesThreeTimesEveryTwoSeconds() {
        FixedBackOff backOff = KafkaConsumerConfig.backOff();

        assertEquals(2_000L, backOff.getInterval());
        assertEquals(3L, backOff.getMaxAttempts());
    }

    /**
     * La DLT espeja el topic origen con el sufijo del dominio.
     */
    @Test
    void deadLetterGoesToSourceDomainDlt() {
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>("challenges.events", 2, 0, "key", "value");

        TopicPartition destination = KafkaConsumerConfig.deadLetterPartition(record);

        assertEquals("challenges.events.DLT", destination.topic());
        assertEquals(-1, destination.partition());
    }
}
