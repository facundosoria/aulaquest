package com.utn.tpi.roadmap.events;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** La evidencia original de conflictos debe llegar a DLT antes de confirmar recuperación. */
class ResultConflictRecoveryTest {

    @Test
    @SuppressWarnings("unchecked")
    void successfulDltPublicationPreservesOriginalEvidence() {
        KafkaTemplate<Object, Object> template = mock(KafkaTemplate.class);
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        var handler = new KafkaConsumerConfig().kafkaErrorHandler(template);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("challenges.events", 0, 1,
                "student", "original restricted result");
        boolean recovered = handler.handleOne(new NonRetryableEventException("contradictory result"),
                record, mock(Consumer.class), mock(MessageListenerContainer.class));
        assertThat(recovered).isTrue();
        ArgumentCaptor<ProducerRecord<Object, Object>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(template).send(sent.capture());
        assertThat(sent.getValue().topic()).isEqualTo("challenges.events.DLT");
        assertThat(sent.getValue().key()).isEqualTo("student");
        assertThat(sent.getValue().value()).isEqualTo("original restricted result");
        assertThat(sent.getValue().headers()).isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"challenges.events", "isolated.result-events"})
    @SuppressWarnings("unchecked")
    void failedDltPublicationDoesNotRecoverRecord(String resultsTopic) {
        KafkaTemplate<Object, Object> template = mock(KafkaTemplate.class);
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("DLT unavailable")));
        var handler = new KafkaConsumerConfig().kafkaErrorHandler(template);
        ConsumerRecord<String, String> record = new ConsumerRecord<>(resultsTopic, 0, 1,
                "student", "original restricted result");
        boolean recovered = handler.handleOne(new NonRetryableEventException("contradictory result"),
                record, mock(Consumer.class), mock(MessageListenerContainer.class));
        assertThat(recovered).isFalse();
        verify(template).send(any(ProducerRecord.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"courses.events", "accounting.events", "administration.events"})
    @SuppressWarnings("unchecked")
    void otherDomainsRetainFailClosedRecoveryByDefault(String topic) {
        KafkaTemplate<Object, Object> template = mock(KafkaTemplate.class);
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("DLT unavailable")));
        var handler = new KafkaConsumerConfig().kafkaErrorHandler(template);
        ConsumerRecord<String, String> record = new ConsumerRecord<>(topic, 0, 1, "student", "original event");
        boolean recovered = handler.handleOne(new NonRetryableEventException("invalid event"),
                record, mock(Consumer.class), mock(MessageListenerContainer.class));
        assertThat(recovered).isFalse();
        verify(template).send(any(ProducerRecord.class));
    }
}
