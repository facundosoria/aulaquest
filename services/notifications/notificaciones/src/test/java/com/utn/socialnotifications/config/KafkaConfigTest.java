package com.utn.socialnotifications.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.notifications.dlt.DeadLetterAuditService;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;

class KafkaConfigTest {

    /** Nothing listens here, which is what a broker that is down or unreachable looks like. */
    private static final String UNREACHABLE_BROKER = "localhost:1";

    @Test
    void producerCarriesTheLimitsThatKeepASendFromBlocking() {
        ProducerFactory<String, String> factory = new KafkaConfig().producerFactory(UNREACHABLE_BROKER, 1500L, 4000, 9000);

        Map<String, Object> properties = ((DefaultKafkaProducerFactory<String, String>) factory)
                .getConfigurationProperties();
        assertEquals(1500L, properties.get(ProducerConfig.MAX_BLOCK_MS_CONFIG));
        assertEquals(4000, properties.get(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG));
        assertEquals(9000, properties.get(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG));
    }

    @Test
    void aSendToABrokerThatCannotBeReachedGivesUpAtTheLimitInsteadOfWaitingAMinute() {
        KafkaTemplate<String, String> template = new KafkaTemplate<>(
                new KafkaConfig().producerFactory(UNREACHABLE_BROKER, 1000L, 3000, 6000));

        long started = System.nanoTime();
        assertThrows(RuntimeException.class, () -> template.send("topic.that.is.not.there", "key", "value"));

        Duration waited = Duration.ofNanos(System.nanoTime() - started);
        assertTrue(waited.toMillis() < 5_000, "the send blocked for " + waited.toMillis() + " ms");
    }

    @Test
    void listenerFactoryLeavesJsonAsRawString() throws Exception {
        KafkaConfig config = new KafkaConfig();
        DefaultKafkaConsumerFactory<String, String> consumerFactory = new DefaultKafkaConsumerFactory<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9094",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));

        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                config.kafkaListenerContainerFactory(consumerFactory, new DefaultErrorHandler());

        Field converter = AbstractKafkaListenerContainerFactory.class.getDeclaredField("recordMessageConverter");
        converter.setAccessible(true);
        assertNull(converter.get(factory));
    }

    @Test
    @SuppressWarnings("unchecked")
    void anEventWithoutOrganizationGoesStraightToTheDeadLetterTopic() {
        DefaultErrorHandler handler = new KafkaConfig().kafkaErrorHandler(Mockito.mock(KafkaTemplate.class),
                Mockito.mock(DeadLetterTopicResolver.class), null);

        // false = not retryable: the record is recovered (dead-lettered) on the first failure.
        assertEquals(Boolean.FALSE, handler.removeClassification(MissingEventOrganizationException.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void whatTheAuditCallsFatalIsExactlyWhatTheHandlerDoesNotRetry() {
        DefaultErrorHandler handler = new KafkaConfig().kafkaErrorHandler(Mockito.mock(KafkaTemplate.class),
                Mockito.mock(DeadLetterTopicResolver.class), null);

        for (Class<? extends Exception> fatal : DeadLetterAuditService.FATAL_EXCEPTIONS) {
            assertEquals(Boolean.FALSE, handler.removeClassification(fatal), fatal.getSimpleName());
        }
    }
}
