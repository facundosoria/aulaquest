package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.error.MissingEventOrganizationException;
import ar.edu.utn.frc.tup.p4.shared.error.RetryableContentEventException;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.boot.kafka.autoconfigure.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

/** Unit tests for {@link PracticalContentConsumerConfig}. */
class PracticalContentConsumerConfigTest {

    private final PracticalContentConsumerConfig config = new PracticalContentConsumerConfig();

    @SuppressWarnings("unchecked")
    private final ConcurrentKafkaListenerContainerFactoryConfigurer configurer =
            mock(ConcurrentKafkaListenerContainerFactoryConfigurer.class);

    @SuppressWarnings("unchecked")
    private final ConsumerFactory<Object, Object> consumerFactory = mock(ConsumerFactory.class);

    @Test
    void defaultFactoryFailsClosedOnUnrecoverableError() {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory =
                config.kafkaListenerContainerFactory(configurer, consumerFactory);
        DefaultErrorHandler handler = (DefaultErrorHandler) ReflectionTestUtils.getField(factory, "commonErrorHandler");
        ConsumerRecord<Object, Object> record = new ConsumerRecord<>("other.events", 0, 1L, "k", "v");

        assertThat(handler).isNotNull();
        // FixedBackOff has 3 retries; with remaining attempts exhausted, handleRemaining invokes the recoverer.
        ListenerExecutionFailedException failure = new ListenerExecutionFailedException("boom",
                new IllegalArgumentException("bad"));
        Consumer<?, ?> consumer = mock(Consumer.class);
        MessageListenerContainer container = mock(MessageListenerContainer.class);
        for (int i = 0; i < 3; i++) {
            deliverExpectingRetry(handler, failure, record, consumer, container);
        }
        assertThatThrownBy(() -> handler.handleRemaining(failure, List.of(record), consumer, container))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void practicalContentFactoryParksUnprocessableMissingOrgAndExhaustedContentEvents() {
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        SimpleMeterRegistry meters = new SimpleMeterRegistry();

        ConcurrentKafkaListenerContainerFactory<Object, Object> factory =
                config.practicalContentListenerFactory(configurer, consumerFactory, template, meters, 0L);

        assertThat(factory.getContainerProperties().getKafkaConsumerProperties()
                .getProperty(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG)).isEqualTo("600000");

        CommonErrorHandler handler = (CommonErrorHandler) ReflectionTestUtils.getField(factory, "commonErrorHandler");
        Consumer<?, ?> consumer = mock(Consumer.class);
        MessageListenerContainer container = mock(MessageListenerContainer.class);
        ConsumerRecord<Object, Object> record = new ConsumerRecord<>("challenges.events", 0, 5L, "k", "v");

        handler.handleRemaining(new ListenerExecutionFailedException("bad",
                new UnprocessableChallengeEventException("bad")), List.of(record), consumer, container);
        assertThat(meters.counter("challenge.events.parked", "reason", "unprocessable").count()).isEqualTo(1.0);

        // RetryableContentEventException with maxAttempts = 0 parks on the first failure.
        handler.handleRemaining(new ListenerExecutionFailedException("retryable",
                new RetryableContentEventException(new IllegalStateException("temp"))),
                List.of(record), consumer, container);
        assertThat(meters.counter("challenge.events.parked", "reason", "retries-exhausted").count()).isEqualTo(1.0);

        // MissingEventOrganizationException retries 3 times then parks on the 4th delivery.
        ListenerExecutionFailedException missingOrg = new ListenerExecutionFailedException("missing org",
                new MissingEventOrganizationException("missing org"));
        for (int i = 0; i < 3; i++) {
            deliverExpectingRetry(handler, missingOrg, record, consumer, container);
        }
        handler.handleRemaining(missingOrg, List.of(record), consumer, container);
        assertThat(meters.counter("challenge.events.parked", "reason", "missing-organization").count())
                .isEqualTo(1.0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void accountingEventFactoryParksMissingOrganizationAndExhaustedFailures() {
        KafkaTemplate<String, String> template = mock(KafkaTemplate.class);
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        ConcurrentKafkaListenerContainerFactory<Object, Object> factory =
                config.accountingEventListenerFactory(configurer, consumerFactory, template);
        CommonErrorHandler handler = (CommonErrorHandler) ReflectionTestUtils.getField(factory, "commonErrorHandler");
        Consumer<?, ?> consumer = mock(Consumer.class);
        MessageListenerContainer container = mock(MessageListenerContainer.class);
        ConsumerRecord<Object, Object> record = new ConsumerRecord<>("accounting.events", 0, 2L, "k", "v");

        ListenerExecutionFailedException missingOrg = new ListenerExecutionFailedException("missing org",
                new MissingEventOrganizationException("missing org"));
        for (int i = 0; i < 3; i++) {
            deliverExpectingRetry(handler, missingOrg, record, consumer, container);
        }
        handler.handleRemaining(missingOrg, List.of(record), consumer, container);
        verify(template, times(1)).send(any(ProducerRecord.class));

        // Retries are bounded: a transient failure that never recovers is parked, not retried forever.
        ListenerExecutionFailedException other = new ListenerExecutionFailedException("db down",
                new IllegalStateException("db down"));
        ConsumerRecord<Object, Object> otherRecord = new ConsumerRecord<>("accounting.events", 0, 3L, "k", "v");
        for (int i = 0; i < 3; i++) {
            deliverExpectingRetry(handler, other, otherRecord, consumer, container);
        }
        handler.handleRemaining(other, List.of(otherRecord), consumer, container);
        verify(template, times(2)).send(any(ProducerRecord.class));
    }

    private static void deliverExpectingRetry(CommonErrorHandler handler, Exception failure,
            ConsumerRecord<Object, Object> record, Consumer<?, ?> consumer, MessageListenerContainer container) {
        assertThatThrownBy(() -> handler.handleRemaining(failure, List.of(record), consumer, container))
                .isInstanceOf(RuntimeException.class);
    }
}
