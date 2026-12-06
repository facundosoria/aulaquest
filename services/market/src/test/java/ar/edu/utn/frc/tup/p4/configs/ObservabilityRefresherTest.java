package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.lang.reflect.Method;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link ObservabilityRefresher}: one scheduled sweep renews
 * every {@link Refreshable} source and a failing source never stops the
 * others.
 */
class ObservabilityRefresherTest {

    private static final class RecordingSource implements Refreshable {
        private final String name;
        private final List<String> calls;
        private final RuntimeException failure;

        RecordingSource(String name, List<String> calls, RuntimeException failure) {
            this.name = name;
            this.calls = calls;
            this.failure = failure;
        }

        @Override
        public void refresh() {
            calls.add(name);
            if (failure != null) {
                throw failure;
            }
        }
    }

    @Test
    @DisplayName("refreshAll: refreshes every source of the injected list, in order")
    void refreshAll_shouldRefreshEverySource() {
        List<String> calls = new ArrayList<>();
        ObservabilityRefresher refresher = new ObservabilityRefresher(List.of(
                new RecordingSource("outbox", calls, null), new RecordingSource("sessions", calls, null)));

        refresher.refreshAll();

        assertThat(calls).containsExactly("outbox", "sessions");
    }

    @Test
    @DisplayName("refreshAll: a source that throws does not stop the sources after it")
    void refreshAll_shouldKeepGoing_whenOneSourceThrows() {
        List<String> calls = new ArrayList<>();
        ObservabilityRefresher refresher = new ObservabilityRefresher(List.of(
                new RecordingSource("outbox", calls, new IllegalStateException("db down")),
                new RecordingSource("sessions", calls, null)));

        refresher.refreshAll();

        assertThat(calls).containsExactly("outbox", "sessions");
    }

    @Test
    @DisplayName("refreshAll: an empty source list is a no-op")
    void refreshAll_shouldDoNothing_whenThereAreNoSources() {
        ObservabilityRefresher refresher = new ObservabilityRefresher(List.of());

        refresher.refreshAll();

        assertThat(refresher).isNotNull();
    }

    @Test
    @DisplayName("injection: the outbox source is picked up by type, with no refresher edit")
    void refreshAll_shouldRefreshTheOutboxSourceBean() {
        OutboxEventRepository outboxRepository = mock(OutboxEventRepository.class);
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any(TransactionDefinition.class))).thenReturn(mock(TransactionStatus.class));
        new ApplicationContextRunner()
                .withBean(OutboxEventRepository.class, () -> outboxRepository)
                .withBean(PlatformTransactionManager.class, () -> manager)
                .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                .withBean(Clock.class, Clock::systemUTC)
                .withBean(ObservabilityProperties.class)
                .withBean(ObservabilityQueryRunner.class)
                .withBean(OutboxFailureMetrics.class)
                .withBean(ObservabilityRefresher.class)
                .run(context -> {
                    assertThat(context.getBeansOfType(Refreshable.class)).hasSize(1);

                    context.getBean(ObservabilityRefresher.class).refreshAll();

                    verify(outboxRepository).summarizeFailedRows();
                });
    }

    @Test
    @DisplayName("schedule: a fixed delay read from the typed bean, with no kill switch on the class")
    void refreshAll_shouldBeScheduledByTheTypedRefreshInterval() throws NoSuchMethodException {
        Method method = ObservabilityRefresher.class.getMethod("refreshAll");

        Scheduled scheduled = method.getAnnotation(Scheduled.class);

        assertThat(scheduled).isNotNull();
        assertThat(scheduled.fixedDelayString()).isEqualTo(
                "#{@observabilityProperties.refreshInterval.toMillis()}");
        assertThat(ObservabilityRefresher.class.getAnnotations()).extracting(a -> a.annotationType().getSimpleName())
                .doesNotContain("ConditionalOnProperty");
    }
}
