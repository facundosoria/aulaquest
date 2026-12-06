package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.exceptions.DeadLetterPublishException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KafkaDeadLetterPublisherTest {

    private static final long SEND_TIMEOUT_MS = 50L;

    @Mock
    private KafkaTemplate<String, String> stringKafkaTemplate;

    @Captor
    private ArgumentCaptor<ProducerRecord<String, String>> recordCaptor;

    private KafkaDeadLetterPublisher deadLetterPublisher;

    @BeforeEach
    void setUp() {
        deadLetterPublisher = new KafkaDeadLetterPublisher(stringKafkaTemplate, SEND_TIMEOUT_MS);
        CompletableFuture<SendResult<String, String>> acked = CompletableFuture.completedFuture(null);
        lenient().when(stringKafkaTemplate.send(any(ProducerRecord.class))).thenReturn(acked);
    }

    @Test
    @DisplayName("A malformed record is sent to <sourceTopic>.DLT keeping the original key and value")
    void publish_malformedRecord_sendsToDltTopicWithOriginalKeyAndValue() {
        // WHEN
        deadLetterPublisher.publish("challenges.events", "alu-9843", "{ not a json }", "malformed envelope");

        // THEN
        verify(stringKafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> sent = recordCaptor.getValue();
        assertThat(sent.topic()).isEqualTo("challenges.events.DLT");
        assertThat(sent.key()).isEqualTo("alu-9843");
        assertThat(sent.value()).isEqualTo("{ not a json }");
    }

    @Test
    @DisplayName("The DLT record carries the original topic and the rejection reason as headers")
    void publish_malformedRecord_addsOriginalTopicAndReasonHeaders() {
        // WHEN
        deadLetterPublisher.publish("courses.events", "cur-1", "{}", "envelope without eventId/eventType");

        // THEN
        verify(stringKafkaTemplate).send(recordCaptor.capture());
        ProducerRecord<String, String> sent = recordCaptor.getValue();

        Header originalTopicHeader = sent.headers().lastHeader("x-dlt-original-topic");
        Header reasonHeader = sent.headers().lastHeader("x-dlt-reason");

        assertThat(originalTopicHeader).isNotNull();
        assertThat(new String(originalTopicHeader.value(), StandardCharsets.UTF_8)).isEqualTo("courses.events");
        assertThat(reasonHeader).isNotNull();
        assertThat(new String(reasonHeader.value(), StandardCharsets.UTF_8))
                .isEqualTo("envelope without eventId/eventType");
    }

    @Test
    @DisplayName("A null key is preserved, not replaced with a placeholder")
    void publish_nullKey_isPreserved() {
        // WHEN
        deadLetterPublisher.publish("challenges.events", null, "{ not a json }", "malformed envelope");

        // THEN
        verify(stringKafkaTemplate).send(recordCaptor.capture());
        assertThat(recordCaptor.getValue().key()).isNull();
    }

    @Test
    @DisplayName("A failed send throws, so the consumer does not commit the offset")
    void publish_failedSend_throwsDeadLetterPublishException() {
        // GIVEN
        CompletableFuture<SendResult<String, String>> failed =
                CompletableFuture.failedFuture(new IllegalStateException("broker down"));
        when(stringKafkaTemplate.send(any(ProducerRecord.class))).thenReturn(failed);

        // WHEN / THEN
        assertThatThrownBy(() -> deadLetterPublisher.publish("challenges.events", "k", "{}", "motivo"))
                .isInstanceOf(DeadLetterPublishException.class)
                .hasMessageContaining("challenges.events.DLT")
                .hasCauseInstanceOf(ExecutionException.class);
    }

    @Test
    @DisplayName("A send without ack within the timeout throws, so the consumer does not commit the offset")
    void publish_noAckWithinTimeout_throwsDeadLetterPublishException() {
        // GIVEN
        CompletableFuture<SendResult<String, String>> neverAcked = new CompletableFuture<>();
        when(stringKafkaTemplate.send(any(ProducerRecord.class))).thenReturn(neverAcked);

        // WHEN / THEN
        assertThatThrownBy(() -> deadLetterPublisher.publish("courses.events", "k", "{}", "motivo"))
                .isInstanceOf(DeadLetterPublishException.class)
                .hasCauseInstanceOf(TimeoutException.class);
    }

    @Test
    @DisplayName("A null value is preserved, not replaced with a placeholder")
    void publish_nullValue_isPreserved() {
        // WHEN
        deadLetterPublisher.publish("challenges.events", "k", null, "motivo");

        // THEN
        verify(stringKafkaTemplate).send(recordCaptor.capture());
        assertThat(recordCaptor.getValue().value()).isNull();
    }

    @Test
    @DisplayName("An empty reason still travels as a reason header")
    void publish_emptyReason_stillAddsReasonHeader() {
        // WHEN
        deadLetterPublisher.publish("challenges.events", "k", "{}", "");

        // THEN
        verify(stringKafkaTemplate).send(recordCaptor.capture());
        Header reasonHeader = recordCaptor.getValue().headers().lastHeader("x-dlt-reason");
        assertThat(reasonHeader).isNotNull();
        assertThat(new String(reasonHeader.value(), StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    @DisplayName("An interrupted wait restores the interrupt flag and throws")
    void publish_interruptedWhileWaiting_restoresFlagAndThrows() {
        // GIVEN
        CompletableFuture<SendResult<String, String>> interrupted = new CompletableFuture<>() {
            @Override
            public SendResult<String, String> get(long timeout, TimeUnit unit)
                    throws InterruptedException {
                throw new InterruptedException("interrupted");
            }
        };
        when(stringKafkaTemplate.send(any(ProducerRecord.class))).thenReturn(interrupted);

        try {
            // WHEN / THEN
            assertThatThrownBy(() -> deadLetterPublisher.publish("challenges.events", "k", "{}", "motivo"))
                    .isInstanceOf(DeadLetterPublishException.class)
                    .hasCauseInstanceOf(InterruptedException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }
}
