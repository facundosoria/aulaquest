package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.BackOffHandler;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.BackOffExecution;

import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link KafkaConfig} (US-9476 T02 / T04): the shared handler (2 retries 1 s apart, then the DLT),
 * the dedicated {@code accounting.events} handler (exponential backoff for
 * transient database failures only) and the dead-letter recoverer, driven
 * through a real {@link DefaultErrorHandler} with a backoff handler that
 * records the intervals instead of sleeping.
 */
class KafkaConfigTest {

    private static final long SECOND = 1000L;

    private final KafkaConfig config = new KafkaConfig();
    private MessagingProperties properties;
    private final AtomicInteger recovered = new AtomicInteger();
    private final ConsumerRecordRecoverer countingRecoverer = (record, exception) -> recovered.incrementAndGet();

    @BeforeEach
    void setUp() {
        properties = new MessagingProperties();
    }

    /** Records every interval the handler asks to sleep, without sleeping. */
    private static final class RecordingBackOff implements BackOffHandler {
        private final List<Long> intervals = new ArrayList<>();

        @Override
        public void onNextBackOff(MessageListenerContainer container, Exception exception, long nextBackOff) {
            intervals.add(nextBackOff);
        }
    }

    /** Result of delivering one failing record until the handler gives up on it. */
    private record Outcome(int attempts, List<Long> intervals, int recoveries) {
    }

    private Outcome deliver(Function<BackOffHandler, DefaultErrorHandler> handlerFactory,
            IntFunction<Exception> failureOfAttempt) {
        RecordingBackOff sleeps = new RecordingBackOff();
        DefaultErrorHandler handler = handlerFactory.apply(sleeps);
        recovered.set(0);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("accounting.events", 0, 5L, "key", "value");
        Consumer<?, ?> consumer = mock(Consumer.class);
        MessageListenerContainer container = mock(MessageListenerContainer.class);
        int attempts = 0;
        while (recovered.get() == 0 && attempts < 40) {
            attempts++;
            try {
                handler.handleRemaining(failureOfAttempt.apply(attempts), List.of(record), consumer, container);
            } catch (RuntimeException inRetry) {
                // RecordInRetryException: the container seeks back and polls the same record again.
                assertThat(inRetry.getClass().getSimpleName()).isEqualTo("RecordInRetryException");
            }
        }
        return new Outcome(attempts, sleeps.intervals, recovered.get());
    }

    private static Exception listenerFailure(Throwable cause) {
        return new ListenerExecutionFailedException("listener failed", cause);
    }

    private Function<BackOffHandler, DefaultErrorHandler> shared() {
        return sleeps -> config.sharedErrorHandler(countingRecoverer, sleeps);
    }

    private Function<BackOffHandler, DefaultErrorHandler> accounting() {
        return sleeps -> config.accountingEventsErrorHandler(countingRecoverer,
                properties.getAccountingEventsRetry(), sleeps);
    }

    private static final List<Long> EXPONENTIAL = List.of(1 * SECOND, 2 * SECOND, 4 * SECOND, 8 * SECOND,
            16 * SECOND, 16 * SECOND, 16 * SECOND, 16 * SECOND, 16 * SECOND, 16 * SECOND, 16 * SECOND);

    @Test
    @DisplayName("shared handler: ack after handle, 2 retries 1 s apart, then the DLT (unchanged)")
    void sharedHandler_shouldKeepTwoFixedRetries() {
        DefaultErrorHandler bean = (DefaultErrorHandler) config.kafkaListenerErrorHandler(countingRecoverer);

        Outcome outcome = deliver(shared(), attempt -> listenerFailure(new IllegalStateException("business")));

        assertThat(bean.isAckAfterHandle()).isTrue();
        assertThat(outcome.intervals()).containsExactly(SECOND, SECOND);
        assertThat(outcome.attempts()).as("1 delivery + 2 retries").isEqualTo(3);
        assertThat(outcome.recoveries()).isEqualTo(1);
    }

    @Test
    @DisplayName("shared handler: a transient database error is NOT exponential on the shared handler")
    void sharedHandler_shouldNotApplyTheExponentialBackoff() {
        Outcome outcome = deliver(shared(), attempt -> listenerFailure(new QueryTimeoutException("slow")));

        assertThat(outcome.intervals()).containsExactly(SECOND, SECOND);
    }

    @Test
    @DisplayName("shared handler: MalformedEventException and default-fatal exceptions skip the retries")
    void sharedHandler_shouldNotRetryFatalExceptions() {
        Outcome malformed = deliver(shared(), attempt -> new MalformedEventException("bad json"));
        Outcome conversion = deliver(shared(), attempt -> listenerFailure(new MessageConversionException("bad")));

        assertThat(malformed.intervals()).isEmpty();
        assertThat(malformed.attempts()).isEqualTo(1);
        assertThat(malformed.recoveries()).isEqualTo(1);
        assertThat(conversion.intervals()).isEmpty();
        assertThat(conversion.recoveries()).isEqualTo(1);
    }

