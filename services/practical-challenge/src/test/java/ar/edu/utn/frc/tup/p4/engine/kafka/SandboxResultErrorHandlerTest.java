package ar.edu.utn.frc.tup.p4.engine.kafka;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The error policy of the sandbox result listener: transient failures are retried a bounded number of
 * times and then parked, an unreadable result is parked at once, and nothing, not even a broken
 * dead-letter topic, may keep the partition blocked on the same record.
 */
class SandboxResultErrorHandlerTest {

    private static final int RETRIES = 2;

    private KafkaTemplate<String, Object> deadLetters;

    private DefaultErrorHandler handler;

    private final Consumer<?, ?> consumer = mock(Consumer.class);

    private final MessageListenerContainer container = mock(MessageListenerContainer.class);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void buildsTheHandler() {
        deadLetters = mock(KafkaTemplate.class);
        when(deadLetters.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
        EngineKafkaProperties properties = new EngineKafkaProperties();
        properties.setRetries(RETRIES);
        properties.setRetryIntervalMs(0);
        properties.setDeadLetterTopic("sandbox.events.DLT");
        handler = new SandboxKafkaConfiguration().sandboxResultErrorHandler(properties, deadLetters);
    }

    @Test
    void aTransientFailureIsRetriedTheConfiguredTimesAndThenParkedOnTheDeadLetterTopic() {
        ConsumerRecord<String, Object> record = record(7);
        RuntimeException transientFailure = new SandboxResultUnavailableException("gateway down");

        for (int attempt = 1; attempt <= RETRIES; attempt++) {
            assertThat(handler.handleOne(transientFailure, record, consumer, container))
                    .as("attempt %d is retried", attempt).isFalse();
        }
        verify(deadLetters, never()).send(any(ProducerRecord.class));

        assertThat(handler.handleOne(transientFailure, record, consumer, container)).isTrue();

        verify(deadLetters, times(1)).send(parkedRecord());
    }

    @Test
    void anUnreadableResultIsParkedAtOnceWithoutBurningRetries() {
        ConsumerRecord<String, Object> record = record(8);

        boolean recovered = handler.handleOne(new InvalidSandboxResultException("not a result"),
                record, consumer, container);

        assertThat(recovered).isTrue();
        verify(deadLetters, times(1)).send(parkedRecord());
    }

    @Test
    void aBrokenDeadLetterTopicStillReleasesThePartition() {
        when(deadLetters.send(any(ProducerRecord.class))).thenThrow(new IllegalStateException("DLT unreachable"));
        ConsumerRecord<String, Object> record = record(9);

        boolean recovered = handler.handleOne(new InvalidSandboxResultException("not a result"),
                record, consumer, container);

        assertThat(recovered).isTrue();
    }

    @Test
    void aSlowFailingParkInTheFutureAlsoDoesNotBlockTheRecord() {
        CompletableFuture<Object> failed = new CompletableFuture<>();
        failed.completeExceptionally(new IllegalStateException("broker rejected the parked record"));
        when(deadLetters.send(any(ProducerRecord.class))).thenAnswer(call -> failed);

        boolean recovered = handler.handleOne(new InvalidSandboxResultException("not a result"),
                record(10), consumer, container);

        assertThat(recovered).isTrue();
    }

    @SuppressWarnings("unchecked")
    private static ProducerRecord<String, Object> parkedRecord() {
        return argThat(sent -> sent != null
                && "sandbox.events.DLT".equals(sent.topic()));
    }

    private static ConsumerRecord<String, Object> record(long offset) {
        return new ConsumerRecord<>("sandbox.events", 0, offset, "execution-1", "payload");
    }
}
