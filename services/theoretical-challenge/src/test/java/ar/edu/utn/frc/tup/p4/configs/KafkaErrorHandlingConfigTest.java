package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.SendResult;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** HU112 - The error handler preserves a failed event's source topic and partition in the dead-letter destination. */
class KafkaErrorHandlingConfigTest {

    @Test
    @DisplayName("HU112: a failed event is routed to its source topic dead-letter partition")
    void routesFailedRecordToTheSourceDeadLetterTopic() {
        final ConsumerRecord<String, String> record = new ConsumerRecord<>("courses.events", 2, 17L, "key", "{}");

        final TopicPartition destination = KafkaErrorHandlingConfig.deadLetterDestination(record);

        assertEquals("courses.events.DLT", destination.topic());
        assertEquals(2, destination.partition());
    }

    @Test
    @DisplayName("Auditoria Kafka: un evento propio ilegible va a la DLT al primer fallo, con su key y sin stacktrace")
    @SuppressWarnings("unchecked")
    void anUnreadableEventIsDeadLetteredWithoutRetriesOrExceptionDetails() {
        final KafkaTemplate<String, String> template = template();
        final DefaultErrorHandler handler = new KafkaErrorHandlingConfig().kafkaErrorHandler(template);
        final ConsumerRecord<String, String> record = new ConsumerRecord<>("challenges.events", 1, 5L, "key", "{}");

        final boolean recovered = handler.handleOne(failure(new InvalidEventException("sin id_attempt")), record,
                mock(Consumer.class), mock(MessageListenerContainer.class));

        assertThat(recovered).isTrue();
        final ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(template).send(sent.capture());
        assertThat(sent.getValue().topic()).isEqualTo("challenges.events.DLT");
        assertThat(sent.getValue().key()).isEqualTo("key");
        assertThat(Arrays.stream(sent.getValue().headers().toArray()).map(Header::key))
                .contains(KafkaHeaders.DLT_EXCEPTION_FQCN)
                .doesNotContain(KafkaHeaders.DLT_EXCEPTION_STACKTRACE, KafkaHeaders.DLT_EXCEPTION_MESSAGE);
    }

    @Test
    @DisplayName("Auditoria Kafka: una falla transitoria se reintenta antes de ir a la DLT")
    @SuppressWarnings("unchecked")
    void aTransientFailureIsRetriedFirst() {
        final KafkaTemplate<String, String> template = template();
        final DefaultErrorHandler handler = new KafkaErrorHandlingConfig().kafkaErrorHandler(template);
        final ConsumerRecord<String, String> record = new ConsumerRecord<>("challenges.events", 1, 5L, "key", "{}");

        final boolean recovered = handler.handleOne(failure(new IllegalStateException("base caida")), record,
                mock(Consumer.class), mock(MessageListenerContainer.class));

        assertThat(recovered).isFalse();
        verify(template, never()).send(any(ProducerRecord.class));
    }

    @SuppressWarnings("unchecked")
    private static KafkaTemplate<String, String> template() {
        final KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        final ProducerFactory<String, String> factory = mock(ProducerFactory.class);
        when(template.getProducerFactory()).thenReturn(factory);
        when(factory.getConfigurationProperties()).thenReturn(Map.of());
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        return template;
    }

    /** Spring envuelve lo que lanza el listener; el error handler clasifica por la causa. */
    private static ListenerExecutionFailedException failure(final RuntimeException cause) {
        return new ListenerExecutionFailedException("listener failed", cause);
    }
}