    @Test
    @DisplayName("accounting handler: CannotCreateTransactionException in a ListenerExecutionFailedException gets "
            + "1, 2, 4, 8 and then 16 x 7 s (11 retries), then the DLT")
    void accountingHandler_shouldBackOffExponentially_forATransientDatabaseFailure() {
        Outcome outcome = deliver(accounting(),
                attempt -> listenerFailure(new CannotCreateTransactionException("pool exhausted")));

        assertThat(outcome.intervals()).containsExactlyElementsOf(EXPONENTIAL);
        assertThat(outcome.intervals().stream().mapToLong(Long::longValue).sum()).as("127 s of sleep")
                .isEqualTo(127 * SECOND);
        assertThat(outcome.attempts()).as("1 delivery + 11 retries").isEqualTo(12);
        assertThat(outcome.recoveries()).isEqualTo(1);
    }

    @Test
    @DisplayName("accounting handler: a commit-time TransactionSystemException with a transient SQL cause is "
            + "exponential, a bare one keeps the fixed 2 x 1 s")
    void accountingHandler_shouldClassifyTransactionSystemExceptionByItsCause() {
        TransactionSystemException transientCommit = new TransactionSystemException("commit failed");
        transientCommit.initCause(new SQLTransientException("connection reset"));

        Outcome transientOutcome = deliver(accounting(), attempt -> listenerFailure(transientCommit));
        Outcome bare = deliver(accounting(),
                attempt -> listenerFailure(new TransactionSystemException("commit failed")));

        assertThat(transientOutcome.intervals()).containsExactlyElementsOf(EXPONENTIAL);
        assertThat(bare.intervals()).containsExactly(SECOND, SECOND);
        assertThat(bare.attempts()).isEqualTo(3);
    }

    @Test
    @DisplayName("accounting handler: every transient data-access class gets the exponential backoff")
    void accountingHandler_shouldBackOffExponentially_forEveryTransientClass() {
        List<Throwable> transientFailures = List.of(new QueryTimeoutException("slow"),
                new CannotAcquireLockException("lock"), new RecoverableDataAccessException("recover"),
                new DataAccessResourceFailureException("resource"),
                new CannotGetJdbcConnectionException("no connection"),
                new JpaSystemException(new RuntimeException("jpa", new SQLRecoverableException("gone"))),
                new RuntimeException("wrapper", new SQLTransientException("transient sql")));

        for (Throwable failure : transientFailures) {
            Outcome outcome = deliver(accounting(), attempt -> listenerFailure(failure));
            assertThat(outcome.intervals()).as(failure.getClass().getSimpleName()).hasSize(11);
        }
    }

    @Test
    @DisplayName("accounting handler: non-transient failures (business, missing organization) keep the fixed 2 x 1 s")
    void accountingHandler_shouldKeepTheFixedRetries_forNonTransientFailures() {
        for (Exception failure : List.of(new IllegalStateException("business"),
                new IllegalArgumentException("missing organization"))) {
            Outcome outcome = deliver(accounting(), attempt -> listenerFailure(failure));

            assertThat(outcome.intervals()).as(failure.getMessage()).containsExactly(SECOND, SECOND);
            assertThat(outcome.attempts()).isEqualTo(3);
            assertThat(outcome.recoveries()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("accounting handler: a transient cause deeper than 10 links is treated as non-transient")
    void accountingHandler_shouldNotSeeATransientCauseDeeperThanTen() {
        Throwable deep = new QueryTimeoutException("slow");
        for (int i = 0; i < 10; i++) {
            deep = new RuntimeException("wrapper " + i, deep);
        }
        Throwable near = new QueryTimeoutException("slow");
        for (int i = 0; i < 9; i++) {
            near = new RuntimeException("wrapper " + i, near);
        }
        Throwable deepFailure = deep;
        Throwable nearFailure = near;

        assertThat(deliver(accounting(), attempt -> listenerFailure(deepFailure)).intervals())
                .containsExactly(SECOND, SECOND);
        assertThat(deliver(accounting(), attempt -> listenerFailure(nearFailure)).intervals()).hasSize(11);
    }

    @Test
    @DisplayName("accounting handler: alternating transient causes still reach the recoverer "
            + "(resetStateOnExceptionChange=false)")
    void accountingHandler_shouldReachTheRecoverer_whenTheTransientCauseAlternates() {
        Outcome outcome = deliver(accounting(), attempt -> listenerFailure(attempt % 2 == 0
                ? new QueryTimeoutException("slow") : new CannotCreateTransactionException("pool exhausted")));

        assertThat(outcome.intervals()).containsExactlyElementsOf(EXPONENTIAL);
        assertThat(outcome.attempts()).isEqualTo(12);
        assertThat(outcome.recoveries()).as("published to the DLT once, not retried forever").isEqualTo(1);
    }

    @Test
    @DisplayName("accounting handler: Malformed and default-fatal exceptions are dead-lettered immediately")
    void accountingHandler_shouldNotRetryFatalExceptions() {
        Outcome malformed = deliver(accounting(), attempt -> listenerFailure(new MalformedEventException("bad")));
        Outcome classCast = deliver(accounting(), attempt -> listenerFailure(new ClassCastException("wrong")));

        assertThat(malformed.intervals()).isEmpty();
        assertThat(malformed.attempts()).isEqualTo(1);
        assertThat(classCast.intervals()).isEmpty();
        assertThat(classCast.attempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("accounting handler: it is a DefaultErrorHandler that sleeps one interval per attempt and acks "
            + "after handle")
    void accountingHandler_shouldBeADefaultErrorHandlerWithAckAfterHandle() {
        DefaultErrorHandler handler = config.accountingEventsErrorHandler(countingRecoverer,
                properties.getAccountingEventsRetry(), null);

        assertThat(handler).isInstanceOf(CommonErrorHandler.class);
        assertThat(handler.isAckAfterHandle()).isTrue();
        Outcome outcome = deliver(accounting(), attempt -> listenerFailure(new QueryTimeoutException("slow")));
        assertThat(outcome.intervals()).allSatisfy(interval ->
                assertThat(interval).isLessThanOrEqualTo(properties.getAccountingEventsRetry().getMaxInterval()
                        .toMillis()));
    }

    @Test
    @DisplayName("back off function: exponential for a transient failure with the configured values, null "
            + "(default fixed backoff) otherwise")
    void accountingEventsBackOff_shouldSelectTheBackOffByClassification() {
        MessagingProperties.AccountingEventsRetry retry = properties.getAccountingEventsRetry();
        retry.setInitialInterval(Duration.ofMillis(10));
        retry.setMultiplier(3.0);
        retry.setMaxInterval(Duration.ofMillis(50));
        retry.setMaxElapsed(Duration.ofMillis(100));

        BackOff selected = AccountingEventsBackOff.select(new QueryTimeoutException("slow"), retry);
        BackOffExecution execution = selected.start();
        List<Long> intervals = new ArrayList<>();
        for (long next = execution.nextBackOff(); next != BackOffExecution.STOP; next = execution.nextBackOff()) {
            intervals.add(next);
        }

        assertThat(intervals).as("10, 30, 50 (capped), 50 (elapsed 90 < 100), then stop").containsExactly(10L,
                30L, 50L, 50L);
        assertThat(AccountingEventsBackOff.select(new IllegalStateException("business"), retry)).isNull();
    }

    @Test
    @DisplayName("accounting events backoff: a lost optimistic-lock race is transient, so it is retried")
    void accountingEventsBackOff_shouldRetryAnOptimisticLockingFailure() {
        MessagingProperties.AccountingEventsRetry retry = new MessagingProperties.AccountingEventsRetry();

        assertThat(AccountingEventsBackOff.select(
                new org.springframework.orm.ObjectOptimisticLockingFailureException("GoalEntity", 7L), retry))
                .isNotNull();
        assertThat(AccountingEventsBackOff.select(new IllegalArgumentException("not transient"), retry)).isNull();
    }

    @Test
    @DisplayName("dead-letter recoverer: publishes to <topic>.DLT and counts once after the publish")
    void deadLetterRecoverer_shouldPublishToTheDltAndCount() {
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        @SuppressWarnings("unchecked")
        ProducerFactory<String, String> producerFactory = mock(ProducerFactory.class);
        when(producerFactory.getConfigurationProperties()).thenReturn(java.util.Map.of());
        when(kafkaTemplate.getProducerFactory()).thenReturn(producerFactory);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        KafkaDeadLetterMetrics metrics = new KafkaDeadLetterMetrics(registry, properties);
        ConsumerRecordRecoverer recoverer = config.deadLetterRecoverer(kafkaTemplate, metrics);

        recoverer.accept(new ConsumerRecord<>("accounting.events", 0, 5L, "key", "value"),
                new MalformedEventException("bad"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(sent.capture());
        assertThat(sent.getValue().topic()).isEqualTo("accounting.events.DLT");
        assertThat(registry.get("market.kafka.dead_letters").tag("topic", "accounting.events")
                .tag("reason", "MALFORMED").counter().count()).isEqualTo(1.0);
    }
}
